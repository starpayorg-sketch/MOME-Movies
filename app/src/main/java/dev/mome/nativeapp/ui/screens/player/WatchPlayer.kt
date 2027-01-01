package dev.mome.nativeapp.ui.screens

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import dev.mome.nativeapp.*
import dev.mome.nativeapp.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SOURCE_STALL_TIMEOUT_MS = 11_000L
private const val HEADLESS_REVEAL_DELAY_MS = 5_500L
private const val EMBED_LOAD_STALL_TIMEOUT_MS = 16_000L

// Render on the activity window so video, system bars and PiP share one surface.
private typealias PlayerLayer = @Composable () -> Unit

private val LocalPlayerLayer =
    staticCompositionLocalOf<MutableState<PlayerLayer?>> { error("Missing player host") }

internal val LocalProviderWatch =
    staticCompositionLocalOf<(ProviderWatchRequest) -> Unit> { error("Missing player host") }

@Composable
internal fun WatchPlayerHost(
    castState: MomeCastState = rememberMomeCastState(),
    content: @Composable () -> Unit,
) {
    val overlay = remember { mutableStateOf<PlayerLayer?>(null) }
    var request by remember { mutableStateOf<ProviderWatchRequest?>(null) }
    CompositionLocalProvider(
        LocalPlayerLayer provides overlay,
        LocalProviderWatch provides { request = it },
        LocalMomeCastState provides castState,
    ) {
        Box(Modifier.fillMaxSize()) {
            content()
            AnimatedContent(
                targetState = overlay.value,
                transitionSpec = {
                    val portalActive = targetState != null && initialState == null && MomePlayPortalRegistry.hasFresh()
                    when {
                        portalActive -> {
                            fadeIn(tween(150, easing = MomeMotion.FastOutCubic))
                                .togetherWith(fadeOut(tween(110)))
                        }
                        targetState != null && initialState == null -> {
                            (slideInVertically(tween(340, easing = MomeMotion.FastOutCubic)) { it / 3 } +
                                scaleIn(initialScale = 0.92f, animationSpec = tween(340, easing = MomeMotion.FastOutCubic)) +
                                fadeIn(tween(240)))
                                .togetherWith(fadeOut(tween(80)))
                        }
                        targetState == null && initialState != null -> {
                            fadeIn(tween(80)) togetherWith (
                                slideOutVertically(tween(280, easing = MomeMotion.FastOutCubic)) { it / 2 } +
                                    scaleOut(targetScale = 0.92f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                                    fadeOut(tween(200))
                                )
                        }
                        else -> fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    }
                },
                label = "nativeOverlayPlayerAnim",
            ) { activeOverlay ->
                activeOverlay?.invoke()
            }
            AnimatedContent(
                targetState = request,
                contentKey = { it },
                transitionSpec = {
                    val portalActive = targetState != null && initialState == null && MomePlayPortalRegistry.hasFresh()
                    when {
                        portalActive -> {
                            fadeIn(tween(140, easing = MomeMotion.FastOutCubic))
                                .togetherWith(fadeOut(tween(110)))
                        }
                        targetState != null && initialState == null -> {
                            (slideInVertically(tween(340, easing = MomeMotion.FastOutCubic)) { it / 3 } +
                                scaleIn(initialScale = 0.92f, animationSpec = tween(340, easing = MomeMotion.FastOutCubic)) +
                                fadeIn(tween(240)))
                                .togetherWith(fadeOut(tween(80)))
                        }
                        targetState == null && initialState != null -> {
                            fadeIn(tween(80)) togetherWith (
                                slideOutVertically(tween(280, easing = MomeMotion.FastOutCubic)) { it / 2 } +
                                    scaleOut(targetScale = 0.92f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                                    fadeOut(tween(200))
                                )
                        }
                        else -> fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    }
                },
                label = "providerWatchSheetAnim",
            ) { active ->
                if (active != null) {
                    ProviderWatchScreen(active) { request = null }
                }
            }
            if (castState.controllerSheetOpen) {
                MomeCastControllerSheet(
                    castState = castState,
                    onClose = { castState.controllerSheetOpen = false },
                )
            }
        }
    }
}

internal val Source.isTorrent: Boolean
    get() =
        Uri.parse(url).let {
            it.scheme.equals("magnet", true) || it.path.orEmpty().endsWith(".torrent", true)
        }

@Composable
internal fun NativePlayerDialog(
    source: Source,
    onClose: () -> Unit,
    onSourceChange: (Source) -> Unit = {},
    streamStatus: String = "",
    resolving: Boolean = false,
    onRetry: (() -> Unit)? = null,
    title: String = source.mediaTitle,
    providerName: String = "",
    art: String = "",
    synopsis: String = "",
    isSaved: Boolean = false,
    onSave: (() -> Unit)? = null,
    choices: List<StreamTarget> = emptyList(),
    current: StreamTarget? = null,
    onSelect: (StreamTarget) -> Unit = {},
    loadRelated: (suspend () -> List<ProviderContentRef>)? = null,
    onRelated: (ProviderContentRef) -> Unit = {},
) {
    val layer = LocalPlayerLayer.current
    val content: PlayerLayer = {
        WatchScreen(
            source,
            onClose,
            onSourceChange,
            streamStatus,
            resolving,
            onRetry,
            title,
            providerName,
            art,
            synopsis,
            isSaved,
            onSave,
            choices,
            current,
            onSelect,
            loadRelated,
            onRelated,
            resumeMedia = if (Uri.parse(source.url).scheme in setOf("file", "content")) {
                dev.mome.nativeapp.ResumeMedia.Local(title, art, source.url)
            } else null,
        )
    }
    val latest = rememberUpdatedState(content)
    DisposableEffect(layer) {
        val draw: PlayerLayer = { latest.value() }
        layer.value = draw
        onDispose { if (layer.value === draw) layer.value = null }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun WatchScreen(
    source: Source,
    close: () -> Unit,
    changeSource: (Source) -> Unit,
    status: String,
    resolving: Boolean,
    retryExtraction: (() -> Unit)?,
    title: String,
    provider: String,
    art: String,
    synopsis: String,
    saved: Boolean,
    onSave: (() -> Unit)?,
    choices: List<StreamTarget>,
    current: StreamTarget?,
    select: (StreamTarget) -> Unit,
    loadRelated: (suspend () -> List<ProviderContentRef>)?,
    onRelated: (ProviderContentRef) -> Unit,
    onExhausted: (suspend () -> Source?)? = null,
    resumeMedia: dev.mome.nativeapp.ResumeMedia? = null,
    tmdbId: String = "",
    imdbId: String = "",
    logoUrl: String = "",
    loadProgress: Float = 0f,
    seasonNum: Int? = null,
    episodeNum: Int? = null,
) {
    val activity = LocalActivity.current as ComponentActivity
    val window = activity.window
    val view = LocalView.current
    val prefs = remember { activity.getSharedPreferences("player-preferences", 0) }
    val progress = remember { PlaybackProgress(activity) }
    var fullscreen by remember { mutableStateOf(false) }
    var pip by remember {
        mutableStateOf(Build.VERSION.SDK_INT >= 26 && activity.isInPictureInPictureMode)
    }
    val motionScope = rememberCoroutineScope()
    val motion = remember { WatchMotion(motionScope) }
    val portraitStage = motion.settled == -1
    var tucked by remember { mutableIntStateOf(0) }
    var ambient by remember(source.resumeKey) { mutableStateOf<ImageBitmap?>(null) }
    val mini = motion.settled == 1
    var speed by remember { mutableFloatStateOf(prefs.getFloat("defaultSpeed", 1f)) }
    var resize by remember {
        mutableIntStateOf(prefs.getInt("resizeMode", AspectRatioFrameLayout.RESIZE_MODE_FIT))
    }
    var audioBoostGainMb by remember { mutableIntStateOf(prefs.getInt("audioBoostGainMb", 0)) }
    var seekStepSec by remember { mutableIntStateOf(prefs.getInt("seekStepSec", 10)) }
    // Default language always begins on Hindi automatically when opening each title
    var preferredAudioLang by remember(source.resumeKey) { mutableStateOf(DEFAULT_AUDIO_LANGUAGE) }
    var webAudioTracks by remember(source.resumeKey) { mutableStateOf<List<WebAudioTrackOption>>(emptyList()) }
    var webAudioCommand by remember(source.resumeKey) { mutableStateOf<Pair<Long, WebAudioTrackOption>?>(null) }
    var captionSize by remember { mutableFloatStateOf(prefs.getFloat("captionSize", 16f)) }
    var captionOpacity by remember { mutableFloatStateOf(prefs.getFloat("captionOpacity", 1f)) }
    var captionBottomPadding by remember { mutableFloatStateOf(prefs.getFloat("captionBottomPadding", 10f)) }
    var subtitleOffsetMs by remember(source.resumeKey) { mutableLongStateOf(0L) }
    var showStats by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var audioOnly by remember { mutableStateOf(false) }
    var repeat by remember { mutableStateOf(false) }
    var autoplay by remember { mutableStateOf(prefs.getBoolean("autoNext", true)) }
    var sleepUntil by remember { mutableLongStateOf(0L) }
    var menu by remember(source.resumeKey) { mutableStateOf<WatchMenu?>(null) }
    var showCastSheet by remember(source.resumeKey) { mutableStateOf(false) }
    var controlsLocked by remember(source.resumeKey, fullscreen) { mutableStateOf(false) }
    var engine by remember { mutableStateOf<Player?>(null) }
    var attempt by remember(source.resumeKey) { mutableIntStateOf(0) }
    var pendingSeek by
        remember(source.resumeKey) {
            mutableLongStateOf(progress.get(source.resumeKey)?.positionMs ?: 0L)
        }
    var boost by remember { mutableStateOf(false) }
    var buffering by remember(source, attempt) { mutableStateOf(true) }
    var failure by remember(source, attempt) { mutableStateOf("") }
    var exhausting by remember(source.resumeKey, attempt) { mutableStateOf(false) }
    var exhaustionStatus by remember(source.resumeKey, attempt) { mutableStateOf("") }
    var exhaustionHops by remember(source.resumeKey, attempt) { mutableIntStateOf(0) }
    val tried =
        remember(source.resumeKey, attempt) { mutableSetOf<Pair<String, Map<String, String>>>() }
    var prepared by
        remember(source, attempt) { mutableStateOf(if (source.isTorrent) null else source) }
    var sniffRejectedKeys by remember { mutableStateOf(emptySet<Pair<String, Map<String, String>>>()) }
    var revealedEmbedUrls by remember(source.resumeKey, attempt) { mutableStateOf(emptySet<String>()) }
    var sniffedStream by
        remember(source.url, source.headers, attempt) { mutableStateOf<Source?>(null) }
    var fetchedSkipSegments by remember(tmdbId, seasonNum, episodeNum) { mutableStateOf<List<SkipSegment>>(emptyList()) }
    var extractedSkipSegments by remember(source.resumeKey) { mutableStateOf<List<SkipSegment>>(emptyList()) }
    LaunchedEffect(tmdbId, seasonNum, episodeNum) {
        if (tmdbId.isBlank()) return@LaunchedEffect
        fetchedSkipSegments = SkipAndSubtitleHelper.fetchIntroSkipSegments(
            tmdbId = tmdbId,
            mediaType = if (seasonNum != null) "tv" else "movie",
            season = seasonNum,
            episode = episodeNum,
        )
    }
    val activeMedia = sniffedStream ?: prepared
    val currentIndex = choices.indexOfFirst { it.link == current?.link }
    val next = if (currentIndex >= 0) choices.getOrNull(currentIndex + 1) else null
    val previous = choices.getOrNull(currentIndex - 1)
    fun switchTo(other: Source, nextAlternatives: List<Source> = source.alternatives) {
        engine?.currentPosition?.takeIf { it > 0 }?.let { pendingSeek = it }
        sniffedStream = null
        menu = null
        failure = ""
        exhausting = false
        exhaustionStatus = ""
        changeSource(
            other.copy(
                resumeKey = source.resumeKey,
                mediaTitle = source.mediaTitle,
                alternatives = nextAlternatives,
            )
        )
    }
    fun failed(message: String) {
        if (exhausting) return
        if (sniffedStream != null) {
            sniffRejectedKeys = sniffRejectedKeys + (source.url to source.headers)
            sniffedStream = null
            engine?.pause()
            failure = ""
            buffering = true
            return
        }
        if (!tried.add(source.url to source.headers)) return
        val fallback = source.alternatives.firstOrNull { (it.url to it.headers) !in tried }
        android.util.Log.i(
            "MomePlayback",
            "Source failed ($message), tried ${tried.size} of ${source.alternatives.size}; fallback available: ${fallback != null}",
        )
        if (fallback != null) {
            switchTo(fallback)
            return
        }
        val recover = onExhausted
        if (recover != null && exhaustionHops < 4) {
            exhaustionHops++
            exhausting = true
            failure = ""
            exhaustionStatus = "Server failed — finding backup stream…"
            engine?.pause()
            motionScope.launch {
                val recovered = try {
                    recover()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
                val fresh = recovered?.takeIf { it.url.isNotBlank() && (it.url to it.headers) !in tried }
                    ?: recovered?.alternatives?.firstOrNull { it.url.isNotBlank() && (it.url to it.headers) !in tried }
                if (fresh != null && recovered != null) {
                    val pool = (listOf(fresh) + recovered.alternatives).distinctBy { it.url to it.headers }
                    switchTo(fresh, pool)
                } else {
                    exhausting = false
                    exhaustionStatus = ""
                    failure = message
                    buffering = false
                }
            }
        } else {
            engine?.pause()
            failure = message
            buffering = false
        }
    }
    val failLatest by rememberUpdatedState<(String) -> Unit> { message -> failed(message) }
    LaunchedEffect(activeMedia?.url, activeMedia?.headers, buffering, exhausting, failure, attempt, revealedEmbedUrls) {
        val currentPrepared = activeMedia ?: return@LaunchedEffect
        if (!currentPrepared.type.equals("embed", ignoreCase = true) || !buffering || exhausting || failure.isNotEmpty()) {
            return@LaunchedEffect
        }
        if (currentPrepared.isHeadlessHiddenEmbed() && currentPrepared.url !in revealedEmbedUrls) {
            // Brief headless extraction window for 7Movies/mirrors; if native sniff fails, fit and run original player visibly
            delay(HEADLESS_REVEAL_DELAY_MS)
            revealedEmbedUrls = revealedEmbedUrls + currentPrepared.url
            buffering = false
        } else {
            delay(EMBED_LOAD_STALL_TIMEOUT_MS)
            failLatest("Stream server timed out")
        }
    }
    LaunchedEffect(source, attempt) {
        if (!source.isTorrent) return@LaunchedEffect
        val torrents = NativeTorrentManager(activity)
        try {
            val stream = torrents.open(source.url, source.mediaTitle, metadataTimeoutSeconds = SOURCE_STALL_TIMEOUT_MS / 1000)
            try {
                prepared = source.copy(url = stream.url, torrentHash = stream.infoHash)
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { torrents.remove(stream.infoHash) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failLatest(e.localizedMessage ?: "Torrent unavailable")
        }
    }
    val nextAtEnd by rememberUpdatedState<() -> Unit> { if (autoplay && next != null) select(next) }
    DisposableEffect(engine) {
        val listener =
            object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) nextAtEnd()
                }
            }
        engine?.addListener(listener)
        val attached = engine
        onDispose { attached?.removeListener(listener) }
    }
    LaunchedEffect(engine, muted, audioOnly, repeat) {
        engine?.apply {
            volume = if (muted) 0f else 1f
            repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            trackSelectionParameters =
                trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
                    .build()
        }
    }
    DisposableEffect(activity, engine) {
        val attached = engine
        val observer = LifecycleEventObserver { _, event ->
            if (
                event == Lifecycle.Event.ON_STOP &&
                    !(Build.VERSION.SDK_INT >= 26 && activity.isInPictureInPictureMode)
            ) {
                attached?.pause()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(sleepUntil) {
        if (sleepUntil > 0) {
            delay((sleepUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            engine?.pause()
            sleepUntil = 0
        }
    }
    DisposableEffect(activity) {
        val listener =
            Consumer<PictureInPictureModeChangedInfo> { pip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    if (fullscreen || portraitStage) {
        DisposableEffect(activity, view, fullscreen, portraitStage) {
            activity.requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val bars = WindowCompat.getInsetsController(window, view)
            val previousBehavior = bars.systemBarsBehavior
            val previousCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) window.attributes.layoutInDisplayCutoutMode else 0
            bars.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            onDispose {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                bars.systemBarsBehavior = previousBehavior
                bars.show(WindowInsetsCompat.Type.systemBars())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = previousCutoutMode
                    }
                }
            }
        }
    }
    var playing by remember { mutableStateOf(false) }
    var bufferProgress by remember(source.resumeKey, attempt) { mutableFloatStateOf(0.76f) }
    val activeEmbedForProgress = activeMedia?.type.equals("embed", ignoreCase = true)
    LaunchedEffect(source.resumeKey, resolving, buffering, exhausting, playing, activeEmbedForProgress, activeMedia?.url) {
        if (playing) {
            bufferProgress = 1f
            return@LaunchedEffect
        }
        if (resolving) {
            bufferProgress = 0.74f
            return@LaunchedEffect
        }
        if (buffering || exhausting) {
            var frac = maxOf(loadProgress, 0.76f).coerceAtMost(0.95f)
            bufferProgress = frac
            while (frac < 0.95f) {
                delay(280L)
                frac = (frac + if (activeEmbedForProgress) 0.025f else 0.035f).coerceAtMost(0.95f)
                bufferProgress = frac
            }
        }
    }
    val combinedLoadProgress = remember(resolving, exhausting, buffering, loadProgress, bufferProgress, playing) {
        when {
            playing -> 1f
            resolving -> loadProgress.coerceIn(0.08f, 0.74f)
            else -> maxOf(loadProgress, bufferProgress).coerceIn(0.10f, 0.98f)
        }
    }
    DisposableEffect(playing, view) {
        val old = view.keepScreenOn
        if (playing && prefs.getBoolean("keepScreenOn", true)) view.keepScreenOn = true
        onDispose { view.keepScreenOn = old }
    }
    val stageOnly = fullscreen || portraitStage || pip
    val miniMode = (mini || motion.position > 0.5f) && !stageOnly
    fun back() {
        when {
            menu != null -> menu = null
            fullscreen -> fullscreen = false
            portraitStage -> motion.settle(0)
            !miniMode -> motion.settle(1)
            else -> close()
        }
    }
    BackHandler(!pip && !miniMode) { back() }
    var related by remember(title, provider) { mutableStateOf(emptyList<ProviderContentRef>()) }
    var loadingRelated by remember { mutableStateOf(false) }
    val loader by rememberUpdatedState(loadRelated)
    LaunchedEffect(title, provider, loadRelated != null, source.url.isNotBlank(), resolving) {
        val fetch = loader ?: return@LaunchedEffect
        if (resolving || source.url.isBlank() || related.isNotEmpty()) return@LaunchedEffect
        loadingRelated = true
        try {
            related = fetch()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            related = emptyList()
        } finally {
            loadingRelated = false
        }
    }
    var ratio by remember(source.resumeKey) { mutableFloatStateOf(16f / 9f) }
    var time by remember(source.resumeKey) { mutableLongStateOf(0) }
    var length by remember(source.resumeKey) { mutableLongStateOf(0) }
    var buffered by remember(source.resumeKey) { mutableLongStateOf(0) }
    LaunchedEffect(engine, source.resumeKey, resumeMedia) {
        val active = engine ?: return@LaunchedEffect
        var lastSave = SystemClock.elapsedRealtime()
        var lastAdvance = lastSave
        var lastPosition = active.currentPosition
        while (true) {
            time = active.currentPosition.coerceAtLeast(0)
            val now = SystemClock.elapsedRealtime()
            val waitingForPlayback = active.playWhenReady &&
                active.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                (active.playbackState == Player.STATE_BUFFERING || active.playbackState == Player.STATE_READY)
            if (!waitingForPlayback || time != lastPosition) {
                lastAdvance = now
            } else if (now - lastAdvance >= SOURCE_STALL_TIMEOUT_MS) {
                failLatest("No playback progress for ${SOURCE_STALL_TIMEOUT_MS / 1000} seconds.")
                return@LaunchedEffect
            }
            lastPosition = time
            length = active.duration.coerceAtLeast(0)
            buffered = active.bufferedPosition.coerceAtLeast(0)
            val size = active.videoSize
            if (size.height > 0)
                ratio = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(.8f, 2.4f)
            if (SystemClock.elapsedRealtime() - lastSave >= 5000) {
                if (length > 0) progress.save(source.resumeKey, time, length, resumeMedia)
                lastSave = SystemClock.elapsedRealtime()
            }
            delay(250)
        }
    }
    var downloadMenu by remember(source.resumeKey) { mutableStateOf(false) }
    var transferId by androidx.compose.runtime.saveable.rememberSaveable(source.resumeKey) { mutableStateOf<String?>(null) }
    val downloads = remember(activity) { NativeDownloadRepository(activity) }
    val records by remember(downloads) { downloads.observe() }.collectAsState(initial = emptyList())
    val downloadSources = remember(source, sniffedStream) {
        (listOfNotNull(sniffedStream) + source + source.alternatives).distinctBy { it.originalUrl to it.headers }
            .filter { !it.type.equals("embed", true) && Uri.parse(it.originalUrl).scheme in listOf("http", "https", "magnet") }
    }
    val transfer = records.firstOrNull { it.id == transferId } ?: records.firstOrNull { row ->
        downloadSources.any { it.originalUrl == row.url && it.headers == row.headers }
    }
    if (downloadMenu) {
        val downloadTitle = listOfNotNull(title, current?.title).distinct().joinToString(" · ")
        DownloadSourceDialog(downloadTitle, "Download ${current?.title ?: title}", downloadSources,
            close = { downloadMenu = false }, onQueued = { transferId = it.id }, artwork = art)
    }
    val palette = rememberSynopsisPalette(art, MaterialTheme.colorScheme.background)
    val canPip =
        Build.VERSION.SDK_INT >= 26 &&
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    val message = failure.ifBlank { if (!resolving && source.url.isBlank()) status else "" }
    val showStickerLoading = !pip && !playing && message.isEmpty() &&
        (resolving || exhausting || (buffering && (time < 750L || activeMedia?.type.equals("embed", true))))
    val loadingStatusLabel = exhaustionStatus.ifBlank {
        when {
            resolving && status.isNotBlank() -> status
            source.isTorrent && prepared == null -> "Preparing torrent…"
            activeMedia?.type.equals("embed", true) -> "Extracting stream & Hindi audio…"
            else -> "Buffering stream…"
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val miniTransition = motion.position.coerceAtLeast(0f)
        val portrait = (-motion.position).coerceAtLeast(0f)
        val top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val tileHeight = minOf(184.dp, maxWidth - 32.dp) * 9f / 16f
        val density = LocalDensity.current
        var headerHeight by remember { mutableIntStateOf(0) }
        val available = maxHeight

        // 16:9 YouTube default video area; calculated WITHOUT status bar so video never enters status bar in normal mode
        val defaultVideoHeight = maxWidth * (9f / 16f)
        val naturalVideoHeight = maxWidth / ratio
        val videoAreaHeight = maxOf(defaultVideoHeight, naturalVideoHeight).coerceAtMost(maxHeight * .60f)
        val normalStageHeight = top + videoAreaHeight

        val stageBorder = with(density) { normalStageHeight.toPx() }
        val dragHandleBorder = stageBorder + with(density) { 180.dp.toPx() }
        val rootWidth = constraints.maxWidth
        val isEmbedSource = activeMedia?.type.equals("embed", ignoreCase = true)
        val touch = if (miniMode || fullscreen || pip || controlsLocked) Modifier else Modifier.followWatchDrag(motion,
            hit = { point ->
                when {
                    portraitStage -> WatchDrag.ExitPortrait
                    !isEmbedSource && point.y < stageBorder -> WatchDrag.Video
                    point.y in stageBorder..dragHandleBorder -> WatchDrag.Title
                    !isEmbedSource && point.y < dragHandleBorder -> WatchDrag.Title
                    else -> null
                }
            },
            travel = { kind ->
                with(density) {
                    when (kind) {
                        WatchDrag.Video -> (available - bottom - 68.dp - tileHeight).toPx()
                        WatchDrag.Title, WatchDrag.ExitPortrait -> 260.dp.toPx()
                    }
                }
            },
            landscape = { fullscreen = true },
        )
        val floating = floatingWatchTile(miniMode, miniTransition, portrait, tucked) { tucked = it }
        val pictureHeight = lerp(lerp(normalStageHeight, available, portrait), tileHeight, miniTransition)
        Box(Modifier.fillMaxSize().then(touch)) {
        Surface(
            modifier = if (fullscreen || pip || portraitStage) Modifier.fillMaxSize() else floating,
            color = Color.Black,
            shape = RoundedCornerShape(16.dp * miniTransition),
            shadowElevation = if (miniMode) 12.dp else 0.dp,
        ) {
            Column {
                Box(
                    (if (fullscreen || pip || portraitStage || miniMode && tucked != 0) Modifier.fillMaxSize()
                     else Modifier.fillMaxWidth().height(pictureHeight))
                        .watchAmbient(ambient, panel = false),
                    contentAlignment = Alignment.Center,
                ) {
                    val isNormalMode = !fullscreen && !pip && !miniMode && portrait == 0f
                    val videoContainerModifier = when {
                        fullscreen || pip || miniMode || portraitStage || portrait > 0f -> Modifier.fillMaxSize()
                        isNormalMode -> Modifier.fillMaxWidth().height(videoAreaHeight).align(Alignment.BottomCenter)
                        else -> Modifier.fillMaxSize()
                    }
                    Box(
                        modifier = videoContainerModifier,
                        contentAlignment = Alignment.Center,
                    ) {
                        val media = activeMedia
                        val isEmbed = media?.type.equals("embed", ignoreCase = true)
                        val castState = LocalMomeCastState.current ?: rememberMomeCastState()
                        val watchSubtitle = remember(source.url, provider, current?.title, title) {
                            when {
                                Uri.parse(source.url).scheme in setOf("file", "content") -> "Local File"
                                provider.isNotBlank() && current?.title?.isNotBlank() == true && current.title != title ->
                                    "$provider · ${current.title}"
                                provider.isNotBlank() -> provider
                                current?.title?.isNotBlank() == true && current.title != title -> current.title
                                else -> "Sadify"
                            }
                        }
                        val activeCastStream = !isEmbed && castState.isConnected && castState.isCastingMedia
                        LaunchedEffect(activeCastStream, engine) {
                            if (activeCastStream) {
                                engine?.pause()
                            }
                        }
                        LaunchedEffect(media?.url, isEmbed, castState.isConnected) {
                            val streamUrl = media?.url.orEmpty()
                            if (!isEmbed && castState.isConnected && castState.isCastingMedia &&
                                streamUrl.isNotBlank() &&
                                (streamUrl.startsWith("http://", true) || streamUrl.startsWith("https://", true)) &&
                                castState.currentSourceUrl != streamUrl
                            ) {
                                castState.castMedia(
                                    CastMediaRequest(
                                        title = title,
                                        subtitle = watchSubtitle,
                                        url = streamUrl,
                                        artworkUrl = art,
                                        streamType = media?.type.orEmpty(),
                                        startPositionMs = pendingSeek.coerceAtLeast(0L),
                                        subtitles = media?.subtitles.orEmpty(),
                                    )
                                )
                            }
                        }
                    if (media != null && media.url.isNotBlank())
                        key(source.resumeKey, media.url, media.headers, attempt) {
                        if (isEmbed) {
                            val headlessHidden = media.isHeadlessHiddenEmbed() && media.url !in revealedEmbedUrls
                            val sniffActiveForUrl = (headlessHidden || (source.url to source.headers) !in sniffRejectedKeys) &&
                                media.url !in revealedEmbedUrls
                            DisposableEffect(media.url, media.headers) {
                                engine = null
                                playing = true
                                onDispose { playing = false }
                            }
                            NativeEmbedPlayer(
                                url = media.url,
                                headers = media.headers,
                                modifier = if (headlessHidden) Modifier.size(1.dp).alpha(0f) else Modifier.fillMaxSize(),
                                enableStreamSniff = sniffActiveForUrl,
                                preferredAudioLanguage = preferredAudioLang,
                                webAudioRequest = webAudioCommand,
                                onLoadingChanged = { loading ->
                                    buffering = if (headlessHidden) true else loading
                                },
                                onFullscreenToggle = { wantFull -> if (!headlessHidden) fullscreen = wantFull },
                                onWebAudioTracksChanged = { tracks ->
                                    if (tracks.isNotEmpty()) webAudioTracks = tracks
                                },
                                onSkipSegmentsExtracted = { skips ->
                                    if (skips.isNotEmpty()) extractedSkipSegments = skips
                                },
                                onEmbedNeedsInteractiveUi = {
                                    revealedEmbedUrls = revealedEmbedUrls + media.url
                                    buffering = false
                                },
                                onStreamExtracted = { extracted ->
                                    val canUpgradeSniff = sniffedStream == null ||
                                        (!sniffedStream!!.isMasterManifest && extracted.isMasterManifest)
                                    if (sniffActiveForUrl && canUpgradeSniff) {
                                        val prefMatch = if (preferredAudioLang.isNotBlank()) {
                                            extracted.alternatives.firstOrNull {
                                                !it.type.equals("embed", true) &&
                                                    it.effectiveLanguage().contains(preferredAudioLang, ignoreCase = true)
                                            }
                                        } else null
                                        val chosen = prefMatch ?: extracted
                                        val mergedAlternatives = (
                                            listOf(chosen) +
                                                extracted.alternatives +
                                                source.alternatives.filter { !it.isHeadlessHiddenEmbed() }
                                            ).distinctBy { it.url to it.headers }
                                        if (extracted.skipSegments.isNotEmpty()) {
                                            extractedSkipSegments = extracted.skipSegments
                                        }
                                        engine?.currentPosition?.takeIf { it > 0L }?.let { pendingSeek = it }
                                        sniffedStream = chosen.copy(
                                            resumeKey = source.resumeKey,
                                            mediaTitle = source.mediaTitle,
                                            originalUrl = chosen.url,
                                            alternatives = mergedAlternatives,
                                        )
                                        buffering = true
                                    }
                                },
                                onError = { failed(it) },
                            )
                        } else {
                                NativeStreamPlayer(
                                    url = media.url,
                                    headers = media.headers,
                                    subtitles = media.subtitles,
                                    streamType = media.type,
                                    playbackSpeed = if (boost) 2f else speed,
                                    resizeMode = resize,
                                    subtitleFontSizeSp = captionSize,
                                    subtitleOpacity = captionOpacity,
                                    subtitleBottomPadding = (captionBottomPadding / 240f).coerceIn(0f, .2f),
                                    subtitleOffsetMs = subtitleOffsetMs,
                                    audioBoostGainMb = audioBoostGainMb,
                                    preferredAudioLanguage = preferredAudioLang,
                                    startPositionMs = pendingSeek,
                                    showController = false,
                                    modifier = if (resize == AspectRatioFrameLayout.RESIZE_MODE_FIT) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize(),
                                    onReleasePosition = { pos, dur ->
                                        if (dur > 0) progress.save(media.resumeKey, pos, dur, resumeMedia)
                                    },
                                    onAmbientFrame = if (!miniMode && !pip && !audioOnly) { frame -> ambient = frame } else null,
                                    onPlayerReady = {
                                        engine = it
                                        if (activeCastStream) it?.pause()
                                    },
                                    onLoadingChanged = { buffering = it },
                                    onPlayingChanged = { playing = it },
                                    onError = { failed(it) },
                                )
                            }
                        }
                    if (!pip) {
                        if (!miniMode) {
                            MomeStreamLoadingOverlay(
                                visible = showStickerLoading,
                                title = title,
                                logoUrl = logoUrl,
                                imdbId = imdbId,
                                posterArt = art,
                                progress = combinedLoadProgress,
                                statusText = loadingStatusLabel,
                                palette = palette,
                                fullscreen = fullscreen || portraitStage,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                        if (miniMode) {
                            if (tucked == 0) {
                                MiniWatchControls(engine, playing, time, length, { motion.settle(0) }, close)
                            } else {
                                Box(Modifier.fillMaxSize().background(Color(0xff191b20))
                                    .clickable(onClickLabel = "Restore mini player") { tucked = 0 },
                                    contentAlignment = Alignment.Center) {
                                    Text(if (tucked < 0) "›" else "‹", color = Color.White, fontSize = 26.sp)
                                }
                            }
                        } else if (activeCastStream) {
                            WatchCastStageOverlay(
                                castState = castState,
                                title = title,
                                subtitle = watchSubtitle,
                                artworkUrl = art,
                                onPrevious = previous?.let { { select(it) } },
                                onNext = next?.let { { select(it) } },
                                onOpenController = { showCastSheet = true },
                                onPlayOnPhone = { posMs ->
                                    if (posMs > 0L) engine?.seekTo(posMs)
                                    engine?.play()
                                },
                                onClosePlayer = ::back,
                            )
                        } else if (isEmbed) {
                            val activeMessage = if (exhausting) "" else message
                            val headlessHidden = media?.isHeadlessHiddenEmbed() == true
                            if ((buffering || exhausting) && activeMessage.isEmpty() && !showStickerLoading) {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(30.dp),
                                        strokeWidth = 2.5.dp,
                                        color = Color.White.copy(alpha = 0.88f),
                                    )
                                }
                            }
                            if (activeMessage.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.Black.copy(alpha = 0.82f))
                                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(activeMessage, color = Color.White, fontSize = 13.sp)
                                    TextButton(onClick = {
                                        tried.clear()
                                        failure = ""
                                        exhaustionHops = 0
                                        exhausting = false
                                        exhaustionStatus = ""
                                        if (retryExtraction != null) retryExtraction() else attempt++
                                    }) { Text("Retry") }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = ::back,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.56f)),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.provider_back),
                                        contentDescription = "Back",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (source.alternatives.size > 1 || onExhausted != null) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.Black.copy(alpha = 0.62f))
                                                .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                                .clickable { failed("Switched to next server") }
                                                .padding(horizontal = 11.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Text(
                                                "Next backup",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                    if (webAudioTracks.isNotEmpty() ||
                                        media?.url.orEmpty().contains("play4u.org", ignoreCase = true) ||
                                        media?.url.orEmpty().contains("7movies", ignoreCase = true) ||
                                        media?.url.orEmpty().contains("vidqueen", ignoreCase = true) ||
                                        media?.url.orEmpty().contains("atlantic", ignoreCase = true) ||
                                        media?.url.orEmpty().contains("vidy", ignoreCase = true) ||
                                        source.alternatives.any { it.effectiveLanguage().isNotBlank() }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.Black.copy(alpha = 0.62f))
                                                .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                                .clickable { menu = WatchMenu.AUDIO }
                                                .padding(horizontal = 11.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_settings_content_language),
                                                contentDescription = "Language & audio",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                preferredAudioLang.ifBlank { DEFAULT_AUDIO_LANGUAGE }.take(9),
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                    if (source.alternatives.size > 1) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.Black.copy(alpha = 0.62f))
                                                .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                                .clickable { menu = WatchMenu.SOURCES }
                                                .padding(horizontal = 11.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.provider_sources),
                                                contentDescription = "Switch server",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                "Servers",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { fullscreen = !fullscreen },
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.56f)),
                                    ) {
                                        Icon(
                                            painter = painterResource(
                                                if (fullscreen) R.drawable.watch_exit_fullscreen else R.drawable.watch_fullscreen,
                                            ),
                                            contentDescription = if (fullscreen) "Exit fullscreen" else "Fullscreen",
                                            tint = Color.White,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            val combinedSkips = remember(activeMedia?.skipSegments, extractedSkipSegments, fetchedSkipSegments) {
                                (activeMedia?.skipSegments.orEmpty() + extractedSkipSegments + fetchedSkipSegments)
                                    .distinctBy { it.type to it.startMs }
                            }
                            val activeSkip = remember(combinedSkips, time) {
                                combinedSkips.firstOrNull { seg -> time in seg.startMs..(seg.endMs - 1500L) }
                            }
                            VideoOverlay(
                                player = engine,
                                playing = playing,
                                buffering = (buffering || exhausting) && (exhausting || message.isEmpty()),
                                fullscreen = fullscreen || portraitStage,
                                speed = speed,
                                resize = resize,
                                position = time,
                                duration = length,
                                buffered = buffered,
                                boost = boost,
                                menuOpen = menu != null || showCastSheet,
                                error = if (exhausting) "" else message,
                                status = if (showStickerLoading) "" else exhaustionStatus.ifBlank {
                                    if (resolving) status
                                    else if (source.isTorrent && prepared == null) "Preparing torrent…"
                                    else ""
                                },
                                canPip = canPip && !audioOnly && engine != null,
                                title = title,
                                subtitle = watchSubtitle,
                                hasQueue = choices.size > 1,
                                audioOnly = audioOnly,
                                onAudioOnly = { audioOnly = !audioOnly },
                                onBoost = { boost = it },
                                onMenu = { menu = it },
                                onPrevious = previous?.let { { select(it) } },
                                onNext = next?.let { { select(it) } },
                                onClose = ::back,
                                onFullscreen = { if (portraitStage) motion.settle(0) else fullscreen = !fullscreen },
                                portraitFullscreen = portraitStage,
                                source = activeMedia ?: source,
                                seekStepSec = seekStepSec,
                                audioBoostGainMb = audioBoostGainMb,
                                activeSkipSegment = activeSkip,
                                onSkipIntro = { targetPos -> engine?.seekTo(targetPos) },
                                showStats = showStats,
                                suppressCenterLoader = showStickerLoading,
                                preferredAudioLang = preferredAudioLang,
                                onZoom = { zoom ->
                                    resize =
                                        if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                },
                                onCycleResize = {
                                    val nextMode = when (resize) {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                    resize = nextMode
                                    prefs.edit().putInt("resizeMode", nextMode).apply()
                                },
                                onCast = { showCastSheet = true },
                                isCasting = castState.isConnected,
                                onLockChanged = { controlsLocked = it },
                                onPip = {
                                    if (Build.VERSION.SDK_INT >= 26) {
                                        val params =
                                            PictureInPictureParams.Builder()
                                                .setAspectRatio(
                                                    Rational(
                                                        (ratio.coerceIn(.42f, 2.38f) * 100).toInt(),
                                                        100,
                                                    )
                                                )
                                                .build()
                                        if (!activity.enterPictureInPictureMode(params))
                                            Toast.makeText(
                                                    activity,
                                                    "Picture-in-picture unavailable",
                                                    Toast.LENGTH_SHORT,
                                                )
                                                .show()
                                    }
                                },
                                onRetry = {
                                    tried.clear()
                                    failure = ""
                                    exhaustionHops = 0
                                    exhausting = false
                                    exhaustionStatus = ""
                                    if (retryExtraction != null) retryExtraction() else attempt++
                                },
                            )
                        }
                    }
                    }
                }
                val outerCastState = LocalMomeCastState.current
                if (!fullscreen && !pip && miniTransition < 1f && portrait < 1f)
                    Box(Modifier.navigationBarsPadding().graphicsLayer { alpha = (1f - miniTransition * 2f).coerceIn(0f, 1f) }) {
                    WatchDetailsPanel(
                        title, provider, synopsis, art, choices, current, related, saved, loadingRelated, ambient, length,
                        onSave = onSave,
                        onDownload = if (downloadSources.isEmpty()) null else { { downloadMenu = true } },
                        downloadStatus = transfer?.statusText,
                        share = { shareWatchTitle(activity, title) },
                        onSelect = select, onRelated = onRelated,
                        onHeaderHeight = { headerHeight = it },
                        openQueue = { menu = WatchMenu.QUEUE },
                        onCast = { showCastSheet = true },
                        isCasting = outerCastState?.isConnected == true,
                        onOpenSources = if (source.alternatives.size > 1 || sniffedStream != null) { { menu = WatchMenu.SOURCES } } else null,
                    )
                    }
            }
        }
        }
    }
    val optionsSource = remember(source, sniffedStream) {
        val upgraded = sniffedStream
        if (upgraded == null) {
            source
        } else {
            val nativeItem = upgraded.copy(label = upgraded.label.ifBlank { "${source.label} (Direct)" })
            val includeWebFallback = !source.isHeadlessHiddenEmbed()
            val others = (upgraded.alternatives + source.alternatives).filterNot {
                (it.url == source.url && it.headers == source.headers) ||
                    (it.url == upgraded.url && it.headers == upgraded.headers) ||
                    it.isHeadlessHiddenEmbed()
            }.distinctBy { it.url to it.headers }
            val mergedList = buildList {
                add(nativeItem)
                if (includeWebFallback) {
                    add(source.copy(label = "${source.label} (Web Player)"))
                }
                addAll(others)
            }
            upgraded.copy(alternatives = mergedList)
        }
    }
    menu?.let { page ->
        WatchOptions(
            page,
            engine,
            optionsSource,
            speed,
            resize,
            muted,
            audioOnly,
            repeat,
            autoplay,
            sleepUntil,
            choices,
            current,
            select,
            open = { menu = it },
            close = { menu = null },
            sourceChoice = { picked ->
                if (sniffedStream != null && picked.url == source.url && picked.headers == source.headers && !source.isHeadlessHiddenEmbed()) {
                    sniffRejectedKeys = sniffRejectedKeys + (source.url to source.headers)
                    sniffedStream = null
                    menu = null
                } else if (sniffedStream != null && !picked.type.equals("embed", true)) {
                    engine?.currentPosition?.takeIf { it > 0 }?.let { pendingSeek = it }
                    sniffedStream = picked.copy(
                        resumeKey = source.resumeKey,
                        mediaTitle = source.mediaTitle,
                        subtitles = picked.subtitles.ifEmpty { sniffedStream?.subtitles.orEmpty() },
                        alternatives = optionsSource.alternatives,
                    )
                    menu = null
                } else {
                    tried.clear()
                    sniffedStream = null
                    switchTo(picked)
                }
            },
            setSpeed = {
                speed = it
                prefs.edit().putFloat("defaultSpeed", it).apply()
            },
            setResize = {
                resize = it
                prefs.edit().putInt("resizeMode", it).apply()
            },
            toggleMute = { muted = !muted },
            toggleAudioOnly = { audioOnly = !audioOnly },
            toggleRepeat = { repeat = !repeat },
            toggleAutoplay = {
                autoplay = !autoplay
                prefs.edit().putBoolean("autoNext", autoplay).apply()
            },
            setSleep = {
                sleepUntil = if (it == 0) 0 else SystemClock.elapsedRealtime() + it * 60_000L
            },
            audioBoostGainMb = audioBoostGainMb,
            onSetAudioBoost = { gain ->
                audioBoostGainMb = gain
                prefs.edit().putInt("audioBoostGainMb", gain).apply()
            },
            seekStepSec = seekStepSec,
            onSetSeekStep = { sec ->
                seekStepSec = sec
                prefs.edit().putInt("seekStepSec", sec).apply()
            },
            preferredAudioLang = preferredAudioLang,
            onSelectPreferredLanguage = { lang ->
                val cleanLang = lang.ifBlank { DEFAULT_AUDIO_LANGUAGE }
                preferredAudioLang = cleanLang
                if (activeMedia?.type.equals("embed", true)) {
                    val cmd = WebAudioTrackOption(id = "", label = cleanLang, language = cleanLang, selected = true)
                    webAudioCommand = SystemClock.elapsedRealtime() to cmd
                    webAudioTracks = webAudioTracks.map {
                        it.copy(selected = parseLanguageFromText("${it.language} ${it.label}").equals(cleanLang, ignoreCase = true))
                    }
                }
            },
            webAudioTracks = webAudioTracks,
            onSelectWebAudio = { track ->
                val cleanLang = track.language.ifBlank { track.label }.ifBlank { DEFAULT_AUDIO_LANGUAGE }
                preferredAudioLang = cleanLang
                webAudioTracks = webAudioTracks.map { it.copy(selected = it.id == track.id && it.label == track.label) }
                if (activeMedia?.type.equals("embed", true)) {
                    webAudioCommand = SystemClock.elapsedRealtime() to track
                } else {
                    val currentEngine = engine
                    if (playerHasAudioLanguage(currentEngine, cleanLang)) {
                        currentEngine?.let { applyPreferredAudioTrack(it, cleanLang, forceSelect = true) }
                    } else {
                        val altMatch = optionsSource.alternatives.firstOrNull {
                            !it.type.equals("embed", true) &&
                                parseLanguageFromText("${it.language} ${it.label}").equals(cleanLang, ignoreCase = true)
                        }
                        if (altMatch != null) {
                            currentEngine?.currentPosition?.takeIf { it > 0L }?.let { pendingSeek = it }
                            sniffedStream = altMatch.copy(
                                resumeKey = source.resumeKey,
                                mediaTitle = source.mediaTitle,
                                alternatives = optionsSource.alternatives,
                            )
                        } else if (source.url.contains("play4u.org", ignoreCase = true)) {
                            currentEngine?.currentPosition?.takeIf { it > 0L }?.let { pendingSeek = it }
                            val updatedEmbed = appendPlay4uLanguageParam(source.url, cleanLang, replaceExisting = true)
                            sniffRejectedKeys = sniffRejectedKeys - (source.url to source.headers) - (updatedEmbed to source.headers)
                            revealedEmbedUrls = revealedEmbedUrls - source.url - updatedEmbed
                            sniffedStream = null
                            menu = null
                            changeSource(source.copy(url = updatedEmbed))
                        }
                    }
                }
            },
            subtitleOffsetMs = subtitleOffsetMs,
            onSetSubtitleOffset = { off -> subtitleOffsetMs = off },
            captionSize = captionSize,
            captionOpacity = captionOpacity,
            captionBottomPadding = captionBottomPadding,
            onSetCaptionStyle = { s, o, b ->
                captionSize = s
                captionOpacity = o
                captionBottomPadding = b
                prefs.edit()
                    .putFloat("captionSize", s)
                    .putFloat("captionOpacity", o)
                    .putFloat("captionBottomPadding", b)
                    .apply()
            },
            showStats = showStats,
            onToggleStats = { showStats = !showStats },
            onOpenCast = { showCastSheet = true },
            palette = palette,
        )
    }
    if (showCastSheet) {
        val activeSource = activeMedia ?: source
        val sheetSubtitle = remember(source.url, provider, current?.title, title) {
            when {
                Uri.parse(source.url).scheme in setOf("file", "content") -> "Local File"
                provider.isNotBlank() && current?.title?.isNotBlank() == true && current.title != title ->
                    "$provider · ${current.title}"
                provider.isNotBlank() -> provider
                current?.title?.isNotBlank() == true && current.title != title -> current.title
                else -> "Sadify"
            }
        }
        WatchCastSheet(
            title = title,
            subtitle = sheetSubtitle,
            sourceUrl = activeSource.url,
            streamType = activeSource.type,
            subtitles = activeSource.subtitles,
            artUrl = art,
            positionMs = time,
            onPrevious = previous?.let { { select(it) } },
            onNext = next?.let { { select(it) } },
            onTransferToPhone = { posMs ->
                if (posMs > 0L) engine?.seekTo(posMs)
                engine?.play()
            },
            onClose = { showCastSheet = false },
            palette = palette,
        )
    }
}

