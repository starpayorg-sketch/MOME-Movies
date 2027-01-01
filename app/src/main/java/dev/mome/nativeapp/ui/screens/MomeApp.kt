package dev.mome.nativeapp.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.mome.nativeapp.Movie
import dev.mome.nativeapp.ContinueWatchingEntry
import dev.mome.nativeapp.PlaybackProgress
import dev.mome.nativeapp.NativeProviderManager
import dev.mome.nativeapp.NativeProviderRepository
import dev.mome.nativeapp.ProviderRuntime
import dev.mome.nativeapp.ProviderContentRef
import dev.mome.nativeapp.ProviderWatchlistStore
import dev.mome.nativeapp.ResumeMedia
import dev.mome.nativeapp.Source
import dev.mome.nativeapp.fetchPopular
import java.io.File

internal val accent = Color.White
internal val ink = MomeBlack
private enum class Tab { Home, Search, Downloads, Watchlist, Settings }

private fun Tab.orderIndex(): Int = when (this) {
    Tab.Home -> 0
    Tab.Search -> 1
    Tab.Downloads -> 2
    Tab.Watchlist -> 3
    Tab.Settings -> 4
}

private sealed interface MomeScreenTarget {
    val tier: Int
    data class ProviderDetail(val ref: ProviderContentRef) : MomeScreenTarget { override val tier = 2 }
    data class TmdbDetail(val movie: Movie) : MomeScreenTarget { override val tier = 2 }
    data class CollectionGrid(val name: String) : MomeScreenTarget { override val tier = 1 }
    data class GenreFeed(val genre: Map<String, String>) : MomeScreenTarget { override val tier = 1 }
    data class MainTab(val tab: Tab) : MomeScreenTarget { override val tier = 0 }
}

@Composable
fun MomeApp() {
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("style", 0)
    val context = androidx.compose.ui.platform.LocalContext.current
    val providerRepository = remember(context) { NativeProviderRepository(context) }
    val providerRuntime = remember(context) { ProviderRuntime() }
    val providerManager = remember(context) { NativeProviderManager(context, providerRepository, providerRuntime) }
    val playbackProgress = remember(context) { PlaybackProgress(context) }
    val watchHistory by remember(playbackProgress) { playbackProgress.observe() }
        .collectAsState(initial = remember(playbackProgress) { playbackProgress.snapshot() })
    var resumeLocal by remember { mutableStateOf<ContinueWatchingEntry?>(null) }
    var resumeError by remember { mutableStateOf<String?>(null) }
    val watchlistStore = remember(context) { ProviderWatchlistStore(context) }
    var providerWatchlist by remember(watchlistStore) { mutableStateOf(watchlistStore.all()) }
    var providersReady by remember { mutableStateOf(false) }
    var providerLoadError by remember { mutableStateOf<String?>(null) }
    var providerInitAttempt by remember { mutableIntStateOf(0) }
    var selectedProviderContent by remember { mutableStateOf<ProviderContentRef?>(null) }
    var storyVisible by remember { mutableStateOf(false) }
    var providerRefresh by remember { mutableIntStateOf(0) }
    var activeProviderValue by rememberSaveable { mutableStateOf(prefs.getString("activeProvider", "airflix") ?: "airflix") }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var hideDownloads by remember { mutableStateOf(prefs.getBoolean("hideDownloadsTab", true)) }
    var providerManagerPage by rememberSaveable { mutableStateOf(false) }
    var labels by remember { mutableStateOf(prefs.getBoolean("labels", true)) }
    var amoled by remember { mutableStateOf(prefs.getBoolean("amoled", false)) }
    var lightMode by remember { mutableStateOf(prefs.getBoolean("lightMode", false)) }
    var useLinotee by remember { mutableStateOf(prefs.getBoolean("useLinoteeFont", false)) }
    var dynamicHomeScreen by remember { mutableStateOf(prefs.getBoolean("dynamicHomeScreen", true)) }
    var splashScreenEnabled by remember { mutableStateOf(prefs.getBoolean("splashScreenEnabled", true)) }
    var showSplash by rememberSaveable { mutableStateOf(splashScreenEnabled) }
    val toggleTheme = {
        val next = !lightMode
        lightMode = next
        isMomeLightMode = next
        prefs.edit().putBoolean("lightMode", next).apply()
    }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
            hideDownloads = p.getBoolean("hideDownloadsTab", true)
            useLinotee = p.getBoolean("useLinoteeFont", false)
            labels = p.getBoolean("labels", true)
            amoled = p.getBoolean("amoled", false)
            lightMode = p.getBoolean("lightMode", false)
            dynamicHomeScreen = p.getBoolean("dynamicHomeScreen", true)
            splashScreenEnabled = p.getBoolean("splashScreenEnabled", true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val screenStateHolder = rememberSaveableStateHolder()
    var selected by remember { mutableStateOf<Movie?>(null) }
    var movies by remember { mutableStateOf(emptyList<Movie>()) }
    val libraryPreferences = remember(context) { context.getSharedPreferences("native-watchlist", 0) }
    var saved by remember(libraryPreferences) {
        mutableStateOf(runCatching {
            org.json.JSONArray(libraryPreferences.getString("items", "[]"))
        }.getOrDefault(org.json.JSONArray()).let { stored ->
            (0 until stored.length()).mapNotNull { stored.optString(it).takeIf(String::isNotBlank) }.toSet()
        })
    }
    var query by rememberSaveable { mutableStateOf("") }
    var homeScrollProgress by remember { mutableFloatStateOf(0f) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedGenre by rememberSaveable { mutableStateOf<Map<String, String>?>(null) }
    val toggleProviderWatchlist: (ProviderContentRef) -> Unit = { item ->
        providerWatchlist = watchlistStore.toggle(item)
    }
    DisposableEffect(providerRuntime) {
        onDispose { providerRuntime.destroy() }
    }
    LaunchedEffect(providerManager, providerInitAttempt) {
        providerLoadError = null
        try {
            providerManager.initialize()
            providersReady = true
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            providerLoadError = failure.localizedMessage ?: "Provider system unavailable"
        }
    }
    LaunchedEffect(providersReady, providerRefresh) {
        if (providersReady) {
            val available = providerRepository.installedProviders()
            if (available.none { it.value == activeProviderValue }) {
                activeProviderValue = available.firstOrNull { it.value == "airflix" }?.value
                    ?: available.firstOrNull()?.value.orEmpty()
                prefs.edit().putString("activeProvider", activeProviderValue).apply()
            }
        }
    }
    LaunchedEffect(refresh, providersReady, providerLoadError, collection, tab) {
        val needPopular = collection != null || tab == Tab.Search || providerLoadError != null ||
            (providersReady && providerRepository.installedProviders().isEmpty())
        if (!needPopular || (movies.isNotEmpty() && refresh == 0)) {
            if (!needPopular) loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            movies = fetchPopular()
            if (movies.isEmpty()) error = "No titles found"
        } catch (failure: java.io.IOException) {
            error = failure.localizedMessage ?: "Catalog unavailable"
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            error = failure.localizedMessage ?: "Catalog unavailable"
        } finally {
            loading = false
        }
    }
    val back = { when {
        drawerOpen -> drawerOpen = false
        selectedProviderContent != null -> selectedProviderContent = null
        selected != null -> selected = null
        collection != null -> collection = null
        selectedGenre != null -> selectedGenre = null
        else -> tab = Tab.Home
    } }
    BackHandler(drawerOpen || selectedProviderContent != null || selected != null || collection != null || selectedGenre != null || tab != Tab.Home) { back() }
    val castState = rememberMomeCastState()
    MomeTheme(amoled = amoled, useLinotee = useLinotee, lightMode = lightMode) {
        Box(Modifier.fillMaxSize()) {
        WatchPlayerHost(castState = castState) {
        val openProviderPlayback = LocalProviderWatch.current
        val continueWatching: (@Composable () -> Unit)? = if (watchHistory.items.isEmpty()) null else {
            {
                ContinueWatchingShelf(
                    watchHistory.items,
                    onResume = { entry ->
                        when (val media = entry.media) {
                            is ResumeMedia.Provider -> {
                                val provider = providerRepository.installedProviders().firstOrNull {
                                    it.value == media.item.provider.value && it.source.author == media.item.provider.source.author && !it.disabled
                                }
                                if (provider == null) {
                                    resumeError = "Enable ${media.item.provider.displayName.ifBlank { media.item.provider.value }} in Provider Manager to resume this title."
                                } else {
                                    val item = media.item.copy(provider = provider)
                                    val directMedia = media.directType?.let { Source(media.episodeTitle, media.link, type = it) }
                                    val target = StreamTarget(media.episodeTitle, media.link, media.type, media.group, directMedia = directMedia)
                                    openProviderPlayback(
                                        ProviderWatchRequest(
                                            item, target, providerManager, emptyList(), emptyMap(), media.type, "",
                                            saved = providerWatchlist.any { it.provider.value == provider.value && it.link == item.link },
                                            save = { toggleProviderWatchlist(item) },
                                            related = { selectedProviderContent = it },
                                            restoreDetails = true,
                                        ),
                                    )
                                }
                            }
                            is ResumeMedia.Local -> {
                                val uri = Uri.parse(media.uri)
                                if (uri.scheme == "file" && uri.path?.let { File(it).isFile } != true) {
                                    resumeError = "The video file may have been moved or deleted."
                                } else {
                                    resumeLocal = entry
                                }
                            }
                        }
                    },
                    onRemove = { playbackProgress.remove(it.resumeKey) },
                )
            }
        }
        val localEntry = resumeLocal
        val localMedia = localEntry?.media as? ResumeMedia.Local
        if (localEntry != null && localMedia != null) {
            NativePlayerDialog(
                Source(localMedia.title, localMedia.uri, resumeKey = localEntry.resumeKey),
                onClose = { resumeLocal = null }, art = localMedia.artwork,
            )
        }
        resumeError?.let { message ->
            MomeAlert(
                onDismissRequest = { resumeError = null },
                title = { Text("Couldn’t resume playback") },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = { resumeError = null }) { Text("Close") } },
            )
        }
        val searchKeyboardVisible = tab == Tab.Search && WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val contentLayer = rememberGraphicsLayer()
        val drawerBackdropLayer = rememberGraphicsLayer()
        val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        var contentOrigin by remember { mutableStateOf(Offset.Zero) }
        var drawerBackdropOrigin by remember { mutableStateOf(Offset.Zero) }

        var heroArtwork by remember { mutableStateOf("") }
        val fallbackHeroArtwork = remember(movies) {
            movies.firstOrNull()?.let { it.backdrop.ifBlank { it.poster } }.orEmpty()
        }
        val effectiveArtwork = heroArtwork.ifBlank { fallbackHeroArtwork }
        val homePalette = if (dynamicHomeScreen) {
            rememberSynopsisPalette(effectiveArtwork, MaterialTheme.colorScheme.background)
        } else null

        val showBottomBar = selected == null && selectedProviderContent == null && !searchKeyboardVisible
        val showHomeHeader = tab == Tab.Home && selected == null && selectedProviderContent == null &&
            selectedGenre == null && collection == null
        val recordScaffold = if (supportsBlur && dynamicHomeScreen && drawerOpen) Modifier
            .onGloballyPositioned { drawerBackdropOrigin = it.positionInRoot() }
            .drawWithContent {
                drawerBackdropLayer.record { this@drawWithContent.drawContent() }
                drawLayer(drawerBackdropLayer)
            } else Modifier

        Scaffold(
            modifier = recordScaffold,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                AnimatedVisibility(
                    visible = showBottomBar,
                    enter = slideInVertically(tween(260, easing = MomeMotion.FastOutCubic)) { it / 2 } +
                        fadeIn(tween(220)),
                    exit = slideOutVertically(tween(180, easing = MomeMotion.FastOutCubic)) { it / 2 } +
                        fadeOut(tween(150)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MomeMiniCastBar(
                            castState = castState,
                            onExpand = { castState.controllerSheetOpen = true },
                        )
                        MomeNavigationBar(
                            selected = tab.name,
                            labels = labels,
                            hideDownloads = hideDownloads,
                            dynamicHomeScreen = dynamicHomeScreen,
                            backdrop = contentLayer.takeIf { supportsBlur && dynamicHomeScreen },
                            origin = contentOrigin,
                            palette = homePalette,
                            onSelect = { destination ->
                                selectedGenre = null
                                collection = null
                                providerManagerPage = false
                                tab = Tab.valueOf(destination)
                            },
                        )
                    }
                }
            },
        ) { padding ->
            val recordContent = if (supportsBlur && dynamicHomeScreen && (showBottomBar || showHomeHeader)) Modifier
                .onGloballyPositioned { contentOrigin = it.positionInRoot() }
                .drawWithContent {
                    contentLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(contentLayer)
                } else Modifier

            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = if (dynamicHomeScreen) 0.dp else padding.calculateBottomPadding()),
            ) {
            Box(Modifier.fillMaxSize().then(recordContent)) {
            val movie = selected
            val providerDetail = selectedProviderContent
            val genreDetail = selectedGenre
            val collectionName = collection
            val currentTarget: MomeScreenTarget = when {
                providerDetail != null -> MomeScreenTarget.ProviderDetail(providerDetail)
                movie != null -> MomeScreenTarget.TmdbDetail(movie)
                collectionName != null -> MomeScreenTarget.CollectionGrid(collectionName)
                genreDetail != null -> MomeScreenTarget.GenreFeed(genreDetail)
                else -> MomeScreenTarget.MainTab(tab)
            }
            AnimatedContent(
                targetState = currentTarget,
                contentKey = { target ->
                    when (target) {
                        is MomeScreenTarget.ProviderDetail -> "detail-provider:${target.ref.provider.value}:${target.ref.link}"
                        is MomeScreenTarget.TmdbDetail -> "detail-movie:${target.movie.type}:${target.movie.id}"
                        is MomeScreenTarget.CollectionGrid -> "sub-collection:${target.name}"
                        is MomeScreenTarget.GenreFeed -> "sub-genre:${target.genre["provider"]}:${target.genre["filter"]}"
                        is MomeScreenTarget.MainTab -> "tab:${target.tab.name}"
                    }
                },
                transitionSpec = {
                    val targetTier = targetState.tier
                    val initialTier = initialState.tier
                    val sharedHeroTransition = targetTier > initialTier &&
                        (targetState is MomeScreenTarget.TmdbDetail || targetState is MomeScreenTarget.ProviderDetail) &&
                        MomePosterLaunchRegistry.hasFresh()
                    when {
                        sharedHeroTransition -> {
                            fadeIn(tween(110, easing = MomeMotion.FastOutCubic))
                                .togetherWith(
                                    scaleOut(targetScale = 0.96f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                                        fadeOut(tween(260, easing = MomeMotion.FastOutCubic)),
                                )
                        }
                        targetTier > initialTier -> {
                            (slideInVertically(tween(340, easing = MomeMotion.FastOutCubic)) { it / 7 } +
                                scaleIn(initialScale = 0.88f, animationSpec = tween(340, easing = MomeMotion.FastOutCubic)) +
                                fadeIn(tween(240, easing = MomeMotion.FastOutCubic)))
                                .togetherWith(
                                    scaleOut(targetScale = 0.92f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                                        fadeOut(tween(200)),
                                )
                        }
                        targetTier < initialTier -> {
                            (scaleIn(initialScale = 0.92f, animationSpec = tween(320, easing = MomeMotion.FastOutCubic)) +
                                fadeIn(tween(240, easing = MomeMotion.FastOutCubic)))
                                .togetherWith(
                                    slideOutVertically(tween(300, easing = MomeMotion.FastOutCubic)) { it / 6 } +
                                        scaleOut(targetScale = 0.88f, animationSpec = tween(300, easing = MomeMotion.FastOutCubic)) +
                                        fadeOut(tween(210)),
                                )
                        }
                        targetState is MomeScreenTarget.MainTab && initialState is MomeScreenTarget.MainTab -> {
                            val nextTab = (targetState as MomeScreenTarget.MainTab).tab
                            val prevTab = (initialState as MomeScreenTarget.MainTab).tab
                            val forward = nextTab.orderIndex() >= prevTab.orderIndex()
                            val dir = if (forward) 1 else -1
                            (slideInHorizontally(tween(280, easing = MomeMotion.FastOutCubic)) { (it / 6) * dir } +
                                scaleIn(initialScale = 0.96f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                                fadeIn(tween(230, easing = MomeMotion.FastOutCubic)))
                                .togetherWith(
                                    slideOutHorizontally(tween(240, easing = MomeMotion.FastOutCubic)) { -(it / 8) * dir } +
                                        scaleOut(targetScale = 0.96f, animationSpec = tween(220, easing = MomeMotion.FastOutCubic)) +
                                        fadeOut(tween(180)),
                                )
                        }
                        else -> {
                            (scaleIn(initialScale = 0.96f, animationSpec = tween(240, easing = MomeMotion.FastOutCubic)) +
                                fadeIn(tween(220, easing = MomeMotion.FastOutCubic)))
                                .togetherWith(
                                    scaleOut(targetScale = 0.96f, animationSpec = tween(180, easing = MomeMotion.FastOutCubic)) +
                                        fadeOut(tween(160)),
                                )
                        }
                    }
                },
                label = "momeScreenTransition",
            ) { target ->
                val activeProvider = providerRepository.installedProviders().firstOrNull {
                    it.value == activeProviderValue && !it.disabled
                } ?: providerRepository.installedProviders().firstOrNull { !it.disabled }
                when {
                    target is MomeScreenTarget.ProviderDetail -> ProviderContentScreen(
                        item = target.ref,
                        manager = providerManager,
                        isSaved = providerWatchlist.any { it.provider.value == target.ref.provider.value && it.link == target.ref.link },
                        onToggleSaved = { toggleProviderWatchlist(target.ref) },
                        onBack = { selectedProviderContent = null },
                        onRelated = { selectedProviderContent = it },
                        onStoryVisibilityChanged = { storyVisible = it },
                    )
                    target is MomeScreenTarget.TmdbDetail -> MovieDetails(
                        movie = target.movie,
                        onBack = back,
                        isSaved = target.movie.id in saved,
                        onSave = {
                            saved = if (target.movie.id in saved) saved - target.movie.id else saved + target.movie.id
                            val savedIds = org.json.JSONArray().apply { saved.forEach(::put) }
                            libraryPreferences.edit().putString("items", savedIds.toString()).apply()
                        },
                        manager = providerManager,
                        onProviderSelect = { selectedProviderContent = it },
                        onStoryVisibilityChanged = { storyVisible = it },
                        activeProvider = activeProvider,
                    )
                    target is MomeScreenTarget.CollectionGrid -> MochySwipeDismissContainer(onDismiss = back) {
                        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                            PageHeader(target.name, back)
                            MovieGrid(if (target.name == "Discover") movies.reversed() else movies) { selected = it }
                        }
                    }
                    target is MomeScreenTarget.GenreFeed -> MochySwipeDismissContainer(onDismiss = back) {
                        screenStateHolder.SaveableStateProvider("provider-catalog-${target.genre["provider"]}:${target.genre["filter"]}") {
                            ProviderGenreScreen(providerManager, target.genre, onBack = back, onSelect = { selectedProviderContent = it })
                        }
                    }
                    target is MomeScreenTarget.MainTab && target.tab == Tab.Downloads -> NativeDownloadsScreen()
                    target is MomeScreenTarget.MainTab && target.tab == Tab.Settings -> NativeSettings(
                        providerManager,
                        showContinueWatching = watchHistory.enabled,
                        setContinueWatching = playbackProgress::setEnabled,
                        refresh = { refresh++; providerRefresh++; tab = Tab.Home },
                        openProviderManager = providerManagerPage,
                    )
                    target is MomeScreenTarget.MainTab && target.tab == Tab.Watchlist -> WatchlistScreen(
                        movies.filter { it.id in saved },
                        providerWatchlist,
                        onMovie = { selected = it },
                        onProvider = { selectedProviderContent = it },
                    )
                    target is MomeScreenTarget.MainTab && target.tab == Tab.Search -> screenStateHolder.SaveableStateProvider("title-search-$activeProviderValue") {
                        SearchScreen(
                            query = query,
                            onQuery = { query = it },
                            manager = providerManager,
                            popularMovies = movies,
                            onSelectMovie = { selected = it },
                            onProviderSelect = { selectedProviderContent = it },
                            onOpenSettings = {
                                providerManagerPage = false
                                tab = Tab.Settings
                            },
                            activeProvider = activeProvider,
                        )
                    }
                    providersReady -> screenStateHolder.SaveableStateProvider("provider-home-$activeProviderValue") {
                        ProviderHomeScreen(
                            providerManager,
                            providerRepository.installedProviders().firstOrNull { it.value == activeProviderValue },
                            providerRefresh,
                            onSelect = { selectedProviderContent = it },
                            onSelectGenre = { collection = null; selectedGenre = it },
                            onOpenSettings = { tab = Tab.Settings },
                            continueWatching = continueWatching,
                            dynamicHomeScreen = dynamicHomeScreen,
                            onHeroArtwork = { heroArtwork = it },
                            onScrollFraction = { homeScrollProgress = it },
                            onOpenTmdb = { selected = it },
                            onFallbackProvider = { fallback ->
                                activeProviderValue = fallback.value
                                prefs.edit().putString("activeProvider", fallback.value).apply()
                            },
                        )
                    }
                    providerLoadError == null || (loading && movies.isEmpty()) -> ProviderHomeLoadingSkeleton()
                    movies.isNotEmpty() -> HomeScreen(
                        movies,
                        onSelect = { selected = it },
                        onCollection = { collection = it },
                        continueWatching = continueWatching,
                        dynamicHomeScreen = dynamicHomeScreen,
                        onHeroArtwork = { heroArtwork = it },
                        onScrollFraction = { homeScrollProgress = it },
                    )
                    else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(providerLoadError ?: error.orEmpty())
                            Button(onClick = {
                                providerInitAttempt++
                                refresh++
                            }) { Text("Retry providers") }
                        }
                    }
                }
            }
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { providerRuntime.createWebView(it) },
                modifier = Modifier.size(1.dp).alpha(0f),
                update = {},
            )
            if (!showSplash) ProviderChallengeDialog(providerRuntime)
            }
            if (tab == Tab.Home && selected == null && selectedProviderContent == null &&
                selectedGenre == null && collection == null) {
                HomeActions(
                    openMenu = { drawerOpen = true },
                    openSearch = { tab = Tab.Search },
                    openCast = { castState.controllerSheetOpen = true },
                    isCasting = castState.isConnected,
                    scrollFraction = { homeScrollProgress },
                    backdrop = contentLayer.takeIf { supportsBlur && dynamicHomeScreen },
                    origin = contentOrigin,
                    palette = homePalette,
                )
            }
            if (storyVisible) {
                Box(
                    Modifier.align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
                        .background(Color.Black),
                )
            }
        } }
        ProviderDrawerPanel(
            visible = drawerOpen,
            providers = providerRepository.installedProviders(),
            selectedProvider = activeProviderValue,
            dynamicHomeScreen = dynamicHomeScreen,
            amoled = amoled,
            lightMode = lightMode,
            backdrop = drawerBackdropLayer.takeIf { supportsBlur && dynamicHomeScreen },
            origin = drawerBackdropOrigin,
            palette = homePalette,
            onClose = { drawerOpen = false },
            onSelectProvider = { provider ->
                activeProviderValue = provider.value
                prefs.edit().putString("activeProvider", provider.value).apply()
                drawerOpen = false
                providerRefresh++
            },
            onToggleTheme = toggleTheme,
            onOpenCast = { drawerOpen = false; castState.controllerSheetOpen = true },
            onSelectDownloads = { drawerOpen = false; tab = Tab.Downloads },
            onSelectSettings = { drawerOpen = false; providerManagerPage = false; tab = Tab.Settings },
            onManageProviders = { drawerOpen = false; tab = Tab.Settings; providerManagerPage = true },
        )
    }
    if (showSplash) {
        MomeSplashScreen(
            onSplashFinished = { showSplash = false },
            modifier = Modifier.fillMaxSize(),
        )
    }
    }
    }
}
