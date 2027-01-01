package dev.mome.nativeapp.ui.screens

import android.content.Intent
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.mome.nativeapp.MomeFastCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val GALLERY_TMDB_KEY = "426a40c5472a731b577da9abc723b103"
private const val GALLERY_TMDB_API = "https://api.themoviedb.org/3"
private const val GALLERY_TMDB_THUMB = "https://image.tmdb.org/t/p/w500"
private const val GALLERY_TMDB_FULL = "https://image.tmdb.org/t/p/w1280"
private const val GALLERY_CACHE_TTL_MS = 12L * 60L * 60L * 1000L

@Immutable
internal data class MovieGalleryFrame(
    val id: String,
    val thumbUrl: String,
    val fullUrl: String,
    val sourceTag: String,
    val caption: String = "",
)

private object MovieGalleryRepository {
    private val memCache = LruCache<String, List<MovieGalleryFrame>>(96)

    private val junkTokens = listOf(
        "logo", "icon", "favicon", "avatar", "telegram", "whatsapp", "discord",
        "banner", "promo", "button", "btn", "badge", "spinner", "loading", "placeholder",
        "1x1", "spacer", "ads.", "ad-", "ad_", "/ads/", "gravatar",
    )

    private val trustedScreenHosts = listOf(
        "ibb.co", "imgbb", "catbox.moe", "pixhost", "imgbox", "postimg", "fastpic",
        "freeimage", "lookimg", "imgur", "imagebam", "bp.blogspot", "googleusercontent",
        "tmdb.org", "wp-content/uploads", "cdn.", "static.", "image.", "img.",
    )

    fun getCachedImmediate(cacheKey: String): List<MovieGalleryFrame>? {
        memCache.get(cacheKey)?.takeIf { it.isNotEmpty() }?.let { return it }
        val raw = MomeFastCache.getRawText("gallery", cacheKey, GALLERY_CACHE_TTL_MS) ?: return null
        return parseCachedFrames(raw)?.also { if (it.isNotEmpty()) memCache.put(cacheKey, it) }
    }

    fun extractImmediateMetadataFrames(
        metadata: Map<String, Any?>?,
        providerLabel: String,
        episodeStills: List<String>,
        fallbackBackdrops: List<String>,
    ): List<MovieGalleryFrame> {
        val tag = cleanSourceLabel(providerLabel, "Scene")
        val collected = ArrayList<MovieGalleryFrame>(12)

        if (metadata != null) {
            val urlKeys = listOf("screenshots", "screenShots", "images", "gallery", "backdrops", "stills", "thumbs")
            for (k in urlKeys) {
                extractUrlsFromAny(metadata[k]).forEach { url ->
                    if (!isJunkImageUrl(url)) {
                        collected += MovieGalleryFrame(
                            id = "meta:$url",
                            thumbUrl = toThumbVariant(url),
                            fullUrl = toFullVariant(url),
                            sourceTag = tag,
                        )
                    }
                }
            }
            for (htmlKey in listOf("html", "rawHtml", "synopsis", "description", "plot")) {
                val html = metadata[htmlKey]?.toString().orEmpty()
                if (html.contains("<img", ignoreCase = true)) {
                    parseScreenshotsFromHtml(html, tag, fallbackBackdrops).forEach { collected += it }
                }
            }
        }

        episodeStills.filter { it.startsWith("http") && !isJunkImageUrl(it) }.take(6).forEachIndexed { i, url ->
            collected += MovieGalleryFrame(
                id = "ep:$i:$url",
                thumbUrl = toThumbVariant(url),
                fullUrl = toFullVariant(url),
                sourceTag = "Episode",
            )
        }

        return dedupFrames(collected, excluded = emptySet()).take(12)
    }

    suspend fun loadProgressiveGallery(
        cacheKey: String,
        title: String,
        year: String,
        type: String,
        imdbId: String,
        tmdbId: String,
        sourceUrl: String,
        providerLabel: String,
        seedFrames: List<MovieGalleryFrame>,
        fallbackBackdrops: List<String>,
        onPartial: (List<MovieGalleryFrame>) -> Unit,
    ): List<MovieGalleryFrame> = withContext(Dispatchers.IO) {
        val providerTag = cleanSourceLabel(providerLabel, "Site")

        coroutineScope {
            val scrapedDeferred = async {
                if (sourceUrl.startsWith("http")) {
                    withTimeoutOrNull(2_600L) {
                        scrapeProviderPageScreenshots(sourceUrl, providerTag, fallbackBackdrops)
                    }.orEmpty()
                } else {
                    emptyList()
                }
            }

            val tmdbDeferred = async {
                withTimeoutOrNull(2_800L) {
                    fetchTmdbScenes(title = title, year = year, type = type, imdbId = imdbId, tmdbId = tmdbId)
                }.orEmpty()
            }

            val tmdbFrames = tmdbDeferred.await()
            if (tmdbFrames.isNotEmpty()) {
                val interim = dedupFrames(seedFrames + tmdbFrames, emptySet()).take(12)
                if (interim.isNotEmpty()) {
                    withContext(Dispatchers.Main) { onPartial(interim) }
                }
            }

            val scrapedFrames = scrapedDeferred.await()
            var finalFrames = dedupFrames(
                scrapedFrames + seedFrames + tmdbFrames,
                excluded = emptySet(),
            ).take(14)

            if (finalFrames.isEmpty()) {
                finalFrames = fallbackBackdrops
                    .filter { it.startsWith("http") && !isJunkImageUrl(it) }
                    .distinct()
                    .take(4)
                    .mapIndexed { idx, url ->
                        MovieGalleryFrame(
                            id = "fallback:$idx:$url",
                            thumbUrl = toThumbVariant(url),
                            fullUrl = toFullVariant(url),
                            sourceTag = "Poster",
                        )
                    }
            }

            if (finalFrames.isNotEmpty()) {
                memCache.put(cacheKey, finalFrames)
                MomeFastCache.putRawText("gallery", cacheKey, encodeCachedFrames(finalFrames))
            }
            finalFrames
        }
    }

    private fun extractUrlsFromAny(raw: Any?): List<String> = when (raw) {
        is List<*> -> raw.flatMap { extractUrlsFromAny(it) }
        is Map<*, *> -> listOfNotNull(
            (raw["url"] ?: raw["src"] ?: raw["image"] ?: raw["file_path"])?.toString()?.trim(),
        ).filter { it.startsWith("http") }
        is String -> Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
            .findAll(raw)
            .map { it.value.trimEnd(',', ';', ')') }
            .toList()
        else -> emptyList()
    }

    private fun scrapeProviderPageScreenshots(
        pageUrl: String,
        providerTag: String,
        fallbackBackdrops: List<String>,
    ): List<MovieGalleryFrame> {
        val body = httpGetLimited(pageUrl, timeoutMs = 2_400, maxBytes = 512_000) ?: return emptyList()
        if (body.contains("Just a moment", ignoreCase = true) || body.contains("cf-browser-verification", ignoreCase = true)) {
            return emptyList()
        }
        return parseScreenshotsFromHtml(body, providerTag, fallbackBackdrops)
    }

    private fun parseScreenshotsFromHtml(
        html: String,
        sourceTag: String,
        fallbackBackdrops: List<String>,
    ): List<MovieGalleryFrame> {
        val excluded = fallbackBackdrops.map { canonicalUrlKey(it) }.toSet()
        val imgRegex = Regex(
            """<img[^>]+?(?:data-lazy-src|data-src|data-original|src)=["']([^"']+)["'][^>]*>""",
            RegexOption.IGNORE_CASE,
        )

        // 1. Prioritize images directly following Screenshots / Screen-Shots headings (Vega/Mod/Drive/4kHDHub pattern)
        val sectionRegex = Regex(
            """(?is)(?:screenshots?|screen[-\s]*shots?|gallery|snapshots?)(.{0,12000})""",
        )
        val focusedUrls = sectionRegex.find(html)?.groupValues?.getOrNull(1)?.let { section ->
            imgRegex.findAll(section)
                .map { normalizeImageUrl(it.groupValues[1]) }
                .filter { it.startsWith("https://") && !isJunkImageUrl(it) && canonicalUrlKey(it) !in excluded }
                .distinct()
                .take(10)
                .toList()
        }.orEmpty()

        // 2. Fallback scan for trusted image-host screenshots on HTML movie pages
        val fallbackUrls = if (focusedUrls.size >= 3) {
            emptyList()
        } else {
            imgRegex.findAll(html)
                .map { normalizeImageUrl(it.groupValues[1]) }
                .filter { url ->
                    url.startsWith("https://") &&
                        !isJunkImageUrl(url) &&
                        canonicalUrlKey(url) !in excluded &&
                        trustedScreenHosts.any { host -> url.contains(host, ignoreCase = true) }
                }
                .distinct()
                .take(8)
                .toList()
        }

        return (focusedUrls + fallbackUrls)
            .distinctBy { canonicalUrlKey(it) }
            .take(8)
            .mapIndexed { idx, url ->
                MovieGalleryFrame(
                    id = "site:$idx:$url",
                    thumbUrl = url,
                    fullUrl = url,
                    sourceTag = sourceTag,
                )
            }
    }

    internal fun mergeUniqueFrames(
        primary: List<MovieGalleryFrame>,
        secondary: List<MovieGalleryFrame>,
        limit: Int = 14,
    ): List<MovieGalleryFrame> = dedupFrames(primary + secondary, emptySet()).take(limit)

    private fun fetchTmdbScenes(
        title: String,
        year: String,
        type: String,
        imdbId: String,
        tmdbId: String,
    ): List<MovieGalleryFrame> {
        var media = if (type.equals("series", true) || type.equals("tv", true) || type.equals("anime", true)) "tv" else "movie"
        var resolvedId = tmdbId.toLongOrNull()?.takeIf { it > 0L }?.toString().orEmpty()

        if (resolvedId.isBlank() && imdbId.matches(Regex("^tt\\d+$", RegexOption.IGNORE_CASE))) {
            val findKey = "gal_find:$imdbId"
            val findRaw = MomeFastCache.getRawText("tmdb_gallery", findKey, 7L * 24L * 60L * 60L * 1000L)
                ?: httpGetLimited("$GALLERY_TMDB_API/find/$imdbId?api_key=$GALLERY_TMDB_KEY&external_source=imdb_id&language=en-US", 2_200)
                    ?.also { MomeFastCache.putRawText("tmdb_gallery", findKey, it) }
            if (!findRaw.isNullOrBlank()) {
                val obj = runCatching { JSONObject(findRaw) }.getOrNull()
                val preferred = if (media == "tv") "tv_results" else "movie_results"
                val alt = if (media == "tv") "movie_results" else "tv_results"
                val first = obj?.optJSONArray(preferred)?.optJSONObject(0)
                if (first != null) {
                    resolvedId = first.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty()
                } else {
                    val second = obj?.optJSONArray(alt)?.optJSONObject(0)
                    if (second != null) {
                        media = if (media == "tv") "movie" else "tv"
                        resolvedId = second.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty()
                    }
                }
            }
        }

        if (resolvedId.isBlank() && title.isNotBlank()) {
            val cleanQ = title.replace(Regex("""\((?:19|20)\d{2}\)"""), "").trim()
            val yearHint = Regex("""\b((?:19|20)\d{2})\b""").find(year.ifBlank { title })?.groupValues?.getOrNull(1).orEmpty()
            val searchKey = "gal_search:$media:$cleanQ:$yearHint"
            val searchRaw = MomeFastCache.getRawText("tmdb_gallery", searchKey, GALLERY_CACHE_TTL_MS)
                ?: httpGetLimited("$GALLERY_TMDB_API/search/$media?api_key=$GALLERY_TMDB_KEY&query=${Uri.encode(cleanQ)}&language=en-US", 2_200)
                    ?.also { MomeFastCache.putRawText("tmdb_gallery", searchKey, it) }
            val results = searchRaw?.let { runCatching { JSONObject(it).optJSONArray("results") }.getOrNull() }
            if (results != null && results.length() > 0) {
                val best = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
                    .firstOrNull { item ->
                        if (yearHint.isBlank()) true
                        else (item.optString("release_date") + item.optString("first_air_date")).startsWith(yearHint)
                    } ?: results.optJSONObject(0)
                resolvedId = best?.optLong("id", 0L)?.takeIf { it > 0L }?.toString().orEmpty()
            }
        }

        if (resolvedId.isBlank()) return emptyList()

        val imgKey = "gal_imgs:$media:$resolvedId"
        val raw = MomeFastCache.getRawText("tmdb_gallery", imgKey, GALLERY_CACHE_TTL_MS)
            ?: httpGetLimited(
                "$GALLERY_TMDB_API/$media/$resolvedId/images?api_key=$GALLERY_TMDB_KEY&include_image_language=null,en",
                timeoutMs = 2_400,
            )?.also { MomeFastCache.putRawText("tmdb_gallery", imgKey, it) }
            ?: return emptyList()

        val arr = runCatching { JSONObject(raw).optJSONArray("backdrops") }.getOrNull() ?: return emptyList()
        val parsed = (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val path = obj.optString("file_path").takeIf { it.startsWith("/") } ?: return@mapNotNull null
            val iso = obj.optString("iso_639_1").takeUnless { it == "null" }
            val textless = iso.isNullOrBlank()
            Triple(textless, obj.optDouble("vote_average", 0.0), path)
        }
            .sortedWith(compareByDescending<Triple<Boolean, Double, String>> { it.first }.thenByDescending { it.second })
            .take(10)

        return parsed.mapIndexed { idx, (_, _, path) ->
            MovieGalleryFrame(
                id = "tmdb:$resolvedId:$idx",
                thumbUrl = "$GALLERY_TMDB_THUMB$path",
                fullUrl = "$GALLERY_TMDB_FULL$path",
                sourceTag = "Scene",
            )
        }
    }

    private fun dedupFrames(
        raw: List<MovieGalleryFrame>,
        excluded: Set<String>,
    ): List<MovieGalleryFrame> {
        val seen = HashSet<String>()
        val out = ArrayList<MovieGalleryFrame>(raw.size)
        for (item in raw) {
            if (item.thumbUrl.isBlank()) continue
            val key = canonicalUrlKey(item.fullUrl.ifBlank { item.thumbUrl })
            if (key.isBlank() || key in excluded || !seen.add(key)) continue
            out += item
        }
        return out
    }

    private fun cleanSourceLabel(label: String, fallback: String): String {
        val trimmed = label.trim()
        if (trimmed.isBlank()) return fallback
        return when {
            trimmed.contains("netvlyx", ignoreCase = true) || trimmed.contains("vlyx", ignoreCase = true) -> "Vlyx"
            trimmed.contains("play4u", ignoreCase = true) -> "Play4u"
            trimmed.contains("7movie", ignoreCase = true) -> "7Movies"
            trimmed.contains("vega", ignoreCase = true) -> "Vega"
            trimmed.contains("mod", ignoreCase = true) -> "Mod"
            trimmed.contains("drive", ignoreCase = true) -> "Drive"
            trimmed.contains("hub", ignoreCase = true) -> "4kHDHub"
            else -> trimmed.take(10)
        }
    }

    private fun normalizeImageUrl(raw: String): String {
        val s = raw.trim()
        return when {
            s.startsWith("//") -> "https:$s"
            s.startsWith("http://") -> s.replaceFirst("http://", "https://")
            else -> s
        }
    }

    private fun isJunkImageUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (!lower.startsWith("http")) return true
        if (lower.endsWith(".svg") || lower.endsWith(".gif")) return true
        return junkTokens.any { lower.contains(it) }
    }

    private fun canonicalUrlKey(url: String): String {
        val lower = url.substringBefore("?").trim().lowercase(Locale.ROOT)
        val tmdbFile = Regex("""/t/p/[^/]+(/[^/]+)$""").find(lower)?.groupValues?.getOrNull(1)
        return tmdbFile ?: lower
    }

    private fun toThumbVariant(url: String): String =
        url.replace("/t/p/original/", "/t/p/w500/")
            .replace("/t/p/w1280/", "/t/p/w500/")
            .replace("/t/p/w780/", "/t/p/w500/")

    private fun toFullVariant(url: String): String =
        url.replace("/t/p/w500/", "/t/p/w1280/")
            .replace("/t/p/w342/", "/t/p/w1280/")

    private fun encodeCachedFrames(list: List<MovieGalleryFrame>): String = JSONArray().apply {
        list.forEach { f ->
            put(
                JSONObject()
                    .put("id", f.id)
                    .put("thumb", f.thumbUrl)
                    .put("full", f.fullUrl)
                    .put("tag", f.sourceTag)
                    .put("cap", f.caption),
            )
        }
    }.toString()

    private fun parseCachedFrames(raw: String): List<MovieGalleryFrame>? = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val thumb = o.optString("thumb").takeIf { it.startsWith("http") } ?: return@mapNotNull null
            MovieGalleryFrame(
                id = o.optString("id").ifBlank { thumb },
                thumbUrl = thumb,
                fullUrl = o.optString("full").ifBlank { thumb },
                sourceTag = o.optString("tag").ifBlank { "Scene" },
                caption = o.optString("cap"),
            )
        }
    }.getOrNull()

    private fun httpGetLimited(url: String, timeoutMs: Int, maxBytes: Int = 1_500_000): String? = runCatching {
        val client = MomeFastCache.sharedHttpClient.newBuilder()
            .callTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .header("Accept", "application/json,text/html,*/*")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            String(resp.peekBody(maxBytes.toLong()).bytes(), Charsets.UTF_8)
        }
    }.getOrNull()
}

/**
 * Creative 35mm Parallax Filmstrip & Scenes Gallery with instant multi-source prefetch + zoomable Lightbox.
 */
@Composable
internal fun MovieGallerySection(
    title: String,
    type: String,
    year: String,
    imdbId: String,
    tmdbId: String,
    sourceUrl: String,
    sourceProviderName: String,
    providerMetadata: Map<String, Any?>?,
    episodeStills: List<String>,
    fallbackBackdrops: List<String>,
    palette: SynopsisPalette?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = rememberMomeHaptics()
    val accent = palette?.accent?.takeIf { it.alpha > 0.1f } ?: MomeButtonTint

    val stableKey = remember(title, fallbackBackdrops.firstOrNull()) {
        "${title.trim().lowercase(Locale.ROOT)}:${fallbackBackdrops.firstOrNull().orEmpty()}"
    }
    val cacheKey = remember(title, imdbId, tmdbId, sourceUrl) {
        "${title.trim().lowercase(Locale.ROOT)}:${imdbId.trim()}:${tmdbId.trim()}:${sourceUrl.substringBefore("?").takeLast(48)}"
    }

    val immediateSeeds = remember(cacheKey, providerMetadata, episodeStills, fallbackBackdrops) {
        MovieGalleryRepository.extractImmediateMetadataFrames(
            metadata = providerMetadata,
            providerLabel = sourceProviderName,
            episodeStills = episodeStills,
            fallbackBackdrops = fallbackBackdrops,
        )
    }

    var frames by remember(stableKey) {
        mutableStateOf(MovieGalleryRepository.getCachedImmediate(cacheKey) ?: immediateSeeds)
    }
    var loading by remember(stableKey) { mutableStateOf(frames.isEmpty()) }
    var lightboxState by remember(stableKey) { mutableStateOf<Pair<Int, Rect?>?>(null) }

    LaunchedEffect(cacheKey, immediateSeeds) {
        if (immediateSeeds.isNotEmpty()) {
            frames = MovieGalleryRepository.mergeUniqueFrames(immediateSeeds, frames)
            loading = false
        }
        val cached = MovieGalleryRepository.getCachedImmediate(cacheKey)
        if (cached != null && cached.size >= 4) {
            frames = MovieGalleryRepository.mergeUniqueFrames(cached, frames)
            loading = false
            MomeFastCache.prefetchImages(context, frames.take(8).map { it.thumbUrl }, maxCount = 8)
            return@LaunchedEffect
        }
        if (frames.isEmpty()) loading = true
        try {
            val loaded = MovieGalleryRepository.loadProgressiveGallery(
                cacheKey = cacheKey,
                title = title,
                year = year,
                type = type,
                imdbId = imdbId,
                tmdbId = tmdbId,
                sourceUrl = sourceUrl,
                providerLabel = sourceProviderName,
                seedFrames = immediateSeeds,
                fallbackBackdrops = fallbackBackdrops,
                onPartial = { partial ->
                    frames = MovieGalleryRepository.mergeUniqueFrames(partial, frames)
                    loading = false
                    MomeFastCache.prefetchImages(context, frames.take(8).map { it.thumbUrl }, maxCount = 8)
                },
            )
            if (loaded.isNotEmpty()) {
                frames = MovieGalleryRepository.mergeUniqueFrames(loaded, frames)
                MomeFastCache.prefetchImages(context, frames.take(8).map { it.thumbUrl }, maxCount = 8)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Keep seed frames silently if network fails
        } finally {
            loading = false
        }
    }

    if (frames.isEmpty() && !loading) return

    val rowState = rememberLazyListState()
    val bankDeg = remember { Animatable(0f) }
    var galleryMode by remember(stableKey) { mutableStateOf("Reel") }
    var deckActiveIndex by remember(stableKey) { mutableIntStateOf(0) }

    LaunchedEffect(rowState) {
        var lastIdx = rowState.firstVisibleItemIndex
        var lastOff = rowState.firstVisibleItemScrollOffset
        val slotPx = with(density) { 244.dp.toPx() }
        var settleJob: Job? = null
        snapshotFlow { rowState.firstVisibleItemIndex to rowState.firstVisibleItemScrollOffset }
            .collect { (idx, off) ->
                val deltaPx = ((idx - lastIdx) * slotPx) + (off - lastOff)
                lastIdx = idx
                lastOff = off
                if (deltaPx != 0f) {
                    val targetTilt = (-deltaPx * 0.085f).coerceIn(-4.8f, 4.8f)
                    settleJob?.cancel()
                    bankDeg.snapTo(lerp(bankDeg.value, targetTilt, 0.36f))
                    settleJob = launch {
                        delay(55)
                        bankDeg.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 240f))
                    }
                }
            }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MomeCreativeGlyph(
                kind = MomeGlyphKind.Gallery,
                color = Color.White,
                accent = accent,
                size = 20.dp,
            )
            Text(
                text = "Scenes & Stills",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (frames.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f), CircleShape)
                        .frostGrainOverlay()
                        .chromeHairline(-1f, color = Color.White.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    MomeOdometerText(
                        value = frames.size.toString(),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        animateOnEntry = true,
                    )
                    Text(
                        text = if (frames.size == 1) "FRAME" else "FRAMES",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp,
                    )
                }
            }
            if (frames.size > 1) {
                val modeTrackBg = MomeChromeTokens.DarkChromeTint.copy(alpha = 0.72f)
                val modeBorder = Color.White.copy(alpha = 0.12f)
                MomeLiquidLensTrack(
                    items = listOf("Reel", "Deck"),
                    selected = galleryMode,
                    onSelect = { galleryMode = it },
                    style = MomeLensSegmentStyle(
                        cornerDp = 16f,
                        trackBg = modeTrackBg,
                        trackBorder = modeBorder,
                        pillFill = Brush.horizontalGradient(listOf(accent, accent)),
                        pillBorder = accent.copy(alpha = 0.48f),
                        insetDp = 2.5f,
                        bend = 0.14f,
                        ends = 0.18f,
                        shade = 0.10f,
                        body = 0.06f,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) { modeLabel, selected ->
                    val fg by animateColorAsState(
                        targetValue = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                        animationSpec = MomeMotion.quickTween(160),
                        label = "galModeFg",
                    )
                    Text(
                        text = modeLabel,
                        color = fg,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }

        if (frames.isEmpty() && loading) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(3) {
                    MomeShimmer(
                        modifier = Modifier
                            .width(232.dp)
                            .height(138.dp),
                        radius = 18.dp,
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.12f), Color.Transparent),
                            radius = 650f,
                        ),
                    ),
            ) {
                AnimatedContent(
                    targetState = galleryMode,
                    transitionSpec = {
                        fadeIn(tween(220, easing = MomeMotion.FastOutCubic)) togetherWith
                            fadeOut(tween(150))
                    },
                    label = "galleryViewMode",
                ) { mode ->
                    if (mode == "Deck" && frames.size > 1) {
                        GallerySwipeableDeck(
                            frames = frames,
                            currentIndex = deckActiveIndex.coerceIn(0, frames.lastIndex),
                            accent = accent,
                            onIndexChange = { deckActiveIndex = it },
                            onOpen = { idx, rect ->
                                haptics.play(MomeHapticCue.TICK)
                                lightboxState = idx to rect
                            },
                        )
                    } else {
                        LazyRow(
                            state = rowState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .springEdge(horizontal = true),
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(
                                items = frames,
                                key = { idx, item -> "gal:$idx:${item.id}" },
                            ) { idx, frame ->
                                GalleryFilmFrameCard(
                                    index = idx,
                                    frame = frame,
                                    accent = accent,
                                    rowState = rowState,
                                    bankAngle = { bankDeg.value },
                                    onOpen = { rect ->
                                        haptics.play(MomeHapticCue.TICK)
                                        lightboxState = idx to rect
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    lightboxState?.let { (initialIdx, originRect) ->
        GalleryLightboxDialog(
            frames = frames,
            initialIndex = initialIdx.coerceIn(0, (frames.size - 1).coerceAtLeast(0)),
            originRect = originRect,
            accent = accent,
            title = title,
            onDismiss = { lightboxState = null },
        )
    }
}

@Composable
private fun GallerySwipeableDeck(
    frames: List<MovieGalleryFrame>,
    currentIndex: Int,
    accent: Color,
    onIndexChange: (Int) -> Unit,
    onOpen: (Int, Rect?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberMomeHaptics()
    val dragX = remember { Animatable(0f) }
    var topCardBounds by remember { mutableStateOf<Rect?>(null) }

    val visibleIndices = remember(currentIndex, frames.size) {
        val count = minOf(3, frames.size)
        (count - 1 downTo 0).map { depth ->
            (currentIndex + depth) % frames.size
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(216.dp),
            contentAlignment = Alignment.Center,
        ) {
            visibleIndices.forEach { frameIdx ->
                val depth = (frameIdx - currentIndex + frames.size) % frames.size
                val isTop = depth == 0
                val frame = frames[frameIdx]
                val dragRatio = (abs(dragX.value) / 280f).coerceIn(0f, 1f)
                val baseRot = when (depth) {
                    1 -> -3.4f + dragRatio * 3.4f
                    2 -> 2.8f - dragRatio * 1.2f
                    else -> 0f
                }
                val baseScale = when (depth) {
                    1 -> lerp(0.94f, 1f, dragRatio)
                    2 -> lerp(0.88f, 0.94f, dragRatio)
                    else -> 1f - dragRatio * 0.04f
                }
                val baseY = when (depth) {
                    1 -> lerp(11f, 0f, dragRatio)
                    2 -> lerp(20f, 11f, dragRatio)
                    else -> 0f
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(194.dp)
                        .then(
                            if (isTop) Modifier.onGloballyPositioned { coords ->
                                if (coords.isAttached) topCardBounds = coords.boundsInRoot()
                            } else Modifier,
                        )
                        .graphicsLayer {
                            translationX = if (isTop) dragX.value else 0f
                            translationY = baseY.dp.toPx()
                            rotationZ = baseRot + if (isTop) (dragX.value * 0.032f).coerceIn(-12f, 12f) else 0f
                            scaleX = baseScale
                            scaleY = baseScale
                        }
                        .then(
                            if (isTop) {
                                Modifier
                                    .press3DTouchLamp(maxTilt = 4.5f, pressedScale = 0.98f, lampStrength = 0.14f)
                                    .pointerInput(currentIndex, frames.size) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                scope.launch {
                                                    if (abs(dragX.value) > 150f) {
                                                        val dir = if (dragX.value >= 0f) 1f else -1f
                                                        haptics.play(MomeHapticCue.TICK)
                                                        dragX.animateTo(dir * size.width * 0.9f, tween(160, easing = MomeMotion.FastOutCubic))
                                                        val next = if (dir < 0f) (currentIndex + 1) % frames.size else (currentIndex - 1 + frames.size) % frames.size
                                                        onIndexChange(next)
                                                        dragX.snapTo(0f)
                                                    } else {
                                                        dragX.animateTo(0f, spring(dampingRatio = 0.68f, stiffness = 360f))
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                scope.launch { dragX.animateTo(0f, MomeMotion.Snappy) }
                                            },
                                            onHorizontalDrag = { change, delta ->
                                                change.consume()
                                                scope.launch { dragX.snapTo(dragX.value + delta) }
                                            },
                                        )
                                    }
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Button,
                                    ) {
                                        onOpen(frameIdx, topCardBounds)
                                    }
                            } else Modifier,
                        )
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF0E1016))
                        .chromeHairline(22f, color = Color.White.copy(alpha = if (isTop) 0.20f else 0.10f)),
                ) {
                    val req = remember(frame.thumbUrl, context) {
                        ImageRequest.Builder(context)
                            .data(frame.thumbUrl)
                            .size(720, 420)
                            .crossfade(160)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = "Scene ${frameIdx + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(62.dp)
                            .background(
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))),
                            ),
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "SCENE ${String.format(Locale.US, "%02d", frameIdx + 1)} / ${frames.size}",
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            text = frame.sourceTag,
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        Text(
            text = "Swipe print to flip · Tap to expand",
            color = Color.White.copy(alpha = 0.54f),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun GalleryFilmFrameCard(
    index: Int,
    frame: MovieGalleryFrame,
    accent: Color,
    rowState: LazyListState,
    bankAngle: () -> Float,
    onOpen: (Rect?) -> Unit,
) {
    val context = LocalContext.current
    var cardBounds by remember { mutableStateOf<Rect?>(null) }
    var imageLoaded by remember(frame.thumbUrl) { mutableStateOf(false) }
    val irisScale by animateFloatAsState(
        targetValue = if (imageLoaded) 1f else 0f,
        animationSpec = MomeMotion.Morph,
        label = "galleryIris",
    )

    val request = remember(frame.thumbUrl, context) {
        ImageRequest.Builder(context)
            .data(frame.thumbUrl)
            .size(480, 280)
            .crossfade(160)
            .build()
    }

    Box(
        modifier = Modifier
            .width(232.dp)
            .height(138.dp)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) cardBounds = coords.boundsInRoot()
            }
            .graphicsLayer {
                val layoutInfo = rowState.layoutInfo
                val vpCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) * 0.5f
                val vpSpan = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).toFloat().coerceAtLeast(1f)
                val info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                val focus = if (info != null) {
                    val itemCenter = info.offset + info.size * 0.5f
                    1f - (abs(itemCenter - vpCenter) / (vpSpan * 0.65f)).coerceIn(0f, 1f)
                } else 0.5f
                val spotScale = lerp(0.955f, 1.032f, focus)
                scaleX = spotScale
                scaleY = spotScale
                alpha = lerp(0.76f, 1f, focus)
                val tilt = bankAngle()
                if (abs(tilt) > 0.05f) {
                    rotationY = tilt
                    cameraDistance = 14f * density
                }
            }
            .press3DTouchLamp(maxTilt = 5.5f, pressedScale = 0.965f, lampStrength = 0.16f)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0E1016))
            .chromeHairline(cornerRadiusDp = 18f, color = Color.White.copy(alpha = 0.14f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = { onOpen(cardBounds) },
            ),
    ) {
        if (!imageLoaded) {
            MomeShimmer(Modifier.fillMaxSize(), radius = 18.dp)
        }
        AsyncImage(
            model = request,
            contentDescription = frame.caption.ifBlank { "Scene frame ${index + 1}" },
            contentScale = ContentScale.Crop,
            onSuccess = { imageLoaded = true },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = lerp(1.07f, 1f, irisScale)
                    scaleX = s
                    scaleY = s
                    alpha = lerp(0.45f, 1f, irisScale)
                },
        )

        // Subtle 35mm cinema sprocket rails top & bottom
        Canvas(Modifier.fillMaxSize()) {
            val stripH = 10.dp.toPx()
            drawRect(Color(0xFF090A0E).copy(alpha = 0.56f), Offset.Zero, Size(size.width, stripH))
            drawRect(Color(0xFF090A0E).copy(alpha = 0.56f), Offset(0f, size.height - stripH), Size(size.width, stripH))
            val holes = 9
            val step = size.width / (holes + 1)
            val hw = 7.dp.toPx()
            val hh = 3.2.dp.toPx()
            val corner = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx())
            for (i in 1..holes) {
                val x = step * i - hw / 2f
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(x, 3.2.dp.toPx()), Size(hw, hh), corner)
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(x, size.height - stripH + 3.6.dp.toPx()), Size(hw, hh), corner)
            }
        }

        // Bottom cinema legibility wash
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(52.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                    ),
                ),
        )

        // Film frame number stamp
        Text(
            text = String.format(Locale.US, "%02d", index + 1),
            color = Color.White.copy(alpha = 0.90f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 10.dp, top = 14.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.52f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )

        // Source tag badge
        Text(
            text = frame.sourceTag,
            color = if (frame.sourceTag == "Scene") Color.White.copy(alpha = 0.85f) else accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 14.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.56f), CircleShape)
                .border(0.5.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun GalleryLightboxDialog(
    frames: List<MovieGalleryFrame>,
    initialIndex: Int,
    originRect: Rect?,
    accent: Color,
    title: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberMomeHaptics()
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { frames.size })
    val thumbRowState = rememberLazyListState()
    var hudVisible by remember { mutableStateOf(true) }
    var dragDismissY by remember { mutableFloatStateOf(0f) }

    val openProgress = remember { Animatable(if (originRect != null) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (originRect != null) {
            openProgress.animateTo(1f, MomeMotion.spec(MomeMotionGroup.PAGES, steady = true))
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        thumbRowState.animateScrollToItem(pagerState.currentPage.coerceAtLeast(0))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val dialogView = LocalView.current
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { window ->
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }

        val dismissFrac = (abs(dragDismissY) / 360f).coerceIn(0f, 1f)
        val openEased = openProgress.value.coerceIn(0f, 1f)
        val backdropAlpha = (openEased * (1f - dismissFrac * 0.72f)).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF06070A).copy(alpha = 0.96f * backdropAlpha))
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.14f * backdropAlpha), Color.Transparent),
                        radius = 850f,
                    ),
                ),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = lerp(if (originRect != null) 0.86f else 0.95f, 1f, openEased) * (1f - dismissFrac * 0.10f)
                        scaleX = s
                        scaleY = s
                        translationY = dragDismissY
                        alpha = openEased * (1f - dismissFrac * 0.35f)
                    },
            ) { pageIdx ->
                val frame = frames[pageIdx]
                var zoom by remember(pageIdx) { mutableFloatStateOf(1f) }
                var pan by remember(pageIdx) { mutableStateOf(Offset.Zero) }

                val fullReq = remember(frame.fullUrl, context) {
                    ImageRequest.Builder(context)
                        .data(frame.fullUrl)
                        .crossfade(180)
                        .build()
                }
                val thumbReq = remember(frame.thumbUrl, context) {
                    ImageRequest.Builder(context)
                        .data(frame.thumbUrl)
                        .size(480, 280)
                        .build()
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageIdx) {
                            detectTapGestures(
                                onTap = { hudVisible = !hudVisible },
                                onDoubleTap = {
                                    haptics.play(MomeHapticCue.TAP)
                                    if (zoom > 1.15f) {
                                        zoom = 1f
                                        pan = Offset.Zero
                                    } else {
                                        zoom = 2.25f
                                    }
                                },
                            )
                        }
                        .pointerInput(pageIdx, zoom) {
                            if (zoom > 1.05f) {
                                detectTransformGestures { _, panDelta, zoomDelta, _ ->
                                    val nextZoom = (zoom * zoomDelta).coerceIn(1f, 3.4f)
                                    zoom = nextZoom
                                    if (nextZoom <= 1.02f) {
                                        zoom = 1f
                                        pan = Offset.Zero
                                    } else {
                                        val maxPanX = size.width * (nextZoom - 1f) * 0.45f
                                        val maxPanY = size.height * (nextZoom - 1f) * 0.45f
                                        pan = Offset(
                                            (pan.x + panDelta.x).coerceIn(-maxPanX, maxPanX),
                                            (pan.y + panDelta.y).coerceIn(-maxPanY, maxPanY),
                                        )
                                    }
                                }
                            } else {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        if (abs(dragDismissY) > 150f) {
                                            haptics.play(MomeHapticCue.TICK)
                                            onDismiss()
                                        } else {
                                            dragDismissY = 0f
                                        }
                                    },
                                    onDragCancel = { dragDismissY = 0f },
                                    onVerticalDrag = { _, dragAmount ->
                                        dragDismissY += dragAmount
                                    },
                                )
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = thumbReq,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = pan.x
                                translationY = pan.y
                            },
                    )
                    AsyncImage(
                        model = fullReq,
                        contentDescription = frame.caption.ifBlank { "$title frame ${pageIdx + 1}" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = pan.x
                                translationY = pan.y
                            },
                    )
                }
            }

            // Top glass HUD (frame counter + share + close)
            AnimatedVisibility(
                visible = hudVisible && dismissFrac < 0.25f,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                val activeFrame = frames.getOrNull(pagerState.currentPage)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.78f), CircleShape)
                            .frostGrainOverlay()
                            .chromeHairline(-1f, color = Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MomeOdometerText(
                            value = String.format(Locale.US, "%02d", pagerState.currentPage + 1),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = "/ ${frames.size}",
                            color = Color.White.copy(alpha = 0.60f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (activeFrame != null) {
                            Text(
                                text = activeFrame.sourceTag,
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (activeFrame != null) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .press3DTouchLamp(maxTilt = 5f, pressedScale = 0.92f)
                                    .clip(CircleShape)
                                    .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.78f), CircleShape)
                                    .frostGrainOverlay()
                                    .chromeHairline(-1f, color = Color.White.copy(alpha = 0.14f))
                                    .clickable {
                                        haptics.play(MomeHapticCue.TAP)
                                        runCatching {
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, activeFrame.fullUrl)
                                            }
                                            context.startActivity(Intent.createChooser(send, "Share frame"))
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                MomeCreativeGlyph(MomeGlyphKind.Share, color = Color.White, size = 18.dp)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .press3DTouchLamp(maxTilt = 5f, pressedScale = 0.92f)
                                .clip(CircleShape)
                                .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.78f), CircleShape)
                                .frostGrainOverlay()
                                .chromeHairline(-1f, color = Color.White.copy(alpha = 0.14f))
                                .clickable {
                                    haptics.play(MomeHapticCue.TICK)
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            MomeCreativeGlyph(MomeGlyphKind.Close, color = Color.White, size = 18.dp)
                        }
                    }
                }
            }

            // Bottom filmstrip thumbnail scrubber
            AnimatedVisibility(
                visible = hudVisible && frames.size > 1 && dismissFrac < 0.25f,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                LazyRow(
                    state = thumbRowState,
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(frames, key = { idx, item -> "scrub:$idx:${item.id}" }) { idx, frame ->
                        val active = idx == pagerState.currentPage
                        val scale by animateFloatAsState(
                            targetValue = if (active) 1.12f else 0.94f,
                            animationSpec = MomeMotion.Snappy,
                            label = "scrubScale",
                        )
                        Box(
                            modifier = Modifier
                                .width(58.dp)
                                .height(36.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = if (active) 1f else 0.56f
                                }
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    width = if (active) 1.6.dp else 0.6.dp,
                                    color = if (active) accent else Color.White.copy(alpha = 0.24f),
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable {
                                    haptics.play(MomeHapticCue.TICK)
                                    scope.launch { pagerState.animateScrollToPage(idx) }
                                },
                        ) {
                            AsyncImage(
                                model = frame.thumbUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}
