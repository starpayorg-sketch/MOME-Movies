package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.mome.nativeapp.R
import kotlinx.coroutines.launch
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Clean Media Label Sanitizers, Quality Ranking, Series/Zip Planners
// ---------------------------------------------------------------------------

private val SIZE_TAG_REGEX = Regex("""(?i)\b(\d+(?:\.\d+)?\s*(?:GB|MB|KB|GiB|MiB))\b""")
private val SEASON_NUM_REGEX = Regex("""(?i)(?:^|\b)(?:season|s)\s*0*(\d+)\b""")
private val ZIP_URL_REGEX = Regex("""(?i)^https?://[^\s?#]+\.(?:zip|rar|7z|tar)(?:[?#]|$)|/pack/""", RegexOption.IGNORE_CASE)
private val ZIP_LABEL_REGEX = Regex(
    """(?i)\b(?:zip|rar|7z|batch|season\s*pack|complete\s*(?:season|series|pack)|full\s*season|zip\s*pack|zip\s*file|archive)\b""",
)
private val SPAM_HOST_TOKENS_REGEX = Regex(
    """(?i)\b(?:play4u|7movies|cinezo|vidqueen|atlantic|vidy|vidly|netvlyx|movies4u|moviesmod|hdhub4u|4khdhub|katmovies|vegamovies|hubcloud|hubdrive|gdflix|gdtot|filepress|streamrip|pixeldrain|g-?direct|v-?cloud|universal\s*backup(?:\s*players?)?|backup\s*(?:players?)?|embed|player|servers?\s*\d*|mirrors?\s*\d*|download(?:\s*now)?|links?|streaming)\b""",
)
private val RIP_CODEC_NOISE_REGEX = Regex(
    """(?i)\b(?:hc-?hdrip|hd-?rip|hdrip|web-?dl|web-?rip|webrip|blu-?ray|bd-?rip|br-?rip|dvd-?rip|hdtv|hd-?ts|hd-?tc|hd-?cam|cam-?rip|camrip|pre-?dvd|ts-?rip|hq-?s?print|x26[45]|h\.?26[45]|hevc|avc|av1|10-?bit|8-?bit|ddp?5\.?1|dd5\.?1|eac3|ac3|aac|dts(?:-hd)?|truehd|atmos|e-?subs?|m-?subs?|subs?|amzn|dsnp|nf|hotstar|uncut|extended|remastered)\b""",
)
private val QUALITY_TOKENS_REGEX = Regex("""(?i)\b(?:2160p|4k|uhd|1080p|fhd|full\s*hd|720p|480p|360p|hd)\b""")
private val AUDIO_NOISE_REGEX = Regex(
    """(?i)\b(?:dual\s*audio|multi\s*audio|dubbed|org(?:inal)?\s*audio|hindi|english|eng|tamil|telugu|malayalam|kannada|bengali|punjabi|marathi|korean|japanese|spanish)\b""",
)
private val FILE_EXT_REGEX = Regex("""(?i)\.(?:mkv|mp4|avi|mov|webm|zip|rar|7z|m3u8)\b""")
private val CAM_PENALTY_REGEX = Regex("""(?i)\b(?:hdcam|camrip|predvd|hdtc|hdts|tsrip|cam)\b""")

internal fun extractQualityTier(raw: String): String {
    val s = raw.lowercase()
    return when {
        Regex("""\b(2160p|4k|uhd)\b""").containsMatchIn(s) -> "4K"
        Regex("""\b(1080p|fhd|full\s*hd)\b""").containsMatchIn(s) -> "1080p"
        Regex("""\b(720p|hd\s*rip)\b""").containsMatchIn(s) -> "720p"
        Regex("""\b(480p|sd)\b""").containsMatchIn(s) -> "480p"
        Regex("""\b360p\b""").containsMatchIn(s) -> "360p"
        Regex("""\bhd\b""").containsMatchIn(s) -> "HD"
        else -> ""
    }
}

internal fun qualityTierOrder(tier: String): Int = when (tier) {
    "4K" -> 0
    "1080p" -> 1
    "720p" -> 2
    "480p" -> 3
    "360p" -> 4
    "HD" -> 5
    else -> 6
}

internal fun extractFileSizeTag(label: String): String? =
    SIZE_TAG_REGEX.find(label)?.value?.uppercase()

internal fun extractSeasonNumber(label: String): Int? =
    SEASON_NUM_REGEX.find(label)?.groupValues?.getOrNull(1)?.toIntOrNull()

internal fun extractEpisodeNumber(title: String): Int? {
    Regex("""(?i)\bs0*\d+\s*[·x\s/-]*e0*(\d+)\b""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
    Regex("""(?i)\b(?:episode|ep|e)\s*[.: -]*0*(\d+)\b""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
    Regex("""^\s*0*(\d{1,3})\s*(?:$|[.: -])""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
    return null
}

internal fun extractEpisodeBadge(title: String, fallbackIndex: Int): String {
    val num = extractEpisodeNumber(title) ?: (fallbackIndex + 1)
    return "E${num.toString().padStart(2, '0')}"
}

internal fun extractAudioSpecTag(raw: String): String {
    val s = raw.lowercase()
    return when {
        Regex("""\batmos\b""").containsMatchIn(s) -> "Atmos"
        Regex("""\btruehd\b""").containsMatchIn(s) -> "TrueHD"
        Regex("""\b(?:ddp|dd\+|eac3)\s*5\.?1\b""").containsMatchIn(s) -> "DDP 5.1"
        Regex("""\b(?:dd|ac3)\s*5\.?1\b""").containsMatchIn(s) -> "DD 5.1"
        Regex("""\baac\b""").containsMatchIn(s) -> "AAC"
        else -> ""
    }
}

internal fun extractCodecTag(raw: String): String {
    val s = raw.lowercase()
    val bit10 = Regex("""\b10-?bit\b""").containsMatchIn(s)
    return when {
        Regex("""\bav1\b""").containsMatchIn(s) -> if (bit10) "AV1 10-Bit" else "AV1"
        Regex("""\b(?:hevc|x265|h\.?265)\b""").containsMatchIn(s) -> if (bit10) "HEVC 10-Bit" else "HEVC"
        Regex("""\b(?:avc|x264|h\.?264)\b""").containsMatchIn(s) -> "x264"
        else -> ""
    }
}

internal fun extractSourceFormatTag(raw: String): String {
    val s = raw.lowercase()
    return when {
        Regex("""\bremux\b""").containsMatchIn(s) -> "Remux"
        Regex("""\b(?:blu-?ray|bd-?rip|br-?rip)\b""").containsMatchIn(s) -> "BluRay"
        Regex("""\bweb-?dl\b""").containsMatchIn(s) -> "WEB-DL"
        Regex("""\bweb-?rip|webrip\b""").containsMatchIn(s) -> "WEBRip"
        Regex("""\b(?:hc-?hdrip|hd-?rip|hdrip)\b""").containsMatchIn(s) -> "HDRip"
        CAM_PENALTY_REGEX.containsMatchIn(s) -> "CAM"
        else -> ""
    }
}

private val EMBED_RELEASE_HINT_REGEX =
    Regex("""(?i)\b(play4u|7movies|cinezo|vidqueen|atlantic|vidy|vidly|embed|universal\s*backup)\b""")

internal fun isEmbedRelease(rawText: String, target: StreamTarget): Boolean =
    target.directMedia?.type.equals("embed", true) || EMBED_RELEASE_HINT_REGEX.containsMatchIn(rawText)

internal fun isZipOrBatchPack(label: String, url: String = ""): Boolean {
    if (url.isNotBlank() && ZIP_URL_REGEX.containsMatchIn(url)) return true
    if (ZIP_LABEL_REGEX.containsMatchIn(label)) return true
    return false
}

internal fun extractCleanLanguages(raw: String): String {
    val checks = listOf(
        Regex("""\bhindi\b""", RegexOption.IGNORE_CASE) to "Hindi",
        Regex("""\b(?:english|eng)\b""", RegexOption.IGNORE_CASE) to "English",
        Regex("""\btamil\b""", RegexOption.IGNORE_CASE) to "Tamil",
        Regex("""\btelugu\b""", RegexOption.IGNORE_CASE) to "Telugu",
        Regex("""\bmalayalam\b""", RegexOption.IGNORE_CASE) to "Malayalam",
        Regex("""\bkannada\b""", RegexOption.IGNORE_CASE) to "Kannada",
        Regex("""\bkorean\b""", RegexOption.IGNORE_CASE) to "Korean",
        Regex("""\bjapanese\b""", RegexOption.IGNORE_CASE) to "Japanese",
    )
    val found = checks.mapNotNull { (re, name) -> if (re.containsMatchIn(raw)) name else null }
    if (found.isNotEmpty()) return found.take(2).joinToString(" · ")
    return when {
        Regex("""\bmulti\s*audio\b""", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> "Multi Audio"
        Regex("""\bdual\s*audio\b""", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> "Dual Audio"
        else -> ""
    }
}

internal fun cleanMediaLabel(raw: String, fallback: String): String {
    var s = raw
        .replace(FILE_EXT_REGEX, " ")
        .replace(Regex("""\[[^\]]*]"""), " ")
        .replace(SPAM_HOST_TOKENS_REGEX, " ")
        .replace(RIP_CODEC_NOISE_REGEX, " ")
        .replace(QUALITY_TOKENS_REGEX, " ")
        .replace(SIZE_TAG_REGEX, " ")
        .replace(AUDIO_NOISE_REGEX, " ")
        .replace(Regex("""\(\s*[,/&|·+\-]*\s*\)"""), " ")
        .replace(Regex("""\{\s*[,/&|·+\-]*\s*\}"""), " ")
        .replace(Regex("""[()\[\]{}|•]+"""), " ")
        .replace(Regex("""\s*[+·,/]+\s*"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '-', '_', ':', '.', '·')
    if (s.isBlank() || s.length < 2) return fallback
    return s
}

internal fun cleanEpisodeTitle(raw: String, epNum: Int?, fallbackIndex: Int): String {
    val num = epNum ?: (fallbackIndex + 1)
    var s = cleanMediaLabel(raw, "")
        .replace(Regex("""(?i)\bs0*\d+\s*e0*\d+\b"""), " ")
        .replace(Regex("""(?i)\bseason\s*0*\d+\b"""), " ")
        .replace(Regex("""(?i)\b(?:episode|ep|e)\s*0*\d+\b"""), " ")
        .replace(Regex("""^\s*\d{1,3}\s*[-–:.]*\s*"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '-', '_', ':', '.', '·')
    return if (s.length >= 2) s else "Episode $num"
}

internal fun cleanDownloadDialogLabel(raw: String, fallback: String = "Video Stream"): String {
    val lang = extractCleanLanguages(raw)
    val base = cleanMediaLabel(raw, "")
    val parts = buildList {
        if (base.isNotBlank()) add(base)
        if (lang.isNotBlank() && !base.contains(lang, ignoreCase = true)) add(lang)
    }
    return parts.joinToString(" · ").ifBlank { fallback }
}

private fun scoreCandidate(rawText: String, target: StreamTarget): Int {
    val isEmbed = isEmbedRelease(rawText, target)
    var score = if (isEmbed) 0 else 1000
    if (target.directMedia != null && !isEmbed) score += 120
    score += when (extractQualityTier(rawText)) {
        "1080p" -> 450
        "4K" -> 420
        "720p" -> 320
        "HD" -> 260
        "480p" -> 180
        "360p" -> 110
        else -> 240
    }
    if (extractCodecTag(rawText).contains("HEVC") || extractCodecTag(rawText).contains("AV1")) score += 25
    if (extractSourceFormatTag(rawText) in setOf("Remux", "BluRay", "WEB-DL")) score += 25
    val langs = extractCleanLanguages(rawText)
    score += when {
        langs.contains("Hindi", ignoreCase = true) -> 180
        langs.contains("Dual Audio", ignoreCase = true) || langs.contains("Multi Audio", ignoreCase = true) -> 115
        langs.isNotBlank() -> 20
        else -> 0
    }
    if (extractFileSizeTag(rawText) != null) score += 20
    if (CAM_PENALTY_REGEX.containsMatchIn(rawText)) score -= 220
    return score
}

internal fun isSeriesMetadata(type: String, groups: List<Map<String, Any?>>): Boolean {
    if (type.equals("series", true) || type.equals("tv", true)) return true
    if (groups.any { !it["episodesLink"]?.toString().isNullOrBlank() || !it["episodeLink"]?.toString().isNullOrBlank() }) {
        return true
    }
    val seasonCount = groups.count { g -> extractSeasonNumber(g["title"]?.toString().orEmpty()) != null }
    return seasonCount >= 2
}

@Immutable
internal data class ZipPackOption(
    val quality: String,
    val sizeTag: String?,
    val languages: String,
    val label: String,
    val target: StreamTarget,
)

@Immutable
internal data class QualityDownloadItem(
    val quality: String,
    val label: String,
    val target: StreamTarget,
    val sizeTag: String?,
    val languages: String,
)

@Immutable
internal data class MovieReleaseOption(
    val id: String,
    val title: String,
    val quality: String,
    val codec: String,
    val sourceFormat: String,
    val languages: String,
    val audioSpec: String,
    val sizeTag: String?,
    val isDirect: Boolean,
    val isRecommended: Boolean,
    val score: Int,
    val target: StreamTarget,
)

@Immutable
internal data class CleanMoviePlan(
    val bestTarget: StreamTarget?,
    val bestQuality: String,
    val bestLanguages: String,
    val bestSize: String?,
    val downloadOptions: List<QualityDownloadItem>,
    val zipPacks: List<ZipPackOption>,
    val bestCodec: String = "",
    val bestFormat: String = "",
    val releases: List<MovieReleaseOption> = emptyList(),
    val qualityTiers: List<String> = emptyList(),
)

@Immutable
internal data class CleanSeasonPlan(
    val label: String,
    val seasonNum: Int?,
    val primaryGroupIndex: Int,
    val backupGroupIndices: List<Int>,
    val episodes: List<StreamTarget>,
    val zipPacks: List<ZipPackOption>,
)

internal fun buildCleanMoviePlan(
    movieTitle: String,
    groups: List<Map<String, Any?>>,
    mapGroupTargets: (Int, Map<String, Any?>) -> List<StreamTarget>,
): CleanMoviePlan {
    val allTargets = ArrayList<Pair<String, StreamTarget>>()
    val seenLinks = HashSet<String>()
    groups.forEachIndexed { idx, group ->
        val gTitle = group["title"]?.toString()?.takeUnless { it == "null" }.orEmpty()
        val gQuality = group["quality"]?.toString()?.takeUnless { it == "null" }.orEmpty()
        mapGroupTargets(idx, group).forEach { t ->
            if (seenLinks.add(t.link)) {
                allTargets.add("$gTitle $gQuality ${t.title} ${t.directMedia?.label.orEmpty()}" to t)
            }
        }
    }

    val zipCandidates = allTargets.filter { (ctx, t) -> isZipOrBatchPack("$ctx ${t.title}", t.link) }
    val streamCandidates = allTargets.filterNot { (ctx, t) -> isZipOrBatchPack("$ctx ${t.title}", t.link) }

    val scoredStreams = streamCandidates
        .map { (ctx, t) -> Triple(ctx, t, scoreCandidate(ctx, t)) }
        .sortedByDescending { it.third }
    val winnerTriple = scoredStreams.firstOrNull()
    val bestTarget = winnerTriple?.let { (_, top, _) ->
        top.copy(backupLinks = scoredStreams.drop(1).map { it.second }.take(8))
    }
    val winnerCtx = winnerTriple?.first.orEmpty()
    val bestQuality = extractQualityTier(winnerCtx).ifBlank { if (bestTarget != null) "HD" else "" }
    val bestLanguages = extractCleanLanguages(winnerCtx)
    val bestSize = extractFileSizeTag(winnerCtx)
    val bestCodec = extractCodecTag(winnerCtx)
    val bestFormat = extractSourceFormatTag(winnerCtx)

    val allPlayableTargets = scoredStreams.map { it.second }
    val cleanMovieName = cleanMediaLabel(movieTitle, "Movie")
    val seenReleaseSigs = HashSet<String>()
    val distinctReleases = ArrayList<MovieReleaseOption>()
    scoredStreams.forEach { (ctx, t, score) ->
        val isEmbed = isEmbedRelease(ctx, t)
        val tier = extractQualityTier(ctx).ifBlank { if (isEmbed) "Auto" else "HD" }
        val codec = extractCodecTag(ctx)
        val format = extractSourceFormatTag(ctx)
        val langs = extractCleanLanguages(ctx)
        val audioSpec = extractAudioSpecTag(ctx)
        val sizeTag = extractFileSizeTag(ctx)
        val sig = listOf(tier, codec, format, langs, sizeTag.orEmpty(), isEmbed.toString()).joinToString("|")
        if (!seenReleaseSigs.add(sig) && distinctReleases.size >= 4) return@forEach
        val backups = allPlayableTargets.filter { it.link != t.link }.take(6)
        distinctReleases += MovieReleaseOption(
            id = "${distinctReleases.size}:${t.link}",
            title = cleanMediaLabel(t.title, cleanMovieName).ifBlank { cleanMovieName },
            quality = tier,
            codec = codec,
            sourceFormat = format,
            languages = langs,
            audioSpec = audioSpec,
            sizeTag = sizeTag,
            isDirect = !isEmbed,
            isRecommended = distinctReleases.isEmpty() && !isEmbed && format != "CAM",
            score = score,
            target = t.copy(backupLinks = backups),
        )
    }
    val cappedReleases = distinctReleases.take(14)
    val qualityTiers = cappedReleases
        .map { it.quality }
        .filter { it.isNotBlank() }
        .distinct()
        .sortedBy { qualityTierOrder(it) }

    // Keep at most 1 best direct non-embed download per distinct resolution tier
    val downloadByTier = linkedMapOf<String, QualityDownloadItem>()
    scoredStreams.forEach { (ctx, t, _) ->
        if (isEmbedRelease(ctx, t)) return@forEach
        val tier = extractQualityTier(ctx).ifBlank { "HD" }
        if (tier !in downloadByTier) {
            downloadByTier[tier] = QualityDownloadItem(
                quality = tier,
                label = cleanMovieName,
                target = t,
                sizeTag = extractFileSizeTag(ctx),
                languages = extractCleanLanguages(ctx),
            )
        }
    }
    val downloadOptions = downloadByTier.values.sortedBy { qualityTierOrder(it.quality) }

    val zipPacks = collapseZipPacks(zipCandidates, defaultLabel = cleanMediaLabel(movieTitle, "Archive Pack"))

    return CleanMoviePlan(
        bestTarget = bestTarget,
        bestQuality = bestQuality,
        bestLanguages = bestLanguages,
        bestSize = bestSize,
        downloadOptions = downloadOptions,
        zipPacks = zipPacks,
        bestCodec = bestCodec,
        bestFormat = bestFormat,
        releases = cappedReleases,
        qualityTiers = qualityTiers,
    )
}

internal fun buildCleanSeriesSeasons(
    groups: List<Map<String, Any?>>,
    episodesByLink: Map<String, List<Map<String, Any?>>>,
    mapGroupTargets: (Int, Map<String, Any?>) -> List<StreamTarget>,
): List<CleanSeasonPlan> {
    if (groups.isEmpty()) return emptyList()
    val bySeason = linkedMapOf<Int, MutableList<Int>>()
    val unnumbered = ArrayList<Int>()
    groups.forEachIndexed { idx, group ->
        val title = group["title"]?.toString()?.takeUnless { it == "null" }.orEmpty()
        val num = extractSeasonNumber(title)
        if (num != null) bySeason.getOrPut(num) { mutableListOf() }.add(idx)
        else unnumbered.add(idx)
    }

    // If unnumbered groups exist alongside numbered seasons (e.g. standalone Zip or Backup group),
    // fold them into Season 1 cleanly unless there are no numbered seasons at all.
    if (unnumbered.isNotEmpty() && bySeason.isNotEmpty()) {
        val firstSeasonKey = bySeason.keys.min()
        bySeason.getOrPut(firstSeasonKey) { mutableListOf() }.addAll(unnumbered)
        unnumbered.clear()
    }

    val buckets: List<Pair<Int?, List<Int>>> = if (bySeason.isNotEmpty()) {
        bySeason.entries.sortedBy { it.key }.map { it.key as Int? to it.value.distinct() }
    } else {
        listOf(null to unnumbered)
    }

    return buckets.mapIndexed { bucketIdx, (seasonNum, indices) ->
        val seasonLabel = seasonNum?.let { "Season $it" } ?: if (buckets.size == 1) "Episodes" else "Part ${bucketIdx + 1}"
        val nonZipGroups = ArrayList<Pair<Int, Int>>()
        val zipPool = ArrayList<Pair<String, StreamTarget>>()

        indices.forEach { gIdx ->
            val group = groups[gIdx]
            val gTitle = group["title"]?.toString()?.takeUnless { it == "null" }.orEmpty()
            val gQuality = group["quality"]?.toString()?.takeUnless { it == "null" }.orEmpty()
            val sLink = group["episodesLink"]?.toString()?.takeUnless { it == "null" }
                ?: group["episodeLink"]?.toString()?.takeUnless { it == "null" }
                ?: ""
            val targets = mapGroupTargets(gIdx, group)
            val playableTargets = targets.filterNot { isZipOrBatchPack("$gTitle ${it.title}", it.link) }
            val groupZips = targets.filter { isZipOrBatchPack("$gTitle ${it.title}", it.link) }
            groupZips.forEach { zipPool.add("$gTitle $gQuality ${it.title}" to it) }

            val groupIsPureZip = isZipOrBatchPack(gTitle, sLink) && playableTargets.isEmpty()
            if (!groupIsPureZip) {
                val sampleRaw = "$gTitle $gQuality"
                val hasLoadedEps = playableTargets.isNotEmpty()
                val loadedBonus = if (hasLoadedEps) 2000 else if (sLink.isNotBlank()) 900 else 0
                val isEmbedGroup = Regex("""(?i)\b(play4u|7movies|cinezo|vidqueen|atlantic|vidy|vidly|embed|universal backup)\b""")
                    .containsMatchIn(sampleRaw)
                val qScore = when (extractQualityTier(sampleRaw)) {
                    "1080p" -> 450
                    "4K" -> 420
                    "720p" -> 320
                    "480p" -> 180
                    else -> 240
                }
                nonZipGroups.add(gIdx to (loadedBonus + qScore + if (isEmbedGroup) 0 else 600))
            }
        }

        val sortedGroups = nonZipGroups.sortedByDescending { it.second }.map { it.first }
        val primaryGroupIdx = sortedGroups.firstOrNull() ?: indices.first()
        val backupGroupIndices = sortedGroups.drop(1)

        // Collect playable episodes from primary group (deduplicated per episode number)
        val rawPlayable = ArrayList<Pair<String, StreamTarget>>()
        val primaryGroup = groups[primaryGroupIdx]
        val primaryTitle = primaryGroup["title"]?.toString()?.takeUnless { it == "null" }.orEmpty()
        val primaryQual = primaryGroup["quality"]?.toString()?.takeUnless { it == "null" }.orEmpty()
        mapGroupTargets(primaryGroupIdx, primaryGroup)
            .filterNot { isZipOrBatchPack("$primaryTitle ${it.title}", it.link) }
            .forEach { rawPlayable.add("$primaryTitle $primaryQual ${it.title}" to it) }

        // Also index backup episode mirrors by canonical episode number for silent failover
        val backupByEpKey = HashMap<String, MutableList<StreamTarget>>()
        backupGroupIndices.forEach { bIdx ->
            val bg = groups[bIdx]
            val bt = bg["title"]?.toString()?.takeUnless { it == "null" }.orEmpty()
            mapGroupTargets(bIdx, bg)
                .filterNot { isZipOrBatchPack("$bt ${it.title}", it.link) }
                .forEach { bTarget ->
                    val epKey = extractEpisodeNumber(bTarget.title)?.let { "ep:$it" }
                        ?: "name:${cleanEpisodeTitle(bTarget.title, null, 0).lowercase()}"
                    backupByEpKey.getOrPut(epKey) { mutableListOf() }.add(bTarget)
                }
        }

        // Deduplicate episodes in primary group cleanly (no duplicate E01 / multi-version spam)
        val dedupedByKey = linkedMapOf<String, MutableList<Pair<String, StreamTarget>>>()
        rawPlayable.forEachIndexed { pos, pair ->
            val epKey = extractEpisodeNumber(pair.second.title)?.let { "ep:$it" }
                ?: "pos:${cleanEpisodeTitle(pair.second.title, null, pos).lowercase()}"
            dedupedByKey.getOrPut(epKey) { mutableListOf() }.add(pair)
        }

        val cleanEpisodes = dedupedByKey.entries.mapIndexed { idx, (epKey, groupPairs) ->
            val sorted = groupPairs.sortedByDescending { (ctx, t) -> scoreCandidate(ctx, t) }
            val best = sorted.first().second
            val sameGroupBackups = sorted.drop(1).map { it.second }
            val crossGroupBackups = backupByEpKey[epKey].orEmpty()
            val combinedBackups = (sameGroupBackups + crossGroupBackups)
                .filter { it.link != best.link }
                .distinctBy { it.link }
                .take(8)
            best.copy(backupLinks = combinedBackups)
        }

        CleanSeasonPlan(
            label = seasonLabel,
            seasonNum = seasonNum,
            primaryGroupIndex = primaryGroupIdx,
            backupGroupIndices = backupGroupIndices,
            episodes = cleanEpisodes,
            zipPacks = collapseZipPacks(zipPool, defaultLabel = "$seasonLabel Complete Pack"),
        )
    }
}

private fun collapseZipPacks(
    candidates: List<Pair<String, StreamTarget>>,
    defaultLabel: String,
): List<ZipPackOption> {
    if (candidates.isEmpty()) return emptyList()
    val byTier = linkedMapOf<String, ZipPackOption>()
    candidates
        .sortedByDescending { (ctx, t) -> scoreCandidate(ctx, t) }
        .forEach { (ctx, target) ->
            val tier = extractQualityTier(ctx).ifBlank { "ZIP" }
            if (tier !in byTier) {
                byTier[tier] = ZipPackOption(
                    quality = tier,
                    sizeTag = extractFileSizeTag(ctx),
                    languages = extractCleanLanguages(ctx),
                    label = cleanMediaLabel(target.title, defaultLabel),
                    target = target,
                )
            }
        }
    return byTier.values.sortedBy { qualityTierOrder(it.quality) }.take(4)
}

// ---------------------------------------------------------------------------
// Interactive Left-Edge Swipe-to-Dismiss Container (Mochy Page Close Motion)
// ---------------------------------------------------------------------------

@Composable
internal fun MochySwipeDismissContainer(
    enabled: Boolean = true,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberMomeHaptics()
    val dragOffset = remember { Animatable(0f) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val progress = (dragOffset.value / widthPx).coerceIn(0f, 1f)
        val cornerDp = (progress * 28f).dp

        if (progress > 0.005f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.58f * (1f - progress))),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = (dragOffset.value / widthPx).coerceIn(0f, 1f)
                    translationX = dragOffset.value * 0.90f
                    val scale = 1f - p * 0.085f
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - p * 0.14f
                }
                .clip(RoundedCornerShape(cornerDp))
                .pointerInput(enabled, widthPx) {
                    if (!enabled) return@pointerInput
                    val edgePx = 52.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.position.x > edgePx) return@awaitEachGesture
                        val slop = viewConfiguration.touchSlop
                        var dragging = false
                        var dxSum = 0f
                        var dySum = 0f
                        var pointerId = down.id
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: event.changes.firstOrNull() ?: break
                            pointerId = change.id
                            if (!change.pressed) {
                                if (dragging) {
                                    val vx = velocityTracker.calculateVelocity().x
                                    if (dragOffset.value > widthPx * 0.25f || vx > 850f) {
                                        scope.launch {
                                            haptics.play(MomeHapticCue.TAP)
                                            dragOffset.animateTo(widthPx, tween(210, easing = MomeMotion.FastOutCubic))
                                            onDismiss()
                                        }
                                    } else {
                                        scope.launch {
                                            dragOffset.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 420f))
                                        }
                                    }
                                }
                                break
                            }
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val delta = change.positionChange()
                            dxSum += delta.x
                            dySum += delta.y
                            if (!dragging) {
                                if (dxSum > slop && dxSum > abs(dySum) * 1.25f) {
                                    dragging = true
                                    change.consume()
                                } else if (abs(dySum) > slop && abs(dySum) > dxSum) {
                                    break
                                }
                            } else {
                                change.consume()
                                val next = (dragOffset.value + delta.x).coerceAtLeast(0f)
                                scope.launch { dragOffset.snapTo(next) }
                            }
                        }
                    }
                },
        ) {
            content()
        }
    }
}

// ---------------------------------------------------------------------------
// Mochy UI Building Blocks: Pill Strip, Movie Card, Episode Card, Zip Card
// ---------------------------------------------------------------------------

@Composable
internal fun MochyPillChipRow(
    labels: List<String>,
    selectedIndex: Int,
    palette: SynopsisPalette?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (labels.isEmpty()) return
    val haptics = rememberMomeHaptics()
    val accent = MomeButtonTint
    val activeFill = accent
    val activeText = MomeButtonActiveText

    LazyRow(
        modifier = modifier.fillMaxWidth().springEdge(horizontal = true),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(labels) { idx, label ->
            val selected = idx == selectedIndex
            val bg by animateColorAsState(
                targetValue = if (selected) activeFill else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.76f),
                animationSpec = MomeMotion.quickTween(220),
                label = "chipBg",
            )
            val fg by animateColorAsState(
                targetValue = if (selected) activeText else Color.White.copy(alpha = 0.82f),
                animationSpec = MomeMotion.quickTween(220),
                label = "chipFg",
            )
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.94f, lampStrength = 0.16f)
                    .clip(CircleShape)
                    .background(bg)
                    .chromeHairline(
                        cornerRadiusDp = -1f,
                        color = if (selected) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.play(MomeHapticCue.TICK)
                        onSelect(idx)
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun MochyMoviePlayCard(
    title: String,
    quality: String,
    languages: String,
    sizeTag: String?,
    palette: SynopsisPalette?,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberMomeHaptics()
    val cardShape = RoundedCornerShape(20.dp)
    val glassBg = MomeChromeTokens.DarkChromeTint.copy(alpha = 0.80f)
        .compositeOver(palette?.wash?.copy(alpha = 0.20f) ?: Color.Transparent)
    val subBadges = remember(quality, languages, sizeTag) {
        listOf(quality, languages, sizeTag.orEmpty()).filter { it.isNotBlank() }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .press3DTouchLamp(maxTilt = 4.2f, pressedScale = 0.98f, lampStrength = 0.16f)
            .clip(cardShape)
            .background(glassBg, cardShape)
            .frostGrainOverlay()
            .chromeHairline(20f, color = Color.White.copy(alpha = 0.11f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.play(MomeHapticCue.PLAY)
                onPlay()
            }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MomeButtonTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.flow_play),
                contentDescription = "Play $title",
                tint = MomeButtonActiveText,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = cleanMediaLabel(title, "Feature Film"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 15.5.sp),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subBadges.isNotEmpty()) {
                Text(
                    text = subBadges.joinToString("  ·  "),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(MomeButtonChipFill)
                .chromeHairline(-1f, color = MomeButtonChipBorder)
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(
                text = "Watch",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MomeButtonTint,
            )
        }
    }
}

@Composable
internal fun MochyCleanDownloadBar(
    options: List<QualityDownloadItem>,
    onDownloadItem: (QualityDownloadItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val haptics = rememberMomeHaptics()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Download",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MomeOnSurface,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth().springEdge(horizontal = true),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(options, key = { "${it.quality}:${it.target.link}" }) { entry ->
                val pillLabel = listOfNotNull(
                    entry.quality.takeIf { it.isNotBlank() },
                    entry.sizeTag,
                ).joinToString(" · ").ifBlank { "Save" }
                Row(
                    modifier = Modifier
                        .height(38.dp)
                        .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.94f, lampStrength = 0.16f)
                        .clip(CircleShape)
                        .background(MomeButtonChipFill)
                        .chromeHairline(-1f, color = MomeButtonChipBorder)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.play(MomeHapticCue.TAP)
                            onDownloadItem(entry)
                        }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        tint = MomeButtonTint,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = pillLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MomeButtonTint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MochySeasonZipCard(
    heading: String,
    zipPacks: List<ZipPackOption>,
    palette: SynopsisPalette?,
    onDownloadZip: (ZipPackOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (zipPacks.isEmpty()) return
    val haptics = rememberMomeHaptics()
    val cardShape = RoundedCornerShape(18.dp)
    val glassBg = MomeChromeTokens.DarkChromeTint.copy(alpha = 0.78f)
        .compositeOver(palette?.wash?.copy(alpha = 0.18f) ?: Color.Transparent)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(glassBg, cardShape)
            .frostGrainOverlay()
            .chromeHairline(18f, color = Color.White.copy(alpha = 0.09f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MomeButtonChipFill)
                    .border(0.75.dp, MomeButtonChipBorder, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    tint = MomeButtonTint,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Complete pack (.zip) · Extract inside Downloads",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            zipPacks.forEach { pack ->
                val pillLabel = listOfNotNull(
                    pack.quality.takeIf { it.isNotBlank() && it != "ZIP" } ?: "ZIP",
                    pack.sizeTag,
                    pack.languages.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.94f, lampStrength = 0.14f)
                        .clip(CircleShape)
                        .background(MomeButtonChipFill)
                        .chromeHairline(-1f, color = MomeButtonChipBorder)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.play(MomeHapticCue.TAP)
                            onDownloadZip(pack)
                        }
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        tint = MomeButtonTint,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = pillLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MomeButtonTint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MochyEpisodeCard(
    target: StreamTarget,
    episodeIndex: Int,
    fallbackArtwork: String,
    groupQuality: String,
    palette: SynopsisPalette?,
    isSeries: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    val cardShape = RoundedCornerShape(18.dp)
    val thumbShape = RoundedCornerShape(12.dp)
    val glassBg = MomeChromeTokens.DarkChromeTint.copy(alpha = 0.76f)
        .compositeOver(palette?.wash?.copy(alpha = 0.18f) ?: Color.Transparent)
    val metaRaw = "$groupQuality ${target.title} ${target.directMedia?.label.orEmpty()}"
    val qualityBadge = extractQualityTier(metaRaw).takeIf { it.isNotBlank() }
    val sizeBadge = extractFileSizeTag(metaRaw)
    val epNumber = extractEpisodeNumber(target.title)
    val displayTitle = cleanEpisodeTitle(target.title, epNumber, episodeIndex)
    val cleanDesc = cleanMediaLabel(target.description, "")
    val artUrl = target.image.ifBlank { fallbackArtwork }
    val artRequest = remember(artUrl, context) {
        ImageRequest.Builder(context)
            .data(artUrl)
            .size(320, 200)
            .crossfade(140)
            .build()
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .press3DTouchLamp(maxTilt = 4.2f, pressedScale = 0.98f, lampStrength = 0.14f)
            .clip(cardShape)
            .background(glassBg, cardShape)
            .frostGrainOverlay()
            .chromeHairline(18f, color = Color.White.copy(alpha = 0.08f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.play(MomeHapticCue.PLAY)
                onPlay()
            }
            .padding(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 104.dp, height = 64.dp)
                .clip(thumbShape)
                .background(Color.White.copy(alpha = 0.06f))
                .chromeHairline(12f, color = Color.White.copy(alpha = 0.09f)),
            contentAlignment = Alignment.Center,
        ) {
            if (artUrl.isNotBlank()) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f)),
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.88f))
                    .chromeHairline(-1f, color = Color.White.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.flow_play),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = Color(0xFF15161A),
                )
            }
            if (target.durationLabel.isNotBlank()) {
                Text(
                    text = target.durationLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isSeries) {
                    Text(
                        text = extractEpisodeBadge(target.title, episodeIndex),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MomeButtonTint,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(MomeButtonChipFill)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (qualityBadge != null) {
                    Text(
                        text = qualityBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (sizeBadge != null) {
                    Text(
                        text = sizeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MomeMuted,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (cleanDesc.isNotBlank() && !cleanDesc.equals(displayTitle, ignoreCase = true)) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = cleanDesc,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(38.dp)
                .press3DTouchLamp(maxTilt = 5f, pressedScale = 0.90f, lampStrength = 0.18f)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f), CircleShape)
                .border(0.75.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        haptics.play(MomeHapticCue.TAP)
                        onDownload()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = "Download $displayTitle",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
