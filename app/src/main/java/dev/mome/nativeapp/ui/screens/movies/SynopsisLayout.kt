@file:OptIn(ExperimentalLayoutApi::class)

package dev.mome.nativeapp.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import dev.mome.nativeapp.ProviderFailover
import dev.mome.nativeapp.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal val LocalSynopsisPlayLauncher = staticCompositionLocalOf<((() -> Unit) -> Unit)> { { launch -> launch() } }

internal data class SynopsisAction(val icon: Int, val label: String, val onClick: () -> Unit)

@Composable
internal fun SynopsisPage(
    artwork: String,
    title: String,
    onBack: () -> Unit,
    fallbackArtwork: String = "",
    logo: String? = null,
    imdbId: String? = null,
    details: List<String> = emptyList(),
    onPlay: (() -> Unit)? = null,
    playLabel: String = "Play",
    onDownload: (() -> Unit)? = null,
    secondaryAction: SynopsisAction? = null,
    saved: Boolean = false,
    onSave: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onExplore: (() -> Unit)? = null,
    loading: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.(SynopsisPalette) -> Unit,
) {
    var artworkFailed by remember(artwork) { mutableStateOf(false) }
    val image = if (artworkFailed) fallbackArtwork else artwork.ifBlank { fallbackArtwork }
    val palette = rememberSynopsisPalette(image, MaterialTheme.colorScheme.background)
    val statusHeight = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val cardLayer = rememberGraphicsLayer()
    val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val backdrop = cardLayer.takeIf { supportsBlur }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val showShare = !loading && title.isNotBlank()

    // Ensure every movie/series gets its transparent PNG logo sticker automatically when provider lacks it
    val initialLogoUrl = remember(logo, imdbId) { synopsisLogoUrl(logo, imdbId) }
    var autoResolvedLogo by remember(title, logo, imdbId) { mutableStateOf<String?>(null) }
    LaunchedEffect(title, initialLogoUrl, imdbId) {
        if (initialLogoUrl != null || title.isBlank() || loading) return@LaunchedEffect
        val resolved = runCatching {
            ProviderFailover.resolveImdbAndLogo(
                title = title,
                existingImdb = imdbId.orEmpty(),
                existingLogo = logo.orEmpty(),
            )
        }.getOrNull()
        if (resolved != null && resolved.logoUrl.isNotBlank()) {
            autoResolvedLogo = resolved.logoUrl
        }
    }
    val effectiveStickerUrl = initialLogoUrl ?: autoResolvedLogo

    // Mochy-grade spring entry animation for hero sticker & controls
    val entryOrigin = remember { MomePosterLaunchRegistry.consumeFresh() }
    val artworkExpand = remember(entryOrigin?.id) { Animatable(if (entryOrigin != null) 0f else 1f) }
    LaunchedEffect(entryOrigin?.id) {
        if (entryOrigin != null) {
            artworkExpand.animateTo(1f, MomeMotion.spec(MomeMotionGroup.PAGES, steady = true))
        }
    }
    val pageEnter = remember(title, artwork) { Animatable(0f) }
    LaunchedEffect(title, artwork, loading) {
        if (!loading) {
            pageEnter.animateTo(1f, MomeMotion.spec(MomeMotionGroup.PAGES))
        }
    }

    MochySwipeDismissContainer(onDismiss = onBack) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onGloballyPositioned { origin = it.positionInRoot() },
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val scope = rememberCoroutineScope()
        val haptics = rememberMomeHaptics()
        val boxWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val artHeight = (maxWidth / .95f).coerceAtMost(maxHeight * .60f)
        val toolbarHeight = statusHeight + 52.dp
        val titleHeight = (artHeight - 20.dp).coerceAtLeast(toolbarHeight + 54.dp)
        val statusHeightPx = with(density) { statusHeight.toPx() }
        val toolbarHeightPx = with(density) { toolbarHeight.toPx() }
        val titleHeightPx = with(density) { titleHeight.toPx() }

        var detailsHeightPx by remember(title) { mutableIntStateOf(0) }
        var stickerSizePx by remember(title, effectiveStickerUrl) { mutableStateOf(IntSize.Zero) }
        var stickerRootRect by remember(title, effectiveStickerUrl) { mutableStateOf<Rect?>(null) }
        var playCircleCenter by remember(title) { mutableStateOf<Offset?>(null) }
        var dockPlayCenter by remember(title) { mutableStateOf<Offset?>(null) }
        var toolbarSlotCenterInRoot by remember(showShare) {
            mutableStateOf<Offset?>(null)
        }
        var toolbarSlotSize by remember(showShare) {
            mutableStateOf(IntSize((boxWidthPx * 0.45f).toInt(), with(density) { 44.dp.toPx() }.toInt()))
        }

        // Pull-down "Full Poster Peek" overscroll physics
        val maxPeekPx = with(density) { 210.dp.toPx() }
        val peekThresholdPx = maxPeekPx * 0.52f
        var pullDownPx by remember { mutableFloatStateOf(0f) }
        var passedPeekDetent by remember { mutableStateOf(false) }
        var peekRecoveryJob by remember { mutableStateOf<Job?>(null) }
        val peekFraction: () -> Float = { (pullDownPx / peekThresholdPx).coerceIn(0f, 1f) }
        val peekConnection = remember(maxPeekPx, peekThresholdPx) {
            object : NestedScrollConnection {
                fun releasePeek(velocityY: Float) {
                    if (pullDownPx <= 0f) return
                    peekRecoveryJob?.cancel()
                    peekRecoveryJob = scope.launch {
                        animate(
                            initialValue = pullDownPx,
                            targetValue = 0f,
                            initialVelocity = velocityY.coerceIn(-400f, 400f),
                            animationSpec = spring(dampingRatio = 0.62f, stiffness = 140f),
                        ) { value, _ ->
                            pullDownPx = value
                            if (value < peekThresholdPx * 0.35f) passedPeekDetent = false
                        }
                        pullDownPx = 0f
                        passedPeekDetent = false
                    }
                }

                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y >= 0f || pullDownPx <= 0f) {
                        return Offset.Zero
                    }
                    peekRecoveryJob?.cancel()
                    val step = (available.y * 0.65f).coerceAtLeast(-pullDownPx)
                    pullDownPx = (pullDownPx + step).coerceAtLeast(0f)
                    if (pullDownPx < peekThresholdPx * 0.35f) passedPeekDetent = false
                    return Offset(0f, available.y.coerceAtLeast(step / 0.65f))
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                    val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    if (!atTop) return Offset.Zero
                    peekRecoveryJob?.cancel()
                    val ratio = (pullDownPx / maxPeekPx).coerceIn(0f, 0.90f)
                    val resistance = 0.54f * (1f - ratio * 0.85f)
                    pullDownPx = (pullDownPx + available.y * resistance).coerceIn(0f, maxPeekPx)
                    if (!passedPeekDetent && pullDownPx >= peekThresholdPx) {
                        passedPeekDetent = true
                        haptics.play(MomeHapticCue.TICK)
                    }
                    return available
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (pullDownPx <= 0f) return Velocity.Zero
                    releasePeek(available.y * 0.15f)
                    return Velocity(0f, available.y)
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (pullDownPx > 0f) releasePeek(available.y * 0.12f)
                    return Velocity.Zero
                }
            }
        }

        // Play Portal ignition state + launcher shared with Hero Play Circle, Sticky Dock & Watch rows
        var portalIgniting by remember { mutableStateOf(false) }
        var activePortalOrigin by remember { mutableStateOf(Offset.Zero) }
        val portalProgress = remember { Animatable(0f) }

        fun launchThroughPortal(triggerOrigin: Offset?, action: () -> Unit) {
            if (portalIgniting) return
            portalIgniting = true
            val resolvedOrigin = triggerOrigin ?: playCircleCenter ?: (origin + Offset(boxWidthPx * 0.5f, titleHeightPx * 0.72f))
            activePortalOrigin = resolvedOrigin - origin
            MomePlayPortalRegistry.record(
                title = title,
                artwork = image,
                stickerUrl = effectiveStickerUrl,
                stickerRect = stickerRootRect,
                playOrigin = resolvedOrigin,
                accentColor = palette.accent,
            )
            scope.launch {
                try {
                    portalProgress.snapTo(0f)
                    portalProgress.animateTo(1f, tween(durationMillis = 190, easing = MomeMotion.FastOutCubic))
                    action()
                    delay(320)
                } finally {
                    portalProgress.snapTo(0f)
                    portalIgniting = false
                }
            }
        }

        val portalPlayAction: (() -> Unit)? = onPlay?.let { fn ->
            { launchThroughPortal(playCircleCenter) { fn() } }
        }
        val latestLaunchThroughPortal by rememberUpdatedState<(Offset?, () -> Unit) -> Unit> { triggerOrigin, action ->
            launchThroughPortal(triggerOrigin, action)
        }
        val contentPortalLauncher: ((() -> Unit) -> Unit) = remember {
            { action ->
                latestLaunchThroughPortal(null, action)
            }
        }

        val restCenterY = remember(titleHeightPx, toolbarHeightPx, detailsHeightPx, stickerSizePx) {
            val padBottomPx = with(density) { 8.dp.toPx() }
            val heroH = stickerSizePx.height.toFloat().coerceAtLeast(with(density) { 48.dp.toPx() })
            (titleHeightPx - padBottomPx - detailsHeightPx.toFloat() - heroH / 2f)
                .coerceAtLeast(toolbarHeightPx + with(density) { 28.dp.toPx() })
        }
        val barCenterX = (toolbarSlotCenterInRoot?.let { it.x - origin.x } ?: (boxWidthPx / 2f))
        val barCenterY = (toolbarSlotCenterInRoot?.let { it.y - origin.y }
            ?: (statusHeightPx + with(density) { 26.dp.toPx() }))
        val travelPx = (restCenterY - barCenterY).coerceAtLeast(with(density) { 120.dp.toPx() })

        val flyProgress: () -> Float = {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / travelPx).coerceIn(0f, 1f)
        }
        val scrollProgress: () -> Float = {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / titleHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        }

        val maxBarStickerH = with(density) { 28.dp.toPx() }
        val maxBarStickerW = (toolbarSlotSize.width - with(density) { 28.dp.toPx() })
            .coerceAtLeast(with(density) { 84.dp.toPx() })
        val endScale = remember(stickerSizePx, maxBarStickerH, maxBarStickerW) {
            if (stickerSizePx.width > 0 && stickerSizePx.height > 0) {
                minOf(
                    maxBarStickerH / stickerSizePx.height.toFloat(),
                    maxBarStickerW / stickerSizePx.width.toFloat(),
                ).coerceIn(0.22f, 0.78f)
            } else 0.44f
        }
        val compactPillWidthDp = remember(stickerSizePx, endScale, maxBarStickerW) {
            val scaledW = stickerSizePx.width.toFloat() * endScale
            with(density) { (scaledW + 34.dp.toPx()).coerceIn(92.dp.toPx(), maxBarStickerW + 28.dp.toPx()).toDp() }
        }

        val record = if (supportsBlur) Modifier
            .drawWithContent {
                cardLayer.record { this@drawWithContent.drawContent() }
                drawLayer(cardLayer)
            } else Modifier

        val uiReveal: () -> Float = {
            val u = artworkExpand.value
            val expandGate = if (entryOrigin != null) smoothstepF(0.32f, 0.98f, u) else 1f
            (pageEnter.value.coerceIn(0f, 1f) * expandGate).coerceIn(0f, 1f)
        }
        val showStickyDock by remember(loading, onPlay) {
            derivedStateOf {
                !loading && onPlay != null && flyProgress() > 0.72f && peekFraction() < 0.16f && !portalIgniting
            }
        }
        val bottomDockInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()

        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val p = portalProgress.value
                    alpha = 1f - smoothstepF(0f, 0.95f, p) * 0.45f
                }
                .then(record),
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = if (entryOrigin != null) smoothstepF(0.06f, 0.72f, artworkExpand.value) else 1f
                    }
                    .background(palette.wash),
            )
            MomeHomeTopGlow(
                leftColor = palette.cornerLeft,
                rightColor = palette.cornerRight,
                visibility = {
                    val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                    val expandFade = if (entryOrigin != null) smoothstepF(0.25f, 0.9f, artworkExpand.value) else 1f
                    ((1f - scrollProgress() * 1.4f).coerceIn(0f, 1f)) * peekFade * expandFade
                },
                modifier = Modifier.fillMaxWidth().height(260.dp),
            )
            SynopsisArtwork(
                image = image,
                originArtwork = entryOrigin?.artwork,
                height = artHeight,
                palette = palette,
                listState = listState,
                scrollProgress = scrollProgress,
                expandProgress = { artworkExpand.value },
                expandOriginRect = entryOrigin?.rootRect,
                expandOriginCornerDp = entryOrigin?.cornerRadiusDp ?: 0f,
                containerOrigin = origin,
                containerWidthPx = boxWidthPx,
                peekFraction = peekFraction,
                pullPx = { pullDownPx },
                loading = loading,
                onError = { if (image == artwork && fallbackArtwork.isNotBlank() && fallbackArtwork != artwork) artworkFailed = true },
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(toolbarHeight * .78f)
                    .graphicsLayer {
                        val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                        val expandFade = if (entryOrigin != null) smoothstepF(0.25f, 0.9f, artworkExpand.value) else 1f
                        alpha = peekFade * expandFade
                    }
                    .background(
                        Brush.verticalGradient(
                            *smoothstepColorStops(
                                color = Color.Black,
                                startFrac = 0f,
                                fullFrac = 0.96f,
                                peakAlpha = palette.topShade,
                                steps = 8,
                                invert = true,
                            ),
                        ),
                    ),
            )
            CompositionLocalProvider(LocalSynopsisPlayLauncher provides contentPortalLauncher) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .springEdge(startFadeDp = 0.dp, endFadeDp = 34.dp)
                        .nestedScroll(peekConnection),
                    contentPadding = PaddingValues(
                        bottom = bottomDockInset + if (onPlay != null) 104.dp else 36.dp,
                    ),
                ) {
                    item(key = "synopsis-hero") {
                        val slotHeightDp = remember(stickerSizePx, artHeight) {
                            val measuredDp = with(density) { stickerSizePx.height.toDp() }
                            measuredDp.coerceIn(48.dp, artHeight * .30f)
                        }
                        Box(Modifier.fillMaxWidth().heightIn(min = titleHeight), contentAlignment = Alignment.BottomCenter) {
                            if (loading) {
                                MomeShimmer(Modifier.padding(bottom = 12.dp).size(200.dp, 38.dp), radius = 9.dp)
                            } else {
                                Column(
                                    Modifier.fillMaxWidth().padding(top = toolbarHeight, bottom = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    // Invisible layout spacer matching flying sticker resting height above details row
                                    Spacer(Modifier.height(slotHeightDp))
                                    val line = details.filter(String::isNotBlank).distinct().joinToString("  ·  ")
                                    if (line.isNotEmpty()) Text(
                                        line,
                                        Modifier
                                            .padding(start = 24.dp, end = 24.dp, top = 5.dp)
                                            .onSizeChanged { detailsHeightPx = it.height }
                                            .graphicsLayer {
                                                val t = flyProgress()
                                                val enter = uiReveal()
                                                val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                                                alpha = ((1f - t * 2.5f).coerceIn(0f, 1f)) * enter * peekFade
                                                translationY = -t * with(density) { 10.dp.toPx() } +
                                                    (1f - enter) * with(density) { 10.dp.toPx() } +
                                                    pullDownPx * 0.28f
                                            },
                                        color = Color.White.copy(.82f), style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (portalPlayAction != null || onDownload != null || loading || secondaryAction != null || onSave != null) {
                        item(key = "synopsis-actions") {
                            Box(
                                Modifier.graphicsLayer {
                                    val enter = uiReveal()
                                    val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                                    alpha = enter * peekFade
                                    translationY = (1f - enter) * with(density) { 14.dp.toPx() } + pullDownPx * 0.34f
                                    val s = 0.94f + 0.06f * enter
                                    scaleX = s
                                    scaleY = s
                                },
                            ) {
                                SynopsisActions(
                                    secondary = secondaryAction,
                                    play = portalPlayAction,
                                    playLabel = playLabel,
                                    accent = palette.accent,
                                    onPlayPositioned = { playCircleCenter = it },
                                    download = onDownload,
                                    save = onSave,
                                    saved = saved,
                                    loading = loading,
                                )
                            }
                        }
                    }
                    content(palette)
                }
            }
        }

        SynopsisTopFade(
            backdrop, origin, palette.wash,
            Modifier.fillMaxWidth().height(toolbarHeight + 16.dp).graphicsLayer {
                val t = flyProgress()
                val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                alpha = ((t - 0.35f) / 0.50f).coerceIn(0f, 1f) * peekFade * (1f - portalProgress.value * 0.72f)
            },
        )
        SynopsisToolbar(
            backdrop = backdrop,
            origin = origin,
            title = title,
            pillFraction = {
                val t = flyProgress()
                ((t - 0.48f) / 0.48f).coerceIn(0f, 1f)
            },
            pillWidth = compactPillWidthDp,
            onCenterSlotPositioned = { centerOffset, size ->
                toolbarSlotCenterInRoot = centerOffset
                toolbarSlotSize = size
            },
            share = showShare,
            back = onBack,
            refresh = onRefresh,
            explore = onExplore,
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                .height(52.dp)
                .graphicsLayer {
                    val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                    val expandFade = if (entryOrigin != null) smoothstepF(0.28f, 0.96f, artworkExpand.value) else 1f
                    alpha = peekFade * expandFade * (1f - portalProgress.value * 0.78f)
                    translationY = -pullDownPx * 0.12f
                },
        )

        // Smooth bottom mist behind the floating dock so scrolled content never cuts flat
        if (onPlay != null && !loading) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(92.dp + bottomDockInset)
                    .graphicsLayer {
                        val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                        alpha = peekFade * (1f - portalProgress.value)
                    }
                    .background(
                        Brush.verticalGradient(
                            *smoothstepColorStops(
                                color = palette.wash,
                                startFrac = 0f,
                                fullFrac = 0.92f,
                                peakAlpha = 0.94f,
                                steps = 10,
                            ),
                        ),
                    ),
            )
        }

        // Sticky Liquid Glass bottom dock when scrolled down past hero actions
        AnimatedVisibility(
            visible = showStickyDock,
            enter = slideInVertically(MomeMotion.NavSlide) { it / 2 } +
                fadeIn(tween(220, easing = MomeMotion.FastOutCubic)) +
                scaleIn(initialScale = 0.94f, animationSpec = tween(240, easing = MomeMotion.FastOutCubic)),
            exit = slideOutVertically(tween(200, easing = MomeMotion.FastOutCubic)) { it / 2 } +
                fadeOut(tween(170)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            SynopsisStickyDock(
                backdrop = backdrop,
                origin = origin,
                artwork = image,
                title = title,
                subtitle = details.firstOrNull(String::isNotBlank),
                playLabel = playLabel,
                palette = palette,
                saved = saved,
                onPlayPositioned = { dockPlayCenter = it },
                onPlay = { launchThroughPortal(dockPlayCenter) { onPlay?.invoke() } },
                onSave = onSave,
            )
        }

        // Play portal cinema iris wash right beneath the floating PNG wordmark
        if (portalProgress.value > 0.001f) {
            Canvas(Modifier.matchParentSize()) {
                val p = portalProgress.value.coerceIn(0f, 1f)
                val eased = MomeMotion.FastOutCubic.transform(p)
                drawRect(Color(0xFF090A0E).copy(alpha = smoothstepF(0f, 0.92f, p) * 0.94f))
                val maxR = hypot(size.width.toDouble(), size.height.toDouble()).toFloat() * 0.95f
                val r = lerp(24.dp.toPx(), maxR, eased)
                val center = activePortalOrigin.takeIf { it != Offset.Zero }
                    ?: Offset(size.width * 0.5f, size.height * 0.55f)
                drawCircle(
                    color = palette.accent.copy(alpha = (1f - eased * 0.72f) * 0.42f),
                    radius = r,
                    center = center,
                    style = Stroke(width = lerp(4.dp.toPx(), 1.5.dp.toPx(), eased)),
                )
                drawCircle(
                    color = Color.White.copy(alpha = (1f - eased) * 0.24f),
                    radius = (r * 0.92f).coerceAtLeast(1f),
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }

        // Hero PNG sticker continuously gliding from poster center into toolbar pill box on scroll
        if (!loading && title.isNotBlank()) {
            val heroMaxWidthDp = maxWidth * 0.78f
            val heroMaxHeightDp = artHeight * .28f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .onSizeChanged { stickerSizePx = it }
                    .graphicsLayer {
                        val t = flyProgress()
                        val eased = MomeMotion.FastOutCubic.transform(t)
                        val enter = uiReveal()
                        val peekFade = 1f - smoothstepF(0.05f, 0.55f, peekFraction())
                        val entryScale = 0.88f + 0.12f * enter
                        val portalPulse = 1f + portalProgress.value * 0.05f
                        val curScale = lerp(entryScale, endScale, eased) * portalPulse
                        val arcLift = sin(t * PI).toFloat() * with(density) { 12.dp.toPx() }
                        val cx = lerp(boxWidthPx / 2f, barCenterX, eased)
                        val cy = lerp(restCenterY, barCenterY, eased) - arcLift + pullDownPx * 0.24f
                        translationX = cx - boxWidthPx / 2f
                        translationY = cy - stickerSizePx.height / 2f
                        scaleX = curScale
                        scaleY = curScale
                        transformOrigin = TransformOrigin.Center
                        alpha = if (portalProgress.value > 0.01f) 1f else enter * peekFade
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.onGloballyPositioned { coords ->
                        if (coords.isAttached) stickerRootRect = coords.boundsInRoot()
                    },
                ) {
                    AnimatedContent(
                        targetState = effectiveStickerUrl,
                        transitionSpec = {
                            fadeIn(tween(240)) togetherWith fadeOut(tween(150))
                        },
                        label = "heroStickerCrossfade",
                    ) { stickerUrl ->
                        SynopsisWordmark(
                            title = title,
                            logo = stickerUrl,
                            maxWidth = heroMaxWidthDp,
                            maxHeight = heroMaxHeightDp,
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun SynopsisArtwork(
    image: String,
    originArtwork: String?,
    height: Dp,
    palette: SynopsisPalette,
    listState: LazyListState,
    scrollProgress: () -> Float,
    expandProgress: () -> Float,
    expandOriginRect: Rect?,
    expandOriginCornerDp: Float,
    containerOrigin: Offset,
    containerWidthPx: Float,
    peekFraction: () -> Float,
    pullPx: () -> Float,
    loading: Boolean,
    onError: () -> Unit,
) {
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val heightPx = with(density) { height.toPx() }
    val blurDp by remember {
        derivedStateOf {
            (22f * (1f - peekFraction())).let { (it / 2f).roundToInt() * 2f }.coerceIn(0f, 22f)
        }
    }
    val expandU = expandProgress()
    val cornerDp = if (expandOriginRect != null && expandU < 0.995f) {
        lerp(expandOriginCornerDp, 0f, smoothstepF(0f, 0.88f, expandU))
    } else 0f

    Box(
        Modifier.layout { measurable, constraints ->
            val u = expandProgress().coerceIn(0f, 1f)
            if (expandOriginRect != null && u < 0.999f) {
                val sLeft = expandOriginRect.left - containerOrigin.x
                val sTop = expandOriginRect.top - containerOrigin.y
                val sRight = expandOriginRect.right - containerOrigin.x
                val sBottom = expandOriginRect.bottom - containerOrigin.y
                val curLeft = lerp(sLeft, 0f, u)
                val curTop = lerp(sTop, 0f, u)
                val curRight = lerp(sRight, containerWidthPx, u)
                val curBottom = lerp(sBottom, heightPx, u)
                val w = (curRight - curLeft).roundToInt().coerceAtLeast(1)
                val h = (curBottom - curTop).roundToInt().coerceAtLeast(1)
                val outerW = constraints.maxWidth.coerceAtLeast(w)
                val outerH = maxOf(constraints.maxHeight, curBottom.roundToInt(), heightPx.roundToInt()).coerceAtLeast(h)
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(outerW, outerH) {
                    placeable.place(curLeft.roundToInt(), curTop.roundToInt())
                }
            } else {
                val extraH = (pullPx() * 0.88f).roundToInt().coerceAtLeast(0)
                val w = constraints.maxWidth.coerceAtLeast(1)
                val h = (heightPx.roundToInt() + extraH).coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) {
                    placeable.place(0, 0)
                }
            }
        },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val u = expandProgress().coerceIn(0f, 1f)
                    if (expandOriginRect == null || u >= 0.999f) {
                        val p = scrollProgress()
                        val peek = peekFraction()
                        translationY = if (listState.firstVisibleItemIndex == 0) {
                            -listState.firstVisibleItemScrollOffset.toFloat() * 0.85f
                        } else {
                            -size.height
                        }
                        val zoom = 1f + p * 0.16f + peek * 0.05f
                        scaleX = zoom
                        scaleY = zoom
                        transformOrigin = TransformOrigin(0.5f, 0.35f)
                        renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) momeCachedBlurEffect(p * 18f) else null
                    } else if (cornerDp > 0.25f) {
                        shape = RoundedCornerShape(cornerDp.dp)
                        clip = true
                    }
                }
                .clipToBounds(),
        ) {
        if (!originArtwork.isNullOrBlank() && originArtwork != image && expandU < 0.96f) {
            val originReq = remember(originArtwork, context) {
                ImageRequest.Builder(context)
                    .data(originArtwork)
                    .size(640, 960)
                    .build()
            }
            AsyncImage(
                originReq,
                null,
                Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
        if (image.isNotBlank()) {
            val request = remember(image, context) {
                ImageRequest.Builder(context)
                    .data(image)
                    .size(1080, 1280)
                    .crossfade(180)
                    .build()
            }
            val heroModifier = if (Build.VERSION.SDK_INT >= 33 && blurDp >= 1f) {
                Modifier.matchParentSize().progressiveVerticalBlur(maxRadiusDp = blurDp, growDown = true, startFrac = 0.48f, ramp = 0.48f)
            } else {
                Modifier.matchParentSize()
            }
            AsyncImage(
                request,
                null,
                heroModifier.graphicsLayer {
                    if (!originArtwork.isNullOrBlank() && originArtwork != image && expandU < 0.96f) {
                        alpha = smoothstepF(0.25f, 0.92f, expandU)
                    }
                },
                contentScale = ContentScale.Crop,
                onError = { onError() },
            )
            if (Build.VERSION.SDK_INT in Build.VERSION_CODES.S until 33 && blurDp >= 1f) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            compositingStrategy = CompositingStrategy.Offscreen
                            alpha = (blurDp / 22f).coerceIn(0f, 1f)
                        }
                        .drawWithCache {
                            val mask = Brush.verticalGradient(*smoothstepColorStops(Color.Black, 0.48f, 0.88f, 1f, steps = 9))
                            onDrawWithContent {
                                drawContent()
                                drawRect(mask, blendMode = BlendMode.DstIn)
                            }
                        },
                ) {
                    AsyncImage(
                        request,
                        null,
                        Modifier.matchParentSize().blur(24.dp, BlurredEdgeTreatment.Rectangle),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        } else if (loading) {
            MomeShimmer(Modifier.matchParentSize(), radius = 0.dp)
        }
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val u = expandProgress().coerceIn(0f, 1f)
                    val expandFade = if (expandOriginRect != null) smoothstepF(0.24f, 0.92f, u) else 1f
                    val peekFade = 1f - smoothstepF(0.14f, 0.86f, peekFraction())
                    alpha = expandFade * peekFade
                }
                .background(
                    Brush.verticalGradient(
                        *smoothstepColorStops(palette.wash, startFrac = 0.48f, fullFrac = 0.98f, peakAlpha = 1f, steps = 12),
                    ),
                ),
        )
        }
    }
}

@Composable
private fun SynopsisStickyDock(
    backdrop: GraphicsLayer?,
    origin: Offset,
    artwork: String,
    title: String,
    subtitle: String?,
    playLabel: String,
    palette: SynopsisPalette,
    saved: Boolean,
    onPlayPositioned: (Offset) -> Unit,
    onPlay: () -> Unit,
    onSave: (() -> Unit)?,
) {
    val haptics = rememberMomeHaptics()
    var saveBurstCount by remember { mutableIntStateOf(0) }
    val accentBg = if (palette.accent.alpha > 0.1f) palette.accent else MomeButtonTint

    SynopsisGlassSurface(
        backdrop = backdrop,
        origin = origin,
        modifier = Modifier
            .widthIn(max = 390.dp)
            .fillMaxWidth()
            .height(58.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (artwork.isNotBlank()) {
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 32.dp, height = 42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = Color.White.copy(alpha = 0.66f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onSave != null) {
                Box(contentAlignment = Alignment.Center) {
                    SynopsisCircleButton(
                        glyph = MomeGlyphKind.Bookmark,
                        active = saved,
                        accent = accentBg,
                        label = if (saved) "Remove from watchlist" else "Add to watchlist",
                        size = 40.dp,
                        tint = Color.White,
                        action = {
                            if (!saved) {
                                saveBurstCount++
                                haptics.play(MomeHapticCue.LIKE)
                            } else {
                                haptics.play(MomeHapticCue.UNLIKE)
                            }
                            onSave()
                        },
                    )
                    MomeLikeBurstOverlay(
                        triggerCount = saveBurstCount,
                        accent = Color(0xFFFF4068),
                        modifier = Modifier.size(68.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) onPlayPositioned(coords.boundsInRoot().center)
                    }
                    .press3DTouchLamp(maxTilt = 5f, pressedScale = 0.94f, lampStrength = 0.22f)
                    .clip(CircleShape)
                    .background(accentBg)
                    .chromeHairline(-1f, color = Color.White.copy(alpha = 0.22f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            haptics.play(MomeHapticCue.PLAY)
                            onPlay()
                        },
                    )
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MomeCreativeGlyph(
                    kind = MomeGlyphKind.Play,
                    color = Color.White,
                    accent = accentBg,
                    size = 13.dp,
                )
                Text(
                    text = playLabel,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SynopsisWordmark(title: String, logo: String?, maxWidth: Dp, maxHeight: Dp) {
    val text: @Composable () -> Unit = {
        Text(
            title,
            Modifier.widthIn(max = maxWidth).padding(horizontal = 16.dp),
            style = MaterialTheme.typography.displayLarge,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (logo == null) text() else SubcomposeAsyncImage(
        model = logo,
        contentDescription = title,
        contentScale = ContentScale.Fit,
        alignment = Alignment.Center,
        loading = { text() },
        error = { text() },
        success = { state ->
            val ratio = state.painter.intrinsicSize.let { sz ->
                if (sz.width > 1f && sz.height > 1f) (sz.width / sz.height).coerceIn(0.6f, 6f) else 2.6f
            }
            val heightFromW = (maxWidth / ratio)
            val targetH = minOf(maxHeight, heightFromW).coerceAtLeast(36.dp)
            val targetW = (targetH * ratio).coerceAtMost(maxWidth)
            SubcomposeAsyncImageContent(Modifier.size(width = targetW, height = targetH))
        },
    )
}

@Composable
private fun SynopsisToolbar(
    backdrop: GraphicsLayer?,
    origin: Offset,
    title: String,
    pillFraction: () -> Float,
    pillWidth: Dp,
    onCenterSlotPositioned: (Offset, IntSize) -> Unit,
    share: Boolean,
    back: () -> Unit,
    refresh: (() -> Unit)?,
    explore: (() -> Unit)?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    var more by remember(title) { mutableStateOf(false) }
    Row(modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        SynopsisGlassSurface(backdrop, origin, Modifier.size(44.dp)) {
            IconButton(onClick = back, modifier = Modifier.size(44.dp)) {
                MomeCreativeGlyph(MomeGlyphKind.Back, color = Color.White, size = 21.dp)
            }
        }
        Box(
            Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .onGloballyPositioned { coords ->
                    val root = coords.positionInRoot()
                    onCenterSlotPositioned(
                        Offset(root.x + coords.size.width / 2f, root.y + coords.size.height / 2f),
                        coords.size,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // Compact frosted pill box fades/scales smoothly right behind the landed PNG sticker
            SynopsisGlassSurface(
                backdrop = backdrop,
                origin = origin,
                modifier = Modifier
                    .width(pillWidth)
                    .height(44.dp)
                    .graphicsLayer {
                        val f = pillFraction()
                        alpha = f
                        val s = 0.86f + 0.14f * f
                        scaleX = s
                        scaleY = s
                    },
            ) {}
        }
        if (share) {
            Box {
                SynopsisGlassSurface(backdrop, origin, Modifier.height(44.dp)) {
                    Row(
                        Modifier.padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { shareWatchTitle(context, title) }, modifier = Modifier.size(44.dp)) {
                            MomeCreativeGlyph(MomeGlyphKind.Share, color = Color.White, size = 19.dp)
                        }
                        IconButton(onClick = { more = true }, modifier = Modifier.size(44.dp)) {
                            MomeCreativeGlyph(MomeGlyphKind.More, color = Color.White, size = 19.dp)
                        }
                    }
                }
                MomeMenu(more, { more = false }) {
                    if (refresh != null) DropdownMenuItem(
                        text = { Text("Refresh details") },
                        onClick = { more = false; refresh() },
                    )
                    if (explore != null) DropdownMenuItem(
                        text = { Text("Explore") },
                        onClick = { more = false; explore() },
                    )
                    DropdownMenuItem(
                        text = { Text("Share title") },
                        onClick = { more = false; shareWatchTitle(context, title) },
                    )
                }
            }
        } else {
            Spacer(Modifier.size(44.dp))
        }
    }
}

@Composable
private fun SynopsisActions(
    secondary: SynopsisAction?,
    play: (() -> Unit)?,
    playLabel: String,
    accent: Color = MomeButtonTint,
    onPlayPositioned: (Offset) -> Unit = {},
    download: (() -> Unit)?,
    save: (() -> Unit)?,
    saved: Boolean,
    loading: Boolean,
) {
    val haptics = rememberMomeHaptics()
    var saveBurstCount by remember { mutableIntStateOf(0) }
    val resolvedAccent = accent.takeIf { it.alpha > 0.1f } ?: MomeButtonTint
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            for ((index, size) in listOf(50.dp, 72.dp, 50.dp, 50.dp).withIndex()) {
                key(index) { MomeShimmer(Modifier.size(size), radius = size / 2) }
            }
        } else {
            SynopsisCircleButton(
                glyph = if (secondary == null || secondary.icon == R.drawable.ic_explore) MomeGlyphKind.Explore else null,
                icon = secondary?.icon,
                accent = resolvedAccent,
                label = secondary?.label ?: "Explore",
                size = 50.dp,
                tint = Color.White,
                action = secondary?.onClick?.let { fn ->
                    {
                        haptics.play(MomeHapticCue.TAP)
                        fn()
                    }
                },
            )
            SynopsisPlayCircle(
                play = play?.let { fn ->
                    {
                        haptics.play(MomeHapticCue.PLAY)
                        fn()
                    }
                },
                playLabel = playLabel,
                accent = resolvedAccent,
                size = 72.dp,
                modifier = Modifier.onGloballyPositioned { coords ->
                    if (coords.isAttached) onPlayPositioned(coords.boundsInRoot().center)
                },
            )
            if (download != null) {
                SynopsisCircleButton(
                    glyph = MomeGlyphKind.Download,
                    accent = resolvedAccent,
                    label = "Download",
                    size = 50.dp,
                    tint = Color.White,
                    action = {
                        haptics.play(MomeHapticCue.TAP)
                        download()
                    },
                )
            }
            Box(contentAlignment = Alignment.Center) {
                SynopsisCircleButton(
                    glyph = MomeGlyphKind.Bookmark,
                    active = saved,
                    accent = resolvedAccent,
                    label = if (saved) "Remove from watchlist" else "Add to watchlist",
                    size = 50.dp,
                    tint = Color.White,
                    action = save?.let { fn ->
                        {
                            if (!saved) {
                                saveBurstCount++
                                haptics.play(MomeHapticCue.LIKE)
                            } else {
                                haptics.play(MomeHapticCue.UNLIKE)
                            }
                            fn()
                        }
                    },
                )
                MomeLikeBurstOverlay(
                    triggerCount = saveBurstCount,
                    accent = Color(0xFFFF4068),
                    modifier = Modifier.size(88.dp),
                )
            }
        }
    }
}

@Composable
private fun SynopsisCircleButton(
    glyph: MomeGlyphKind? = null,
    icon: Int? = null,
    active: Boolean = false,
    accent: Color = MomeButtonTint,
    label: String,
    size: Dp = 52.dp,
    tint: Color = Color.White,
    action: (() -> Unit)?,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(size)
            .press3DTouchLamp(maxTilt = 6f, pressedScale = 0.93f, lampStrength = 0.22f, enabled = action != null)
            .clip(CircleShape)
            .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.74f), CircleShape)
            .frostGrainOverlay()
            .chromeHairline(-1f, color = Color.White.copy(alpha = if (active) 0.22f else 0.08f))
            .clickable(
                enabled = action != null,
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = label,
            ) {
                action?.invoke()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (glyph != null) {
            MomeCreativeGlyph(
                kind = glyph,
                color = tint,
                accent = accent,
                active = active || (glyph == MomeGlyphKind.Download && pressed),
                size = 21.dp,
            )
        } else if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SynopsisPlayCircle(
    play: (() -> Unit)?,
    playLabel: String,
    accent: Color = MomeButtonTint,
    size: Dp = 72.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .press3DTouchLamp(maxTilt = 7.5f, pressedScale = 0.94f, lampStrength = 0.20f, enabled = play != null)
            .clip(CircleShape)
            .clickable(enabled = play != null, interactionSource = remember { MutableInteractionSource() }, indication = null) {
                play?.invoke()
            }
            .semantics { contentDescription = playLabel },
        contentAlignment = Alignment.Center,
    ) {
        MomeHeroPlayGlyphCanvas(
            accent = accent,
            enabled = play != null,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun SynopsisAbout(
    description: String,
    palette: SynopsisPalette,
    tagline: String = "",
) {
    val haptics = rememberMomeHaptics()
    var expanded by remember(description) { mutableStateOf(false) }
    var clipped by remember(description) { mutableStateOf(false) }
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 220, easing = MomeMotion.FastOutCubic),
        label = "aboutChevron",
    )
    val accent = palette.accent.takeIf { it.alpha > 0.1f } ?: MomeButtonTint
    val canExpand = clipped || expanded
    val cardShape = RoundedCornerShape(20.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canExpand) {
                    Modifier.pressAction(tiltDeg = 2.8f, lampStrength = 0.08f) {
                        haptics.play(MomeHapticCue.TICK)
                        expanded = !expanded
                    }
                } else Modifier,
            )
            .clip(cardShape)
            .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.62f), cardShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.06f), Color.Transparent),
                ),
            )
            .frostGrainOverlay()
            .chromeHairline(20f, color = Color.White.copy(alpha = 0.11f))
            .animateContentSize(animationSpec = MomeMotion.spec(MomeMotionGroup.SHEETS))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(width = 3.dp, height = 14.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Text(
                text = "STORYLINE",
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.9.sp,
            )
        }
        if (tagline.isNotBlank()) {
            Text(
                text = "“$tagline”",
                color = Color.White.copy(alpha = 0.90f),
                fontSize = 13.5.sp,
                fontStyle = FontStyle.Italic,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
            )
        }
        Box {
            Text(
                text = description,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (!expanded && clipped) {
                            Modifier
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0.0f to Color.Black,
                                            0.62f to Color.Black,
                                            1.0f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        } else Modifier,
                    ),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                ),
                fontWeight = FontWeight.Normal,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Clip,
                onTextLayout = { if (!expanded) clipped = it.hasVisualOverflow },
            )
        }
        if (canExpand) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f), CircleShape)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = if (expanded) "Show less" else "Read full synopsis",
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    painter = painterResource(R.drawable.expand_more),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier
                        .size(14.dp)
                        .rotate(chevronRot),
                )
            }
        }
    }
}
