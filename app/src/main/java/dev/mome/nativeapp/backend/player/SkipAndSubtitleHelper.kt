package dev.mome.nativeapp

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

internal object SkipAndSubtitleHelper {
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4_000, TimeUnit.MILLISECONDS)
            .readTimeout(6_000, TimeUnit.MILLISECONDS)
            .callTimeout(8_000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    private val TIMESTAMP_REGEX = Regex(
        """(\d{1,2}:)?(\d{2}):(\d{2})([.,](\d{3}))\s*-->\s*(\d{1,2}:)?(\d{2}):(\d{2})([.,](\d{3}))""",
    )

    suspend fun fetchIntroSkipSegments(
        tmdbId: String,
        mediaType: String,
        season: Int? = null,
        episode: Int? = null,
    ): List<SkipSegment> = withContext(Dispatchers.IO) {
        val cleanId = tmdbId.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?: return@withContext emptyList()
        val isTv = mediaType.equals("series", true) || mediaType.equals("tv", true) || (season != null && episode != null)
        val url = if (isTv) {
            "https://api.theintrodb.org/v3/media?tmdb_id=$cleanId&season=${season ?: 1}&episode=${episode ?: 1}"
        } else {
            "https://api.theintrodb.org/v3/media?tmdb_id=$cleanId"
        }
        runCatching {
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@use emptyList()
                parseSkipJson(JSONObject(raw))
            }
        }.getOrDefault(emptyList())
    }

    fun parseSkipJson(obj: JSONObject): List<SkipSegment> {
        val out = mutableListOf<SkipSegment>()
        fun collect(arr: JSONArray?, type: String) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val start = item.optLong("start_ms", -1L).takeIf { it >= 0 }
                    ?: (item.optDouble("start", -1.0).takeIf { it >= 0 }?.times(1000.0)?.toLong())
                    ?: continue
                val end = item.optLong("end_ms", -1L).takeIf { it > start }
                    ?: (item.optDouble("end", -1.0).takeIf { it > 0 }?.times(1000.0)?.toLong())
                    ?: continue
                if (end - start in 3_000L..600_000L) {
                    out += SkipSegment(type, start, end)
                }
            }
        }
        collect(obj.optJSONArray("intro"), "Intro")
        collect(obj.optJSONArray("recap"), "Recap")
        collect(obj.optJSONArray("credits"), "Credits")
        return out.sortedBy { it.startMs }
    }

    suspend fun shiftExternalSubtitles(
        context: Context,
        subtitles: List<SourceSubtitle>,
        headers: Map<String, String>,
        offsetMs: Long,
    ): List<SourceSubtitle> {
        if (offsetMs == 0L || subtitles.isEmpty()) return subtitles
        return withContext(Dispatchers.IO) {
            val cacheDir = File(context.cacheDir, "subs_shifted").apply { mkdirs() }
            subtitles.mapIndexed { idx, sub ->
                val uri = Uri.parse(sub.url)
                if (uri.scheme !in setOf("http", "https")) return@mapIndexed sub
                val rawText = runCatching {
                    val req = Request.Builder().url(sub.url).apply {
                        headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
                    }.get().build()
                    http.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) resp.body?.string() else null
                    }
                }.getOrNull() ?: return@mapIndexed sub

                val shifted = shiftSubtitleText(rawText, offsetMs)
                val ext = if (rawText.trimStart().startsWith("WEBVTT", true) || sub.mimeType.contains("vtt", true)) "vtt" else "srt"
                val keyHash = (sub.url + "|" + offsetMs).hashCode().toUInt().toString(16)
                val outFile = File(cacheDir, "sub_${idx}_$keyHash.$ext")
                outFile.writeText(shifted, Charsets.UTF_8)
                sub.copy(url = Uri.fromFile(outFile).toString())
            }
        }
    }

    internal fun shiftSubtitleText(raw: String, offsetMs: Long): String {
        if (offsetMs == 0L) return raw
        return TIMESTAMP_REGEX.replace(raw) { m ->
            val sep1 = if (m.groupValues[4].startsWith(",")) ',' else '.'
            val sep2 = if (m.groupValues[9].startsWith(",")) ',' else '.'
            val start = parseMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[5])
            val end = parseMs(m.groupValues[6], m.groupValues[7], m.groupValues[8], m.groupValues[10])
            val shiftedStart = (start + offsetMs).coerceAtLeast(0L)
            val shiftedEnd = (end + offsetMs).coerceAtLeast(shiftedStart + 100L)
            val keepHours = m.groupValues[1].isNotEmpty() || m.groupValues[6].isNotEmpty() || shiftedEnd >= 3_600_000L
            "${formatMs(shiftedStart, sep1, keepHours)} --> ${formatMs(shiftedEnd, sep2, keepHours)}"
        }
    }

    private fun parseMs(hPart: String, mPart: String, sPart: String, msPart: String): Long {
        val h = hPart.trimEnd(':').toLongOrNull() ?: 0L
        val m = mPart.toLongOrNull() ?: 0L
        val s = sPart.toLongOrNull() ?: 0L
        val ms = msPart.toLongOrNull() ?: 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    private fun formatMs(totalMs: Long, sep: Char, forceHours: Boolean): String {
        val clamped = totalMs.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val mins = (clamped % 3_600_000L) / 60_000L
        val secs = (clamped % 60_000L) / 1000L
        val ms = clamped % 1000L
        return if (forceHours || hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d%c%03d", hours, mins, secs, sep, ms)
        } else {
            String.format(Locale.US, "%02d:%02d%c%03d", mins, secs, sep, ms)
        }
    }
}
