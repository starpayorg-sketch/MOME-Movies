package dev.mome.nativeapp.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.statusBarsPadding
import coil.compose.AsyncImage
import dev.mome.nativeapp.DEFAULT_AUDIO_LANGUAGE
import dev.mome.nativeapp.MomeFastCache
import dev.mome.nativeapp.Movie
import dev.mome.nativeapp.NativeProviderManager
import dev.mome.nativeapp.PlaybackProgress
import dev.mome.nativeapp.ProviderContentRef
import dev.mome.nativeapp.ProviderExtension
import dev.mome.nativeapp.ProviderFailover
import dev.mome.nativeapp.R
import dev.mome.nativeapp.ResumeMedia
import dev.mome.nativeapp.SavedPlaybackProgress
import dev.mome.nativeapp.Source
import dev.mome.nativeapp.fetchTmdbTrendingTop10
import dev.mome.nativeapp.peekCachedTmdbTrendingTop10
import dev.mome.nativeapp.toContentRef
import dev.mome.nativeapp.toJson
import dev.mome.nativeapp.toProviderSource
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

private object ProviderHomeMemoryCache {
    val sections = ConcurrentHashMap<String, ProviderHomeSection>()
}

private data class ProviderHomeSection(
    val provider: ProviderExtension,
    val catalogs: List<ProviderHomeCatalog>,
    val hasGenres: Boolean,
)

private data class ProviderHomeCatalog(
    val title: String,
    val posts: List<ProviderContentRef>,
    val filter: String,
    val genres: List<Map<String, Any?>>,
    val error: String = "",
)

internal data class StreamTarget(
    val title: String, val link: String, val type: String,
    val group: String = "", val image: String = "", val description: String = "",
    val directMedia: Source? = null,
    val durationLabel: String = "",
    val backupLinks: List<StreamTarget> = emptyList(),
)

private fun Map<String, Any?>.watchTarget(group: String, type: String, fallback: String): StreamTarget? {
    val address = text("link").ifBlank { text("sourceLink") }.ifBlank { text("url") }
    if (address.isBlank()) return null
    val uri = Uri.parse(address)
    val extension = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
    val streamKind = text("streamType").ifBlank { text("type") }.lowercase()
    val direct = uri.scheme.equals("magnet", true) || (uri.scheme in listOf("https", "http") &&
        (extension in setOf("m3u8", "mpd", "mp4", "m4v", "mkv", "webm", "torrent") ||
            streamKind in setOf("hls", "m3u8", "dash", "mpd", "video/mp4", "embed")))
    return StreamTarget(text("title").ifBlank { text("name") }.ifBlank { fallback }, address,
        text("type").takeIf { it == "movie" || it == "series" } ?: type.ifBlank { "movie" },
        group, text("image"), text("description"),
        if (direct) toProviderSource(0, address) else null,
        text("duration").takeIf { Regex("""(?:\d+:)?\d{1,3}:\d{2}""").matches(it) }.orEmpty())
}

@Composable
internal fun ProviderHomeScreen(
    manager: NativeProviderManager,
    activeProvider: ProviderExtension?,
    refresh: Int,
    onSelect: (ProviderContentRef) -> Unit,
    onSelectGenre: (Map<String, String>) -> Unit,
    onOpenSettings: () -> Unit,
    continueWatching: (@Composable () -> Unit)? = null,
    dynamicHomeScreen: Boolean = true,
    onHeroArtwork: ((String) -> Unit)? = null,
    onScrollFraction: ((Float) -> Unit)? = null,
    onOpenTmdb: ((Movie) -> Unit)? = null,
    onFallbackProvider: ((ProviderExtension) -> Unit)? = null,
) {
    val context = LocalContext.current
    val enabledProvider = activeProvider?.takeUnless { it.disabled }
    var lastLoadedRefresh by rememberSaveable(enabledProvider) { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()
    val providerCacheKey = remember(enabledProvider) {
        enabledProvider?.let { "${it.source.author}:${it.value}:${it.version}" }
    }
    var section by remember(enabledProvider) {
        mutableStateOf(providerCacheKey?.let { ProviderHomeMemoryCache.sections[it] })
    }
    var loading by remember(enabledProvider, refresh) {
        mutableStateOf(enabledProvider != null && (lastLoadedRefresh != refresh || section == null))
    }
    var attempt by remember(enabledProvider) { mutableIntStateOf(0) }
    LaunchedEffect(manager, refresh, enabledProvider, attempt) {
        val provider = enabledProvider
        val cacheKey = providerCacheKey
        if (provider == null || cacheKey == null || (lastLoadedRefresh == refresh && section != null)) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        try {
            // Hydrate from non-blocking atomic disk cache first (~2ms on IO) before hitting QuickJS
            if (section == null) {
                readProviderHomeCache(context, provider)?.let { cached ->
                    ProviderHomeMemoryCache.sections[cacheKey] = cached
                    section = cached
                    MomeFastCache.prefetchImages(
                        context,
                        cached.catalogs.flatMap { it.posts.take(6) }.map { it.image },
                    )
                    cached.catalogs.firstNotNullOfOrNull { it.posts.firstOrNull() }?.let { hero ->
                        manager.prefetchMeta(provider, hero.link)
                    }
                }
            }
            val previous = section
            val forceNet = refresh > 0 || attempt > 0
            if (forceNet) ProviderFailover.resetHealth()
            val (catalog, hasGenres) = coroutineScope {
                val catJob = async { manager.getCatalog(provider, forceRefresh = forceNet) }
                val genJob = async {
                    runCatching { manager.getGenres(provider).isNotEmpty() }.getOrElse { previous?.hasGenres ?: false }
                }
                catJob.await() to genJob.await()
            }
            val pendingRows = catalog.map { item ->
                val label = item["title"]?.toString()?.ifBlank { null } ?: "Movies"
                val filter = item["filter"]?.toString().orEmpty()
                val cachedPosts = previous?.catalogs?.firstOrNull { it.filter == filter }?.posts.orEmpty()
                ProviderHomeCatalog(label, cachedPosts, filter, emptyList())
            }.toMutableList()
            val pendingSection = ProviderHomeSection(provider, pendingRows.toList(), hasGenres)
            section = pendingSection

            val rowLock = Any()
            var prefetchedTop = false
            supervisorScope {
                pendingRows.indices.map { index ->
                    launch {
                        val row = pendingRows[index]
                        val updatedRow = try {
                            val posts = manager.getPosts(provider, row.filter).map { ProviderContentRef(provider, it) }
                            row.copy(posts = posts, error = "")
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            row.copy(error = failure.localizedMessage ?: "Provider is unavailable.")
                        }
                        val snapshot = synchronized(rowLock) {
                            pendingRows[index] = updatedRow
                            ProviderHomeSection(provider, pendingRows.toList(), hasGenres)
                        }
                        ProviderHomeMemoryCache.sections[cacheKey] = snapshot
                        section = snapshot
                        if (updatedRow.posts.isNotEmpty() && !prefetchedTop) {
                            prefetchedTop = true
                            MomeFastCache.prefetchImages(context, updatedRow.posts.take(12).map { it.image })
                            updatedRow.posts.take(3).forEach { post ->
                                manager.prefetchMeta(provider, post.link)
                            }
                        }
                    }
                }.forEach { it.join() }
            }
            val completed = synchronized(rowLock) {
                ProviderHomeSection(provider, pendingRows.toList(), hasGenres)
            }
            if (completed.catalogs.any { it.posts.isNotEmpty() }) {
                ProviderFailover.markSuccess(provider)
                ProviderHomeMemoryCache.sections[cacheKey] = completed
                section = completed
                saveProviderHomeCache(context, completed)
            } else {
                val healthy = if (previous == null && onFallbackProvider != null) {
                    ProviderFailover.findHealthyHomeProvider(manager, provider)
                } else {
                    ProviderFailover.markFailure(provider)
                    null
                }
                if (healthy != null) {
                    onFallbackProvider?.invoke(healthy.first)
                    return@LaunchedEffect
                }
                ProviderHomeMemoryCache.sections[cacheKey] = completed
                section = completed
            }
            lastLoadedRefresh = refresh
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ProviderFailover.markFailure(provider)
            if (section == null && onFallbackProvider != null) {
                val healthy = ProviderFailover.findHealthyHomeProvider(manager, provider)
                if (healthy != null) {
                    onFallbackProvider.invoke(healthy.first)
                    return@LaunchedEffect
                }
            }
            if (section == null) {
                section = ProviderHomeSection(
                    provider,
                    listOf(ProviderHomeCatalog("Movies", emptyList(), "", emptyList(), failure.localizedMessage ?: "Provider is unavailable.")),
                    false,
                )
            }
        } finally {
            loading = false
        }
    }

    val catalogsList = section?.catalogs.orEmpty()
    var topTenTmdb by remember { mutableStateOf(peekCachedTmdbTrendingTop10()) }
    LaunchedEffect(refresh) {
        val fetched = runCatching { fetchTmdbTrendingTop10(forceRefresh = refresh > 0) }.getOrNull().orEmpty()
        if (fetched.isNotEmpty()) {
            topTenTmdb = fetched
            MomeFastCache.prefetchImages(context, fetched.map { it.poster })
        }
    }
    val topTenItems = remember(topTenTmdb, catalogsList, onOpenTmdb) {
        if (topTenTmdb.isNotEmpty() && onOpenTmdb != null) {
            topTenTmdb.take(10).map { movie ->
                TopTenSpotlightItem(
                    id = "tmdb:${movie.type}:${movie.id}",
                    title = movie.title,
                    posterUrl = movie.poster,
                    year = movie.year,
                    onOpen = { onOpenTmdb(movie) },
                )
            }
        } else {
            val out = ArrayList<TopTenSpotlightItem>(10)
            val seen = HashSet<String>()
            for (cat in catalogsList) {
                for (post in cat.posts) {
                    if (post.image.isNotBlank() && seen.add(post.link)) {
                        out += TopTenSpotlightItem(
                            id = post.link,
                            title = post.title,
                            posterUrl = post.image,
                            year = post.post.text("year"),
                            onOpen = { onSelect(post) },
                        )
                        if (out.size >= 10) break
                    }
                }
                if (out.size >= 10) break
            }
            out
        }
    }
    val heroEntries = remember(catalogsList) {
        val out = ArrayList<Pair<String, ProviderContentRef>>()
        val seen = HashSet<String>()
        var col = 0
        while (out.size < 8) {
            var added = false
            for (cat in catalogsList) {
                val post = cat.posts.getOrNull(col) ?: continue
                if (seen.add(post.link)) {
                    out.add(cat.title to post)
                    added = true
                    if (out.size >= 8) break
                }
            }
            if (!added) break
            col++
        }
        out.toList()
    }
    val gachaEntries = remember(catalogsList) {
        catalogsList.flatMap { cat -> cat.posts.map { cat.title to it } }
            .distinctBy { it.second.link }
            .take(30)
    }
    val heroMetaByLink = remember(enabledProvider?.value) { mutableStateMapOf<String, Map<String, Any?>>() }
    LaunchedEffect(heroEntries) {
        heroEntries.forEach { (_, post) ->
            if (post.link !in heroMetaByLink) {
                manager.getMetaImmediate(post.provider, post.link)?.let { heroMetaByLink[post.link] = it }
            }
        }
        supervisorScope {
            heroEntries.take(4).forEach { (_, post) ->
                if (post.link !in heroMetaByLink) {
                    launch {
                        runCatching { manager.getMeta(post.provider, post.link) }.getOrNull()?.let {
                            heroMetaByLink[post.link] = it
                        }
                    }
                }
            }
        }
    }
    val providerBadge = enabledProvider?.displayName?.ifBlank { null } ?: "Sadify"
    fun toHeroSlide(catTitle: String, ref: ProviderContentRef): MochyHeroSlide {
        val meta = heroMetaByLink[ref.link]
        val resolvedTitle = meta?.get("title")?.toString()?.takeUnless { it == "null" }?.ifBlank { null } ?: ref.title
        val art = listOf("background", "image", "poster")
            .firstNotNullOfOrNull { key -> meta?.get(key)?.toString()?.takeIf { it.startsWith("http") } }
            ?: ref.image
        return MochyHeroSlide(
            id = ref.link,
            title = resolvedTitle,
            subtitle = meta?.text("year")?.ifBlank { null } ?: ref.post.text("year"),
            imageUrl = art,
            badgeLabel = "$catTitle · $providerBadge",
            thumbUrl = ref.image.takeIf { it.startsWith("http") },
            logoUrl = meta?.text("logo")?.ifBlank { null } ?: ref.post.text("logo").ifBlank { null },
            imdbId = meta?.text("imdbId")?.ifBlank { null } ?: ref.post.text("imdbId").ifBlank { null },
            genres = meta?.genreLabels()?.ifEmpty { null } ?: ref.post.genreLabels(),
            onOpen = { onSelect(ref) },
        )
    }
    val heroSlides = remember(heroEntries, heroMetaByLink.size, providerBadge) {
        heroEntries.map { (catTitle, ref) -> toHeroSlide(catTitle, ref) }
    }
    val gachaSlides = remember(gachaEntries, heroMetaByLink.size, providerBadge) {
        gachaEntries.map { (catTitle, ref) -> toHeroSlide(catTitle, ref) }
    }
    var activeHeroArt by remember(enabledProvider?.value) { mutableStateOf("") }
    val featureImage = activeHeroArt.ifBlank { heroSlides.firstOrNull()?.imageUrl.orEmpty() }
    LaunchedEffect(featureImage) {
        if (featureImage.isNotBlank()) onHeroArtwork?.invoke(featureImage)
    }
    val defaultBg = MaterialTheme.colorScheme.background
    val palette = if (dynamicHomeScreen) {
        rememberSynopsisPalette(featureImage, defaultBg)
    } else {
        val defaultAccent = MomeOnSurface
        remember(defaultBg, defaultAccent) { SynopsisPalette(defaultBg, defaultAccent, 0.26f) }
    }
    val collapsePx = with(androidx.compose.ui.platform.LocalDensity.current) { mochyHeroHeight().toPx().coerceAtLeast(1f) * 0.88f }
    val heroScrollProgress = {
        if (listState.firstVisibleItemIndex > 0) 1f
        else (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
    }
    LaunchedEffect(listState, collapsePx) {
        snapshotFlow(heroScrollProgress).collect { onScrollFraction?.invoke(it) }
    }
    val screenBackdropMod = if (dynamicHomeScreen) {
        Modifier
            .background(defaultBg)
            .background(
                Brush.verticalGradient(
                    *smoothstepColorStops(
                        color = palette.wash,
                        startFrac = 0.28f,
                        fullFrac = 0.96f,
                        peakAlpha = 1f,
                        steps = 12,
                        invert = true,
                    ),
                ),
            )
    } else {
        Modifier.background(defaultBg)
    }
    Box(Modifier.fillMaxSize().then(screenBackdropMod)) {
        if (dynamicHomeScreen) {
            MomeHomeTopGlow(
                leftColor = palette.cornerLeft,
                rightColor = palette.cornerRight,
                visibility = {
                    if (listState.firstVisibleItemIndex > 0) 0f
                    else (1f - (listState.firstVisibleItemScrollOffset / collapsePx) * 1.15f).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth().height(260.dp),
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .springEdge(anchorTop = true, startFadeDp = 0.dp, endFadeDp = if (dynamicHomeScreen) 44.dp else 24.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(bottom = if (dynamicHomeScreen) 134.dp else 32.dp),
        ) {
            if (heroSlides.isNotEmpty()) item(key = "home-cover") {
                MochyHeroCarousel(
                    slides = heroSlides,
                    gachaPool = gachaSlides,
                    scrollProgress = heroScrollProgress,
                    palette = palette,
                    dynamicBg = dynamicHomeScreen,
                    onActiveArtwork = { art ->
                        if (art.isNotBlank()) activeHeroArt = art
                    },
                )
            }
            if (enabledProvider == null) item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No providers installed", style = MaterialTheme.typography.titleLarge)
                    Text("Open Settings → Provider Manager to install providers.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (loading && heroSlides.isEmpty()) item(key = "home-cover") {
                if (section == null) ProviderHomeLoadingSkeleton() else HomeCoverSkeleton()
            }
            if (continueWatching != null) item(key = "continue-watching") { continueWatching() }
            if (topTenItems.isNotEmpty()) item(key = "top10-spotlight") {
                TopTenSpotlightRow(
                    items = topTenItems,
                    palette = palette,
                )
            }
            items(listOfNotNull(section), key = { it.provider.value }) { section ->
                Column(Modifier.padding(top = 14.dp)) {
                    if (section.hasGenres) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Browse genres",
                                Modifier
                                    .pressAction(tiltDeg = 4f) {
                                        onSelectGenre(mapOf("provider" to section.provider.value, "title" to "Genres", "filter" to "__genres"))
                                    }
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(MomeButtonChipFill)
                                    .chromeHairline(-1f, color = MomeButtonChipBorder)
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                color = MomeButtonTint,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    section.catalogs.forEach { catalog ->
                        if (!loading && catalog.posts.isEmpty() && catalog.error.isBlank()) return@forEach
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val title = if (section.provider.value == "airflix" && catalog.title == "New") "Latest" else catalog.title
                            val openCatalog = {
                                onSelectGenre(mapOf("provider" to section.provider.value, "title" to title, "filter" to catalog.filter))
                            }
                            Text(
                                title,
                                Modifier.weight(1f).clickable(onClick = openCatalog).padding(vertical = 4.dp),
                                color = MomeOnSurface,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "See all",
                                Modifier
                                    .pressAction(tiltDeg = 4f, onClick = openCatalog)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(MomeButtonChipFill)
                                    .chromeHairline(-1f, color = MomeButtonChipBorder)
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                color = MomeButtonTint,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        if (catalog.posts.isEmpty()) {
                        if (loading) HomePosterRowSkeleton()
                        else Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Couldn’t load this collection", Modifier.weight(1f), color = MomeMuted)
                            TextButton(onClick = {
                                lastLoadedRefresh = -1
                                attempt++
                            }) { Text("Retry") }
                        }
                    } else {
                        LazyRow(
                            Modifier.springEdge(horizontal = true),
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(catalog.posts, key = { it.link }) { item ->
                                PosterCard(item.title, item.image) { onSelect(item) }
                            }
                        }
                    }
                }
            }
        }
        }
        if (dynamicHomeScreen) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(124.dp)
                    .background(
                        Brush.verticalGradient(
                            *smoothstepColorStops(
                                color = defaultBg,
                                startFrac = 0f,
                                fullFrac = 0.96f,
                                peakAlpha = 0.96f,
                                steps = 12,
                            ),
                        ),
                    ),
            )
        }
    }
}

private suspend fun readProviderHomeCache(
    context: android.content.Context,
    provider: ProviderExtension,
): ProviderHomeSection? = runCatching {
    val key = "${provider.source.author}:${provider.value}:${provider.version}"
    val json = MomeFastCache.readHomeJson(context, key)
        ?: context.getSharedPreferences("provider-home-cache", 0).getString(key, null)?.let { JSONObject(it) }?.also {
            MomeFastCache.writeHomeJson(context, key, it)
        }
        ?: return null
    val catalogs = json.optJSONArray("catalogs") ?: JSONArray()
    val rows = (0 until catalogs.length()).mapNotNull { index ->
        val item = catalogs.optJSONObject(index) ?: return@mapNotNull null
        val posts = item.optJSONArray("posts") ?: JSONArray()
        val cachedPosts = (0 until posts.length()).mapNotNull { postIndex ->
            posts.optJSONObject(postIndex)?.toContentRef()?.copy(provider = provider)
        }
        ProviderHomeCatalog(
            title = item.optString("title", "Movies"),
            posts = cachedPosts,
            filter = item.optString("filter"),
            genres = emptyList(),
        )
    }
    ProviderHomeSection(provider, rows, json.optBoolean("hasGenres"))
}.getOrNull()

private fun saveProviderHomeCache(context: android.content.Context, section: ProviderHomeSection) {
    val key = "${section.provider.source.author}:${section.provider.value}:${section.provider.version}"
    val json = JSONObject().put("hasGenres", section.hasGenres).put("catalogs", JSONArray().apply {
        section.catalogs.forEach { catalog ->
            put(JSONObject()
                .put("title", catalog.title)
                .put("filter", catalog.filter)
                .put("posts", JSONArray().apply { catalog.posts.take(30).forEach { put(it.toJson()) } }))
        }
    })
    MomeFastCache.writeHomeJson(context, key, json)
}

@Composable
internal fun ProviderSearchResults(
    query: String,
    manager: NativeProviderManager,
    providerValue: String? = null,
    onSelect: (ProviderContentRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val providers = manager.repository.installedProviders().filter { providerValue == null || it.value == providerValue }
    SearchMatches(query, manager, providers, includeCatalog = false, onProviderSelect = onSelect, modifier = modifier)

}

@Composable
internal fun ProviderContentScreen(
    item: ProviderContentRef,
    manager: NativeProviderManager,
    isSaved: Boolean,
    onToggleSaved: () -> Unit,
    onBack: () -> Unit,
    onRelated: (ProviderContentRef) -> Unit,
    onStoryVisibilityChanged: (Boolean) -> Unit = {},
) {
    var activeItem by remember(item.provider.value, item.link) { mutableStateOf(item) }
    var metadata by remember(item.provider.value, item.link) {
        mutableStateOf(manager.getMetaImmediate(item.provider, item.link))
    }
    var error by remember(item.provider.value, item.link) { mutableStateOf("") }
    var failoverNote by remember(item.provider.value, item.link) { mutableStateOf("") }
    var episodeFailoverTried by remember(item.provider.value, item.link) { mutableStateOf(false) }
    var episodesByLink by remember(item.provider.value, item.link) { mutableStateOf(emptyMap<String, List<Map<String, Any?>>>()) }
    var metadataRequest by remember(item) { mutableIntStateOf(0) }
    var downloadTarget by remember(item) { mutableStateOf<StreamTarget?>(null) }
    var downloadQualityFilter by remember(item) { mutableStateOf<String?>(null) }
    var extendedDetails by remember(item.provider.value, item.link) { mutableStateOf<ExtendedDetails?>(null) }
    var storyOpen by remember(item) { mutableStateOf(false) }
    LaunchedEffect(storyOpen) { onStoryVisibilityChanged(storyOpen) }
    DisposableEffect(item) { onDispose { onStoryVisibilityChanged(false) } }
    val openPlayer = LocalProviderWatch.current
    val groups = metadata?.let { it.rows("linkList").ifEmpty { it.rows("links") } }.orEmpty()
    var selectedIndex by rememberSaveable(item.provider.value, item.link) { mutableIntStateOf(0) }
    val index = selectedIndex.takeIf { it in groups.indices } ?: 0
    val group = groups.getOrNull(index)
    val season = group?.seasonLink().orEmpty()
    val cachedEpisodesNow = remember(activeItem.provider.value, season, episodesByLink) {
        episodesByLink[season] ?: if (season.isNotBlank()) manager.getEpisodesImmediate(activeItem.provider, season) else null
    }
    var episodeRequest by remember(activeItem, season) { mutableIntStateOf(0) }
    var episodeError by remember(activeItem, season) { mutableStateOf("") }
    LaunchedEffect(activeItem, season, episodeRequest) {
        if (season.isBlank() || (season in episodesByLink && episodeRequest == 0)) return@LaunchedEffect
        episodeError = ""
        try {
            val rows = manager.getEpisodes(activeItem.provider, season, forceRefresh = episodeRequest > 0)
            episodesByLink = episodesByLink + (season to rows)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            ProviderFailover.markFailure(activeItem.provider)
            if (!episodeFailoverTried) {
                episodeFailoverTried = true
                val metaInfo = metadata.orEmpty()
                val titleCue = metaInfo.text("title").ifBlank { activeItem.title }
                val yearCue = metaInfo.text("year").ifBlank { activeItem.post.text("year") }
                val recovered = ProviderFailover.resolveFallbackContent(
                    title = titleCue,
                    year = yearCue,
                    mediaType = "series",
                    manager = manager,
                    excludeProviders = setOf(activeItem.provider.value),
                )
                if (recovered != null) {
                    activeItem = recovered.ref
                    metadata = recovered.metadata
                    episodesByLink = emptyMap()
                    episodeError = ""
                    failoverNote = ""
                    return@LaunchedEffect
                }
                val imdbCue = metaInfo.text("imdbId").ifBlank { metaInfo.text("imdb_id") }.ifBlank { activeItem.post.text("imdbId") }
                val tmdbCue = metaInfo.text("tmdbId").ifBlank { metaInfo.text("tmdb_id") }.ifBlank { activeItem.post.text("tmdbId") }
                val universalGroup = ProviderFailover.buildUniversalBackupLinkGroup(imdbCue, tmdbCue, "series", titleCue)
                if (universalGroup != null) {
                    val base = metaInfo.toMutableMap()
                    base["linkList"] = listOf(universalGroup)
                    metadata = base
                    episodeError = ""
                    failoverNote = ""
                    return@LaunchedEffect
                }
            }
            episodeError = failure.localizedMessage ?: "Could not load episodes."
        }
    }
    val effectiveEpisodesByLink = remember(episodesByLink, season, cachedEpisodesNow) {
        if (season.isNotBlank() && season !in episodesByLink && cachedEpisodesNow != null) {
            episodesByLink + (season to cachedEpisodesNow)
        } else episodesByLink
    }
    val cards = remember(group, index, effectiveEpisodesByLink, metadata) {
        group?.playableTargets(index, metadata?.text("type").orEmpty(), effectiveEpisodesByLink).orEmpty()
    }
    val info = metadata.orEmpty()
    val post = activeItem.post
    val resolvedTitle = info.text("title").ifBlank { activeItem.title }
    val resolvedYear = info.text("year").ifBlank { post.text("year") }
    val resolvedImdb = info.text("imdbId").ifBlank { info.text("imdb_id") }.ifBlank { post.text("imdbId") }
    val resolvedType = info.text("type").ifBlank { post.text("type") }.ifBlank { "movie" }
    val resolvedGenres = info.genreLabels().ifEmpty { post.genreLabels() }
    val resolvedRating = info.text("rating").ifBlank { post.text("rating") }
    val storyIdentity = remember(activeItem, metadata) {
        TmdbStoryIdentity(
            tmdbId = info.text("tmdbId").ifBlank { info.text("tmdb_id") }
                .ifBlank { post["tmdbId"]?.toString().orEmpty() }.ifBlank { post["tmdb_id"]?.toString().orEmpty() },
            imdbId = resolvedImdb,
            type = resolvedType,
        )
    }
    val artwork = activeItem.image.ifBlank {
        info.text("poster").ifBlank { info.text("image") }.ifBlank { info.text("background") }
    }
    val playbackItem = if (artwork == activeItem.image) activeItem else activeItem.copy(post = activeItem.post + ("image" to artwork))
    val startPlayback: (StreamTarget) -> Unit = { target ->
        openPlayer(ProviderWatchRequest(playbackItem, target, manager, groups, effectiveEpisodesByLink,
            metadata?.text("type").orEmpty(), metadata?.text("synopsis").orEmpty(),
            isSaved, onToggleSaved, onRelated,
            imdbId = resolvedImdb.ifBlank { extendedDetails?.imdbId.orEmpty() },
            tmdbId = storyIdentity.tmdbId.ifBlank { extendedDetails?.tmdbId.orEmpty() },
            logoUrl = info.text("logo").ifBlank { post.text("logo") }.ifBlank { extendedDetails?.logoUrl.orEmpty() },
            year = resolvedYear))
    }

    downloadTarget?.let { target ->
        EpisodeDownloadPicker(
            item = playbackItem,
            target = target,
            manager = manager,
            initialQualityFilter = downloadQualityFilter,
        ) {
            downloadTarget = null
            downloadQualityFilter = null
        }
    }
    LaunchedEffect(item, metadataRequest) {
        error = ""
        failoverNote = ""
        if (metadataRequest > 0) ProviderFailover.resetHealth()
        var primaryError = ""
        val primaryMeta = try {
            manager.getMeta(item.provider, item.link, forceRefresh = metadataRequest > 0)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            ProviderFailover.markFailure(item.provider)
            primaryError = failure.localizedMessage ?: "Could not load title details."
            null
        }
        val primaryLinks = primaryMeta?.let { it.rows("linkList").ifEmpty { it.rows("links") } }.orEmpty()
        if (primaryMeta != null && primaryLinks.isNotEmpty()) {
            ProviderFailover.markSuccess(item.provider)
            activeItem = item
            metadata = primaryMeta
            return@LaunchedEffect
        }

        val seed = primaryMeta ?: metadata ?: emptyMap()
        val lookupTitle = seed.text("title").ifBlank { item.title }
        val lookupYear = seed.text("year").ifBlank { item.post.text("year") }
        val lookupType = seed.text("type").ifBlank { item.post.text("type") }
        val lookupImdb = seed.text("imdbId").ifBlank { seed.text("imdb_id") }
            .ifBlank { item.post.text("imdbId") }.ifBlank { item.post.text("imdb_id") }
        val lookupTmdb = seed.text("tmdbId").ifBlank { seed.text("tmdb_id") }
            .ifBlank { item.post.text("tmdbId") }.ifBlank { item.post.text("tmdb_id") }

        val recovered = ProviderFailover.resolveFallbackContent(
            title = lookupTitle,
            year = lookupYear,
            mediaType = lookupType,
            manager = manager,
            excludeProviders = setOf(item.provider.value),
        )
        if (recovered != null) {
            activeItem = recovered.ref
            metadata = recovered.metadata
            episodesByLink = emptyMap()
            error = ""
            failoverNote = ""
            return@LaunchedEffect
        }

        val universalGroup = ProviderFailover.buildUniversalBackupLinkGroup(
            imdbId = lookupImdb,
            tmdbId = lookupTmdb,
            type = lookupType.ifBlank { "movie" },
            title = lookupTitle,
        )
        if (universalGroup != null) {
            val base = (primaryMeta ?: item.post).toMutableMap()
            base["title"] = lookupTitle
            if (lookupYear.isNotBlank()) base["year"] = lookupYear
            if (lookupImdb.isNotBlank()) base["imdbId"] = lookupImdb
            if (lookupTmdb.isNotBlank()) base["tmdbId"] = lookupTmdb
            if (lookupType.isNotBlank()) base["type"] = lookupType
            base["linkList"] = listOf(universalGroup)
            metadata = base
            error = ""
            failoverNote = ""
            return@LaunchedEffect
        }

        if (primaryMeta != null) {
            metadata = primaryMeta
        } else {
            error = primaryError
        }
    }
    val providerName = activeItem.provider.displayName.ifBlank { activeItem.provider.value }
    val detailsFailure = if (error.contains("no seasons", ignoreCase = true)) {
        "$providerName didn’t return any seasons for this show."
    } else {
        "$providerName couldn’t load details for this title. Try again in a moment."
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val backdrop = listOf("background", "image", "poster").firstNotNullOfOrNull { key ->
            info.text(key).takeIf { it.startsWith("http") }
        } ?: activeItem.image
        val details = buildList {
            if (resolvedYear.isNotBlank()) add(resolvedYear)
            extendedDetails?.runtime?.takeIf(String::isNotBlank)?.let { add(it) }
            addAll(resolvedGenres)
            resolvedRating.takeIf(String::isNotBlank)?.let { add("★ $it") }
        }
        val seriesMode = remember(resolvedType, groups) { isSeriesMetadata(resolvedType, groups) }
        val seasonOptions = remember(seriesMode, groups, effectiveEpisodesByLink, resolvedType) {
            if (!seriesMode) emptyList()
            else buildCleanSeriesSeasons(groups, effectiveEpisodesByLink) { gIdx, g ->
                g.playableTargets(gIdx, resolvedType, effectiveEpisodesByLink)
            }
        }
        LaunchedEffect(seriesMode, seasonOptions) {
            if (seriesMode && seasonOptions.isNotEmpty()) {
                val primaryIndices = seasonOptions.map { it.primaryGroupIndex }
                if (selectedIndex !in primaryIndices) {
                    selectedIndex = seasonOptions.first().primaryGroupIndex
                }
            }
        }
        val activeSeasonIndex = remember(seasonOptions, index) {
            seasonOptions.indexOfFirst {
                it.primaryGroupIndex == index || index in it.backupGroupIndices
            }.coerceAtLeast(0)
        }
        val activeSeason = seasonOptions.getOrNull(activeSeasonIndex)
        val seasonEpisodes = remember(seriesMode, activeSeason, cards) {
            if (seriesMode) {
                activeSeason?.episodes.orEmpty().ifEmpty {
                    cards.filterNot { isZipOrBatchPack(it.title, it.link) }
                }
            } else {
                emptyList()
            }
        }
        val detailContext = LocalContext.current
        val episodeProgressStore = remember(detailContext) { PlaybackProgress(detailContext) }
        val allEpisodeProgress by remember(episodeProgressStore) { episodeProgressStore.observeAllProgress() }
            .collectAsState(initial = remember(episodeProgressStore) { episodeProgressStore.allProgress() })
        var epSearchQuery by remember(index) { mutableStateOf("") }
        var epReverseOrder by rememberSaveable(item.provider.value, item.link) { mutableStateOf(false) }
        var epCardView by remember {
            mutableStateOf(detailContext.getSharedPreferences("style", 0).getString("episodes_view", "list") == "card")
        }
        var epVisibleCount by remember(index) { mutableIntStateOf(16) }
        var expandedEpisodeLink by remember(index) { mutableStateOf<String?>(null) }
        val activeSeasonNum = activeSeason?.seasonNum ?: 1
        val tmdbSeasonCache = remember(item.provider.value, item.link) {
            mutableStateMapOf<Int, Map<Int, TmdbEpisodeMetadata>>()
        }
        LaunchedEffect(storyIdentity, seriesMode, activeSeasonNum, extendedDetails?.imdbId, extendedDetails?.tmdbId, extendedDetails?.runtimeMinutes) {
            if (!seriesMode || activeSeasonNum <= 0) return@LaunchedEffect
            val richIdentity = storyIdentity.copy(
                imdbId = storyIdentity.imdbId.ifBlank { extendedDetails?.imdbId.orEmpty() },
                tmdbId = storyIdentity.tmdbId.ifBlank { extendedDetails?.tmdbId.orEmpty() },
            )
            val prev = tmdbSeasonCache[activeSeasonNum]
            val shouldLoad = prev == null || (prev.isEmpty() && (richIdentity.tmdbId.isNotBlank() || richIdentity.imdbId.isNotBlank()))
            if (!shouldLoad) return@LaunchedEffect
            val epMap = runCatching {
                fetchTmdbSeasonEpisodes(
                    identity = richIdentity,
                    seasonNumber = activeSeasonNum,
                    title = resolvedTitle,
                    year = resolvedYear,
                    fallbackRuntimeMin = extendedDetails?.runtimeMinutes ?: 0,
                )
            }.getOrNull().orEmpty()
            if (epMap.isNotEmpty()) {
                tmdbSeasonCache[activeSeasonNum] = epMap
            }
        }
        val activeTmdbEpisodes = tmdbSeasonCache[activeSeasonNum].orEmpty()
        val indexedSeasonEpisodes = remember(seasonEpisodes) {
            seasonEpisodes.mapIndexed { pos, card ->
                val epNum = extractEpisodeNumber(card.title) ?: (pos + 1)
                epNum to card
            }
        }
        val filteredEpisodes = remember(indexedSeasonEpisodes, epSearchQuery, epReverseOrder, activeTmdbEpisodes) {
            val q = epSearchQuery.trim()
            val matched = if (q.isBlank()) {
                indexedSeasonEpisodes
            } else {
                indexedSeasonEpisodes.filter { (epNum, card) ->
                    val tmdbName = activeTmdbEpisodes[epNum]?.name.orEmpty()
                    "$epNum ${card.title} $tmdbName".contains(q, ignoreCase = true)
                }
            }
            if (epReverseOrder) matched.asReversed() else matched
        }
        val pagedListEpisodes = remember(filteredEpisodes, epVisibleCount, epSearchQuery) {
            if (epSearchQuery.isNotBlank() || filteredEpisodes.size <= epVisibleCount) filteredEpisodes
            else filteredEpisodes.take(epVisibleCount)
        }
        LaunchedEffect(activeItem.provider.value, expandedEpisodeLink) {
            val epLink = expandedEpisodeLink ?: return@LaunchedEffect
            val target = seasonEpisodes.firstOrNull { it.link == epLink } ?: return@LaunchedEffect
            if (target.directMedia == null && !isZipOrBatchPack(target.title, target.link)) {
                manager.prefetchStreams(activeItem.provider, target.link, target.type)
            }
        }
        val allMovieCandidates = remember(seriesMode, groups, effectiveEpisodesByLink, resolvedType) {
            if (seriesMode) emptyList()
            else groups.flatMapIndexed { idx, g ->
                g.playableTargets(idx, resolvedType, effectiveEpisodesByLink)
            }.distinctBy { it.link }
        }
        val moviePlan = remember(seriesMode, resolvedTitle, groups, effectiveEpisodesByLink, resolvedType) {
            if (seriesMode) null
            else buildCleanMoviePlan(resolvedTitle, groups) { idx, g ->
                g.playableTargets(idx, resolvedType, effectiveEpisodesByLink)
            }
        }
        val bestMovieTarget = remember(moviePlan, allMovieCandidates) {
            val best = moviePlan?.bestTarget ?: return@remember null
            val backups = allMovieCandidates.filter {
                it.link != best.link && !isZipOrBatchPack(it.title, it.link)
            }.take(4)
            best.copy(backupLinks = backups)
        }
        val heroPlayTarget = if (seriesMode) {
            seasonEpisodes.firstOrNull() ?: activeSeason?.zipPacks?.firstOrNull()?.target
        } else {
            bestMovieTarget ?: moviePlan?.downloadOptions?.firstOrNull()?.target
        }
        val heroDownloadTarget = if (seriesMode) {
            seasonEpisodes.firstOrNull() ?: activeSeason?.zipPacks?.firstOrNull()?.target
        } else {
            moviePlan?.downloadOptions?.firstOrNull()?.let { opt ->
                opt.target.copy(title = cleanMediaLabel(resolvedTitle, opt.quality))
            } ?: moviePlan?.zipPacks?.firstOrNull()?.let { pack ->
                pack.target.copy(title = pack.label)
            }
        }
        LaunchedEffect(activeItem.provider.value, heroPlayTarget?.link) {
            val target = heroPlayTarget ?: return@LaunchedEffect
            if (target.directMedia == null && !isZipOrBatchPack(target.title, target.link)) {
                manager.prefetchStreams(activeItem.provider, target.link, target.type)
            }
        }
        val activeGroupQuality = extractQualityTier(
            listOf(group?.text("quality").orEmpty(), group?.text("title").orEmpty()).joinToString(" "),
        )

        SynopsisPage(
            artwork = backdrop,
            title = resolvedTitle,
            onBack = onBack,
            fallbackArtwork = activeItem.image,
            logo = info.text("logo").ifBlank { post.text("logo") }.ifBlank { extendedDetails?.logoUrl.orEmpty() },
            imdbId = resolvedImdb.ifBlank { extendedDetails?.imdbId.orEmpty() },
            details = details,
            onPlay = heroPlayTarget?.let { target -> { startPlayback(target) } },
            playLabel = "Watch $resolvedTitle",
            onDownload = heroDownloadTarget?.let { target ->
                {
                    downloadQualityFilter = null
                    downloadTarget = target
                }
            },
            secondaryAction = SynopsisAction(R.drawable.ic_explore, "Explore") { storyOpen = true },
            saved = isSaved,
            onSave = onToggleSaved,
            onRefresh = { metadataRequest++ },
            onExplore = { storyOpen = true },
        ) { palette ->
            item(key = "search-synopsis-content") {
                if (error.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(detailsFailure, Modifier.weight(1f), color = MomeMuted)
                        TextButton(onClick = { metadataRequest++ }) { Text("Retry") }
                    }
                }
                SynopsisExtendedDetails(
                    title = resolvedTitle,
                    imdbId = resolvedImdb,
                    type = resolvedType,
                    year = resolvedYear,
                    overview = info.text("synopsis").ifBlank { info.text("description") }.ifBlank { post.text("synopsis") },
                    palette = palette,
                    backdropHint = backdrop,
                    trailerUrl = info.text("trailerUrl").takeIf { it.startsWith("http") },
                    onTrailerPlay = { trailer ->
                        startPlayback(StreamTarget("Trailer", trailer, "movie", directMedia = Source("Trailer", trailer)))
                    },
                    showExtendedSections = false,
                    onDetailsReady = { extendedDetails = it },
                )
                Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
                    val movieReady = !seriesMode && metadata != null && groups.isNotEmpty()
                    if ((!seriesMode && !movieReady) || (seriesMode && seasonOptions.isEmpty())) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (seriesMode) "Episodes" else "Watch & Sources",
                                Modifier.weight(1f),
                                color = MomeOnSurface,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (failoverNote.isNotBlank()) {
                        Text(
                            failoverNote,
                            color = MomeButtonTint.copy(alpha = 0.82f),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    when {
                        metadata == null && error.isBlank() -> SynopsisEpisodeSkeleton()
                        metadata == null -> Unit
                        groups.isEmpty() -> Text(
                            "No streams available for this title.",
                            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            color = MomeMuted,
                        )
                        seriesMode && seasonOptions.isNotEmpty() -> {
                            MovyEpisodesHeaderAndControls(
                                seasons = seasonOptions,
                                activeSeasonIndex = activeSeasonIndex,
                                episodeCount = seasonEpisodes.size,
                                searchQuery = epSearchQuery,
                                reverseOrder = epReverseOrder,
                                isCardView = epCardView,
                                onSelectSeason = { sIdx ->
                                    val chosen = seasonOptions.getOrNull(sIdx) ?: return@MovyEpisodesHeaderAndControls
                                    selectedIndex = chosen.primaryGroupIndex
                                    epSearchQuery = ""
                                    epVisibleCount = 16
                                    expandedEpisodeLink = null
                                },
                                onSearchChange = { epSearchQuery = it },
                                onToggleReverse = { epReverseOrder = !epReverseOrder },
                                onToggleLayout = { epCardView = it },
                            )
                        }
                    }
                }
            }
            if (!seriesMode && metadata != null && groups.isNotEmpty()) {
                item(key = "search-movie-clean-stream") {
                    val progressForMovieLink: (String) -> SavedPlaybackProgress? = { movieLink ->
                        allEpisodeProgress["provider:${activeItem.provider.source.author}:${activeItem.provider.value}:$movieLink"]
                    }
                    if (moviePlan != null && (moviePlan.releases.isNotEmpty() || moviePlan.zipPacks.isNotEmpty())) {
                        MovyMovieWatchSection(
                            title = resolvedTitle,
                            moviePlan = moviePlan,
                            backdropArtwork = backdrop,
                            fallbackArtwork = activeItem.image,
                            runtimeText = extendedDetails?.runtime.orEmpty(),
                            palette = palette,
                            progressForLink = progressForMovieLink,
                            onPlay = { chosenTarget -> startPlayback(chosenTarget) },
                            onDownloadRelease = { release, qualityFilter ->
                                downloadQualityFilter = qualityFilter
                                downloadTarget = release.target.copy(title = release.title)
                            },
                            onDownloadZip = { pack ->
                                downloadQualityFilter = pack.quality.takeIf { it != "ZIP" }
                                downloadTarget = pack.target.copy(title = pack.label)
                            },
                            onSelectedReleaseChanged = { selected ->
                                if (selected.directMedia == null && !isZipOrBatchPack(selected.title, selected.link)) {
                                    manager.prefetchStreams(activeItem.provider, selected.link, selected.type)
                                }
                            },
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    } else {
                        Text(
                            "No streams available right now.",
                            Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                            color = MomeMuted,
                        )
                    }
                }
            }
            if (seriesMode && metadata != null && season.isNotBlank() && season !in effectiveEpisodesByLink) {
                item(key = "search-synopsis-episodes-loading") {
                    if (episodeError.isBlank()) {
                        SynopsisEpisodeSkeleton()
                    } else {
                        LibraryEmptyState(
                            R.drawable.provider_refresh, "Couldn’t load episodes",
                            "Couldn’t load episodes for this season.", Modifier.fillMaxWidth(),
                            action = { TextButton(onClick = { episodeRequest++ }) { Text("Retry episodes") } },
                        )
                    }
                }
            } else if (seriesMode && group != null && filteredEpisodes.isEmpty() && (epSearchQuery.isNotBlank() || activeSeason?.zipPacks.isNullOrEmpty())) {
                item(key = "search-synopsis-no-cards") {
                    Text(
                        if (epSearchQuery.isNotBlank()) "No episodes match \"$epSearchQuery\"." else "No episodes available for this season.",
                        Modifier.padding(20.dp), color = MomeMuted,
                    )
                }
            }
            if (seriesMode && filteredEpisodes.isNotEmpty()) {
                val progressForLink: (String) -> dev.mome.nativeapp.SavedPlaybackProgress? = { epLink ->
                    allEpisodeProgress["provider:${activeItem.provider.source.author}:${activeItem.provider.value}:$epLink"]
                }
                if (epCardView) {
                    item(key = "movy-ep-cards-${activeSeason?.primaryGroupIndex ?: index}") {
                        MovyEpisodeCardsCarousel(
                            entries = filteredEpisodes,
                            tmdbEpisodes = activeTmdbEpisodes,
                            fallbackArtwork = activeItem.image,
                            palette = palette,
                            progressForLink = progressForLink,
                            onPlay = startPlayback,
                            onDownload = { card ->
                                downloadQualityFilter = null
                                downloadTarget = card
                            },
                            fallbackRuntimeMin = extendedDetails?.runtimeMinutes ?: 0,
                        )
                    }
                } else {
                    itemsIndexed(
                        items = pagedListEpisodes,
                        key = { pos, (epNum, card) -> "ep-list:${activeSeasonNum}:$pos:$epNum:${card.link}" },
                    ) { _, (epNum, card) ->
                        val isExpanded = expandedEpisodeLink == card.link
                        MovyEpisodeListRow(
                            target = card,
                            episodeNumber = epNum,
                            tmdbMeta = activeTmdbEpisodes[epNum],
                            fallbackArtwork = activeItem.image,
                            groupQuality = activeGroupQuality,
                            palette = palette,
                            savedProgress = progressForLink(card.link),
                            expanded = isExpanded,
                            onToggleExpand = {
                                expandedEpisodeLink = if (isExpanded) null else card.link
                            },
                            onPlay = { startPlayback(card) },
                            onDownload = {
                                downloadQualityFilter = null
                                downloadTarget = card
                            },
                            fallbackRuntimeMin = extendedDetails?.runtimeMinutes ?: 0,
                            modifier = Modifier.animateItem(),
                        )
                    }
                    if (epSearchQuery.isBlank() && filteredEpisodes.size > pagedListEpisodes.size) {
                        item(key = "movy-ep-load-more") {
                            MovyLoadMoreButton(onClick = { epVisibleCount += 16 })
                        }
                    }
                }
            }
            if (seriesMode) {
                val seasonZips = activeSeason?.zipPacks.orEmpty()
                if (seasonZips.isNotEmpty()) {
                    item(key = "search-season-zip-pack") {
                        MochySeasonZipCard(
                            heading = "${activeSeason?.label ?: "Season"} · Zip Pack",
                            zipPacks = seasonZips,
                            palette = palette,
                            onDownloadZip = { pack ->
                                downloadQualityFilter = pack.quality.takeIf { it != "ZIP" }
                                downloadTarget = pack.target.copy(title = pack.label)
                            },
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            item(key = "search-synopsis-gallery") {
                val epStills = remember(activeTmdbEpisodes) {
                    activeTmdbEpisodes.values.mapNotNull { it.stillUrl.takeIf(String::isNotBlank) }.distinct().take(6)
                }
                MovieGallerySection(
                    title = resolvedTitle,
                    type = resolvedType,
                    year = resolvedYear,
                    imdbId = resolvedImdb.ifBlank { extendedDetails?.imdbId.orEmpty() },
                    tmdbId = storyIdentity.tmdbId.ifBlank { extendedDetails?.tmdbId.orEmpty() },
                    sourceUrl = activeItem.link,
                    sourceProviderName = activeItem.provider.displayName.ifBlank { activeItem.provider.value },
                    providerMetadata = metadata,
                    episodeStills = epStills,
                    fallbackBackdrops = listOf(backdrop, activeItem.image).filter(String::isNotBlank),
                    palette = palette,
                )
            }
            item(key = "search-synopsis-cast") {
                val mergedCast = remember(metadata, extendedDetails) {
                    val fromProvider = providerCast(metadata?.get("cast"))
                    val fromExtended = extendedDetails?.cast.orEmpty()
                    val byKey = LinkedHashMap<String, CastMember>()
                    (fromExtended + fromProvider).forEach { member ->
                        val k = member.name.trim().lowercase()
                        val existing = byKey[k]
                        if (existing == null || (existing.portrait == null && member.portrait != null)) {
                            byKey[k] = member
                        }
                    }
                    byKey.values.toList()
                }
                Column(Modifier.padding(horizontal = 20.dp)) {
                    CastCards(mergedCast)
                    extendedDetails?.let { detailsObj ->
                        StructuredInformationCard(detailsObj, palette)
                        if (detailsObj.wikipediaExtract.isNotBlank()) {
                            WikipediaArticleCard(detailsObj.wikipediaExtract, detailsObj.wikipediaTitle, palette)
                        }
                    }
                }
            }
        }
        if (storyOpen) {
            val info = metadata.orEmpty()
            TmdbStoryDialog(
                storyIdentity,
                info.text("title").ifBlank { item.title },
                info.text("synopsis").ifBlank { info.text("description") },
                info.text("background").ifBlank { info.text("image") }.ifBlank { item.image },
            ) { storyOpen = false }
        }
    }
}

private fun Map<String, Any?>.genreLabels(): List<String> {
    for (field in listOf("genre", "genres", "tags")) {
        val values = when (val raw = this[field]) {
            is List<*> -> raw
            is String -> raw.split(",")
            else -> continue
        }
        val labels = values.mapNotNull { value ->
            val label = if (value is Map<*, *>) value["title"] ?: value["name"] else value
            label?.toString()?.trim()?.takeIf { it.isNotBlank() }
        }
        if (labels.isNotEmpty()) return labels.distinct().take(3)
    }
    return emptyList()
}

private fun Map<String, Any?>.groupLabel(index: Int) = text("title").ifBlank { "Link ${index + 1}" }

internal fun Map<String, Any?>.seasonLink() = text("episodesLink").ifBlank { text("episodeLink") }

internal fun Map<String, Any?>.playableTargets(
    index: Int, type: String, episodes: Map<String, List<Map<String, Any?>>>,
): List<StreamTarget> {
    val name = groupLabel(index)
    val season = seasonLink()
    val direct = rows("directLinks").ifEmpty { rows("sources") }
    return buildList {
        episodes[season].orEmpty().mapNotNullTo(this) { it.watchTarget(name, "series", "Episode") }
        direct.mapNotNullTo(this) { it.watchTarget(name, type, name) }
        if (season.isBlank() && direct.isEmpty()) watchTarget(name, type, name)?.let(::add)
    }.distinctBy { it.link }
}

internal class ProviderWatchRequest(
    val item: ProviderContentRef,
    val initial: StreamTarget,
    val manager: NativeProviderManager,
    val groups: List<Map<String, Any?>>,
    val loadedEpisodes: Map<String, List<Map<String, Any?>>>,
    val type: String,
    val synopsis: String,
    val saved: Boolean,
    val save: () -> Unit,
    val related: (ProviderContentRef) -> Unit,
    val restoreDetails: Boolean = false,
    val imdbId: String = "",
    val tmdbId: String = "",
    val logoUrl: String = "",
    val year: String = "",
)

@Composable
internal fun ProviderWatchScreen(request: ProviderWatchRequest, close: () -> Unit) {
    val item = request.item
    val provider = item.provider
    val manager = request.manager
    var selected by remember { mutableStateOf(request.initial) }
    var retry by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf(request.groups) }
    var synopsis by remember { mutableStateOf(request.synopsis) }
    var episodes by remember { mutableStateOf(request.loadedEpisodes) }
    val initialImdb = remember(request, item) {
        request.imdbId.ifBlank { item.post.text("imdbId") }.ifBlank { item.post.text("imdb_id") }
    }
    val initialTmdb = remember(request, item) {
        request.tmdbId.ifBlank { item.post.text("tmdbId") }.ifBlank { item.post.text("tmdb_id") }
    }
    val initialLogo = remember(request, item) {
        request.logoUrl.ifBlank { item.post.text("logo") }
    }
    val effectiveYear = remember(request, item) {
        request.year.ifBlank { item.post.text("year") }
    }
    var resolvedImdb by remember(item.link) { mutableStateOf(initialImdb) }
    var resolvedTmdb by remember(item.link) { mutableStateOf(initialTmdb) }
    var resolvedLogo by remember(item.link) { mutableStateOf(initialLogo) }
    var exhaustedProviders by remember(selected, retry) { mutableStateOf(setOf(provider.value)) }
    var activeProviderLabel by remember(selected, retry) { mutableStateOf(provider.displayName) }
    val resumeKey = "provider:${provider.source.author}:${provider.value}:${selected.link}"
    val tryPlay4uFirst = retry == 0
    val cachedSource = remember(selected, retry) {
        if (!tryPlay4uFirst && (!request.restoreDetails || selected != request.initial)) {
            resolveCachedEpisode(provider, selected, manager)
        } else null
    }
    var source by remember(selected, retry) {
        mutableStateOf(cachedSource ?: Source(selected.title, "", resumeKey = resumeKey, mediaTitle = selected.title))
    }
    var status by remember(selected, retry) { mutableStateOf(if (cachedSource != null) "" else "Preparing stream…") }
    var loadProgress by remember(selected, retry) { mutableFloatStateOf(if (cachedSource != null) 0.85f else 0.12f) }
    var resolving by remember(selected, retry) { mutableStateOf(cachedSource == null) }
    val choices = remember(groups, episodes, selected.group) {
        val all = groups.flatMapIndexed { index, group ->
            group.playableTargets(index, request.type, episodes)
        }.distinctBy { it.link }
        if (selected.type == "series" && selected.group.isNotBlank())
            all.filter { it.group == selected.group }.ifEmpty { all }
        else all
    }
    val parsedSeasonNum = remember(selected.group, selected.title, request.type) {
        val isSeries = request.type.equals("series", true) || request.type.equals("tv", true) ||
            request.type.equals("anime", true) || selected.type.equals("series", true)
        if (!isSeries) null
        else ProviderFailover.parseSeasonEpisode("${selected.group} ${selected.title}")?.first ?: 1
    }
    val parsedEpisodeNum = remember(selected.title, parsedSeasonNum, choices, selected.link) {
        if (parsedSeasonNum == null) null
        else extractEpisodeNumber(selected.title)
            ?: ProviderFailover.parseSeasonEpisode(selected.title)?.second
            ?: (choices.indexOfFirst { it.link == selected.link }.takeIf { it >= 0 }?.plus(1))
            ?: 1
    }
    LaunchedEffect(selected, retry) {
        if (cachedSource != null && retry == 0) {
            resolving = false
            return@LaunchedEffect
        }
        try {
            var target = selected
            if (request.restoreDetails && selected == request.initial) {
                loadProgress = 0.10f
                val refreshed = withTimeoutOrNull(6_000) {
                    try {
                        val info = manager.getMeta(provider, item.link)
                        groups = info.rows("linkList").ifEmpty { info.rows("links") }
                        synopsis = info.text("synopsis").ifBlank { info.text("description") }
                        val metaLogo = info.text("logo")
                        if (metaLogo.isNotBlank() && resolvedLogo.isBlank()) resolvedLogo = metaLogo
                        val metaImdb = info.text("imdbId").ifBlank { info.text("imdb_id") }
                        if (metaImdb.isNotBlank() && resolvedImdb.isBlank()) resolvedImdb = metaImdb
                        val season = groups.firstOrNull { it.text("title") == selected.group }?.seasonLink().orEmpty()
                        if (season.isNotBlank() && season !in episodes) {
                            episodes = episodes + (season to manager.getEpisodes(provider, season))
                        }
                        groups.flatMapIndexed { index, group -> group.playableTargets(index, request.type, episodes) }
                            .firstOrNull { it.link == selected.link }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
                if (refreshed != null) target = refreshed
            }
            source = resolveEpisode(
                provider = provider,
                target = target,
                manager = manager,
                title = item.title,
                year = effectiveYear,
                imdbId = resolvedImdb,
                tmdbId = resolvedTmdb,
                logoUrl = resolvedLogo,
                preferPlay4uFirst = tryPlay4uFirst,
                seasonHint = parsedSeasonNum,
                episodeHint = parsedEpisodeNum,
                onProgress = { p -> loadProgress = p },
                onIdentityResolved = { id ->
                    if (id.imdbId.isNotBlank()) resolvedImdb = id.imdbId
                    if (id.tmdbId.isNotBlank()) resolvedTmdb = id.tmdbId
                    if (id.logoUrl.isNotBlank()) resolvedLogo = id.logoUrl
                },
            ) { status = it }
            status = ""
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            status = error.localizedMessage ?: "Could not open this episode."
        } finally {
            resolving = false
        }
    }
    LaunchedEffect(source.url.isNotBlank(), groups) {
        if (source.url.isBlank()) return@LaunchedEffect
        for (group in groups) {
            val link = group.seasonLink()
            if (link.isBlank() || link in episodes) continue
            try {
                val rows = manager.getEpisodes(provider, link)
                episodes = episodes + (link to rows)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Other seasons can still play when one season is unavailable.
            }
        }
    }
    LaunchedEffect(source.url.isNotBlank(), selected, choices) {
        if (source.url.isBlank()) return@LaunchedEffect
        val idx = choices.indexOfFirst { it.link == selected.link }
        val nextTarget = if (idx >= 0) choices.getOrNull(idx + 1) else null
        if (nextTarget != null && nextTarget.directMedia == null) {
            manager.prefetchStreams(provider, nextTarget.link, nextTarget.type)
        }
    }
    var saved by remember { mutableStateOf(request.saved) }
    val resolvedWatchSource = remember(source, choices, selected) {
        val directSiblings = if (selected.directMedia != null && source.alternatives.isEmpty()) {
            choices.mapNotNull { it.directMedia }.distinctBy { it.url to it.headers }
        } else emptyList()
        if (directSiblings.size > 1) source.copy(alternatives = directSiblings) else source
    }
    WatchScreen(source = resolvedWatchSource, close = close, changeSource = { source = it }, status = status,
        resolving = resolving, retryExtraction = { retry++ }, title = item.title,
        provider = activeProviderLabel, art = item.image, synopsis = synopsis,
        saved = saved, onSave = { request.save(); saved = !saved }, choices = choices,
        current = selected, select = { selected = it },
        tmdbId = resolvedTmdb,
        imdbId = resolvedImdb,
        logoUrl = resolvedLogo,
        loadProgress = loadProgress,
        seasonNum = parsedSeasonNum,
        episodeNum = parsedEpisodeNum,
        loadRelated = if (choices.size <= 1) suspend {
            val catalog = manager.getCatalog(provider).firstOrNull()
            manager.getPosts(provider, catalog?.text("filter").orEmpty())
                .map { ProviderContentRef(provider, it) }
                .filter { it.link.isNotBlank() && it.link != item.link }
                .distinctBy { it.link }.take(15)
        } else null,
        onRelated = { close(); request.related(it) },
        onExhausted = {
            val batch = ProviderFailover.resolveFallbackStreams(
                title = item.title,
                year = effectiveYear,
                targetTitle = selected.title,
                targetType = selected.type.ifBlank { request.type },
                imdbId = resolvedImdb,
                tmdbId = resolvedTmdb,
                manager = manager,
                excludeProviders = exhaustedProviders,
                onStatus = { status = it },
            )
            if (batch.sources.isNotEmpty()) {
                batch.providerValue?.let { exhaustedProviders = exhaustedProviders + it }
                if (batch.providerName.isNotBlank()) activeProviderLabel = batch.providerName
                status = ""
                val first = batch.sources.first()
                first.copy(
                    resumeKey = resumeKey,
                    mediaTitle = selected.title,
                    alternatives = batch.sources,
                )
            } else {
                null
            }
        },
        resumeMedia = remember(item, selected) {
            ResumeMedia.Provider(item, selected.title, selected.link, selected.type, selected.group, selected.directMedia?.type)
        })
}

private fun resolveCachedEpisode(
    provider: ProviderExtension,
    target: StreamTarget,
    manager: NativeProviderManager,
): Source? {
    val resumeKey = "provider:${provider.source.author}:${provider.value}:${target.link}"
    target.directMedia?.let { media ->
        return media.copy(resumeKey = resumeKey, mediaTitle = target.title)
    }
    val raw = manager.getStreamsImmediate(provider, target.link) ?: return null
    val streams = ProviderFailover.toPlayableSources(provider.displayName, raw, target.link)
    val preferred = streams.firstOrNull() ?: return null
    return preferred.copy(resumeKey = resumeKey, mediaTitle = target.title, alternatives = streams)
}

internal suspend fun resolveEpisode(
    provider: ProviderExtension,
    target: StreamTarget,
    manager: NativeProviderManager,
    title: String = target.title,
    year: String = "",
    imdbId: String = "",
    tmdbId: String = "",
    logoUrl: String = "",
    preferPlay4uFirst: Boolean = false,
    seasonHint: Int? = null,
    episodeHint: Int? = null,
    onProgress: (Float) -> Unit = {},
    onIdentityResolved: (ProviderFailover.ResolvedMediaIdentity) -> Unit = {},
    onStatus: (String) -> Unit,
): Source {
    val resumeKey = "provider:${provider.source.author}:${provider.value}:${target.link}"
    if (!preferPlay4uFirst) {
        target.directMedia?.let { media ->
            return media.copy(resumeKey = resumeKey, mediaTitle = target.title)
        }
    }

    var failure = "No streams available for this link."
    suspend fun fetchProviderStreams(): List<Source> {
        target.directMedia?.let { direct ->
            if (direct.url.isNotBlank()) return listOf(direct)
        }
        val primary = try {
            val cachedRaw = manager.getStreamsImmediate(provider, target.link)
            val raw = cachedRaw ?: withTimeoutOrNull(8_500L) {
                manager.getStreams(provider, target.link, target.type)
            }.orEmpty()
            ProviderFailover.toPlayableSources(provider.displayName, raw, target.link)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            failure = e.localizedMessage ?: failure
            emptyList()
        }
        if (primary.isNotEmpty()) {
            ProviderFailover.markSuccess(provider)
            return primary
        }
        ProviderFailover.markFailure(provider)
        for (backup in target.backupLinks.take(2)) {
            val direct = backup.directMedia
            if (direct != null && direct.url.isNotBlank()) return listOf(direct)
            val extra = try {
                val raw = withTimeoutOrNull(7_000L) {
                    manager.getStreams(provider, backup.link, backup.type)
                }.orEmpty()
                ProviderFailover.toPlayableSources(provider.displayName, raw, backup.link)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                emptyList()
            }
            if (extra.isNotEmpty()) {
                ProviderFailover.markSuccess(provider)
                return extra
            }
        }
        return emptyList()
    }

    if (preferPlay4uFirst) {
        onProgress(0.16f)
        onStatus("Matching title & movie sticker…")
        val (identity, prefetchedProviderStreams) = coroutineScope {
            val idJob = async {
                ProviderFailover.resolveImdbAndLogo(
                    title = title.ifBlank { target.title },
                    year = year,
                    type = target.type,
                    existingImdb = imdbId,
                    existingTmdb = tmdbId,
                    existingLogo = logoUrl,
                )
            }
            val streamsJob = async { fetchProviderStreams() }
            val idRes = idJob.await()
            onIdentityResolved(idRes)
            onProgress(0.42f)
            onStatus("Connecting Play4u primary player…")
            idRes to streamsJob.await()
        }

        val parsed = ProviderFailover.parseSeasonEpisode("${target.group} ${target.title}")
        val isSeriesTitle = seasonHint != null ||
            parsed != null ||
            target.type.equals("series", true) ||
            target.type.equals("tv", true) ||
            target.type.equals("anime", true)
        val effSeason = (seasonHint ?: parsed?.first ?: 1).coerceAtLeast(1)
        val effEpisode = (episodeHint ?: parsed?.second ?: 1).coerceAtLeast(1)

        val play4uSource = ProviderFailover.probePlay4uCandidate(
            imdbId = identity.imdbId,
            isSeries = isSeriesTitle,
            season = effSeason,
            episode = effEpisode,
            preferredLang = DEFAULT_AUDIO_LANGUAGE,
        )
        val sevenMoviesSources = ProviderFailover.buildSevenMoviesBackupCandidates(
            tmdbId = identity.tmdbId,
            isSeries = isSeriesTitle,
            season = effSeason,
            episode = effEpisode,
        )
        val providerEmbeds = prefetchedProviderStreams.filter { it.type.equals("embed", true) }
        val providerDirectStreams = prefetchedProviderStreams.filterNot { it.type.equals("embed", true) }
        val play4uFromProvider = providerEmbeds.filter { it.url.contains("play4u.org", ignoreCase = true) }
        val nonPlay4uProviderEmbeds = providerEmbeds.filterNot { it.url.contains("play4u.org", ignoreCase = true) }

        val orderedPool = buildList {
            if (play4uSource != null) {
                add(play4uSource)
            } else {
                addAll(play4uFromProvider)
            }
            addAll(nonPlay4uProviderEmbeds)
            addAll(sevenMoviesSources)
            addAll(providerDirectStreams)
        }.distinctBy { it.url to it.headers }

        if (orderedPool.isNotEmpty()) {
            val winner = orderedPool.first()
            onProgress(0.74f)
            onStatus(
                when {
                    winner.url.contains("play4u.org", ignoreCase = true) -> "Loading Play4u player…"
                    winner.type.equals("embed", true) -> "Loading 7Movies player…"
                    else -> "Using ${provider.displayName} stream…"
                },
            )
            return winner.copy(
                resumeKey = resumeKey,
                mediaTitle = target.title,
                alternatives = orderedPool,
            )
        }
    } else {
        onProgress(0.25f)
        onStatus("Finding streams on ${provider.displayName}…")
        val primaryStreams = fetchProviderStreams()
        android.util.Log.i("MomePlayback", "Primary extractor ${provider.value} returned ${primaryStreams.size} playable candidates")
        if (primaryStreams.isNotEmpty()) {
            onProgress(0.75f)
            val preferred = primaryStreams.first()
            return preferred.copy(
                resumeKey = resumeKey,
                mediaTitle = target.title,
                alternatives = primaryStreams,
            )
        }
    }

    onProgress(0.70f)
    val backupBatch = ProviderFailover.resolveFallbackStreams(
        title = title.ifBlank { target.title },
        year = year,
        targetTitle = target.title,
        targetType = target.type,
        imdbId = imdbId,
        tmdbId = tmdbId,
        manager = manager,
        excludeProviders = setOf(provider.value),
        onStatus = onStatus,
    )
    if (backupBatch.sources.isNotEmpty()) {
        onProgress(0.76f)
        val preferred = backupBatch.sources.first()
        return preferred.copy(
            resumeKey = resumeKey,
            mediaTitle = target.title,
            alternatives = backupBatch.sources,
        )
    }
    error(failure)
}

internal fun Map<String, Any?>.rows(key: String): List<Map<String, Any?>> =
    (this[key] as? List<*>)?.mapNotNull { it.asProviderMap() }.orEmpty()

private fun Any?.asProviderMap(): Map<String, Any?>? = (this as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }

internal fun Map<String, Any?>.text(key: String): String = this[key]?.toString()?.takeUnless { it == "null" }.orEmpty()

