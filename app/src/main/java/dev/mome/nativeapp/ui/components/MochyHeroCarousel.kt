package dev.mome.nativeapp.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import dev.mome.nativeapp.MomeFastCache
import dev.mome.nativeapp.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@Immutable
internal data class MochyHeroSlide(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String,
    val badgeLabel: String = "Featured",
    val thumbUrl: String? = null,
    val logoUrl: String? = null,
    val imdbId: String? = null,
    val genres: List<String> = emptyList(),
    val onOpen: () -> Unit,
)

private const val MochyHeroFraction = 0.60f
private val MochyHeroSectionTuck = 7.dp
private val MochyHeroSlideEasing = CubicBezierEasing(0.32f, 0f, 0.15f, 1f)
private const val MochyHeroSlideMillis = 1150
private const val MochyHeroAdvanceMillis = 5500L
private const val MochyHeroStillFrom = 0.08f
private const val MochyHeroDim = 0.14f

// ScrollAwayCover constants calibrated from Mochy
private const val CoverZoom = 0.22f
private const val CoverFadeFrom = 0.20f
private const val CoverFadeTo = 0.85f
private const val CoverDim = 0.22f
private const val CoverSoftRadius = 26f

// PageWipe constants calibrated from Mochy
private const val PageMediaTravel = 0.18f
private const val PageTextTravel = 0.42f
private const val PageWipeFeather = 0.55f
private const val PageWipeTrail = 0.25f
private val PageSwitchBlur = 16.dp
private const val PageWipeCurveReach = 0.60f
private const val PageWipeFlat = 0.04f
private const val PageWipeSettled = 0.001f
private const val PageWipeHidden = 0.999f
private val FeatherEase = floatArrayOf(0f, 0.104f, 0.352f, 0.648f, 0.896f, 1f)

// Gacha "Roll" geometry calibrated from Mochy (527pt reference frame)
private const val GachaDesignHeight = 527f
private const val GachaItemSize = 187f
private const val GachaFocusSize = 221f
private const val GachaPitch = 207f
private const val GachaFocusGap = 17f
private const val GachaCenterY = 230.5f
private const val GachaOverhang = 28f
private const val GachaCornerRadius = 25f
private const val GachaPointerX = 120f
private const val GachaPointerY = 236f
private const val GachaPointerWidth = 64f
private const val GachaPointerHeight = 70f

private const val GachaCandidates = 10
private const val GachaMinPool = 4
private const val GachaMinRollMillis = 3200
private const val GachaMaxRollMillis = 6800
private val GachaRollEasing = CubicBezierEasing(0.15f, 0.45f, 0.2f, 1f)
private const val IdleStepSeconds = 1f / 30f
private const val IdleWakeMillis = 28L
private const val TopShadeEnd = 0.44f
private const val BottomShadeStart = 0.56f
private val WashStops = floatArrayOf(0f, 0.5f, 1f)
private val WanderStops = floatArrayOf(0f, 0.5f, 1f)
private val GlowStops = floatArrayOf(0f, 0.45f, 1f)
private val GachaPointerColor = Color(0xFFF0908D)
private val GachaPipColor = Color(0xFF3C3C3C)

@Composable
internal fun mochyHeroHeight(): Dp =
    (LocalConfiguration.current.screenHeightDp * MochyHeroFraction).dp.coerceIn(452.dp, 548.dp)

/**
 * Full-bleed Mochy Hero Slider featuring curved feathered PageWipe transitions, media/text
 * parallax drift, ScrollAwayCover zoom+blur+dissolve, live adaptive palette callbacks,
 * and Mochy's interactive slot-drum "Roll" Gacha movie discover page.
 */
@Composable
internal fun MochyHeroCarousel(
    slides: List<MochyHeroSlide>,
    gachaPool: List<MochyHeroSlide>,
    scrollProgress: () -> Float,
    palette: SynopsisPalette? = null,
    dynamicBg: Boolean = true,
    onActiveArtwork: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (slides.isEmpty()) return

    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    val scope = rememberCoroutineScope()
    val heroHeight = mochyHeroHeight()
    val showGacha = gachaPool.size >= GachaMinPool
    val pageCount = slides.size + if (showGacha) 1 else 0
    val singlePage = pageCount <= 1

    val gacha = remember { GachaRollState() }
    val sounds = remember { MochyGachaSounds(context.applicationContext) }
    DisposableEffect(sounds) { onDispose { sounds.release() } }
    LaunchedEffect(showGacha) { if (showGacha) sounds.prepare() }
    LaunchedEffect(gachaPool) {
        if (gacha.phase != GachaRollPhase.Idle) return@LaunchedEffect
        val available = gachaPool.distinctBy { it.id }.size
        if (gacha.candidates.isEmpty() || (gacha.candidates.size < GachaCandidates && available > gacha.candidates.size)) {
            gacha.candidates = gachaPool.distinctBy { it.id }.shuffled().take(GachaCandidates)
        }
    }

    LaunchedEffect(gacha) {
        var lastTickTime = 0L
        snapshotFlow { gacha.reel.value.roundToInt() }
            .drop(1)
            .collect {
                if (gacha.phase != GachaRollPhase.Rolling) return@collect
                sounds.tick()
                val now = SystemClock.uptimeMillis()
                if (now - lastTickTime >= 45L) {
                    lastTickTime = now
                    haptics.play(MomeHapticCue.TICK)
                }
                launch {
                    gacha.pointerKick.snapTo(1f)
                    gacha.pointerKick.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 900f))
                }
            }
    }

    fun triggerRoll() {
        if (gacha.phase == GachaRollPhase.Rolling || gacha.candidates.size < 2) return
        scope.launch {
            gacha.phase = GachaRollPhase.Rolling
            sounds.prepare()
            try {
                gacha.candidates = refreshGachaCandidates(gacha, gachaPool)
                val candidates = gacha.candidates
                val count = candidates.size
                val winner = Random.nextInt(count)
                val duration = Random.nextInt(GachaMinRollMillis, GachaMaxRollMillis + 1)
                val start = gacha.reel.value.roundToInt()
                gacha.reel.snapTo(start.toFloat())
                val spins = count * (2 + duration / 2300)
                val landing = start + spins + (winner - (start + spins)).mod(count)
                gacha.reel.animateTo(landing.toFloat(), tween(duration, easing = GachaRollEasing))

                val won = candidates[winner]
                gacha.result = won
                gacha.phase = GachaRollPhase.Landed
                sounds.win()
                haptics.play(MomeHapticCue.CONFIRM)
                launch {
                    gacha.landPop.snapTo(1f)
                    gacha.landPop.animateTo(1.1f, tween(120))
                    gacha.landPop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 320f))
                }
                launch {
                    gacha.burst.snapTo(0.001f)
                    gacha.burst.animateTo(1f, tween(1100, easing = CubicBezierEasing(0.2f, 0.7f, 0.3f, 1f)))
                    gacha.burst.snapTo(0f)
                }
            } finally {
                if (gacha.phase == GachaRollPhase.Rolling) gacha.phase = GachaRollPhase.Idle
            }
        }
    }

    val latestRoll = rememberUpdatedState { triggerRoll() }
    val onRoll = remember { { latestRoll.value() } }

    val pagerState = rememberPagerState(
        initialPage = if (singlePage) 0 else (Int.MAX_VALUE / 2) - ((Int.MAX_VALUE / 2) % pageCount),
        pageCount = { if (singlePage) 1 else Int.MAX_VALUE },
    )
    val dragging by pagerState.interactionSource.collectIsDraggedAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var alignedCount by remember { mutableIntStateOf(pageCount) }
    LaunchedEffect(pageCount) {
        if (pageCount != alignedCount && pageCount > 1 && !dragging && gacha.phase == GachaRollPhase.Idle) {
            val prev = alignedCount.coerceAtLeast(1)
            val desiredMod = pagerState.currentPage.mod(prev).coerceIn(0, pageCount - 1)
            val targetPage = (Int.MAX_VALUE / 2) - ((Int.MAX_VALUE / 2) % pageCount) + desiredMod
            pagerState.scrollToPage(targetPage)
            alignedCount = pageCount
        }
    }

    LaunchedEffect(pagerState.currentPage, slides, gacha.result, showGacha) {
        val modIndex = pagerState.currentPage.mod(pageCount)
        val art = if (showGacha && modIndex == slides.size) {
            gacha.result?.imageUrl ?: gacha.candidates.firstOrNull()?.imageUrl.orEmpty()
        } else {
            slides.getOrNull(modIndex)?.imageUrl.orEmpty()
        }
        if (art.isNotBlank()) onActiveArtwork?.invoke(art)

        if (!singlePage) {
            val nextIndex = (modIndex + 1).mod(pageCount)
            val nextUrl = if (showGacha && nextIndex == slides.size) {
                gacha.candidates.firstOrNull()?.imageUrl
            } else {
                slides.getOrNull(nextIndex)?.imageUrl
            }
            if (!nextUrl.isNullOrBlank()) {
                MomeFastCache.prefetchImages(context, listOf(nextUrl))
            }
        }
    }

    if (!singlePage) {
        LaunchedEffect(pagerState, pageCount, dragging, gacha.phase, lifecycle) {
            if (dragging) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val onGacha = showGacha && pagerState.currentPage.mod(pageCount) == slides.size
                    if (onGacha && gacha.phase != GachaRollPhase.Idle) return@repeatOnLifecycle
                    delay(if (onGacha) MochyHeroAdvanceMillis * 2 else MochyHeroAdvanceMillis)
                    if (scrollProgress() > MochyHeroStillFrom) continue
                    pagerState.animateScrollToPage(
                        pagerState.currentPage + 1,
                        animationSpec = tween(MochyHeroSlideMillis, easing = MochyHeroSlideEasing),
                    )
                }
            }
        }
    }

    var userSwipe by remember { mutableStateOf(false) }
    LaunchedEffect(dragging) { if (dragging) userSwipe = true }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.collect { if (!it) userSwipe = false }
    }
    val wipeCurve by animateFloatAsState(if (userSwipe) 1f else 0f, tween(260), label = "heroWipeCurve")

    val edgeBlur = dynamicBg && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val activeSlot = pagerState.currentPage.mod(pageCount)
    val washTarget = if (dynamicBg && palette != null) palette.wash else MomeBlack

    MochyScrollAwayCover(
        progress = scrollProgress,
        follow = 0.14f,
        softFrom = MochyHeroStillFrom,
        blurEnabled = edgeBlur,
        washTarget = washTarget,
        modifier = modifier
            .heroTuck()
            .fillMaxWidth()
            .height(heroHeight),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(if (dynamicBg) androidx.compose.ui.graphics.RectangleShape else HomeHeroShape)
                .background(washTarget),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !singlePage && gacha.phase != GachaRollPhase.Rolling,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val idx = page.mod(pageCount)
                val pageOffset = { pagerState.offsetOf(page) }
                if (showGacha && idx == slides.size) {
                    MochyGachaPage(
                        state = gacha,
                        pageOffset = pageOffset,
                        isScrolledOff = { scrollProgress() >= 0.95f },
                        wipeCurve = { wipeCurve },
                        transitionBlur = edgeBlur,
                        washTarget = washTarget,
                        onRoll = onRoll,
                    )
                } else {
                    val slide = slides[idx]
                    MochyHeroSlidePage(
                        slide = slide,
                        pageOffset = pageOffset,
                        wipeCurve = { wipeCurve },
                        edgeBlur = edgeBlur,
                        palette = palette,
                        dynamicBg = dynamicBg,
                    )
                }
            }

            if (pageCount > 1) {
                MochyHeroIndicators(
                    totalSlides = slides.size,
                    hasGacha = showGacha,
                    activeIndex = activeSlot,
                    onSelect = { targetSlot ->
                        if (gacha.phase == GachaRollPhase.Rolling) return@MochyHeroIndicators
                        scope.launch {
                            val currentMod = pagerState.currentPage.mod(pageCount)
                            val delta = targetSlot - currentMod
                            if (delta != 0) {
                                pagerState.animateScrollToPage(
                                    pagerState.currentPage + delta,
                                    animationSpec = tween(720, easing = MochyHeroSlideEasing),
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp),
                )
            }
        }
    }
}

private fun PagerState.offsetOf(page: Int): Float =
    (page - currentPage) - currentPageOffsetFraction

private fun Modifier.heroTuck(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val tuck = MochyHeroSectionTuck.roundToPx()
    layout(placeable.width, (placeable.height - tuck).coerceAtLeast(0)) {
        placeable.place(0, 0)
    }
}

@Composable
private fun MochyScrollAwayCover(
    progress: () -> Float,
    follow: Float,
    softFrom: Float,
    blurEnabled: Boolean,
    washTarget: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clipToBounds()
            .graphicsLayer {
                val p = progress().coerceIn(0f, 1f)
                translationY = p * size.height * follow
                val zoom = 1f + p * CoverZoom
                scaleX = zoom
                scaleY = zoom
                transformOrigin = TransformOrigin(0.5f, 0.35f)
                alpha = 1f - smoothstepMochy(0.28f, 0.96f, p)
                val blurProgress = ((p - softFrom) / (1f - softFrom)).coerceIn(0f, 1f)
                val blurPx = if (blurEnabled) blurProgress * CoverSoftRadius else 0f
                renderEffect = momeCachedBlurEffect(blurPx)
            }
            .drawWithContent {
                drawContent()
                val p = progress().coerceIn(0f, 1f)
                if (p > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to washTarget.copy(alpha = (CoverDim * p).coerceAtMost(0.42f)),
                            0.55f to washTarget.copy(alpha = (p * 0.55f).coerceAtMost(0.72f)),
                            1f to washTarget.copy(alpha = (p * 0.95f).coerceAtMost(0.95f)),
                        ),
                    )
                }
            },
        content = content,
    )
}

@Composable
private fun MochyHeroSlidePage(
    slide: MochyHeroSlide,
    pageOffset: () -> Float,
    wipeCurve: () -> Float,
    edgeBlur: Boolean,
    palette: SynopsisPalette?,
    dynamicBg: Boolean,
) {
    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    var loadingArt by remember(slide.imageUrl) { mutableStateOf(slide.imageUrl.isNotBlank()) }
    var heroMediaBounds by remember { mutableStateOf<Rect?>(null) }
    val washTarget = if (dynamicBg && palette != null) palette.wash else MomeBlack

    MochyPageWipe(pageOffset = pageOffset, curve = wipeCurve, blur = edgeBlur) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) heroMediaBounds = coords.boundsInRoot()
                }
                .pageMediaDrift(pageOffset),
        ) {
            if (loadingArt) HomeArtworkSkeleton(Modifier.matchParentSize())
            val request = remember(slide.imageUrl, context) {
                ImageRequest.Builder(context)
                    .data(slide.imageUrl)
                    .size(1080, 1280)
                    .crossfade(180)
                    .build()
            }
            val imgModifier = if (dynamicBg && Build.VERSION.SDK_INT >= 33 && slide.imageUrl.isNotBlank()) {
                Modifier.fillMaxSize().progressiveVerticalBlur(maxRadiusDp = 22f, growDown = true, startFrac = 0.48f, ramp = 0.46f)
            } else {
                Modifier.fillMaxSize()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = imgModifier,
                contentScale = ContentScale.Crop,
                onSuccess = { loadingArt = false },
                onError = { loadingArt = false },
            )
            if (dynamicBg && Build.VERSION.SDK_INT in Build.VERSION_CODES.S until 33 && slide.imageUrl.isNotBlank()) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
                        val mask = Brush.verticalGradient(*smoothstepColorStops(Color.Black, 0.48f, 0.88f, 1f, steps = 9))
                        onDrawWithContent {
                            drawContent()
                            drawRect(mask, blendMode = BlendMode.DstIn)
                        }
                    },
                ) {
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().blur(24.dp, BlurredEdgeTreatment.Rectangle),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }

        // Mochy half-clear / half-soft scrim keeping upper poster artwork bright and crisp
        MochyHeroScrims(washTarget = washTarget)

        Box(
            modifier = Modifier
                .matchParentSize()
                .pageTextDrift(pageOffset),
        ) {
            MochyHeroTextOverlay(
                badgeLabel = slide.badgeLabel,
                thumbUrl = slide.thumbUrl,
                title = slide.title,
                logoUrl = slide.logoUrl,
                imdbId = slide.imdbId,
                subtitle = slide.genres.take(3).joinToString("  ·  ").ifBlank { slide.subtitle },
                pillKind = HeroActionKind.Watch,
                pillSubLabel = null,
                onPillClick = {
                    haptics.play(MomeHapticCue.PLAY)
                    MomePosterLaunchRegistry.record(heroMediaBounds, cornerRadiusDp = 0f, artwork = slide.imageUrl)
                    slide.onOpen()
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp, end = 24.dp, bottom = 44.dp),
            )
        }
    }
}

@Composable
private fun BoxScope.MochyHeroScrims(washTarget: Color) {
    Box(
        modifier = Modifier
            .matchParentSize()
            .drawWithCache {
                val topEnd = 0.24f
                val topScrim = Brush.verticalGradient(
                    0f to heroScrimBlack(0.68f),
                    0.5f * topEnd to heroScrimBlack(0.32f),
                    topEnd to heroScrimBlack(0f),
                    1f to Color.Transparent,
                    startY = 0f,
                    endY = size.height,
                )
                val bottomWash = Brush.verticalGradient(
                    *smoothstepColorStops(
                        color = washTarget,
                        startFrac = 0.46f,
                        fullFrac = 0.99f,
                        peakAlpha = 1f,
                        steps = 12,
                    ),
                    startY = 0f,
                    endY = size.height,
                )
                onDrawBehind {
                    drawRect(topScrim)
                    drawRect(bottomWash)
                }
            },
    )
}

private fun heroScrimBlack(gradient: Float): Color =
    Color.Black.copy(alpha = 1f - (1f - MochyHeroDim) * (1f - gradient))

private enum class HeroActionKind { Watch, Roll, Rolling, PickedWatch }

@Composable
private fun MochyHeroTextOverlay(
    badgeLabel: String,
    thumbUrl: String?,
    title: String,
    logoUrl: String?,
    imdbId: String?,
    subtitle: String,
    pillKind: HeroActionKind,
    pillSubLabel: String?,
    onPillClick: () -> Unit,
    onSecondaryClick: (() -> Unit)? = null,
    pillEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        AnimatedContent(
            targetState = badgeLabel to thumbUrl,
            transitionSpec = { heroLabelSwap() },
            label = "heroBadge",
        ) { (labelText, artThumb) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!artThumb.isNullOrBlank()) {
                    AsyncImage(
                        model = artThumb,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.14f)),
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        AnimatedContent(
            targetState = Triple(title, logoUrl, imdbId),
            transitionSpec = { heroLabelSwap() },
            label = "heroTitle",
        ) { (t, lUrl, iId) ->
            if (!lUrl.isNullOrBlank() || !iId.isNullOrBlank()) {
                SynopsisTitle(t, lUrl, iId, centered = false)
            } else {
                Text(
                    text = t,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MochyHeroPill(
                kind = pillKind,
                subLabel = pillSubLabel,
                enabled = pillEnabled,
                onClick = onPillClick,
            )
            if (onSecondaryClick != null) {
                MochyHeroSecondaryRollPill(onClick = onSecondaryClick)
            }
        }
    }
}

@Composable
private fun MochyHeroPill(
    kind: HeroActionKind,
    subLabel: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val pillFill = Color.White.copy(alpha = 0.78f)
    val pillInk = Color(0xFF1D1E22)
    Box(
        modifier = Modifier
            .height(38.dp)
            .press3DTouchLamp(maxTilt = 5.5f, pressedScale = 0.94f, lampStrength = 0.22f, enabled = enabled)
            .clip(CircleShape)
            .background(pillFill)
            .chromeHairline(-1f, color = Color.White.copy(alpha = 0.30f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = kind,
            transitionSpec = { heroGlyphSwap() },
            label = "heroPill",
        ) { current ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(38.dp)
                    .padding(
                        start = if (current == HeroActionKind.Roll || current == HeroActionKind.Rolling) 12.dp else 20.dp,
                        end = if (current == HeroActionKind.Roll || current == HeroActionKind.Rolling) 16.dp else 20.dp,
                    ),
            ) {
                when (current) {
                    HeroActionKind.Watch, HeroActionKind.PickedWatch -> {
                        Icon(
                            painter = painterResource(R.drawable.flow_play),
                            contentDescription = null,
                            tint = pillInk,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    HeroActionKind.Roll, HeroActionKind.Rolling -> {
                        MochyGachaDie(spinning = current == HeroActionKind.Rolling)
                        Spacer(Modifier.width(9.dp))
                    }
                }
                Text(
                    text = when (current) {
                        HeroActionKind.Watch -> subLabel ?: "Watch now"
                        HeroActionKind.PickedWatch -> subLabel ?: "Watch pick"
                        HeroActionKind.Roll -> "Roll"
                        HeroActionKind.Rolling -> "Rolling…"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = pillInk,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MochyHeroSecondaryRollPill(onClick: () -> Unit) {
    val haptics = rememberMomeHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(38.dp)
            .press3DTouchLamp(maxTilt = 5.5f, pressedScale = 0.94f, lampStrength = 0.18f)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.18f))
            .chromeHairline(-1f, color = Color.White.copy(alpha = 0.28f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.play(MomeHapticCue.TAP)
                    onClick()
                },
            )
            .padding(horizontal = 13.dp),
    ) {
        MochyGachaDie(spinning = false)
        Spacer(Modifier.width(7.dp))
        Text(
            text = "Roll",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
        )
    }
}

@Composable
private fun MochyHeroIndicators(
    totalSlides: Int,
    hasGacha: Boolean,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = totalSlides + if (hasGacha) 1 else 0
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.34f))
            .chromeHairline(-1f, color = Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until count) {
            val selected = i == activeIndex
            val isRollSlot = hasGacha && i == totalSlides
            val width by animateDpAsState(
                targetValue = if (selected) 20.dp else 6.dp,
                animationSpec = MomeMotion.spec(MomeMotionGroup.TABS, threshold = 0.1.dp),
                label = "dotW",
            )
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(
                        when {
                            selected && isRollSlot -> GachaPointerColor
                            selected -> Color.White
                            isRollSlot -> GachaPointerColor.copy(alpha = 0.45f)
                            else -> Color.White.copy(alpha = 0.35f)
                        },
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(i) },
            )
        }
    }
}

private fun <S> AnimatedContentTransitionScope<S>.heroGlyphSwap(): ContentTransform =
    (scaleIn(initialScale = 0.6f, animationSpec = spring(dampingRatio = 0.55f, stiffness = 650f)) + fadeIn(tween(130)))
        .togetherWith(scaleOut(targetScale = 0.6f, animationSpec = tween(110)) + fadeOut(tween(90)))
        .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.75f, stiffness = 520f) })

private fun <S> AnimatedContentTransitionScope<S>.heroLabelSwap(): ContentTransform =
    (slideInVertically(spring(dampingRatio = 0.8f, stiffness = 420f)) { it / 3 } + fadeIn(tween(220)))
        .togetherWith(slideOutVertically(tween(160)) { -it / 3 } + fadeOut(tween(140)))
        .using(SizeTransform(clip = false))

// ---------------------------------------------------------------------------
// Curved Feathered PageWipe + Media/Text Parallax Drift (from Mochy PageWipe.kt)
// ---------------------------------------------------------------------------

@Composable
private fun MochyPageWipe(
    pageOffset: () -> Float,
    curve: () -> Float,
    blur: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val blurPx = if (blur) with(LocalDensity.current) { PageSwitchBlur.toPx() } else 0f
    val pageLayer = rememberGraphicsLayer()
    val sourceEdge = remember { MochyPageWipeEdge() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val d = pageOffset()
                translationX = -d * size.width
                alpha = if (abs(d) >= PageWipeHidden) 0f else 1f
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .drawWithContent {
                    if (sourceEdge.update(pageOffset(), size, curve(), blurPx)) {
                        pageLayer.record { this@drawWithContent.drawContent() }
                    } else {
                        drawContent()
                    }
                },
            content = content,
        )
        MochyPageWipeCopy(
            pageLayer = pageLayer,
            pageOffset = pageOffset,
            curve = curve,
            blurPx = blurPx,
        )
    }
}

private class MochyPageWipeEdge {
    var incoming = false
    var centerX = 0f
    var centerY = 0f
    var inner = 0f
    var outer = 0f
    var blur = 0f

    fun update(d: Float, size: Size, curve: Float, blurPx: Float): Boolean {
        val a = abs(d)
        if (a < PageWipeSettled || a >= PageWipeHidden) return false
        val w = size.width
        val feather = w * PageWipeFeather
        val progress = if (d > 0f) 1f - d else -d
        val off = w * PageWipeCurveReach / curve.coerceIn(PageWipeFlat, 1f)
        centerX = w + off
        centerY = size.height / 2f
        val from = off - feather
        val to = hypot(centerX, centerY)
        val r = from + (to - from) * progress
        incoming = d > 0f
        if (incoming) {
            inner = r
            outer = r + feather
        } else {
            inner = r - feather * PageWipeTrail
            outer = inner + feather
        }
        blur = a * blurPx
        val erases = if (incoming) inner < to else outer > off
        return erases || blur > 0.5f
    }
}

@Composable
private fun MochyPageWipeCopy(
    pageLayer: GraphicsLayer,
    pageOffset: () -> Float,
    curve: () -> Float,
    blurPx: Float,
) {
    val edge = remember { MochyPageWipeEdge() }
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val a = abs(pageOffset())
                val active = a >= PageWipeSettled && a < PageWipeHidden
                compositingStrategy = if (active) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                renderEffect = if (active && blurPx > 0.5f) momeCachedBlurEffect(a * blurPx) else null
                clip = true
            },
    ) {
        if (!edge.update(pageOffset(), size, curve(), blurPx)) return@Canvas
        val w = size.width
        val h = size.height
        val halfH = h / 2f
        fun fullyInside(radius: Float): Float =
            if (radius > halfH) min(w, edge.centerX - sqrt(radius * radius - halfH * halfH)) else w
        val left: Float
        val right: Float
        val maskLeft: Float
        val maskRight: Float
        if (edge.incoming) {
            left = (edge.centerX - edge.outer).coerceAtLeast(0f)
            right = w
            maskLeft = left
            maskRight = fullyInside(edge.inner)
        } else {
            left = 0f
            right = fullyInside(edge.inner)
            maskLeft = (edge.centerX - edge.outer).coerceAtLeast(0f)
            maskRight = right
        }
        if (right <= left) return@Canvas
        clipRect(left, 0f, right, h) { drawLayer(pageLayer) }
        if (maskRight > maskLeft) {
            val center = Offset(edge.centerX, edge.centerY)
            val stops = if (edge.incoming) {
                featherStops(edge.inner / edge.outer, inside = Color.Transparent, outside = Color.Black)
            } else {
                featherStops(edge.inner / edge.outer, inside = Color.Black, outside = Color.Transparent)
            }
            drawRect(
                brush = Brush.radialGradient(*stops, center = center, radius = edge.outer),
                topLeft = Offset(maskLeft, 0f),
                size = Size(maskRight - maskLeft, h),
                blendMode = BlendMode.DstOut,
            )
        }
    }
}

private fun featherStops(start: Float, inside: Color, outside: Color): Array<Pair<Float, Color>> {
    val s = start.coerceIn(0f, 0.999f)
    return Array(FeatherEase.size) { i ->
        val t = i / (FeatherEase.size - 1f)
        (s + (1f - s) * t) to lerp(inside, outside, FeatherEase[i])
    }
}

private fun Modifier.pageMediaDrift(pageOffset: () -> Float): Modifier = graphicsLayer {
    val d = pageOffset().coerceIn(-1f, 1f)
    val scale = 1f + 2f * PageMediaTravel * abs(d)
    scaleX = scale
    scaleY = scale
    translationX = d * size.width * PageMediaTravel
}

private fun Modifier.pageTextDrift(pageOffset: () -> Float): Modifier = graphicsLayer {
    val d = pageOffset()
    translationX = d * size.width * (PageTextTravel + PageMediaTravel)
    alpha = (1f - abs(d) * 1.9f).coerceIn(0f, 1f)
}

// ---------------------------------------------------------------------------
// Mochy Gacha "Roll" Card (Slot Drum Reel + AGSL Mesh + Pointer Kick + 5-Pip Die)
// ---------------------------------------------------------------------------

private class MochyGachaSounds(private val context: Context) {
    private var pool: SoundPool? = null
    private var tickSound = 0
    private var winSound = 0
    private var lastTick = 0L

    fun prepare() {
        if (pool != null) return
        val created = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        tickSound = created.load(context, R.raw.gacha_tick, 1)
        winSound = created.load(context, R.raw.gacha_win, 1)
        pool = created
    }

    fun tick() {
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < 28L) return
        lastTick = now
        pool?.play(tickSound, 0.5f, 0.5f, 1, 0, 0.94f + Random.nextFloat() * 0.12f)
    }

    fun win() {
        pool?.play(winSound, 0.75f, 0.75f, 2, 0, 1f)
    }

    fun release() {
        pool?.release()
        pool = null
    }
}

private enum class GachaRollPhase { Idle, Rolling, Landed }

@Stable
private class GachaRollState {
    var candidates by mutableStateOf<List<MochyHeroSlide>>(emptyList())
    var phase by mutableStateOf(GachaRollPhase.Idle)
    var result by mutableStateOf<MochyHeroSlide?>(null)
    val reel = Animatable(0f)
    val pointerKick = Animatable(0f)
    val landPop = Animatable(1f)
    val burst = Animatable(0f)
    val tints = mutableStateMapOf<String, GachaTint>()
}

@Immutable
private class GachaTint(val light: Color, val deep: Color)

private val GachaDefaultTint = GachaTint(light = Color(0xFFDEA0AC), deep = Color(0xFF7C82B4))

private class GachaUnitShader(private val make: (IntArray) -> Shader) {
    private var cached: Shader? = null
    private var c0 = 0
    private var c1 = 0
    private var c2 = 0

    fun shader(a: Int, b: Int, c: Int, matrix: android.graphics.Matrix): Shader {
        val current = cached
        val s = if (current != null && a == c0 && b == c1 && c == c2) current else {
            make(intArrayOf(a, b, c)).also { cached = it; c0 = a; c1 = b; c2 = c }
        }
        s.setLocalMatrix(matrix)
        return s
    }
}

private suspend fun extractGachaTint(context: Context, url: String): GachaTint? = withContext(Dispatchers.IO) {
    val req = ImageRequest.Builder(context)
        .data(url)
        .size(48)
        .allowHardware(false)
        .build()
    val result = context.imageLoader.execute(req) as? SuccessResult ?: return@withContext null
    val bmp = (result.drawable as? BitmapDrawable)?.bitmap ?: return@withContext null
    gachaColorsFromBitmap(bmp)
}

private fun gachaColorsFromBitmap(bitmap: Bitmap): GachaTint {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val hsv = FloatArray(3)
    var bestLit = 0xFFDEA0AC.toInt()
    var bestLitScore = -1f
    var bestDeep = 0xFF7C82B4.toInt()
    var bestDeepScore = -1f

    for (px in pixels) {
        if (android.graphics.Color.alpha(px) < 128) continue
        android.graphics.Color.colorToHSV(px, hsv)
        val sat = hsv[1]
        val v = hsv[2]
        val litScore = sat * 1.4f + v * 0.6f
        if (litScore > bestLitScore) {
            bestLitScore = litScore
            bestLit = px
        }
        val deepScore = sat * 1.2f + (1f - abs(v - 0.35f)) * 0.8f
        if (deepScore > bestDeepScore) {
            bestDeepScore = deepScore
            bestDeep = px
        }
    }
    return GachaTint(
        light = shiftBrightness(bestLit, minValue = 0.78f, maxValue = 1f, maxSaturation = 0.82f),
        deep = shiftBrightness(bestDeep, minValue = 0.28f, maxValue = 0.50f, maxSaturation = 0.85f),
    )
}

private fun shiftBrightness(rgb: Int, minValue: Float, maxValue: Float, maxSaturation: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(rgb, hsv)
    hsv[1] = hsv[1].coerceAtMost(maxSaturation)
    hsv[2] = hsv[2].coerceIn(minValue, maxValue)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun settleColor(from: Color, to: Color, fraction: Float): Color {
    val next = lerp(from, to, fraction)
    return if (abs(next.red - to.red) < 0.002f && abs(next.green - to.green) < 0.002f &&
        abs(next.blue - to.blue) < 0.002f && abs(next.alpha - to.alpha) < 0.002f
    ) to else next
}

private fun smoothstepMochy(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun easedShade(
    height: Float,
    rgb: Int = android.graphics.Color.BLACK,
    alphaAt: (Float) -> Float,
): android.graphics.LinearGradient {
    val steps = 24
    val positions = FloatArray(steps + 1) { it / steps.toFloat() }
    val r = android.graphics.Color.red(rgb)
    val g = android.graphics.Color.green(rgb)
    val b = android.graphics.Color.blue(rgb)
    val colors = IntArray(steps + 1) {
        android.graphics.Color.argb((alphaAt(positions[it]) * 255f).roundToInt().coerceIn(0, 255), r, g, b)
    }
    return android.graphics.LinearGradient(0f, 0f, 0f, height, colors, positions, Shader.TileMode.CLAMP)
}

private fun refreshGachaCandidates(state: GachaRollState, pool: List<MochyHeroSlide>): List<MochyHeroSlide> {
    val current = state.candidates
    if (current.isEmpty()) return pool.distinctBy { it.id }.shuffled().take(GachaCandidates)
    val spare = pool.distinctBy { it.id }.filter { s -> current.none { it.id == s.id } }.shuffled().iterator()
    val reel = state.reel.value
    return current.mapIndexed { idx, s ->
        if (abs(reelDistance(idx, reel, current.size)) > 2.5f && spare.hasNext()) spare.next() else s
    }
}

private fun reelDistance(index: Int, reel: Float, count: Int): Float {
    var d = (reel - index) % count
    if (d < -count / 2f) d += count
    if (d >= count / 2f) d -= count
    return d
}

@Composable
private fun MochyGachaPage(
    state: GachaRollState,
    pageOffset: () -> Float,
    isScrolledOff: () -> Boolean,
    wipeCurve: () -> Float,
    transitionBlur: Boolean,
    washTarget: Color,
    onRoll: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    val rolling = state.phase == GachaRollPhase.Rolling
    val result = state.result
    val candidates = state.candidates

    LaunchedEffect(candidates) {
        candidates.forEach { slide ->
            if (slide.id in state.tints || slide.imageUrl.isBlank()) return@forEach
            extractGachaTint(context, slide.imageUrl)?.let { state.tints[slide.id] = it }
        }
    }

    val light = remember { mutableStateOf(GachaDefaultTint.light) }
    val deep = remember { mutableStateOf(GachaDefaultTint.deep) }
    val above = remember { mutableStateOf(GachaDefaultTint.light) }
    val below = remember { mutableStateOf(GachaDefaultTint.deep) }
    val clock = remember { mutableFloatStateOf(0f) }
    val speed = remember { mutableFloatStateOf(0f) }
    val currentScrolledOff by rememberUpdatedState(isScrolledOff)

    LaunchedEffect(state) {
        var lastNanos = 0L
        var lastReel = state.reel.value
        var idleTime = 0f
        var wasBusy = false
        while (isActive) {
            if (abs(pageOffset()) >= 0.999f || currentScrolledOff()) {
                lastNanos = 0L
                snapshotFlow { abs(pageOffset()) < 0.999f && !currentScrolledOff() }.first { it }
                continue
            }
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
                lastNanos = now
                val reel = state.reel.value
                val count = state.candidates.size
                val instant = abs(reel - lastReel) / dt.coerceAtLeast(1e-3f)
                speed.floatValue += (instant - speed.floatValue) * (1f - exp(-dt / 0.12f))
                lastReel = reel

                var aboveTarget = GachaDefaultTint.light
                var belowTarget = GachaDefaultTint.deep
                val target = if (count == 0) {
                    GachaDefaultTint
                } else {
                    val base = floor(reel).toInt()
                    val between = reel - base
                    fun tintAt(offset: Int) = state.tints[state.candidates[(base + offset).mod(count)].id]
                    val from = tintAt(0) ?: GachaDefaultTint
                    val to = tintAt(1) ?: from
                    aboveTarget = lerp((tintAt(-1) ?: from).light, from.light, between)
                    belowTarget = lerp(to.deep, (tintAt(2) ?: to).deep, between)
                    GachaTint(lerp(from.light, to.light, between), lerp(from.deep, to.deep, between))
                }
                val busy = speed.floatValue > 0.05f || state.burst.value > 0f
                idleTime += dt
                if (busy || idleTime >= IdleStepSeconds) {
                    val step = if (busy) dt else idleTime
                    idleTime = 0f
                    val follow = 1f - exp(-step / 0.22f)
                    light.value = settleColor(light.value, target.light, follow)
                    deep.value = settleColor(deep.value, target.deep, follow)
                    above.value = settleColor(above.value, aboveTarget, follow)
                    below.value = settleColor(below.value, belowTarget, follow)
                    clock.floatValue += step
                }
                wasBusy = busy
            }
            if (!wasBusy) delay(IdleWakeMillis)
        }
    }

    var focusPosterBounds by remember { mutableStateOf<Rect?>(null) }
    var focusCornerDp by remember { mutableFloatStateOf(18f) }

    MochyPageWipe(pageOffset = pageOffset, curve = wipeCurve, blur = transitionBlur) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().pageMediaDrift(pageOffset)) {
            val unit = maxHeight / GachaDesignHeight
            val focus = unit * GachaFocusSize
            focusCornerDp = (unit * GachaCornerRadius).value
            val coverShape = RoundedCornerShape(unit * GachaCornerRadius)
            val count = candidates.size

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val focusPx = focus.toPx()
                        val overhangPx = (unit * GachaOverhang).toPx()
                        val glowX = w + overhangPx - focusPx / 2f
                        val glowY = (unit * GachaCenterY).toPx()
                        val mesh: Any? = if (Build.VERSION.SDK_INT >= 33) createMomeAgsl(GACHA_MESH_AGSL) else null
                        val meshPaint = android.graphics.Paint()
                        val washPaint = android.graphics.Paint().apply { isDither = true }
                        val wanderPaint = android.graphics.Paint().apply { isDither = true }
                        val glowPaint = android.graphics.Paint().apply { isDither = true }
                        val ringPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            style = android.graphics.Paint.Style.STROKE
                        }
                        val wash = GachaUnitShader { colors -> android.graphics.LinearGradient(0f, 0f, 1f, 0f, colors, WashStops, Shader.TileMode.CLAMP) }
                        val wander = GachaUnitShader { colors -> android.graphics.RadialGradient(0f, 0f, 1f, colors, WanderStops, Shader.TileMode.CLAMP) }
                        val glow = GachaUnitShader { colors -> android.graphics.RadialGradient(0f, 0f, 1f, colors, GlowStops, Shader.TileMode.CLAMP) }
                        val matrix = android.graphics.Matrix()
                        val values = FloatArray(9)
                        onDrawBehind {
                            val lit = light.value
                            val dark = deep.value
                            val t = clock.floatValue
                            val rush = (speed.floatValue / 30f).coerceIn(0f, 1f)
                            val win = state.burst.value
                            drawIntoCanvas { canvas ->
                                val native = canvas.nativeCanvas
                                val sway = sin(t * 0.35f) * w * 0.12f
                                val x0 = w * 0.85f + sway
                                val dx = (w * 0.15f - sway) - x0
                                val dy = h
                                val wanderX = w * (0.18f + 0.08f * sin(t * 0.23f))
                                val wanderY = h * (0.55f + 0.1f * sin(t * 0.31f + 1.3f))
                                val wanderR = w * 0.7f
                                val breathe = 0.05f * sin(t * 1.4f)
                                val flare = if (win > 0f) sin(win * PI.toFloat()) * 0.55f else 0f
                                val glowR = focusPx * (1.05f + breathe + rush * 0.35f + flare)
                                val glowY2 = glowY + sin(t * 0.8f) * focusPx * 0.04f
                                val glowCore = (0.75f + rush * 0.2f).coerceAtMost(1f)

                                if (mesh != null && Build.VERSION.SDK_INT >= 33) {
                                    drawGachaMeshShader(
                                        canvas = native,
                                        shader = mesh,
                                        paint = meshPaint,
                                        width = w,
                                        height = h,
                                        lit = lit,
                                        deep = dark,
                                        above = above.value,
                                        below = below.value,
                                        washFromX = x0,
                                        washDirX = dx,
                                        washDirY = dy,
                                        wanderX = wanderX,
                                        wanderY = wanderY,
                                        wanderR = wanderR,
                                        glowX = glowX,
                                        glowY = glowY2,
                                        glowR = glowR,
                                        glowCore = glowCore,
                                        time = t,
                                    )
                                } else {
                                    values[0] = dx; values[1] = -dy; values[2] = x0
                                    values[3] = dy; values[4] = dx; values[5] = 0f
                                    values[6] = 0f; values[7] = 0f; values[8] = 1f
                                    matrix.setValues(values)
                                    washPaint.shader = wash.shader(
                                        lerp(dark, lit, 0.55f).toArgb(),
                                        lerp(dark, lit, 0.22f).toArgb(),
                                        dark.toArgb(),
                                        matrix,
                                    )
                                    native.drawRect(0f, 0f, w, h, washPaint)

                                    matrix.setScale(wanderR, wanderR)
                                    matrix.postTranslate(wanderX, wanderY)
                                    wanderPaint.shader = wander.shader(
                                        lit.copy(alpha = 0.32f).toArgb(),
                                        lit.copy(alpha = 0.1f).toArgb(),
                                        Color.Transparent.toArgb(),
                                        matrix,
                                    )
                                    native.drawCircle(wanderX, wanderY, wanderR, wanderPaint)

                                    matrix.setScale(glowR, glowR)
                                    matrix.postTranslate(glowX, glowY2)
                                    glowPaint.shader = glow.shader(
                                        lit.copy(alpha = glowCore).toArgb(),
                                        lit.copy(alpha = 0.32f).toArgb(),
                                        Color.Transparent.toArgb(),
                                        matrix,
                                    )
                                    native.drawCircle(glowX, glowY2, glowR, glowPaint)
                                }

                                if (win > 0f && win < 1f) {
                                    ringPaint.color = lerp(lit, Color.White, 0.5f).copy(alpha = (1f - win) * 0.9f).toArgb()
                                    ringPaint.strokeWidth = (1f - win) * 10.dp.toPx() + 1.dp.toPx()
                                    native.drawCircle(glowX, glowY, focusPx * (0.55f + win * 1.1f), ringPaint)
                                }
                            }
                        }
                    },
            )

            val blankCover = remember { ColorPainter(Color.White.copy(alpha = 0.18f)) }
            candidates.forEachIndexed { index, slide ->
                key(slide.id) {
                    val coverRequest = remember(slide.imageUrl, context) {
                        ImageRequest.Builder(context)
                            .data(slide.imageUrl)
                            .size(512, 512)
                            .build()
                    }
                    AsyncImage(
                        model = coverRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        placeholder = blankCover,
                        error = blankCover,
                        fallback = blankCover,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = unit * GachaOverhang, y = unit * GachaCenterY - focus / 2)
                            .size(focus)
                            .graphicsLayer {
                                val d = reelDistance(index, state.reel.value, count)
                                val near = (1f - abs(d)).coerceIn(0f, 1f)
                                val landed = if (near > 0.5f) state.landPop.value else 1f
                                val scale = (GachaItemSize + (GachaFocusSize - GachaItemSize) * near) / GachaFocusSize * landed
                                val stretch = 1f + (speed.floatValue / 120f).coerceAtMost(0.1f)
                                scaleX = scale
                                scaleY = scale * stretch
                                transformOrigin = TransformOrigin(1f, 0.5f)
                                val slots = d * GachaPitch + GachaFocusGap * d.coerceIn(-1f, 1f)
                                translationY = slots * unit.toPx()
                                rotationX = (-d * 18f).coerceIn(-50f, 50f)
                                cameraDistance = 14f * density
                                alpha = (2.7f - abs(d)).coerceIn(0f, 1f)
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                                shape = coverShape
                                clip = true
                            },
                    )
                }
            }

            val washArgb = washTarget.toArgb()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer()
                    .drawWithCache {
                        val h = size.height
                        val shadePaint = android.graphics.Paint().apply { isDither = true }
                        val top = easedShade(h) { y -> 0.85f * (1f - smoothstepMochy(0f, TopShadeEnd, y)).let { it * it } }
                        val bottom = easedShade(h, washArgb) { y -> smoothstepMochy(BottomShadeStart, 1f, y) }
                        onDrawBehind {
                            drawIntoCanvas { canvas ->
                                shadePaint.shader = top
                                canvas.nativeCanvas.drawRect(0f, 0f, size.width, h * TopShadeEnd, shadePaint)
                                shadePaint.shader = bottom
                                canvas.nativeCanvas.drawRect(0f, h * BottomShadeStart, size.width, h, shadePaint)
                            }
                        }
                    },
            )

            Icon(
                painter = painterResource(R.drawable.flow_play),
                contentDescription = null,
                tint = GachaPointerColor,
                modifier = Modifier
                    .offset(
                        x = unit * (GachaPointerX - GachaPointerWidth / 2f),
                        y = unit * (GachaPointerY - GachaPointerHeight / 2f),
                    )
                    .size(width = unit * GachaPointerWidth, height = unit * GachaPointerHeight)
                    .graphicsLayer {
                        val kick = state.pointerKick.value
                        translationX = -kick * 7.dp.toPx()
                        rotationZ = -kick * 9f
                        val win = state.burst.value
                        val pop = if (win > 0f) 1f + 0.18f * sin(win * PI.toFloat()) else 1f
                        scaleX = pop
                        scaleY = pop
                    },
            )

            // Tapping the big right-hand focused poster rolls again cleanly
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = unit * GachaOverhang, y = unit * GachaCenterY - focus / 2)
                    .size(focus)
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) focusPosterBounds = coords.boundsInRoot()
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !rolling,
                        onClick = onRoll,
                    ),
            )
        }

        Box(
            modifier = Modifier
                .matchParentSize()
                .pageTextDrift(pageOffset),
        ) {
            val picked = result != null && !rolling
            MochyHeroTextOverlay(
                badgeLabel = when {
                    rolling -> "Spinning the reel…"
                    picked -> "You got"
                    else -> "Mood Discover · Spin"
                },
                thumbUrl = if (picked) result?.imageUrl else null,
                title = if (picked) result!!.title else "Roll a random pick",
                logoUrl = if (picked) result?.logoUrl else null,
                imdbId = if (picked) result?.imdbId else null,
                subtitle = if (picked) result?.genres?.take(3)?.joinToString("  ·  ").orEmpty() else "Tap Roll to spin from your catalog",
                pillKind = when {
                    rolling -> HeroActionKind.Rolling
                    picked -> HeroActionKind.PickedWatch
                    else -> HeroActionKind.Roll
                },
                pillSubLabel = if (picked) "Open pick" else null,
                pillEnabled = !rolling,
                onPillClick = {
                    if (picked) {
                        haptics.play(MomeHapticCue.PLAY)
                        MomePosterLaunchRegistry.record(
                            rect = focusPosterBounds,
                            cornerRadiusDp = focusCornerDp,
                            artwork = result!!.imageUrl,
                        )
                        result!!.onOpen()
                    } else {
                        onRoll()
                    }
                },
                onSecondaryClick = if (picked) onRoll else null,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp, end = 24.dp, bottom = 44.dp),
            )
        }
    }
}

@Composable
private fun MochyGachaDie(spinning: Boolean) {
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(spinning) {
        if (spinning) {
            while (true) {
                rotation.animateTo(rotation.value + 360f, tween(620, easing = LinearEasing))
            }
        } else {
            val rest = (rotation.value / 90f).roundToInt() * 90f
            rotation.animateTo(rest, spring(dampingRatio = 0.45f, stiffness = 300f))
        }
    }
    Canvas(
        modifier = Modifier
            .size(20.dp)
            .graphicsLayer { rotationZ = rotation.value },
    ) {
        drawRoundRect(color = Color.White, cornerRadius = CornerRadius(4.5.dp.toPx()))
        val pip = 2.dp.toPx()
        val near = size.width * 0.28f
        val far = size.width * 0.72f
        val mid = size.width / 2f
        listOf(
            Offset(near, near), Offset(far, near),
            Offset(mid, mid),
            Offset(near, far), Offset(far, far),
        ).forEach { drawCircle(color = GachaPipColor, radius = pip, center = it) }
    }
}

private val GachaHsvBuffer = FloatArray(3)

private fun shiftGachaHue(color: Color, degrees: Float, saturation: Float, value: Float): Int {
    android.graphics.Color.colorToHSV(color.toArgb(), GachaHsvBuffer)
    GachaHsvBuffer[0] = (GachaHsvBuffer[0] + degrees).mod(360f)
    GachaHsvBuffer[1] = (GachaHsvBuffer[1] * saturation).coerceIn(0f, 0.9f)
    GachaHsvBuffer[2] = (GachaHsvBuffer[2] * value).coerceIn(0f, 1f)
    return android.graphics.Color.HSVToColor(GachaHsvBuffer)
}

@RequiresApi(33)
private fun drawGachaMeshShader(
    canvas: android.graphics.Canvas,
    shader: Any,
    paint: android.graphics.Paint,
    width: Float,
    height: Float,
    lit: Color,
    deep: Color,
    above: Color,
    below: Color,
    washFromX: Float,
    washDirX: Float,
    washDirY: Float,
    wanderX: Float,
    wanderY: Float,
    wanderR: Float,
    glowX: Float,
    glowY: Float,
    glowR: Float,
    glowCore: Float,
    time: Float,
) {
    setMomeAgslUniform(shader, "size", width, height)
    setMomeAgslUniform(shader, "time", time)
    setMomeAgslUniform(shader, "washFrom", washFromX, 0f)
    setMomeAgslUniform(shader, "washDir", washDirX, washDirY)
    setMomeAgslUniform(shader, "wander", wanderX, wanderY, wanderR)
    setMomeAgslUniform(shader, "glow", glowX, glowY, glowR)
    setMomeAgslUniform(shader, "glowCore", glowCore)
    setMomeAgslUniform(
        shader,
        "bloomA",
        width * (0.3f + 0.16f * sin(time * 0.17f + 0.7f)),
        height * (0.4f + 0.08f * cos(time * 0.23f)),
        width * 0.68f,
    )
    setMomeAgslUniform(
        shader,
        "bloomB",
        width * (0.72f + 0.12f * sin(time * 0.13f + 2.1f)),
        height * (0.64f + 0.07f * sin(time * 0.29f + 0.4f)),
        width * 0.72f,
    )
    setMomeAgslUniform(
        shader,
        "bloomC",
        width * (0.55f + 0.2f * sin(time * 0.11f + 4.2f)),
        height * (0.24f + 0.06f * cos(time * 0.19f + 1.1f)),
        width * 0.6f,
    )
    setMomeAgslColorUniform(shader, "washA", lerp(deep, lit, 0.55f).toArgb())
    setMomeAgslColorUniform(shader, "washB", lerp(deep, lit, 0.22f).toArgb())
    setMomeAgslColorUniform(shader, "washC", deep.toArgb())
    setMomeAgslColorUniform(shader, "lit", lit.toArgb())
    setMomeAgslColorUniform(shader, "accentA", shiftGachaHue(above, 26f, 1.05f, 0.95f))
    setMomeAgslColorUniform(shader, "accentB", shiftGachaHue(below, -22f, 1.1f, 1.45f))
    setMomeAgslColorUniform(shader, "accentC", shiftGachaHue(lit, 48f, 1f, 0.85f))
    paint.shader = asMomePaintShader(shader)
    canvas.drawRect(0f, 0f, width, height, paint)
}

private const val GACHA_MESH_AGSL = """
uniform float2 size;
uniform float time;
uniform float2 washFrom;
uniform float2 washDir;
uniform float3 wander;
uniform float3 glow;
uniform float glowCore;
uniform float3 bloomA;
uniform float3 bloomB;
uniform float3 bloomC;
layout(color) uniform half4 washA;
layout(color) uniform half4 washB;
layout(color) uniform half4 washC;
layout(color) uniform half4 lit;
layout(color) uniform half4 accentA;
layout(color) uniform half4 accentB;
layout(color) uniform half4 accentC;

float3 light(float3 col, float3 tint, float d, float core, float mid, float knee) {
    float dd = clamp(d, 0.0, 1.0);
    float a;
    float3 rgb;
    if (dd < knee) {
        a = mix(core, mid, dd / knee);
        rgb = tint;
    } else {
        float u = (dd - knee) / (1.0 - knee);
        a = mid * (1.0 - u);
        rgb = tint * (1.0 - u);
    }
    return col * (1.0 - a) + rgb * a;
}

half4 main(float2 p) {
    float2 uv = p / size;
    float2 q = p + float2(
        sin(uv.y * 4.2 + time * 0.38) + 0.5 * sin(uv.x * 6.3 - time * 0.21),
        cos(uv.x * 3.6 - time * 0.31) + 0.5 * cos(uv.y * 5.1 + time * 0.27)
    ) * size.x * 0.03;

    float s = clamp(dot(q - washFrom, washDir) / dot(washDir, washDir), 0.0, 1.0);
    float3 col = s < 0.5
        ? mix(float3(washA.rgb), float3(washB.rgb), s * 2.0)
        : mix(float3(washB.rgb), float3(washC.rgb), s * 2.0 - 1.0);

    float bc = 1.0 - smoothstep(0.0, 1.0, length(q - bloomC.xy) / bloomC.z);
    col = mix(col, float3(accentC.rgb), bc * 0.4);
    float ba = 1.0 - smoothstep(0.0, 1.0, length(q - bloomA.xy) / bloomA.z);
    col = mix(col, float3(accentA.rgb), ba * 0.62);
    float bb = 1.0 - smoothstep(0.0, 1.0, length(q - bloomB.xy) / bloomB.z);
    col = mix(col, float3(accentB.rgb), bb * 0.55);

    col = light(col, float3(lit.rgb), length(q - wander.xy) / wander.z, 0.32, 0.1, 0.5);
    col = light(col, float3(lit.rgb), length(p - glow.xy) / glow.z, glowCore, 0.32, 0.45);

    float n = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
    col += (n - 0.5) / 255.0;
    return half4(half3(col), 1.0);
}
"""
