@file:OptIn(ExperimentalLayoutApi::class)

package dev.mome.nativeapp.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import dev.mome.nativeapp.ProviderFailover
import dev.mome.nativeapp.R
import kotlin.math.PI
import kotlin.math.sin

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
            .background(palette.wash)
            .clipToBounds()
            .onGloballyPositioned { origin = it.positionInRoot() },
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val boxWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val artHeight = (maxWidth / .95f).coerceAtMost(maxHeight * .60f)
        val toolbarHeight = statusHeight + 52.dp
        val titleHeight = (artHeight - 20.dp).coerceAtLeast(toolbarHeight + 54.dp)
        val statusHeightPx = with(density) { statusHeight.toPx() }
        val toolbarHeightPx = with(density) { toolbarHeight.toPx() }
        val titleHeightPx = with(density) { titleHeight.toPx() }

        var detailsHeightPx by remember(title) { mutableIntStateOf(0) }
        var stickerSizePx by remember(title, effectiveStickerUrl) { mutableStateOf(IntSize.Zero) }
        var toolbarSlotCenterInRoot by remember(showShare) {
            mutableStateOf<Offset?>(null)
        }
        var toolbarSlotSize by remember(showShare) {
            mutableStateOf(IntSize((boxWidthPx * 0.45f).toInt(), with(density) { 44.dp.toPx() }.toInt()))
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

        Box(Modifier.matchParentSize().then(record)) {
            MomeHomeTopGlow(
                leftColor = palette.cornerLeft,
                rightColor = palette.cornerRight,
                visibility = { (1f - scrollProgress() * 1.4f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(260.dp),
            )
            SynopsisArtwork(
                image, artHeight, palette, listState, scrollProgress, loading,
                onError = { if (image == artwork && fallbackArtwork.isNotBlank() && fallbackArtwork != artwork) artworkFailed = true },
            )
            Box(
                Modifier.fillMaxWidth().height(toolbarHeight * .72f).background(
                    Brush.verticalGradient(listOf(Color.Black.copy(palette.topShade), Color.Transparent)),
                ),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().springEdge(),
                contentPadding = PaddingValues(bottom = 28.dp),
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
                                            val enter = pageEnter.value.coerceIn(0f, 1f)
                                            alpha = ((1f - t * 2.5f).coerceIn(0f, 1f)) * enter
                                            translationY = -t * with(density) { 10.dp.toPx() } + (1f - enter) * with(density) { 10.dp.toPx() }
                                        },
                                    color = Color.White.copy(.82f), style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (onPlay != null || onDownload != null || loading || secondaryAction != null || onSave != null) {
                    item(key = "synopsis-actions") {
                        Box(
                            Modifier.graphicsLayer {
                                val enter = pageEnter.value.coerceIn(0f, 1f)
                                alpha = enter
                                translationY = (1f - enter) * with(density) { 14.dp.toPx() }
                                val s = 0.94f + 0.06f * enter
                                scaleX = s
                                scaleY = s
                            },
                        ) {
                            SynopsisActions(secondaryAction, onPlay, playLabel, onDownload, onSave, saved, loading)
                        }
                    }
                }
                content(palette)
            }
        }

        SynopsisTopFade(
            backdrop, origin, palette.wash,
            Modifier.fillMaxWidth().height(toolbarHeight + 16.dp).graphicsLayer {
                val t = flyProgress()
                alpha = ((t - 0.35f) / 0.50f).coerceIn(0f, 1f)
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
            modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).height(52.dp),
        )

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
                        val enter = pageEnter.value.coerceIn(0f, 1f)
                        val entryScale = 0.88f + 0.12f * enter
                        val curScale = lerp(entryScale, endScale, eased)
                        val arcLift = sin(t * PI).toFloat() * with(density) { 12.dp.toPx() }
                        val cx = lerp(boxWidthPx / 2f, barCenterX, eased)
                        val cy = lerp(restCenterY, barCenterY, eased) - arcLift
                        translationX = cx - boxWidthPx / 2f
                        translationY = cy - stickerSizePx.height / 2f
                        scaleX = curScale
                        scaleY = curScale
                        transformOrigin = TransformOrigin.Center
                        alpha = enter
                    },
                contentAlignment = Alignment.Center,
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

@Composable
private fun SynopsisArtwork(
    image: String,
    height: Dp,
    palette: SynopsisPalette,
    listState: LazyListState,
    scrollProgress: () -> Float,
    loading: Boolean,
    onError: () -> Unit,
) {
    val context = LocalContext.current
    Box(
        Modifier.fillMaxWidth().height(height).graphicsLayer {
            val p = scrollProgress()
            translationY = if (listState.firstVisibleItemIndex == 0) -listState.firstVisibleItemScrollOffset.toFloat() * 0.85f
            else -size.height
            val zoom = 1f + p * 0.16f
            scaleX = zoom
            scaleY = zoom
            transformOrigin = TransformOrigin(0.5f, 0.35f)
            renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) momeCachedBlurEffect(p * 18f) else null
        }.clipToBounds(),
    ) {
        if (image.isNotBlank()) {
            val request = remember(image, context) {
                ImageRequest.Builder(context)
                    .data(image)
                    .size(1080, 1280)
                    .crossfade(180)
                    .build()
            }
            val heroModifier = if (Build.VERSION.SDK_INT >= 33) {
                Modifier.matchParentSize().progressiveVerticalBlur(maxRadiusDp = 22f, growDown = true, startFrac = 0.48f, ramp = 0.48f)
            } else {
                Modifier.matchParentSize()
            }
            AsyncImage(
                request,
                null,
                heroModifier,
                contentScale = ContentScale.Crop,
                onError = { onError() },
            )
            if (Build.VERSION.SDK_INT in Build.VERSION_CODES.S until 33) {
                Box(
                    Modifier.matchParentSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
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
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    *smoothstepColorStops(palette.wash, startFrac = 0.48f, fullFrac = 0.98f, peakAlpha = 1f, steps = 12),
                ),
            ),
        )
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
                Icon(painterResource(R.drawable.provider_back), "Back", Modifier.size(22.dp), tint = Color.White)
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
                            Icon(painterResource(R.drawable.ic_share), "Share", Modifier.size(20.dp), tint = Color.White)
                        }
                        IconButton(onClick = { more = true }, modifier = Modifier.size(44.dp)) {
                            Icon(painterResource(R.drawable.more_horiz), "More", Modifier.size(20.dp), tint = Color.White)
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
    download: (() -> Unit)?,
    save: (() -> Unit)?,
    saved: Boolean,
    loading: Boolean,
) {
    val haptics = rememberMomeHaptics()
    var saveBurstCount by remember { mutableIntStateOf(0) }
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
                icon = secondary?.icon ?: R.drawable.ic_explore,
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
                size = 72.dp,
            )
            if (download != null) {
                SynopsisCircleButton(
                    icon = R.drawable.ic_download,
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
                    icon = if (saved) R.drawable.watch_bookmark_filled else R.drawable.watch_bookmark,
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
    icon: Int,
    label: String,
    size: Dp = 52.dp,
    tint: Color = Color.White,
    action: (() -> Unit)?,
) {
    Box(
        modifier = Modifier
            .size(size)
            .press3DTouchLamp(maxTilt = 6f, pressedScale = 0.93f, lampStrength = 0.22f, enabled = action != null)
            .clip(CircleShape)
            .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.74f), CircleShape)
            .frostGrainOverlay()
            .chromeHairline(-1f, color = Color.White.copy(alpha = 0.08f))
            .clickable(enabled = action != null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                action?.invoke()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun SynopsisPlayCircle(
    play: (() -> Unit)?,
    playLabel: String,
    size: Dp = 72.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .press3DTouchLamp(maxTilt = 7.5f, pressedScale = 0.94f, lampStrength = 0.20f, enabled = play != null)
            .clip(CircleShape)
            .clickable(enabled = play != null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                play?.invoke()
            }
            .semantics { contentDescription = playLabel }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val box = this.size.minDimension * 0.86f
                val unit = box / 24f
                val origin = Offset((this.size.width - box) / 2f, (this.size.height - box) / 2f)
                val triangle = Path().apply {
                    moveTo(origin.x + 6.8f * unit, origin.y + 4.8f * unit)
                    lineTo(origin.x + 19.2f * unit, origin.y + 12f * unit)
                    lineTo(origin.x + 6.8f * unit, origin.y + 19.2f * unit)
                    close()
                }
                onDrawBehind {
                    drawCircle(Color.White)
                    drawPath(triangle, Color.Black, blendMode = BlendMode.Clear)
                    drawPath(
                        triangle,
                        Color.Black,
                        style = Stroke(
                            width = 2f * unit,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                        blendMode = BlendMode.Clear,
                    )
                }
            },
    )
}

@Composable
internal fun SynopsisAbout(description: String, palette: SynopsisPalette) {
    var expanded by remember(description) { mutableStateOf(false) }
    var clipped by remember(description) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Text("About", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleMedium, color = Color.White)
        Text(
            description,
            Modifier.fillMaxWidth().then(if (clipped || expanded) Modifier.clickable { expanded = !expanded } else Modifier),
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
            color = Color.White.copy(.80f), maxLines = if (expanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) clipped = it.hasVisualOverflow },
        )
        if (clipped || expanded) {
            Text(
                if (expanded) "Less" else "More",
                Modifier
                    .padding(vertical = 4.dp)
                    .clickable { expanded = !expanded },
                color = MomeButtonTint,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
