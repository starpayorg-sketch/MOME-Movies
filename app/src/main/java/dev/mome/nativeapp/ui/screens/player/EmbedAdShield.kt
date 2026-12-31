package dev.mome.nativeapp.ui.screens

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.webkit.JavascriptInterface
import dev.mome.nativeapp.DEFAULT_AUDIO_LANGUAGE
import dev.mome.nativeapp.SkipAndSubtitleHelper
import dev.mome.nativeapp.SkipSegment
import dev.mome.nativeapp.Source
import dev.mome.nativeapp.SourceSubtitle
import dev.mome.nativeapp.WebAudioTrackOption
import dev.mome.nativeapp.languageDisplayName
import dev.mome.nativeapp.languageToIsoCodes
import dev.mome.nativeapp.parseLanguageFromText
import dev.mome.nativeapp.parseQualityFromText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

internal enum class EmbedRequestVerdict {
    ALLOW,
    BLOCK_JS,
    BLOCK_HTML,
    BLOCK_VAST,
    BLOCK_IMAGE,
    BLOCK_EMPTY,
}

internal data class SniffedStreamCandidate(
    val url: String,
    val headers: Map<String, String>,
    val kindHint: String,
)

/**
 * Multi-layer ad/popup/overlay eliminator and verified native stream extractor for [NativeEmbedPlayer].
 */
internal object EmbedAdShield {
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private const val MIN_PROGRESSIVE_MEDIA_BYTES = 5L * 1024L * 1024L
    private const val MIN_MEDIA_PLAYLIST_SECONDS = 15.0

    private val TRANSPARENT_PNG_1X1 = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
        0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
        0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
        0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
        0x42, 0x60, 0x82.toByte(),
    )

    private val SAFE_INFRA_HOSTS = setOf(
        "challenges.cloudflare.com",
        "cdnjs.cloudflare.com",
        "unpkg.com",
        "fonts.googleapis.com",
        "fonts.gstatic.com",
        "image.tmdb.org",
        "api.themoviedb.org",
        "v3-cinemeta.strem.io",
    )

    private val BLOCKED_AD_DOMAINS = setOf(
        "druggepoller.com",
        "rowdymudwort.com",
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagmanager.com",
        "google-analytics.com",
        "adservice.google.com",
        "imasdk.googleapis.com",
        "pagead2.googlesyndication.com",
        "histats.com",
        "popads.net",
        "popcash.net",
        "popunderjs.com",
        "clarity.ms",
        "mc.yandex.ru",
        "metrika.yandex.net",
        "scorecardresearch.com",
        "amung.us",
        "whos.amung.us",
        "acscdn.com",
        "dtscout.com",
        "dtssp.com",
        "onmarshtomorrow.com",
        "exoclick.com",
        "exosrv.com",
        "realsrv.com",
        "magsrv.com",
        "adsterra.com",
        "highperformanceformat.com",
        "profitablecpmrate.com",
        "effectivegatecpm.com",
        "topcreativeformat.com",
        "monetag.com",
        "alwingulla.com",
        "glimtors.net",
        "propu.sh",
        "propellerads.com",
        "propellerclick.com",
        "onclkds.com",
        "deloton.com",
        "clearonclick.com",
        "clickadu.com",
        "adoto.net",
        "clickaine.com",
        "hilltopads.net",
        "hilltopads.com",
        "trafficstars.com",
        "tsyndicate.com",
        "galaksion.com",
        "juicyads.com",
        "admaven.com",
        "ad-maven.com",
        "bidgear.com",
        "bvtpk.com",
        "mgid.com",
        "adskeeper.co.uk",
        "taboola.com",
        "outbrain.com",
        "rtmark.net",
        "a-ads.com",
        "coinzilla.com",
        "pushame.com",
        "pushengage.com",
        "notifpush.com",
        "betterbanner.org",
        "0vidads.top",
        "cloudflareinsights.com",
        "hotjar.com",
        "mixpanel.com",
        "connect.facebook.net",
        "sentry.io",
        "adnxs.com",
        "criteo.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "smartadserver.com",
        "bidswitch.net",
    )

    private val AD_HOST_TOKEN_REGEX = Regex(
        """(?:^|\.)(?:ads?|adserv(?:er|ice)?|adx|pop(?:ads?|cash|under)?|vast|vpaid|vmap|prebid|banner|promo|track(?:ing|er)?|metrics|telemetry|analytics|exoclick|adsterra|monetag|propeller|clickadu|hilltopads|juicyads|galaksion|trafficstars|admaven|bidgear|dtscout|histats|amung|onmarshtomorrow|acscdn|vidads)\.""",
        RegexOption.IGNORE_CASE,
    )

    private val VAST_URL_REGEX = Regex(
        """(?:^|[/_?&=-])(?:vast|vpaid|vmap)(?:\.xml|[/_?&=-]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val AD_URL_PATH_REGEX = Regex(
        """(?:^|[/_?&=-])(?:adserv(?:er|ice)?|pop(?:up|under|ads?|cash)|prebid|adunit|adblock(?:er)?|banners?|interstitial|clicktrack|outstream|pagead|adsby|disable-devtool|exoclick|adsterra|monetag|propeller|clickadu|hilltop|juicyads|galaksion|trafficstars)(?:[._/?&=-]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val AD_SCRIPT_NAME_REGEX = Regex(
        """/(?:pu|pop|popunder|pops|invoke|native_ads|ad-overlay|adoverlay|ads|ad|disable-devtool)(?:\.min)?\.js(?:[?#]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val BANNER_DIM_REGEX = Regex(
        """(?:^|[/_?&=-])(?:300x250|728x90|320x50|160x600|468x60|300x50|970x250)(?:[._/?&=-]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val STREAM_IGNORE_MEDIA_REGEX = Regex(
        """(?:^|[/_?&=-])(?:ads?|vast|vpaid|vmap|preroll|pre_roll|bumper|promo|sponsor|thumb(?:nail)?|sprite|poster|storyboard|preview)(?:[._/?&=-]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val STREAM_FAKE_SEGMENT_REGEX = Regex(
        """^https?://[^\s?#]+\.(?:png|jpe?g|gif|webp|bmp|svg|ico|css|js|html?)(?:[?#]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val addresses = Dns.SYSTEM.lookup(hostname)
                    if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) }) {
                        throw UnknownHostException("Stream host is not public.")
                    }
                    return addresses
                }
            })
            .connectTimeout(3_500, TimeUnit.MILLISECONDS)
            .readTimeout(3_500, TimeUnit.MILLISECONDS)
            .callTimeout(4_500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Enables popup window trapping and installs [SHIELD_JS] into every frame before site scripts parse.
     */
    fun attach(webView: WebView): ScriptHandler? {
        webView.settings.setSupportMultipleWindows(true)
        webView.settings.javaScriptCanOpenWindowsAutomatically = false
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            return null
        }
        return runCatching {
            WebViewCompat.addDocumentStartJavaScript(webView, SHIELD_JS, setOf("*"))
        }.getOrNull()
    }

    /** Fallback injector for older System WebView builds without [WebViewFeature.DOCUMENT_START_SCRIPT]. */
    fun injectFallback(webView: WebView?) {
        webView?.evaluateJavascript(SHIELD_JS, null)
    }

    fun isBlockedUrl(url: String, primaryHost: String = ""): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host.orEmpty().lowercase(Locale.US)
        if (host.isBlank()) return false
        return classifyParts(url.lowercase(Locale.US), host, uri.encodedPath.orEmpty().lowercase(Locale.US), "", primaryHost) !=
            EmbedRequestVerdict.ALLOW
    }

    fun classifyRequest(request: WebResourceRequest, primaryHost: String): EmbedRequestVerdict {
        if (request.isForMainFrame) return EmbedRequestVerdict.ALLOW
        val uri = request.url ?: return EmbedRequestVerdict.ALLOW
        val scheme = uri.scheme.orEmpty().lowercase(Locale.US)
        if (scheme !in setOf("http", "https")) return EmbedRequestVerdict.ALLOW

        val url = uri.toString().lowercase(Locale.US)
        val host = uri.host.orEmpty().lowercase(Locale.US)
        val path = uri.encodedPath.orEmpty().lowercase(Locale.US)
        val dest = headerValue(request.requestHeaders, "Sec-Fetch-Dest").lowercase(Locale.US)
        return classifyParts(url, host, path, dest, primaryHost)
    }

    private fun classifyParts(
        urlLower: String,
        host: String,
        pathLower: String,
        dest: String,
        primaryHost: String,
    ): EmbedRequestVerdict {
        if (host.isBlank()) return EmbedRequestVerdict.ALLOW

        if (isSubdomainOrExact(host, BLOCKED_AD_DOMAINS)) {
            return verdictFor(urlLower, dest)
        }

        if (host == "cdn.jsdelivr.net" && !AD_URL_PATH_REGEX.containsMatchIn(urlLower)) {
            return EmbedRequestVerdict.ALLOW
        }
        if (SAFE_INFRA_HOSTS.any { safe -> host == safe || host.endsWith(".$safe") }) {
            return EmbedRequestVerdict.ALLOW
        }

        val isStreamingAsset = pathLower.endsWith(".m3u8") ||
            pathLower.endsWith(".mpd") ||
            pathLower.endsWith(".ts") ||
            pathLower.endsWith(".m4s") ||
            pathLower.endsWith(".vtt") ||
            pathLower.endsWith(".srt") ||
            pathLower.endsWith(".ass")

        if (VAST_URL_REGEX.containsMatchIn(urlLower)) {
            return EmbedRequestVerdict.BLOCK_VAST
        }

        val thirdParty = primaryHost.isBlank() ||
            (host != primaryHost && !host.endsWith(".$primaryHost") && !primaryHost.endsWith(".$host"))

        if (!isStreamingAsset) {
            if (thirdParty && AD_HOST_TOKEN_REGEX.containsMatchIn(host)) {
                return verdictFor(urlLower, dest)
            }
            if (AD_URL_PATH_REGEX.containsMatchIn(urlLower) ||
                AD_SCRIPT_NAME_REGEX.containsMatchIn(pathLower) ||
                BANNER_DIM_REGEX.containsMatchIn(urlLower)
            ) {
                return verdictFor(urlLower, dest)
            }
        }

        return EmbedRequestVerdict.ALLOW
    }

    private fun verdictFor(urlLower: String, dest: String): EmbedRequestVerdict = when {
        VAST_URL_REGEX.containsMatchIn(urlLower) -> EmbedRequestVerdict.BLOCK_VAST
        dest == "iframe" || dest == "document" || urlLower.endsWith(".html") -> EmbedRequestVerdict.BLOCK_HTML
        dest == "script" || urlLower.contains(".js") -> EmbedRequestVerdict.BLOCK_JS
        dest == "image" || Regex("""\.(?:png|jpe?g|gif|webp|svg)(?:[?#]|$)""").containsMatchIn(urlLower) ->
            EmbedRequestVerdict.BLOCK_IMAGE
        else -> EmbedRequestVerdict.BLOCK_EMPTY
    }

    fun blockedResponse(verdict: EmbedRequestVerdict): WebResourceResponse = when (verdict) {
        EmbedRequestVerdict.BLOCK_JS -> WebResourceResponse(
            "application/javascript",
            "utf-8",
            200,
            "OK",
            emptyMap(),
            ByteArrayInputStream("/* ok */".toByteArray()),
        )
        EmbedRequestVerdict.BLOCK_HTML -> WebResourceResponse(
            "text/html",
            "utf-8",
            200,
            "OK",
            emptyMap(),
            ByteArrayInputStream("<!doctype html><html><body style=\"display:none\"></body></html>".toByteArray()),
        )
        EmbedRequestVerdict.BLOCK_VAST -> WebResourceResponse(
            "application/xml",
            "utf-8",
            200,
            "OK",
            emptyMap(),
            ByteArrayInputStream("<?xml version=\"1.0\" encoding=\"UTF-8\"?><VAST version=\"3.0\"/>".toByteArray()),
        )
        EmbedRequestVerdict.BLOCK_IMAGE -> WebResourceResponse(
            "image/png",
            null,
            200,
            "OK",
            emptyMap(),
            ByteArrayInputStream(TRANSPARENT_PNG_1X1),
        )
        else -> WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "OK",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0)),
        )
    }

    /**
     * Picks likely direct stream manifests or progressive videos from non-ad WebView traffic,
     * including extensionless proxy HLS endpoints, Play4u /range/ manifests, and CloudFront video loads.
     */
    fun extractMediaCandidate(request: WebResourceRequest, embedUrl: String): SniffedStreamCandidate? {
        if (request.isForMainFrame) return null
        val uri = request.url ?: return null
        val scheme = uri.scheme.orEmpty().lowercase(Locale.US)
        if (scheme !in setOf("http", "https")) return null

        val url = uri.toString()
        val urlLower = url.lowercase(Locale.US)
        if (isBlockedUrl(urlLower) || STREAM_IGNORE_MEDIA_REGEX.containsMatchIn(urlLower)) return null

        val pathLower = uri.encodedPath.orEmpty().lowercase(Locale.US)
        val queryLower = uri.encodedQuery.orEmpty().lowercase(Locale.US)
        val dest = headerValue(request.requestHeaders, "Sec-Fetch-Dest").lowercase(Locale.US)

        // Never probe individual HLS/DASH media segments (.ts / .m4s / .aac / .vtt); capture manifests or full files
        if (pathLower.endsWith(".ts") || pathLower.endsWith(".m4s") || pathLower.endsWith(".vtt") || pathLower.endsWith(".srt")) {
            return null
        }

        val kindHint = when {
            pathLower.endsWith(".m3u8") ||
                pathLower.contains("/api/proxy/hls") ||
                Regex("""[?&][^=]+=[^&]*\.m3u8""", RegexOption.IGNORE_CASE).containsMatchIn(urlLower) -> "hls"
            pathLower.endsWith(".mpd") -> "dash"
            pathLower.endsWith(".mp4") || pathLower.endsWith(".m4v") -> "mp4"
            pathLower.endsWith(".mkv") -> "mkv"
            pathLower.endsWith(".webm") -> "webm"
            dest == "video" -> "video"
            pathLower.startsWith("/range/") && !urlLower.contains(".ts") && !urlLower.contains(".m4s") -> "hls"
            ("mime=video" in queryLower || "videoplayback" in pathLower || "mb.vidrift.net" in uri.host.orEmpty().lowercase(Locale.US)) -> "video"
            else -> return null
        }

        val capturedHeaders = linkedMapOf<String, String>()
        val reqHeaders = request.requestHeaders
        val referer = headerValue(reqHeaders, "Referer").ifBlank { embedUrl }
        if (referer.isNotBlank()) capturedHeaders["Referer"] = referer
        val origin = headerValue(reqHeaders, "Origin")
        if (origin.isNotBlank()) capturedHeaders["Origin"] = origin
        capturedHeaders["User-Agent"] = headerValue(reqHeaders, "User-Agent").ifBlank { WEB_USER_AGENT }
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty().trim()
        if (cookie.isNotBlank()) capturedHeaders["Cookie"] = cookie

        return SniffedStreamCandidate(url = url, headers = capturedHeaders, kindHint = kindHint)
    }

    /**
     * Verifies via OkHttp (trying captured headers first, then referrer-less CDN mode if rejected)
     * that the stream plays cleanly outside Chromium and is not a short pre-roll ad.
     */
    suspend fun verifyPlayableStream(candidate: SniffedStreamCandidate): Source? = withContext(Dispatchers.IO) {
        probeSingleAttempt(candidate.url, candidate.headers, candidate.kindHint)
            ?: if ("Referer" in candidate.headers || "Origin" in candidate.headers) {
                val stripped = candidate.headers.filterKeys {
                    !it.equals("Referer", true) && !it.equals("Origin", true)
                }
                probeSingleAttempt(candidate.url, stripped, candidate.kindHint)
            } else {
                null
            }
    }

    private fun probeSingleAttempt(
        url: String,
        headers: Map<String, String>,
        kindHint: String,
    ): Source? {
        val reqBuilder = Request.Builder().url(url)
        headers.forEach { (k, v) -> if (v.isNotBlank()) reqBuilder.header(k, v) }
        if (kindHint !in setOf("hls", "dash")) {
            reqBuilder.header("Range", "bytes=0-65535")
        }
        val req = reqBuilder.get().build()

        return runCatching {
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                val body = resp.body ?: return@use null
                val finalHeaders = headers.toMutableMap()
                val finalCookie = runCatching { CookieManager.getInstance().getCookie(finalUrl) }.getOrNull().orEmpty().trim()
                if (finalCookie.isNotBlank()) finalHeaders["Cookie"] = finalCookie

                if (kindHint == "hls" || contentType.contains("mpegurl") || contentType.contains("x-mpegurl")) {
                    val text = readPrefixUtf8(body.byteStream(), 128 * 1024)
                    if (!text.trimStart().startsWith("#EXTM3U")) return@use null
                    val lines = text.lineSequence().map { it.trim() }.toList()
                    val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF") }
                    if (!isMaster) {
                        val hasEnd = lines.any { it.startsWith("#EXT-X-ENDLIST") }
                        val duration = lines.filter { it.startsWith("#EXTINF:") }
                            .sumOf { line -> line.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull() ?: 0.0 }
                        if (hasEnd && duration in 0.01..MIN_MEDIA_PLAYLIST_SECONDS) return@use null
                        val fakeSegmentCount = lines.count { !it.startsWith("#") && STREAM_FAKE_SEGMENT_REGEX.containsMatchIn(it) }
                        if (fakeSegmentCount >= 2) return@use null
                    }
                    val audioSummary = if (isMaster) parseHlsMasterAudioLanguages(lines) else ""
                    return@use Source(
                        label = if (audioSummary.isNotBlank()) "Direct HLS · $audioSummary" else "Direct HLS Stream",
                        url = finalUrl,
                        headers = finalHeaders,
                        type = "hls",
                        language = audioSummary,
                        isMasterManifest = isMaster,
                    )
                }

                if (kindHint == "dash" || contentType.contains("dash+xml")) {
                    val text = readPrefixUtf8(body.byteStream(), 16 * 1024)
                    if (!text.contains("<MPD", ignoreCase = true)) return@use null
                    return@use Source(
                        label = "Direct DASH Stream",
                        url = finalUrl,
                        headers = finalHeaders,
                        type = "dash",
                    )
                }

                if (!contentType.startsWith("video/") && !contentType.contains("octet-stream")) {
                    return@use null
                }
                val totalBytes = parseContentRangeTotal(resp.header("Content-Range"))
                    ?: resp.header("Content-Length")?.toLongOrNull()
                    ?: -1L
                if (totalBytes in 0 until MIN_PROGRESSIVE_MEDIA_BYTES) return@use null

                val normalizedKind = when {
                    kindHint in setOf("mp4", "mkv", "webm") -> kindHint
                    contentType.contains("webm") -> "webm"
                    contentType.contains("matroska") -> "mkv"
                    else -> "mp4"
                }
                Source(
                    label = "Direct Video Stream",
                    url = finalUrl,
                    headers = finalHeaders,
                    type = normalizedKind,
                )
            }
        }.getOrNull()
    }

    /**
     * Parses a structured stream/subtitle/skip bundle sent by the page's JS bridge and verifies
     * the primary stream while preserving all dubbed language variants, servers, subtitles, and skips.
     */
    suspend fun processBridgePayload(
        rawJson: String,
        embedUrl: String,
    ): Pair<Source?, List<SkipSegment>> = withContext(Dispatchers.IO) {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return@withContext (null to emptyList())
        val skipObj = obj.optJSONObject("skip")
        val skipList = skipObj?.let { SkipAndSubtitleHelper.parseSkipJson(it) }.orEmpty()

        val frameRef = obj.optString("pageUrl").takeIf { it.startsWith("http") } ?: embedUrl
        val cookie = runCatching { CookieManager.getInstance().getCookie(frameRef) }.getOrNull().orEmpty().trim()
        val defaultHeaders = linkedMapOf<String, String>("User-Agent" to WEB_USER_AGENT).apply {
            put("Referer", frameRef)
            runCatching {
                val u = Uri.parse(frameRef)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) {
                    put("Origin", "${u.scheme}://${u.host}")
                }
            }
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }

        val subtitles = buildList {
            val arr = obj.optJSONArray("subtitles") ?: return@buildList
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                val sObj = arr.optJSONObject(i) ?: continue
                val subUrl = resolveAbsoluteUrl(
                    sObj.optString("url").ifBlank { sObj.optString("file") }.ifBlank { sObj.optString("src") },
                    frameRef,
                )
                if (subUrl.isBlank() || !seen.add(subUrl) || isBlockedUrl(subUrl)) continue
                val rawLabel = sObj.optString("label").ifBlank { sObj.optString("name") }.ifBlank { sObj.optString("lang") }.ifBlank { "Subtitle ${i + 1}" }
                val lang = sObj.optString("lang").ifBlank { parseLanguageFromText(rawLabel) }
                val mime = if (subUrl.substringBefore('?').endsWith(".srt", true)) "application/x-subrip" else "text/vtt"
                add(SourceSubtitle(title = rawLabel.trim(), language = lang.trim(), mimeType = mime, url = subUrl))
            }
        }

        val streamArr = obj.optJSONArray("streams") ?: return@withContext (null to skipList)
        val rawEntries = mutableListOf<Source>()
        val seenUrls = HashSet<String>()
        for (i in 0 until streamArr.length()) {
            val item = streamArr.optJSONObject(i) ?: continue
            val resolvedUrl = resolveAbsoluteUrl(
                item.optString("url").ifBlank { item.optString("file") }.ifBlank { item.optString("src") },
                frameRef,
            )
            if (resolvedUrl.isBlank() || resolvedUrl.startsWith("blob:") || isBlockedUrl(resolvedUrl) || STREAM_IGNORE_MEDIA_REGEX.containsMatchIn(resolvedUrl)) {
                continue
            }
            val rawLabel = item.optString("label").ifBlank { item.optString("name") }.ifBlank { "Stream ${i + 1}" }.trim()
            val providerTag = item.optString("provider").trim()
            val qualityStr = item.optString("quality").ifBlank { parseQualityFromText(rawLabel) }
            val langStr = item.optString("language").ifBlank { item.optString("lang") }.ifBlank { parseLanguageFromText(rawLabel) }
            val kind = item.optString("type").lowercase(Locale.US).let { t ->
                when {
                    t.contains("hls") || resolvedUrl.contains(".m3u8", true) || resolvedUrl.contains("/api/proxy/hls", true) -> "hls"
                    t.contains("dash") || resolvedUrl.contains(".mpd", true) -> "dash"
                    resolvedUrl.substringBefore('?').endsWith(".mkv", true) -> "mkv"
                    resolvedUrl.substringBefore('?').endsWith(".webm", true) -> "webm"
                    resolvedUrl.substringBefore('?').endsWith(".mp4", true) -> "mp4"
                    else -> "video"
                }
            }
            val refererPolicy = item.optString("referrerPolicy").lowercase(Locale.US)
            val hostLower = runCatching { Uri.parse(resolvedUrl).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
            val streamHeaders = if (refererPolicy == "no-referrer" || "mb.vidrift.net" in hostLower) {
                mapOf("User-Agent" to WEB_USER_AGENT)
            } else {
                defaultHeaders
            }
            if (!seenUrls.add(resolvedUrl)) continue
            val displayLabel = buildString {
                if (langStr.isNotBlank()) append(langStr)
                else append(rawLabel)
                if (qualityStr.isNotBlank() && qualityStr !in rawLabel) {
                    if (isNotEmpty()) append(" · ")
                    append(qualityStr)
                }
                if (providerTag.isNotBlank() && providerTag.lowercase(Locale.US) !in toString().lowercase(Locale.US)) {
                    append(" · ")
                    append(providerTag.replaceFirstChar { it.uppercase(Locale.US) })
                }
            }.ifBlank { "Stream ${i + 1}" }
            rawEntries += Source(
                label = displayLabel,
                url = resolvedUrl,
                headers = streamHeaders,
                subtitles = subtitles,
                type = kind,
                language = langStr,
                qualityTag = qualityStr,
                skipSegments = skipList,
            )
        }

        if (rawEntries.isEmpty()) return@withContext (null to skipList)

        val hindiFirstEntries = rawEntries.sortedWith(
            compareByDescending<Source> {
                val txt = "${it.language} ${it.label}".lowercase(Locale.US)
                when {
                    "hindi" in txt -> 2
                    "dual" in txt || "multi" in txt -> 1
                    else -> 0
                }
            }.thenByDescending { it.type == "hls" },
        )

        var primaryVerified: Source? = null
        val verifiedAlternatives = mutableListOf<Source>()
        for (entry in hindiFirstEntries.take(8)) {
            val verified = verifyPlayableStream(SniffedStreamCandidate(entry.url, entry.headers, entry.type))
            if (verified != null) {
                val mergedLang = entry.language.ifBlank { verified.language }
                val enriched = verified.copy(
                    label = entry.label,
                    subtitles = subtitles,
                    language = mergedLang,
                    qualityTag = entry.qualityTag,
                    skipSegments = skipList,
                    isMasterManifest = verified.isMasterManifest,
                )
                if (primaryVerified == null) primaryVerified = enriched
                else if (!primaryVerified.isMasterManifest && enriched.isMasterManifest) primaryVerified = enriched
                verifiedAlternatives += enriched
            } else if (verifiedAlternatives.isNotEmpty() || hindiFirstEntries.size > 1) {
                // Keep lazy unprobed siblings (other dubbed languages) so user can pick them from Language menu
                verifiedAlternatives += entry
            }
        }
        val winner = primaryVerified ?: return@withContext (null to skipList)
        val mergedAlts = (verifiedAlternatives + hindiFirstEntries.drop(8))
            .distinctBy { it.url to it.label }
        return@withContext (winner.copy(alternatives = mergedAlts) to skipList)
    }

    fun parseWebAudioTracks(rawJson: String): List<WebAudioTrackOption> {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val arr = obj.optJSONArray("webAudioTracks") ?: return emptyList()
        val out = ArrayList<WebAudioTrackOption>(arr.length())
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            val id = it.optString("id").ifBlank { i.toString() }
            val code = it.optString("lang").trim()
            val name = it.optString("name").trim()
            val resolvedLang = parseLanguageFromText("$name $code")
                .ifBlank { if (code.isNotBlank() && !code.equals("und", true)) languageDisplayName(code) else "" }
            val label = name.ifBlank { resolvedLang }.ifBlank { "Track ${i + 1}" }
            out += WebAudioTrackOption(
                id = id,
                label = label,
                language = resolvedLang.ifBlank { code },
                selected = it.optBoolean("selected", false),
            )
        }
        return out.distinctBy { it.id to it.label }
    }

    private fun parseHlsMasterAudioLanguages(lines: List<String>): String {
        val langs = LinkedHashSet<String>()
        for (line in lines) {
            if (!line.startsWith("#EXT-X-MEDIA:") || !line.contains("TYPE=AUDIO", ignoreCase = true)) continue
            val rawLang = Regex("""LANGUAGE="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
            val rawName = Regex("""NAME="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
            val display = parseLanguageFromText("$rawName $rawLang")
                .ifBlank { if (rawLang.isNotBlank() && !rawLang.equals("und", true)) languageDisplayName(rawLang) else "" }
                .ifBlank { rawName }
            if (display.isNotBlank()) langs.add(display)
        }
        if (langs.isEmpty()) return ""
        val ordered = langs.sortedByDescending { it.equals(DEFAULT_AUDIO_LANGUAGE, ignoreCase = true) }
        return ordered.take(4).joinToString(" · ")
    }

    private fun resolveAbsoluteUrl(raw: String, baseUrl: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            when {
                trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
                trimmed.startsWith("//") -> "https:$trimmed"
                else -> java.net.URI(baseUrl).resolve(trimmed).toString()
            }
        }.getOrDefault("")
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash == header.lastIndex) return null
        return header.substring(slash + 1).trim().toLongOrNull()
    }

    private fun readPrefixUtf8(stream: java.io.InputStream, maxBytes: Int): String {
        val buf = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return String(buf, 0, total, Charsets.UTF_8)
    }

    private fun headerValue(headers: Map<String, String>?, target: String): String {
        if (headers.isNullOrEmpty()) return ""
        return headers.entries.firstOrNull { it.key.equals(target, ignoreCase = true) }?.value.orEmpty()
    }

    private fun isSubdomainOrExact(host: String, set: Set<String>): Boolean =
        set.any { domain -> host == domain || host.endsWith(".$domain") }

    private fun isPublicAddress(address: InetAddress): Boolean =
        !address.isAnyLocalAddress &&
            !address.isLoopbackAddress &&
            !address.isLinkLocalAddress &&
            !address.isSiteLocalAddress &&
            !address.isMulticastAddress

    private const val SHIELD_JS = """
(function(){
  if (window.__sadifyAdShield) return;
  window.__sadifyAdShield = 1;

  var AD_HOST_RE = /(?:doubleclick|googlesyndication|googleadservices|adservice|exoclick|adsterra|monetag|propeller|clickadu|hilltopads|juicyads|galaksion|trafficstars|admaven|bidgear|dtscout|histats|amung|popads|popcash|popunder|acscdn|onmarshtomorrow|realsrv|magsrv|alwingulla|glimtors|highperformanceformat|profitablecpmrate|effectivegatecpm|0vidads|clickaine|clearonclick|deloton|onclkds|rtmark|coinzilla|a-ads)/i;
  var AD_URL_RE = /(?:[/_?&=-]|^)(?:adserv|popunder|popup|popads|vast|vpaid|vmap|prebid|banner|interstitial|outstream|300x250|728x90|320x50|160x600)(?:[._/?&=-]|$)/i;
  var AD_ATTR_RE = /(?:^|[\s_-])(?:adoverlay|ad-overlay|ad_overlay|popunder|exo-native|adsby|ad-wrap|ad-banner|banner-ad|popup-ad|float-ad|floating-ad)(?:$|[\s_-])/i;

  function noopNull(){ return null; }
  function noopFalse(){ return false; }
  try { Object.defineProperty(window, 'open', { value: noopNull, writable: false, configurable: false }); }
  catch (_) { try { window.open = noopNull; } catch(__) {} }
  try { window.alert = function(){}; window.confirm = noopFalse; window.prompt = noopNull; } catch (_) {}

  function isOffOriginHttp(raw){
    if (!raw) return false;
    var s = String(raw).trim();
    if (!s || s.charAt(0) === '#' || s.indexOf('javascript:') === 0 || s.indexOf('blob:') === 0 || s.indexOf('data:') === 0) return false;
    try {
      var u = new URL(s, location.href);
      if (u.protocol !== 'http:' && u.protocol !== 'https:') return true;
      return u.hostname && location.hostname && u.hostname !== location.hostname;
    } catch (_) { return false; }
  }

  try {
    var origAnchorClick = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function(){
      var href = this.getAttribute && (this.getAttribute('href') || '');
      if (this.target === '_blank' || isOffOriginHttp(href) || AD_HOST_RE.test(href) || AD_URL_RE.test(href)) {
        return;
      }
      return origAnchorClick.apply(this, arguments);
    };
  } catch (_) {}

  function injectStyle(){
    if (document.getElementById('sadify-adshield-css')) return;
    var st = document.createElement('style');
    st.id = 'sadify-adshield-css';
    st.textContent = [
      'ins.adsbygoogle,[id^="aswift_"],[id*="popunder" i],[class*="popunder" i],',
      '[id*="ad-overlay" i],[id*="ad_overlay" i],[class*="ad-overlay" i],[class*="adOverlay" i],',
      '[class*="exo-native" i],[id*="ts_ad" i],ins[data-zone],[data-zone-id],[data-ad-client],',
      'iframe[src*="doubleclick"],iframe[src*="exoclick"],iframe[src*="adsterra"],',
      'iframe[src*="propeller"],iframe[src*="clickadu"],iframe[src*="hilltop"],',
      'iframe[src*="monetag"],iframe[src*="juicyads"],iframe[src*="trafficstars"],',
      'iframe[src*="admaven"],iframe[src*="a-ads.com"],iframe[src*="realsrv"]',
      '{display:none!important;visibility:hidden!important;opacity:0!important;pointer-events:none!important;width:0!important;height:0!important;}'
    ].join('');
    var parent = document.head || document.documentElement;
    if (parent) parent.appendChild(st);
  }

  function hasInteractivePlayerControls(el){
    try {
      if (el.matches && el.matches('button,input,select,[role="button"],[role="slider"],.jw-controls,.vjs-control-bar,.plyr__controls,.art-controls,.vls,.vls-up,.vp-overlay')) return true;
      if (el.querySelector && el.querySelector('video,audio,button,input,select,svg,[role="slider"],[role="button"]')) return true;
    } catch (_) {}
    return false;
  }

  function isProtectedPlayerWrapper(el){
    if (!el || el === document.documentElement || el === document.body || el === document.head) return true;
    var tag = (el.tagName || '').toUpperCase();
    if (tag === 'VIDEO' || tag === 'AUDIO' || tag === 'SOURCE' || tag === 'TRACK' || tag === 'STYLE' || tag === 'SCRIPT' || tag === 'LINK' || tag === 'META') return true;
    try {
      if (el.querySelector && el.querySelector('video,audio')) return true;
    } catch (_) {}
    return false;
  }

  function nukeElement(el){
    if (!el || isProtectedPlayerWrapper(el)) return;
    try {
      el.style.setProperty('display', 'none', 'important');
      el.style.setProperty('visibility', 'hidden', 'important');
      el.style.setProperty('opacity', '0', 'important');
      el.style.setProperty('pointer-events', 'none', 'important');
      if (el.parentNode && el.parentNode !== document) {
        var tag = (el.tagName || '').toUpperCase();
        if (tag === 'IFRAME' || tag === 'INS' || tag === 'A') el.parentNode.removeChild(el);
      }
    } catch (_) {}
  }

  function checkAdOverlay(el){
    if (!el || el.nodeType !== 1 || isProtectedPlayerWrapper(el)) return false;
    var tag = (el.tagName || '').toUpperCase();
    var idCls = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : ''));
    var hasNumericZone = el.hasAttribute && el.hasAttribute('data-zone') && /^\d+$/.test(el.getAttribute('data-zone') || '');
    if (AD_ATTR_RE.test(idCls) || (el.hasAttribute && (hasNumericZone || el.hasAttribute('data-zone-id') || el.hasAttribute('data-ad-client') || el.hasAttribute('data-banner')))) {
      if (!hasInteractivePlayerControls(el) || /ad|pop|exo|banner/i.test(idCls)) return true;
    }

    if (tag === 'IFRAME') {
      var src = el.getAttribute('src') || '';
      if (AD_HOST_RE.test(src) || AD_URL_RE.test(src)) return true;
      var ir = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
      if (ir && ((ir.width === 300 && ir.height === 250) || (ir.width === 320 && ir.height === 50) || (ir.width === 728 && ir.height === 90) || (ir.width === 468 && ir.height === 60) || (ir.width === 160 && ir.height === 600))) {
        return true;
      }
      try {
        var ics = getComputedStyle(el);
        if (ics.opacity === '0' && ics.pointerEvents !== 'none') return true;
      } catch (_) {}
      return false;
    }

    if (tag === 'A') {
      var href = el.getAttribute('href') || '';
      if ((el.target === '_blank' || isOffOriginHttp(href) || AD_HOST_RE.test(href) || AD_URL_RE.test(href)) && el.getBoundingClientRect) {
        var ar = el.getBoundingClientRect();
        var csA = getComputedStyle(el);
        if (csA.position === 'fixed' || csA.position === 'absolute' || ar.width >= innerWidth * 0.35 || ar.height >= 40) {
          return true;
        }
      }
      return false;
    }

    var cs;
    try { cs = getComputedStyle(el); } catch (_) { return false; }
    if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || cs.pointerEvents === 'none') return false;
    if (cs.position !== 'fixed' && cs.position !== 'absolute') return false;

    var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
    if (!rect || rect.width < 16 || rect.height < 16) return false;
    var vw = window.innerWidth || 360;
    var vh = window.innerHeight || 200;
    var coversLarge = rect.width >= vw * 0.40 && rect.height >= vh * 0.35;
    var z = parseInt(cs.zIndex, 10);
    var highZ = !isNaN(z) && z >= 50;

    // 1. Fixed/absolute overlay containing an external promo/ad link without player controls
    try {
      var extAnchor = el.querySelector && el.querySelector('a[href]');
      if (extAnchor) {
        var eHref = extAnchor.getAttribute('href') || '';
        if ((extAnchor.target === '_blank' || isOffOriginHttp(eHref) || AD_HOST_RE.test(eHref) || AD_URL_RE.test(eHref)) && !el.querySelector('button[aria-label*="Source" i],button[aria-label*="Server" i],video')) {
          return true;
        }
      }
    } catch (_) {}

    // 2. Invisible transparent clickjacking sheet covering the player viewport
    var bg = cs.backgroundColor || '';
    var transparentBg = bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)';
    var invisibleSheet = (cs.opacity === '0' || (transparentBg && (!cs.backgroundImage || cs.backgroundImage === 'none')));
    var textLen = (el.textContent || '').trim().length;
    if (coversLarge && invisibleSheet && textLen < 3 && !hasInteractivePlayerControls(el)) {
      if (highZ || el.parentNode === document.body || el.parentNode === document.documentElement) {
        return true;
      }
    }

    // 3. Direct-body high z-index popup container with banner img, ad iframe, or external onclick
    if ((el.parentNode === document.body || el.parentNode === document.documentElement) && !isNaN(z) && z >= 9999 &&
        !(el.matches && el.matches('.jw-modal,.vjs-modal-dialog,.plyr,.artplayer-app,.vls,.vlsl'))) {
      var oc = el.getAttribute && (el.getAttribute('onclick') || '');
      var innerFrame = el.querySelector && el.querySelector('iframe[src]');
      var frameSrc = innerFrame ? (innerFrame.getAttribute('src') || '') : '';
      var adFrameBad = !!innerFrame && (AD_HOST_RE.test(frameSrc) || AD_URL_RE.test(frameSrc));
      var hasSourceBtn = !!(el.querySelector && el.querySelector('button[aria-label*="Source" i],button[aria-label*="Server" i]'));
      if (/open\(|https?:\/\//i.test(oc) || adFrameBad || (!hasSourceBtn && el.querySelector && el.querySelector('img') && (el.textContent || '').trim().length < 80)) {
        return true;
      }
    }
    return false;
  }

  var sweepScheduled = false;
  function sweepOverlays(){
    sweepScheduled = false;
    injectStyle();
    try {
      var nodes = document.body ? document.body.querySelectorAll('div,a,iframe,ins,aside,section,span') : [];
      var cap = Math.min(nodes.length, 450);
      for (var i = 0; i < cap; i++) {
        if (checkAdOverlay(nodes[i])) nukeElement(nodes[i]);
      }
    } catch (_) {}
  }

  function scheduleSweep(){
    if (sweepScheduled) return;
    sweepScheduled = true;
    if (typeof requestAnimationFrame === 'function') requestAnimationFrame(sweepOverlays);
    else setTimeout(sweepOverlays, 16);
  }

  function handlePointerTrap(e){
    var x = e.clientX || (e.touches && e.touches[0] && e.touches[0].clientX);
    var y = e.clientY || (e.touches && e.touches[0] && e.touches[0].clientY);
    var target = e.target;
    var anchor = target && target.closest ? target.closest('a[href]') : null;
    if (anchor) {
      var href = anchor.getAttribute('href') || '';
      if (anchor.target === '_blank' || isOffOriginHttp(href) || AD_HOST_RE.test(href) || AD_URL_RE.test(href)) {
        e.preventDefault();
        e.stopImmediatePropagation();
        nukeElement(anchor);
        return;
      }
    }
    if (typeof x === 'number' && typeof y === 'number' && document.elementFromPoint) {
      var topEl = document.elementFromPoint(x, y);
      for (var depth = 0; depth < 3 && topEl; depth++) {
        if (!checkAdOverlay(topEl)) break;
        nukeElement(topEl);
        if (e.type === 'click') {
          e.preventDefault();
          e.stopImmediatePropagation();
        }
        topEl = document.elementFromPoint(x, y);
      }
    }
  }

  try {
    window.addEventListener('touchstart', handlePointerTrap, true);
    window.addEventListener('pointerdown', handlePointerTrap, true);
    window.addEventListener('click', handlePointerTrap, true);
  } catch (_) {}

  try {
    var mo = new MutationObserver(function(){ scheduleSweep(); });
    mo.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['style', 'class', 'src', 'href'] });
  } catch (_) {}

  var sentBridgeKeys = {};
  function emitBridge(payload){
    try {
      var bridge = window.SadifyStreamBridge;
      if (!bridge || typeof bridge.post !== 'function') return;
      payload.pageUrl = String(location.href || '');
      var json = JSON.stringify(payload);
      if (json.length > 180000) return;
      var key = json.slice(0, 260) + ':' + json.length;
      if (sentBridgeKeys[key]) return;
      sentBridgeKeys[key] = 1;
      bridge.post(json);
    } catch (_) {}
  }

  function looksLikeMediaUrl(raw){
    if (!raw || typeof raw !== 'string') return false;
    var s = raw.trim().toLowerCase();
    if (!s || s.indexOf('blob:') === 0 || s.indexOf('data:') === 0) return false;
    if (AD_HOST_RE.test(s) || AD_URL_RE.test(s)) return false;
    if (/\.(ts|m4s|vtt|srt|png|jpe?g|gif|webp|css|js)(?:[?#]|$)/i.test(s)) return false;
    return /\.(m3u8|mpd|mp4|m4v|mkv|webm)(?:[?#]|$)|\/api\/proxy\/hls|\/range\/|mime=video|videoplayback/i.test(s);
  }

  function inspectJsonStreamPayload(data, reqUrl){
    try {
      if (!data || typeof data !== 'object') return;
      var uLower = String(reqUrl || '').toLowerCase();
      if (uLower.indexOf('theintrodb.org') >= 0 || data.intro || data.recap || data.credits) {
        emitBridge({ skip: data });
      }
      var list = Array.isArray(data.streams) ? data.streams
        : Array.isArray(data.sources) ? data.sources
        : Array.isArray(data.playlist) ? data.playlist
        : (data.file || data.url || data.streamUrl) ? [data] : null;
      var subs = Array.isArray(data.subtitles) ? data.subtitles
        : Array.isArray(data.tracks) ? data.tracks : [];
      if (list && list.length) {
        var normStreams = [];
        for (var i = 0; i < Math.min(list.length, 32); i++) {
          var it = list[i];
          if (!it || typeof it !== 'object') continue;
          var u = it.url || it.file || it.src || it.streamUrl || '';
          if (u && typeof u === 'string' && u.indexOf('blob:') !== 0) {
            normStreams.push({
              url: String(u),
              label: String(it.label || it.name || it.title || ''),
              quality: String(it.quality || ''),
              provider: String(it.provider || it.server || ''),
              type: String(it.type || ''),
              language: String(it.language || it.lang || ''),
              referrerPolicy: String(it.referrerPolicy || '')
            });
          }
        }
        var normSubs = [];
        for (var j = 0; j < Math.min(subs.length, 32); j++) {
          var sb = subs[j];
          if (!sb || typeof sb !== 'object') continue;
          var su = sb.url || sb.file || sb.src || '';
          if (su && typeof su === 'string') {
            normSubs.push({
              url: String(su),
              label: String(sb.label || sb.name || sb.lang || ''),
              lang: String(sb.lang || sb.language || '')
            });
          }
        }
        if (normStreams.length) {
          emitBridge({ streams: normStreams, subtitles: normSubs });
        }
      }
    } catch (_) {}
  }

  try {
    var origFetch = window.fetch;
    if (typeof origFetch === 'function') {
      window.fetch = function(input, init){
        var reqUrl = typeof input === 'string' ? input : (input && input.url) || '';
        if (looksLikeMediaUrl(reqUrl)) {
          emitBridge({ streams: [{ url: reqUrl, label: 'Direct Stream' }] });
        }
        return origFetch.apply(this, arguments).then(function(res){
          try {
            var rUrl = (res && res.url) || reqUrl || '';
            var ct = (res && res.headers && res.headers.get && res.headers.get('content-type')) || '';
            if (ct.indexOf('json') >= 0 || /\/api\/source|theintrodb|aniskip|sources|stream/i.test(rUrl)) {
              res.clone().json().then(function(j){ inspectJsonStreamPayload(j, rUrl); }).catch(function(){});
            } else if (/mpegurl|video\//i.test(ct) && looksLikeMediaUrl(rUrl)) {
              emitBridge({ streams: [{ url: rUrl, label: 'Direct Stream', type: ct.indexOf('mpegurl') >= 0 ? 'hls' : 'mp4' }] });
            }
          } catch (_) {}
          return res;
        });
      };
    }
  } catch (_) {}

  try {
    var origXhrOpen = XMLHttpRequest.prototype.open;
    var origXhrSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(m, url){
      try { this.__sadifyUrl = String(url || ''); } catch (_) {}
      return origXhrOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function(){
      var xhr = this;
      try {
        xhr.addEventListener('load', function(){
          try {
            var u = xhr.responseURL || xhr.__sadifyUrl || '';
            var ct = (xhr.getResponseHeader && xhr.getResponseHeader('content-type')) || '';
            if (typeof xhr.responseText === 'string' && (ct.indexOf('json') >= 0 || /\/api\/source|theintrodb|sources|stream/i.test(u))) {
              inspectJsonStreamPayload(JSON.parse(xhr.responseText), u);
            } else if (looksLikeMediaUrl(u)) {
              emitBridge({ streams: [{ url: u, label: 'Direct Stream' }] });
            }
          } catch (_) {}
        });
      } catch (_) {}
      return origXhrSend.apply(this, arguments);
    };
  } catch (_) {}

  try {
    var mediaDesc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
    if (mediaDesc && mediaDesc.set) {
      Object.defineProperty(HTMLMediaElement.prototype, 'src', {
        configurable: true,
        enumerable: mediaDesc.enumerable,
        get: mediaDesc.get,
        set: function(val){
          try {
            if (looksLikeMediaUrl(String(val || ''))) {
              emitBridge({ streams: [{ url: String(val), label: 'Direct Media' }] });
            }
          } catch (_) {}
          return mediaDesc.set.apply(this, arguments);
        }
      });
    }
  } catch (_) {}

  var hlsHooked = false;
  function reportHlsAudioTracks(hls){
    try {
      var list = (hls && (hls.audioTracks || hls.allAudioTracks)) || [];
      var active = hls && typeof hls.audioTrack === 'number' ? hls.audioTrack : -1;
      var playItem = (window.__PA_PLAY__ && (window.__PA_PLAY__.item || (window.__PA_PLAY__.streams && window.__PA_PLAY__.streams[0]))) || null;
      var langs = playItem && Array.isArray(playItem.languages) ? playItem.languages : [];
      var pref = String(window.__PA_PREF_LANG__ || 'hi').toLowerCase();
      var mapped = [];
      var seen = {};
      if (list && list.length) {
        for (var i = 0; i < list.length; i++) {
          var tr = list[i] || {};
          var lc = String(tr.lang || tr.language || '').toLowerCase();
          var ln = String(tr.name || tr.label || '');
          var key = (lc || ln.toLowerCase());
          if (key) seen[key] = 1;
          mapped.push({
            id: String(i),
            lang: String(tr.lang || tr.language || ''),
            name: ln,
            selected: i === active
          });
        }
      }
      if (langs.length) {
        for (var j = 0; j < langs.length; j++) {
          var lg = langs[j] || {};
          var code = String(lg.code || '').toLowerCase();
          var name = String(lg.name || code);
          if (seen[code] || seen[name.toLowerCase()]) continue;
          seen[code || name.toLowerCase()] = 1;
          mapped.push({
            id: 'pa_' + j,
            lang: code,
            name: name,
            selected: !mapped.length && code === pref
          });
        }
      }
      if (mapped.length) {
        emitBridge({ webAudioTracks: mapped });
      }
    } catch (_) {}
  }

  window.__sadifySetAudio = function(trackId, langHint){
    try {
      var hls = window.__sadifyActiveHls;
      var lowHint = String(langHint || '').toLowerCase().trim();
      var wantCodes = [];
      if (lowHint.indexOf('hindi') >= 0 || lowHint.indexOf('urdu') >= 0 || lowHint === 'hi' || lowHint === 'hin' || lowHint === 'ur' || lowHint === 'urd') wantCodes = ['hi','hin','ur','urd','hindi','urdu'];
      else if (lowHint.indexOf('english') >= 0 || lowHint === 'en' || lowHint === 'eng') wantCodes = ['en','eng','english'];
      else if (lowHint.indexOf('tamil') >= 0 || lowHint === 'ta' || lowHint === 'tam') wantCodes = ['ta','tam','tamil'];
      else if (lowHint.indexOf('telugu') >= 0 || lowHint === 'te' || lowHint === 'tel') wantCodes = ['te','tel','telugu'];
      else if (lowHint.indexOf('malayalam') >= 0 || lowHint === 'ml' || lowHint === 'mal') wantCodes = ['ml','mal','malayalam'];
      else if (lowHint.indexOf('kannada') >= 0 || lowHint === 'kn' || lowHint === 'kan') wantCodes = ['kn','kan','kannada'];
      else if (lowHint.indexOf('bengali') >= 0 || lowHint === 'bn' || lowHint === 'ben') wantCodes = ['bn','ben','bengali'];
      else if (lowHint.indexOf('marathi') >= 0 || lowHint === 'mr' || lowHint === 'mar') wantCodes = ['mr','mar','marathi'];
      else if (lowHint.indexOf('punjabi') >= 0 || lowHint === 'pa' || lowHint === 'pan') wantCodes = ['pa','pan','punjabi'];
      else if (lowHint.indexOf('korean') >= 0 || lowHint === 'ko' || lowHint === 'kor') wantCodes = ['ko','kor','korean'];
      else if (lowHint.indexOf('japanese') >= 0 || lowHint === 'ja' || lowHint === 'jpn') wantCodes = ['ja','jpn','japanese'];
      else if (lowHint.indexOf('chinese') >= 0 || lowHint === 'zh' || lowHint === 'chi' || lowHint === 'zho') wantCodes = ['zh','chi','zho','cmn','chinese'];
      else if (lowHint.indexOf('thai') >= 0 || lowHint === 'th' || lowHint === 'tha') wantCodes = ['th','tha','thai'];
      else if (lowHint) wantCodes = [lowHint];

      if (hls && hls.audioTracks && hls.audioTracks.length) {
        var tracks = hls.audioTracks;
        var chosenIdx = -1;
        var numId = Number(trackId);
        if (String(trackId || '').indexOf('pa_') !== 0 && Number.isFinite(numId) && numId >= 0 && numId < tracks.length) {
          chosenIdx = numId;
        }
        if (wantCodes.length) {
          for (var i = 0; i < tracks.length; i++) {
            var c = (String(tracks[i].lang || '') + ' ' + String(tracks[i].name || '')).toLowerCase();
            var matched = false;
            for (var w = 0; w < wantCodes.length; w++) {
              if (c.trim() === wantCodes[w] || c.indexOf(wantCodes[w]) >= 0) { matched = true; break; }
            }
            if (matched) { chosenIdx = i; break; }
          }
        }
        if (chosenIdx >= 0) {
          var tr = tracks[chosenIdx];
          if (typeof hls.setAudioOption === 'function') {
            try { hls.setAudioOption({ lang: tr.lang || undefined, name: tr.name || undefined, groupId: tr.groupId || undefined }); } catch(_) { hls.audioTrack = chosenIdx; }
          } else {
            hls.audioTrack = chosenIdx;
          }
          window.__PA_PREF_LANG__ = tr.lang || wantCodes[0] || '';
          reportHlsAudioTracks(hls);
          return 'OK';
        }
      }
      if (wantCodes.length) {
        window.__PA_PREF_LANG__ = wantCodes[0];
        var opts = document.querySelectorAll('[data-lang],[data-audio-index],.pa-audio-opt,[role="menuitemradio"]');
        for (var k = 0; k < opts.length; k++) {
          var el = opts[k];
          var txt = ((el.getAttribute('data-lang') || '') + ' ' + (el.textContent || '')).toLowerCase();
          for (var u = 0; u < wantCodes.length; u++) {
            if (txt.indexOf(wantCodes[u]) >= 0) { el.click(); return 'OK'; }
          }
        }
        return 'RELOAD:' + wantCodes[0];
      }
    } catch (_) {}
    return 'NONE';
  };

  function hookHlsProto(HlsCtor){
    try {
      if (!hlsHooked && HlsCtor && HlsCtor.prototype && HlsCtor.prototype.loadSource) {
        hlsHooked = true;
        var origLoad = HlsCtor.prototype.loadSource;
        HlsCtor.prototype.loadSource = function(srcUrl){
          try {
            window.__sadifyActiveHls = this;
            var selfHls = this;
            if (typeof selfHls.on === 'function' && HlsCtor.Events) {
              if (!selfHls.__sadifyAudioBound) {
                selfHls.__sadifyAudioBound = true;
                selfHls.on(HlsCtor.Events.MANIFEST_PARSED, function(){ reportHlsAudioTracks(selfHls); });
                selfHls.on(HlsCtor.Events.AUDIO_TRACKS_UPDATED, function(){ reportHlsAudioTracks(selfHls); });
                selfHls.on(HlsCtor.Events.AUDIO_TRACK_SWITCHED, function(){ reportHlsAudioTracks(selfHls); });
              }
            }
            if (srcUrl && typeof srcUrl === 'string' && srcUrl.indexOf('blob:') !== 0) {
              emitBridge({ streams: [{ url: srcUrl, label: 'Direct HLS', type: 'hls' }] });
            }
          } catch (_) {}
          return origLoad.apply(this, arguments);
        };
      }
    } catch (_) {}
  }

  function tryHookHlsAndBakedMeta(){
    try {
      hookHlsProto(window.Hls);
      reportHlsAudioTracks(window.__sadifyActiveHls);
      var em = window.embedMeta;
      if (em && typeof em === 'object') {
        var baked = [];
        if (Array.isArray(em.orionStreams)) baked = baked.concat(em.orionStreams);
        if (em.bigbangUrl) baked.push({ url: em.bigbangUrl, label: 'BigBang', provider: 'bigbang', type: 'hls' });
        var subs = Array.isArray(em.bigbangSubtitles) ? em.bigbangSubtitles : [];
        if (baked.length) inspectJsonStreamPayload({ streams: baked, subtitles: subs }, location.href);
      }
    } catch (_) {}
  }

  try {
    if (window.Hls) {
      hookHlsProto(window.Hls);
    } else if (!Object.getOwnPropertyDescriptor(window, 'Hls')) {
      var _hlsVal;
      Object.defineProperty(window, 'Hls', {
        configurable: true,
        enumerable: true,
        get: function(){ return _hlsVal; },
        set: function(v){
          _hlsVal = v;
          hookHlsProto(v);
        }
      });
    }
  } catch (_) {}

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', scheduleSweep, { once: true });
  } else {
    scheduleSweep();
  }
  tryHookHlsAndBakedMeta();
  setTimeout(function(){ scheduleSweep(); tryHookHlsAndBakedMeta(); }, 250);
  setTimeout(function(){ scheduleSweep(); tryHookHlsAndBakedMeta(); }, 950);
  setTimeout(tryHookHlsAndBakedMeta, 2200);
})();
"""
}
