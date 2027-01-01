package dev.mome.nativeapp.ui.screens
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import dev.mome.nativeapp.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import dev.mome.nativeapp.Movie
import dev.mome.nativeapp.NativeProviderManager
import dev.mome.nativeapp.PlaybackProgress
import dev.mome.nativeapp.ProviderContentRef
import dev.mome.nativeapp.ProviderExtension
import dev.mome.nativeapp.ProviderFailover
import dev.mome.nativeapp.SavedPlaybackProgress
import dev.mome.nativeapp.Source
@Composable internal fun HomeScreen(
    movies: List<Movie>,
    onSelect: (Movie) -> Unit,
    onCollection: (String) -> Unit,
    continueWatching: (@Composable () -> Unit)? = null,
    dynamicHomeScreen: Boolean = true,
    onHeroArtwork: ((String) -> Unit)? = null,
    onScrollFraction: ((Float) -> Unit)? = null,
) {
    val heroSlides = remember(movies) {
        movies.take(8).map { movie ->
            MochyHeroSlide(
                id = movie.id,
                title = movie.title,
                subtitle = movie.year,
                imageUrl = movie.backdrop.ifBlank { movie.poster },
                badgeLabel = "Popular right now",
                thumbUrl = movie.poster.takeIf { it.isNotBlank() },
                imdbId = movie.id.takeIf { it.matches(Regex("tt[0-9]+")) },
                genres = movie.genres,
                onOpen = { onSelect(movie) },
            )
        }
    }
    val gachaSlides = remember(movies) {
        movies.map { movie ->
            MochyHeroSlide(
                id = movie.id,
                title = movie.title,
                subtitle = movie.year,
                imageUrl = movie.backdrop.ifBlank { movie.poster },
                badgeLabel = "Random pick",
                thumbUrl = movie.poster.takeIf { it.isNotBlank() },
                imdbId = movie.id.takeIf { it.matches(Regex("tt[0-9]+")) },
                genres = movie.genres,
                onOpen = { onSelect(movie) },
            )
        }
    }
    var activeHeroArt by remember { mutableStateOf("") }
    val heroImage = activeHeroArt.ifBlank { heroSlides.firstOrNull()?.imageUrl.orEmpty() }
    LaunchedEffect(heroImage) {
        if (heroImage.isNotBlank()) onHeroArtwork?.invoke(heroImage)
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val collapsePx = with(androidx.compose.ui.platform.LocalDensity.current) { mochyHeroHeight().toPx().coerceAtLeast(1f) * 0.88f }
    val heroScrollProgress = {
        if (listState.firstVisibleItemIndex > 0) 1f
        else (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
    }
    LaunchedEffect(listState, collapsePx) {
        snapshotFlow(heroScrollProgress).collect { onScrollFraction?.invoke(it) }
    }
    val defaultBg = MaterialTheme.colorScheme.background
    val palette = if (dynamicHomeScreen) {
        rememberSynopsisPalette(heroImage, defaultBg)
    } else {
        val defaultAccent = MomeOnSurface
        remember(defaultBg, defaultAccent) { SynopsisPalette(defaultBg, defaultAccent, 0.26f) }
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
            if (continueWatching != null) item(key = "continue-watching") { continueWatching() }
            if (movies.isNotEmpty()) item(key = "home-top10") {
                val topTenFallback = remember(movies) {
                    movies.take(10).map { movie ->
                        TopTenSpotlightItem(
                            id = "popular:${movie.id}",
                            title = movie.title,
                            posterUrl = movie.poster,
                            year = movie.year,
                            onOpen = { onSelect(movie) },
                        )
                    }
                }
                TopTenSpotlightRow(items = topTenFallback, palette = palette)
            }
            item { MovieRow("Popular right now", movies, onSelect, onCollection, palette, dynamicHomeScreen) }
            item { MovieRow("Discover", movies.reversed(), onSelect, onCollection, palette, dynamicHomeScreen) }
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

@Composable internal fun MovieRow(
    title: String,
    movies: List<Movie>,
    onSelect: (Movie) -> Unit,
    onCollection: (String) -> Unit,
    palette: SynopsisPalette? = null,
    dynamicBg: Boolean = false,
) {
    Column(Modifier.padding(top = 18.dp, bottom = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MomeOnSurface)
            Text(
                "See all",
                Modifier
                    .pressAction(tiltDeg = 4f, onClick = { onCollection(title) })
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(MomeButtonChipFill)
                    .chromeHairline(-1f, color = MomeButtonChipBorder)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                color = MomeButtonTint,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (movies.isEmpty()) Text("No matching titles", Modifier.padding(20.dp), color = MomeMuted)
        LazyRow(
            Modifier.springEdge(horizontal = true),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(movies, key = { it.id }) { movie ->
                PosterCard(movie.title, movie.poster) { onSelect(movie) }
            }
        }
    }
}

@Composable internal fun MovieDetails(
    movie: Movie,
    onBack: () -> Unit,
    isSaved: Boolean,
    onSave: () -> Unit,
    manager: NativeProviderManager,
    onProviderSelect: (ProviderContentRef) -> Unit,
    onStoryVisibilityChanged: (Boolean) -> Unit = {},
    activeProvider: ProviderExtension? = null,
) {
    val context = LocalContext.current
    val openPlayer = LocalProviderWatch.current
    var titleLogo by remember(movie.type, movie.id) { mutableStateOf<String?>(null) }
    var storyOpen by remember(movie.type, movie.id) { mutableStateOf(false) }
    var searchOpen by remember(movie.type, movie.id) { mutableStateOf(false) }
    var extendedDetails by remember(movie.type, movie.id) { mutableStateOf<ExtendedDetails?>(null) }
    var resolvedContent by remember(movie.type, movie.id, activeProvider?.value) {
        mutableStateOf<ProviderFailover.FallbackContent?>(null)
    }
    var resolvedEpisodes by remember(movie.type, movie.id, activeProvider?.value) {
        mutableStateOf<Map<String, List<Map<String, Any?>>>>(emptyMap())
    }
    var sourceLookupDone by remember(movie.type, movie.id, activeProvider?.value) { mutableStateOf(false) }
    var autoLaunchPending by remember(movie.type, movie.id) { mutableStateOf(false) }
    var downloadTarget by remember(movie.type, movie.id) { mutableStateOf<StreamTarget?>(null) }
    var downloadQualityFilter by remember(movie.type, movie.id) { mutableStateOf<String?>(null) }
    val progressStore = remember(context) { PlaybackProgress(context) }
    val allProgress by remember(progressStore) { progressStore.observeAllProgress() }
        .collectAsState(initial = remember(progressStore) { progressStore.allProgress() })

    val storyIdentity = remember(movie.type, movie.id) {
        TmdbStoryIdentity(
            tmdbId = movie.id.takeIf { it.all(Char::isDigit) }.orEmpty(),
            imdbId = movie.id.takeIf { it.matches(Regex("tt[0-9]+")) }.orEmpty(),
            type = movie.type,
        )
    }
    LaunchedEffect(storyOpen) { onStoryVisibilityChanged(storyOpen) }
    DisposableEffect(Unit) { onDispose { onStoryVisibilityChanged(false) } }

    // Pre-resolve active provider match in background so Play starts directly in 1 tap (no double-tap chooser)
    LaunchedEffect(movie.id, movie.title, movie.year, movie.type, activeProvider?.value) {
        sourceLookupDone = false
        try {
            val found = ProviderFailover.resolveContentForPreferredProvider(
                title = movie.title,
                year = movie.year,
                mediaType = movie.type,
                preferredProvider = activeProvider,
                imdbId = storyIdentity.imdbId.ifBlank { extendedDetails?.imdbId.orEmpty() },
                tmdbId = storyIdentity.tmdbId.ifBlank { extendedDetails?.tmdbId.orEmpty() },
                manager = manager,
            )
            resolvedContent = found
            if (found != null) {
                val foundGroups = found.metadata.rows("linkList").ifEmpty { found.metadata.rows("links") }
                val firstSeasonLink = foundGroups.firstOrNull { it.seasonLink().isNotBlank() }?.seasonLink().orEmpty()
                if (firstSeasonLink.isNotBlank()) {
                    val eps = runCatching { manager.getEpisodes(found.ref.provider, firstSeasonLink) }.getOrNull().orEmpty()
                    if (eps.isNotEmpty()) {
                        resolvedEpisodes = mapOf(firstSeasonLink to eps)
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Keep safe fallback
        } finally {
            sourceLookupDone = true
        }
    }

    val resolvedGroups = remember(resolvedContent) {
        resolvedContent?.metadata?.let { it.rows("linkList").ifEmpty { it.rows("links") } }.orEmpty()
    }
    val resolvedType = resolvedContent?.metadata?.text("type").orEmpty().ifBlank { movie.type }
    val seriesMode = remember(resolvedType, resolvedGroups) {
        isSeriesMetadata(resolvedType, resolvedGroups)
    }
    val moviePlan = remember(seriesMode, movie.title, resolvedGroups, resolvedEpisodes, resolvedType) {
        if (seriesMode || resolvedGroups.isEmpty()) null
        else buildCleanMoviePlan(movie.title, resolvedGroups) { idx, g ->
            g.playableTargets(idx, resolvedType, resolvedEpisodes)
        }
    }
    val seriesSeasons = remember(seriesMode, resolvedGroups, resolvedEpisodes, resolvedType) {
        if (!seriesMode || resolvedGroups.isEmpty()) emptyList()
        else buildCleanSeriesSeasons(resolvedGroups, resolvedEpisodes) { idx, g ->
            g.playableTargets(idx, resolvedType, resolvedEpisodes)
        }
    }
    val primaryTarget = remember(seriesMode, moviePlan, seriesSeasons, resolvedGroups, resolvedEpisodes, resolvedType) {
        if (seriesMode) {
            seriesSeasons.firstOrNull()?.episodes?.firstOrNull()
                ?: resolvedGroups.firstOrNull()?.playableTargets(0, resolvedType, resolvedEpisodes)?.firstOrNull()
        } else {
            moviePlan?.bestTarget
                ?: moviePlan?.downloadOptions?.firstOrNull()?.target
                ?: resolvedGroups.firstOrNull()?.playableTargets(0, resolvedType, resolvedEpisodes)?.firstOrNull()
        }
    }
    val heroDownloadTarget = remember(seriesMode, moviePlan, seriesSeasons) {
        if (seriesMode) {
            seriesSeasons.firstOrNull()?.episodes?.firstOrNull() ?: seriesSeasons.firstOrNull()?.zipPacks?.firstOrNull()?.target
        } else {
            moviePlan?.downloadOptions?.firstOrNull()?.let { it.target.copy(title = it.label) }
                ?: moviePlan?.zipPacks?.firstOrNull()?.let { it.target.copy(title = it.label) }
        }
    }

    val launchDirectPlayback: (StreamTarget) -> Unit = { target ->
        val currentContent = resolvedContent
        if (currentContent != null) {
            val ref = currentContent.ref
            val meta = currentContent.metadata
            val artwork = movie.poster.ifBlank { movie.backdrop }
            val playbackRef = if (artwork.isBlank() || ref.image.isNotBlank()) ref
            else ref.copy(post = ref.post + ("image" to artwork))
            openPlayer(
                ProviderWatchRequest(
                    item = playbackRef,
                    initial = target,
                    manager = manager,
                    groups = resolvedGroups,
                    loadedEpisodes = resolvedEpisodes,
                    type = meta.text("type").ifBlank { movie.type },
                    synopsis = meta.text("synopsis").ifBlank { movie.overview },
                    saved = isSaved,
                    save = onSave,
                    related = onProviderSelect,
                    imdbId = storyIdentity.imdbId.ifBlank { meta.text("imdbId") }.ifBlank { extendedDetails?.imdbId.orEmpty() },
                    tmdbId = storyIdentity.tmdbId.ifBlank { meta.text("tmdbId") }.ifBlank { extendedDetails?.tmdbId.orEmpty() },
                    logoUrl = titleLogo?.takeIf { it.isNotBlank() } ?: meta.text("logo").ifBlank { extendedDetails?.logoUrl.orEmpty() },
                    year = movie.year,
                ),
            )
        }
    }

    LaunchedEffect(primaryTarget, sourceLookupDone, autoLaunchPending) {
        if (!autoLaunchPending) return@LaunchedEffect
        val ready = primaryTarget
        if (ready != null && resolvedContent != null) {
            autoLaunchPending = false
            launchDirectPlayback(ready)
        } else if (sourceLookupDone) {
            autoLaunchPending = false
            searchOpen = true
        }
    }

    LaunchedEffect(resolvedContent?.ref?.provider?.value, primaryTarget?.link) {
        val ref = resolvedContent?.ref ?: return@LaunchedEffect
        val t = primaryTarget ?: return@LaunchedEffect
        if (t.directMedia == null && !isZipOrBatchPack(t.title, t.link)) {
            manager.prefetchStreams(ref.provider, t.link, t.type)
        }
    }

    downloadTarget?.let { target ->
        val ref = resolvedContent?.ref
        if (ref != null) {
            val playbackRef = if (ref.image.isNotBlank()) ref else ref.copy(post = ref.post + ("image" to movie.poster))
            EpisodeDownloadPicker(
                item = playbackRef,
                target = target,
                manager = manager,
                initialQualityFilter = downloadQualityFilter,
            ) {
                downloadTarget = null
                downloadQualityFilter = null
            }
        }
    }

    val details = remember(movie) {
        listOf(movie.year, movie.type.replaceFirstChar { it.uppercase() }) + movie.genres.take(3) +
            listOfNotNull(movie.rating.takeIf { it.isNotBlank() && it != "0.0" }?.let { "$it Rating" })
    }

    SynopsisPage(
        artwork = movie.backdrop.ifBlank { movie.poster },
        title = movie.title,
        onBack = onBack,
        fallbackArtwork = movie.poster,
        logo = titleLogo,
        imdbId = movie.id,
        details = details,
        onPlay = {
            val t = primaryTarget
            when {
                t != null && resolvedContent != null -> launchDirectPlayback(t)
                !sourceLookupDone -> autoLaunchPending = true
                else -> searchOpen = true
            }
        },
        playLabel = if (autoLaunchPending) "Starting playback…" else "Watch ${movie.title}",
        onDownload = heroDownloadTarget?.let { t ->
            {
                downloadQualityFilter = null
                downloadTarget = t
            }
        },
        secondaryAction = SynopsisAction(R.drawable.ic_explore, "Explore") { storyOpen = true },
        saved = isSaved,
        onSave = onSave,
        onExplore = { storyOpen = true },
    ) { palette ->
        item(key = "synopsis-about") {
            SynopsisExtendedDetails(
                title = movie.title,
                imdbId = movie.id,
                type = movie.type,
                year = movie.year,
                overview = movie.overview,
                palette = palette,
                onLogo = { titleLogo = it },
                onDetailsReady = { extendedDetails = it },
            )
        }
        item(key = "synopsis-providers") {
            val content = resolvedContent
            when {
                !seriesMode && content != null && moviePlan != null &&
                    (moviePlan.releases.isNotEmpty() || moviePlan.zipPacks.isNotEmpty()) -> {
                    val progressForMovieLink: (String) -> SavedPlaybackProgress? = { movieLink ->
                        allProgress["provider:${content.ref.provider.source.author}:${content.ref.provider.value}:$movieLink"]
                    }
                    MovyMovieWatchSection(
                        title = movie.title,
                        moviePlan = moviePlan,
                        backdropArtwork = movie.backdrop.ifBlank { movie.poster },
                        fallbackArtwork = movie.poster,
                        runtimeText = extendedDetails?.runtime.orEmpty(),
                        palette = palette,
                        progressForLink = progressForMovieLink,
                        onPlay = { target -> launchDirectPlayback(target) },
                        onDownloadRelease = { release, qFilter ->
                            downloadQualityFilter = qFilter
                            downloadTarget = release.target.copy(title = release.title)
                        },
                        onDownloadZip = { pack ->
                            downloadQualityFilter = pack.quality.takeIf { it != "ZIP" }
                            downloadTarget = pack.target.copy(title = pack.label)
                        },
                        onSelectedReleaseChanged = { selected ->
                            if (selected.directMedia == null && !isZipOrBatchPack(selected.title, selected.link)) {
                                manager.prefetchStreams(content.ref.provider, selected.link, selected.type)
                            }
                        },
                        modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
                    )
                }
                seriesMode && content != null -> {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Watch & Episodes · ${content.ref.provider.displayName.ifBlank { content.ref.provider.value }}",
                            color = MomeOnSurface,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.98f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (isMomeLightMode) Color.White else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.86f))
                                .chromeHairline(18f)
                                .clickable { onProviderSelect(content.ref) }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Open All Seasons & Episodes",
                                Modifier.weight(1f),
                                color = MomeOnSurface,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_right),
                                contentDescription = null,
                                tint = MomeMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                !sourceLookupDone -> {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Watch & Sources",
                            color = MomeOnSurface,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        )
                        SynopsisEpisodeSkeleton()
                    }
                }
                else -> {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(
                            "Watch & Sources",
                            Modifier.padding(bottom = 12.dp),
                            color = MomeOnSurface,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        )
                        StreamPicker(movie, manager, onProviderSelect, palette, activeProvider?.value)
                    }
                }
            }
        }
        item(key = "synopsis-gallery") {
            val epStills = remember(resolvedEpisodes) {
                resolvedEpisodes.values.flatten().mapNotNull { row ->
                    listOf("still", "image", "thumb", "thumbnail").firstNotNullOfOrNull { k ->
                        row[k]?.toString()?.takeIf { it.startsWith("http") }
                    }
                }.distinct().take(6)
            }
            MovieGallerySection(
                title = movie.title,
                type = movie.type,
                year = movie.year,
                imdbId = storyIdentity.imdbId.ifBlank { extendedDetails?.imdbId.orEmpty() },
                tmdbId = storyIdentity.tmdbId.ifBlank { extendedDetails?.tmdbId.orEmpty() },
                sourceUrl = resolvedContent?.ref?.link.orEmpty(),
                sourceProviderName = resolvedContent?.ref?.provider?.displayName
                    ?.ifBlank { resolvedContent?.ref?.provider?.value.orEmpty() }
                    .orEmpty(),
                providerMetadata = resolvedContent?.metadata,
                episodeStills = epStills,
                fallbackBackdrops = listOf(movie.backdrop, movie.poster).filter(String::isNotBlank),
                palette = palette,
            )
        }
    }

    if (searchOpen) {
        ProviderLookupDialog(
            title = movie.title,
            manager = manager,
            initialProviderValue = activeProvider?.value,
            onSelect = { item ->
                searchOpen = false
                onProviderSelect(item)
            },
            onDismiss = { searchOpen = false },
        )
    }
    if (storyOpen) TmdbStoryDialog(
        storyIdentity, movie.title, movie.overview, movie.backdrop.ifBlank { movie.poster },
    ) { storyOpen = false }
}
