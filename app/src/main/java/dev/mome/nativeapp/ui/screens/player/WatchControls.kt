package dev.mome.nativeapp.ui.screens

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.ui.AspectRatioFrameLayout
import dev.mome.nativeapp.DEFAULT_AUDIO_LANGUAGE
import dev.mome.nativeapp.R
import dev.mome.nativeapp.SkipSegment
import dev.mome.nativeapp.Source
import dev.mome.nativeapp.effectiveLanguage
import dev.mome.nativeapp.effectiveQuality
import dev.mome.nativeapp.languageDisplayName
import dev.mome.nativeapp.parseLanguageFromText
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val glass = MomeChromeTokens.DarkChromeTint.copy(alpha = .74f)

@Composable
internal fun BlackGlassSurface(
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String = "",
    click: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .press3DTouchLamp(maxTilt = 5.5f, pressedScale = 0.93f, lampStrength = 0.20f, enabled = enabled)
            .clip(shape)
            .background(glass)
            .frostGrainOverlay()
            .chromeHairline(-1f, color = Color.White.copy(alpha = 0.08f))
            .pressAction(enabled = enabled, tiltDeg = 0f, lampStrength = 0f, onClick = click)
            .then(if (label.isNotEmpty()) Modifier.semantics { contentDescription = label } else Modifier),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Tactile frosted transport circle with multi-primitive haptic support. */
@Composable
private fun TransportWatchIcon(
    icon: Int,
    label: String,
    size: Int,
    enabled: Boolean = true,
    strong: Boolean = false,
    hapticCue: MomeHapticCue = MomeHapticCue.SKIP,
    click: () -> Unit,
) {
    val haptics = rememberMomeHaptics()
    Box(
        Modifier
            .size(size.dp)
            .press3DTouchLamp(maxTilt = 6f, pressedScale = 0.92f, lampStrength = 0.24f, enabled = enabled)
            .clip(CircleShape)
            .background(if (strong) MomeChromeTokens.DarkChromeTint.copy(alpha = .82f) else glass)
            .frostGrainOverlay()
            .chromeHairline(-1f, color = Color.White.copy(alpha = if (strong) 0.10f else 0.07f))
            .pressAction(enabled = enabled, tiltDeg = 0f, lampStrength = 0f) {
                haptics.play(hapticCue)
                click()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size((size * .48f).dp),
            tint = Color.White.copy(alpha = if (enabled) 1f else .32f),
        )
    }
}

@Composable
internal fun WatchIcon(
    icon: Int,
    label: String,
    size: Int,
    enabled: Boolean = true,
    strong: Boolean = false,
    click: () -> Unit,
) {
    BlackGlassSurface(
        shape = CircleShape,
        modifier = Modifier.size(size.dp),
        enabled = enabled,
        label = label,
        click = click,
    ) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size((size * .48f).dp),
            tint = Color.White.copy(alpha = if (enabled) 1f else .32f),
        )
    }
}

@Composable
private fun BlackGlassVectorIcon(
    name: String,
    label: String,
    size: Int,
    enabled: Boolean = true,
    active: Boolean = false,
    click: () -> Unit,
) {
    BlackGlassSurface(
        shape = CircleShape,
        modifier = Modifier
            .size(size.dp)
            .then(
                if (active) Modifier.border(0.8.dp, Color(0xFF409CFF).copy(alpha = 0.65f), CircleShape)
                else Modifier
            ),
        enabled = enabled,
        label = label,
        click = click,
    ) {
        val iconColor = when {
            !enabled -> Color.White.copy(alpha = .32f)
            active -> Color(0xFF70B8FF)
            else -> Color.White
        }
        MomeIcon(
            name = name,
            size = (size * .48f).dp,
            color = iconColor,
        )
    }
}

@Composable
internal fun ToolPill(text: String, label: String, click: () -> Unit) {
    BlackGlassSurface(
        shape = CircleShape,
        modifier = Modifier.height(36.dp),
        label = label,
        click = click,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 11.dp),
        )
    }
}

@Composable
private fun BlackGlassDrawablePill(
    @DrawableRes icon: Int,
    text: String,
    label: String,
    click: () -> Unit,
) {
    BlackGlassSurface(
        shape = RoundedCornerShape(50),
        modifier = Modifier.height(38.dp),
        label = label,
        click = click,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = Color.White,
            )
            Text(
                text = text,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BlackGlassVectorPill(
    iconName: String,
    text: String,
    label: String,
    click: () -> Unit,
) {
    BlackGlassSurface(
        shape = RoundedCornerShape(50),
        modifier = Modifier.height(38.dp),
        label = label,
        click = click,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            MomeIcon(
                name = iconName,
                size = 16.dp,
                color = Color.White,
            )
            Text(
                text = text,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Custom dot-free seekbar:
 * - Pure white for played segment
 * - Dim white for buffered / loaded segment
 * - Subtle dark track behind
 * - Shimmer sweep during loading when duration is unknown
 * - Zero scrubber dot at all times
 */
@Composable
internal fun MomeSeekBar(
    position: Long,
    duration: Long,
    buffered: Long,
    seekable: Boolean,
    barHeight: Dp = 3.5.dp,
    drawAtBottom: Boolean = false,
    isLoading: Boolean = false,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubStop: (Long, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    MomeCapsuleSeekBar(
        position = position,
        duration = duration,
        buffered = buffered,
        seekable = seekable,
        barHeight = barHeight,
        drawAtBottom = drawAtBottom,
        isLoading = isLoading,
        onScrubStart = onScrubStart,
        onScrubMove = onScrubMove,
        onScrubStop = onScrubStop,
        modifier = modifier,
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun VideoOverlay(
    player: Player?,
    playing: Boolean,
    buffering: Boolean,
    fullscreen: Boolean,
    speed: Float,
    resize: Int,
    position: Long,
    duration: Long,
    buffered: Long,
    boost: Boolean,
    menuOpen: Boolean,
    error: String,
    status: String,
    canPip: Boolean,
    title: String,
    subtitle: String = "",
    hasQueue: Boolean,
    audioOnly: Boolean,
    onAudioOnly: () -> Unit,
    onBoost: (Boolean) -> Unit,
    onMenu: (WatchMenu) -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onClose: () -> Unit,
    onFullscreen: () -> Unit,
    onPip: () -> Unit,
    onCast: () -> Unit = {},
    isCasting: Boolean = false,
    onCycleResize: () -> Unit = {},
    onRetry: () -> Unit,
    onZoom: (Boolean) -> Unit = {},
    onLockChanged: (Boolean) -> Unit = {},
    portraitFullscreen: Boolean = false,
    source: Source? = null,
    seekStepSec: Int = 10,
    audioBoostGainMb: Int = 0,
    activeSkipSegment: SkipSegment? = null,
    onSkipIntro: (Long) -> Unit = {},
    showStats: Boolean = false,
    suppressCenterLoader: Boolean = false,
    preferredAudioLang: String = DEFAULT_AUDIO_LANGUAGE,
) {
    val isPortrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    var visible by remember(player) { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var preview by remember(player) { mutableStateOf<Long?>(null) }
    var seekFeedback by remember { mutableStateOf("") }
    var locked by remember(player, fullscreen) { mutableStateOf(false) }

    LaunchedEffect(locked) { onLockChanged(locked) }

    var tracks by remember(player) { mutableStateOf(player?.currentTracks ?: Tracks.EMPTY) }
    var trackParams by remember(player) { mutableStateOf<TrackSelectionParameters?>(player?.trackSelectionParameters) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }
            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                trackParams = parameters
            }
        }
        player?.addListener(listener)
        player?.let {
            tracks = it.currentTracks
            trackParams = it.trackSelectionParameters
        }
        onDispose { player?.removeListener(listener) }
    }

    fun shortTrackLabel(type: Int, fallback: String): String {
        if (type == C.TRACK_TYPE_TEXT && trackParams?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true) {
            return "Off"
        }
        val selectedGroup = tracks.groups.firstOrNull { group ->
            group.type == type && (0 until group.length).any { idx -> group.isTrackSelected(idx) }
        }
        if (selectedGroup != null) {
            val idx = (0 until selectedGroup.length).firstOrNull { selectedGroup.isTrackSelected(it) } ?: 0
            val fmt = selectedGroup.getTrackFormat(idx)
            val lang = fmt.language?.trim().orEmpty()
            if (lang.isNotEmpty() && !lang.equals("und", true)) {
                return languageDisplayName(lang).take(9)
            }
            val lbl = fmt.label?.trim().orEmpty()
            val parsedLabel = parseLanguageFromText(lbl)
            if (parsedLabel.isNotBlank()) return parsedLabel.take(9)
            if (lbl.isNotEmpty() && !lbl.equals("audio", true)) return lbl.take(9)
        }
        return fallback
    }

    val dubFallback = source?.effectiveLanguage().orEmpty()
        .ifBlank { preferredAudioLang }
        .ifBlank { DEFAULT_AUDIO_LANGUAGE }
    val audioLabel = remember(tracks, trackParams, dubFallback, preferredAudioLang) {
        shortTrackLabel(C.TRACK_TYPE_AUDIO, dubFallback)
    }
    val captionLabel = remember(tracks, trackParams) { shortTrackLabel(C.TRACK_TYPE_TEXT, "Off") }
    val speedText = if (speed % 1f == 0f) "${speed.toInt()}.0x" else "${speed}x"
    val resizeText = when (resize) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Cover"
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
        else -> "Fit"
    }
    val qualityText = player?.videoSize?.height?.takeIf { it > 0 }?.let { "${it}p" }
        ?: source?.effectiveQuality()?.takeIf(String::isNotBlank)
        ?: "Auto"
    val boostText = when {
        audioBoostGainMb >= 1600 -> "Boost 3×"
        audioBoostGainMb >= 1000 -> "Boost 2×"
        audioBoostGainMb >= 400 -> "Boost 1.5×"
        else -> "Boost"
    }

    fun touched() {
        touch++
        visible = true
    }

    LaunchedEffect(touch, playing, preview != null, menuOpen, error, buffering, locked) {
        if ((playing || locked) && preview == null && !menuOpen && error.isEmpty() && !buffering) {
            delay(if (locked) 2500L else 3500L)
            visible = false
        }
    }
    LaunchedEffect(seekFeedback, touch) {
        if (seekFeedback.isNotEmpty()) {
            delay(850)
            seekFeedback = ""
        }
    }

    val sliders = if (fullscreen && !locked) rememberFullscreenSliders() else null
    val latestBoost by rememberUpdatedState(onBoost)
    val latestFullscreen by rememberUpdatedState(onFullscreen)
    val zoom by rememberUpdatedState(onZoom)
    val canBoost = player != null && playing && !locked
    val boostAllowed by rememberUpdatedState(canBoost)
    val isLocked by rememberUpdatedState(locked)

    val gesture =
        Modifier.fillMaxSize()
            .then(
                if (sliders != null)
                    Modifier.fullscreenGestures(sliders, {}, { latestFullscreen() }, handleCenter = !portraitFullscreen)
                else Modifier
            )
            .pointerInput(player, locked) {
                detectTapGestures(
                    onTap = {
                        visible = !visible
                        touch++
                    },
                    onDoubleTap = { point ->
                        if (!isLocked && player?.isCurrentMediaItemSeekable == true) {
                            val stepSec = seekStepSec.coerceIn(5, 60)
                            val delta = stepSec * 1000L
                            val step = if (point.x < size.width / 2) -delta else delta
                            player.seekTo(
                                (player.currentPosition + step).coerceIn(
                                    0,
                                    player.duration.coerceAtLeast(0),
                                )
                            )
                            seekFeedback = if (step < 0) "−$stepSec s" else "+$stepSec s"
                            touch++
                        }
                    },
                    onLongPress = {
                        if (boostAllowed) {
                            latestBoost(true)
                            visible = false
                        }
                    },
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            latestBoost(false)
                        }
                    },
                )
            }
            .then(
                if (locked) Modifier else Modifier.pointerInput(fullscreen) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var scale = 1f
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                scale *= event.calculateZoom()
                                if (scale > 1.15f || scale < .85f) {
                                    zoom(scale > 1f)
                                    scale = 1f
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
            )

    Box(Modifier.fillMaxSize()) {
        Box(gesture)

        val portraitTopInset = if (portraitFullscreen) {
            val statusBar = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
            val cutout = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
            maxOf(statusBar, cutout, 72.dp)
        } else 0.dp

        val portraitBottomInset = if (portraitFullscreen) {
            val navBar = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
            val cutout = WindowInsets.displayCutout.asPaddingValues().calculateBottomPadding()
            maxOf(navBar, cutout, 24.dp)
        } else 0.dp

        // Locked Screen Overlay -> Unlock Pill
        AnimatedVisibility(
            visible = locked && visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(
                    if (portraitFullscreen) Modifier.padding(bottom = portraitBottomInset)
                    else Modifier.displayCutoutPadding()
                )
                .padding(bottom = 28.dp),
        ) {
            BlackGlassVectorPill("unlock", "Unlock", "Unlock controls") {
                locked = false
                touched()
            }
        }

        // Main Controls Overlay: smoothstep top & bottom scrims instead of linear band cuts
        AnimatedVisibility(
            visible = !locked && (visible || buffering || error.isNotEmpty()) && !boost,
            enter = fadeIn(tween(220, easing = MomeMotion.FastOutCubic)),
            exit = fadeOut(tween(200, easing = MomeMotion.FastOutCubic)),
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.36f)
                        .background(
                            Brush.verticalGradient(
                                *smoothstepColorStops(Color.Black, 0f, 1f, 0.56f, steps = 8, invert = true),
                            ),
                        ),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.42f)
                        .background(
                            Brush.verticalGradient(
                                *smoothstepColorStops(Color.Black, 0f, 1f, 0.72f, steps = 10),
                            ),
                        ),
                )
                if (fullscreen) {
                    // --- FULLSCREEN HEADER (Landscape & Portrait Fullscreen) ---
                    Row(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .then(
                                if (portraitFullscreen) Modifier.padding(top = portraitTopInset)
                                else Modifier.displayCutoutPadding()
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BlackGlassVectorIcon("chevron_left", "Back", 40, click = onClose)
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    color = Color.White.copy(alpha = 0.68f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (hasQueue) {
                            WatchIcon(R.drawable.queue_music, "Up next", 40) {
                                touched()
                                onMenu(WatchMenu.QUEUE)
                            }
                        }
                        BlackGlassVectorIcon("lock", "Lock controls", 40) {
                            locked = true
                            touched()
                        }
                        BlackGlassVectorIcon("cast", "Cast", 40, active = isCasting) {
                            touched()
                            onCast()
                        }
                        WatchIcon(R.drawable.ic_settings_nav, "Player settings", 40) {
                            touched()
                            onMenu(WatchMenu.SETTINGS)
                        }
                    }
                } else {
                    // --- SIMPLE INLINE SCREEN HEADER (Container is already below status bar) ---
                    Row(
                        Modifier.align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        WatchIcon(R.drawable.expand_more, "Close player", 36, click = onClose)
                        Spacer(Modifier.weight(1f))
                        if (player != null) {
                            BlackGlassDrawablePill(R.drawable.ic_settings_content_language, audioLabel, "Language & audio") {
                                touched()
                                onMenu(WatchMenu.AUDIO)
                            }
                            WatchIcon(R.drawable.settings_captions, "Captions", 36) {
                                touched()
                                onMenu(WatchMenu.CAPTIONS)
                            }
                            ToolPill(speedText, "Playback speed") {
                                touched()
                                onMenu(WatchMenu.SPEED)
                            }
                            ToolPill(qualityText, "Video quality") {
                                touched()
                                onMenu(WatchMenu.QUALITY)
                            }
                            if (canPip)
                                WatchIcon(R.drawable.watch_pip, "Picture-in-picture", 36, click = onPip)
                        }
                        BlackGlassVectorIcon("cast", "Cast", 36, active = isCasting) {
                            touched()
                            onCast()
                        }
                        WatchIcon(R.drawable.ic_more_vert, "Player settings", 36) {
                            touched()
                            onMenu(WatchMenu.SETTINGS)
                        }
                    }
                }

                // --- CENTER TRANSPORT CONTROLS (Untouched Previous / Play-Pause / Next icons!) ---
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (error.isNotEmpty()) {
                        Text(
                            error,
                            Modifier.padding(horizontal = 28.dp),
                            color = Color.White,
                            maxLines = 2,
                            fontSize = 13.sp,
                        )
                        TextButton(onClick = onRetry) { Text("Retry") }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(if (fullscreen && !isPortrait) 28.dp else 18.dp),
                        ) {
                            TransportWatchIcon(
                                R.drawable.flow_previous,
                                "Previous",
                                if (fullscreen && !isPortrait) 48 else 42,
                                onPrevious != null,
                            ) {
                                onPrevious?.invoke()
                            }
                            if (buffering && !suppressCenterLoader)
                                Box(
                                    Modifier.size((if (fullscreen && !isPortrait) 64 else 54).dp)
                                        .background(glass, CircleShape)
                                        .frostGrainOverlay()
                                        .chromeHairline(-1f, color = Color.White.copy(alpha = 0.08f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        Modifier.size(26.dp),
                                        color = Color.White,
                                        strokeWidth = 2.5.dp,
                                    )
                                }
                            else if (!buffering) {
                                val haptics = rememberMomeHaptics()
                                val ended = player?.playbackState == Player.STATE_ENDED
                                val centerSize = if (fullscreen && !isPortrait) 64 else 54
                                Box(
                                    Modifier
                                        .size(centerSize.dp)
                                        .press3DTouchLamp(maxTilt = 6.5f, pressedScale = 0.91f, lampStrength = 0.24f, enabled = player != null)
                                        .clip(CircleShape)
                                        .background(MomeChromeTokens.DarkChromeTint.copy(alpha = .82f))
                                        .frostGrainOverlay()
                                        .chromeHairline(-1f, color = Color.White.copy(alpha = 0.11f))
                                        .pressAction(enabled = player != null, tiltDeg = 0f, lampStrength = 0f) {
                                            touched()
                                            player?.let {
                                                val willPlay = !(it.playWhenReady && it.playbackState != Player.STATE_ENDED && playing)
                                                haptics.play(if (willPlay) MomeHapticCue.PLAY else MomeHapticCue.PAUSE)
                                                if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition()
                                                if (!willPlay) it.pause() else it.play()
                                            }
                                        }
                                        .semantics { contentDescription = if (playing) "Pause" else "Play" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (ended) {
                                        Icon(
                                            painterResource(R.drawable.replay),
                                            null,
                                            Modifier.size((centerSize * .48f).dp),
                                            tint = Color.White,
                                        )
                                    } else {
                                        MomePlayPauseGlyph(
                                            playing = playing,
                                            size = (centerSize * .52f).dp,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                            TransportWatchIcon(
                                R.drawable.flow_next,
                                "Next",
                                if (fullscreen && !isPortrait) 48 else 42,
                                onNext != null,
                            ) {
                                onNext?.invoke()
                            }
                        }
                        if (status.isNotEmpty()) Text(status, color = Color.White, fontSize = 12.sp)
                    }
                }

                if (fullscreen) {
                    // --- FULLSCREEN BOTTOM SECTION (Seekbar + Screenshot Action Bar; hides together when !visible!) ---
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(
                                if (portraitFullscreen) Modifier.padding(bottom = portraitBottomInset)
                                else Modifier.displayCutoutPadding()
                            )
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (error.isEmpty()) {
                            val activePlayer by rememberUpdatedState(player)
                            val currentDuration = if (duration > 0L) duration else 0L
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MomeOdometerText(
                                    value = watchTime(preview ?: position),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                                MomeSeekBar(
                                    position = preview ?: position,
                                    duration = currentDuration,
                                    buffered = buffered,
                                    seekable = currentDuration > 0L,
                                    barHeight = 4.dp,
                                    isLoading = buffering,
                                    onScrubStart = { p ->
                                        touched()
                                        preview = p
                                    },
                                    onScrubMove = { p ->
                                        preview = p
                                    },
                                    onScrubStop = { p, canceled ->
                                        if (!canceled) activePlayer?.seekTo(p)
                                        preview = null
                                        touched()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .padding(horizontal = 12.dp),
                                )
                                if (currentDuration > 0L) {
                                    MomeOdometerText(
                                        value = watchTime(currentDuration),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White.copy(alpha = 0.85f),
                                    )
                                } else {
                                    Text(
                                        text = "--:--",
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        Box(
                            Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(glass)
                                    .frostGrainOverlay()
                                    .chromeHairline(-1f, color = Color.White.copy(alpha = 0.08f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (player != null) {
                                    BlackGlassDrawablePill(R.drawable.ic_settings_content_language, audioLabel, "Language & audio") {
                                        touched()
                                        onMenu(WatchMenu.AUDIO)
                                    }
                                    BlackGlassVectorPill("captions_card", captionLabel, "Captions") {
                                        touched()
                                        onMenu(WatchMenu.CAPTIONS)
                                    }
                                    BlackGlassDrawablePill(R.drawable.ic_settings_equalizer, boostText, "Dialogue boost") {
                                        touched()
                                        onMenu(WatchMenu.AUDIO_BOOST)
                                    }
                                    BlackGlassVectorPill("speed", speedText, "Playback speed") {
                                        touched()
                                        onMenu(WatchMenu.SPEED)
                                    }
                                    if (source != null && source.alternatives.size > 1) {
                                        BlackGlassDrawablePill(R.drawable.provider_sources, "Servers", "Stream servers") {
                                            touched()
                                            onMenu(WatchMenu.SOURCES)
                                        }
                                    }
                                    if (canPip) {
                                        BlackGlassDrawablePill(R.drawable.watch_pip, "PiP", "Picture-in-picture") {
                                            onPip()
                                        }
                                    }
                                    BlackGlassVectorPill("resize_cover", resizeText, "Resize mode") {
                                        touched()
                                        seekFeedback = when (resize) {
                                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> "Cover"
                                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Fill"
                                            else -> "Fit"
                                        }
                                        onCycleResize()
                                    }
                                    BlackGlassVectorPill("hd_badge", qualityText, "Video quality") {
                                        touched()
                                        onMenu(WatchMenu.QUALITY)
                                    }
                                }
                                WatchIcon(
                                    icon = R.drawable.watch_exit_fullscreen,
                                    label = "Exit fullscreen",
                                    size = 38,
                                    click = onFullscreen,
                                )
                            }
                        }
                    }
                } else {
                    // --- SIMPLE INLINE SCREEN BOTTOM SECTION ---
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val durText = if (duration > 0L) watchTime(duration) else "--:--"
                            Text(
                                "${watchTime(preview ?: position)} / $durText",
                                Modifier.weight(1f),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            WatchIcon(
                                R.drawable.watch_fullscreen,
                                "Fullscreen",
                                34,
                                click = onFullscreen,
                            )
                        }
                        if (error.isEmpty()) {
                            val activePlayer by rememberUpdatedState(player)
                            val currentDuration = if (duration > 0L) duration else 0L
                            MomeSeekBar(
                                position = preview ?: position,
                                duration = currentDuration,
                                buffered = buffered,
                                seekable = currentDuration > 0L,
                                barHeight = 3.dp,
                                drawAtBottom = true,
                                isLoading = buffering,
                                onScrubStart = { p ->
                                    touched()
                                    preview = p
                                },
                                onScrubMove = { p ->
                                    preview = p
                                },
                                onScrubStop = { p, canceled ->
                                    if (!canceled) activePlayer?.seekTo(p)
                                    preview = null
                                    touched()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(16.dp),
                            )
                        }
                    }
                }
            }
        }

        if (!visible && !fullscreen && !locked && error.isEmpty() && duration > 0L) {
            MomeSeekBar(
                position = position,
                duration = duration,
                buffered = buffered,
                seekable = false,
                barHeight = 2.5.dp,
                drawAtBottom = true,
                isLoading = buffering,
                onScrubStart = {},
                onScrubMove = {},
                onScrubStop = { _, _ -> },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(10.dp),
            )
        }

        if (!visible && buffering && error.isEmpty())
            CircularProgressIndicator(
                Modifier.size(32.dp).align(Alignment.Center),
                color = Color.White,
            )

        if (!locked && activeSkipSegment != null && error.isEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .then(
                        if (fullscreen) Modifier.padding(end = 20.dp, bottom = if (visible) 114.dp else 28.dp)
                        else Modifier.padding(end = 14.dp, bottom = if (visible) 52.dp else 22.dp)
                    ),
            ) {
                BlackGlassDrawablePill(
                    icon = R.drawable.flow_next,
                    text = "Skip ${activeSkipSegment.type}",
                    label = "Skip ${activeSkipSegment.type}",
                ) {
                    onSkipIntro(activeSkipSegment.endMs)
                    touched()
                }
            }
        }

        if (!locked && showStats && player != null) {
            val exo = player as? androidx.media3.exoplayer.ExoPlayer
            val vid = exo?.videoFormat
            val aud = exo?.audioFormat
            val bufSec = ((buffered - position).coerceAtLeast(0L) / 1000L)
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 16.dp, top = if (fullscreen) 72.dp else 50.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val resLine = if (vid != null && vid.height > 0) "${vid.width}×${vid.height}" else qualityText
                val vCodec = vid?.codecs ?: vid?.sampleMimeType ?: "—"
                val aCodec = "${aud?.language ?: audioLabel} · ${aud?.channelCount ?: 0}ch (${aud?.codecs ?: "—"})"
                val kbps = if ((vid?.bitrate ?: 0) > 0) " · ${"%.1f".format(vid!!.bitrate / 1_000_000f)} Mbps" else ""
                Text("Video: $resLine$kbps · $vCodec", color = Color.White, fontSize = 11.sp)
                Text("Audio: $aCodec", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
                Text("Buffer: ${bufSec}s · Speed: ${speed}× · $boostText", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
            }
        }

        val hint =
            when {
                boost -> "2×"
                sliders?.shown != null -> "${sliders.shown}  ${(sliders.level * 100).roundToInt()}%"
                else -> seekFeedback
            }
        if (hint.isNotEmpty())
            Text(
                hint,
                Modifier.align(Alignment.TopCenter)
                    .padding(top = 46.dp)
                    .background(glass, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                color = Color.White,
            )
    }
}

internal fun watchTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600)
        "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
