@file:OptIn(ExperimentalLayoutApi::class)

package dev.mome.nativeapp.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import dev.mome.nativeapp.R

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

    MochySwipeDismissContainer(onDismiss = onBack) {
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.wash).clipToBounds()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val artHeight = (maxWidth / .95f).coerceAtMost(maxHeight * .60f)
        val toolbarHeight = statusHeight + 52.dp
        val titleHeight = (artHeight - 20.dp).coerceAtLeast(toolbarHeight + 54.dp)
        val titleHeightPx = with(density) { titleHeight.toPx() }
        val showCollapsedTitle by remember(listState, titleHeightPx) {
            derivedStateOf {
                listState.firstVisibleItemIndex > 0 ||
                    listState.firstVisibleItemScrollOffset > (titleHeightPx * 0.65f)
            }
        }
        val scrollProgress: () -> Float = {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / titleHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        }

        val record = if (supportsBlur) Modifier.onGloballyPositioned { origin = it.positionInRoot() }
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
                    Box(Modifier.fillMaxWidth().heightIn(min = titleHeight), contentAlignment = Alignment.BottomCenter) {
                        if (loading) {
                            MomeShimmer(Modifier.padding(bottom = 12.dp).size(200.dp, 38.dp), radius = 9.dp)
                        } else {
                            Column(
                                Modifier.fillMaxWidth().padding(top = toolbarHeight, bottom = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                SynopsisWordmark(title, synopsisLogoUrl(logo, imdbId), artHeight * .30f)
                                val line = details.filter(String::isNotBlank).distinct().joinToString("  ·  ")
                                if (line.isNotEmpty()) Text(
                                    line, Modifier.padding(start = 24.dp, end = 24.dp, top = 5.dp),
                                    color = Color.White.copy(.82f), style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (onPlay != null || onDownload != null || loading || secondaryAction != null || onSave != null) {
                    item(key = "synopsis-actions") {
                        SynopsisActions(secondaryAction, onPlay, playLabel, onDownload, onSave, saved, loading)
                    }
                }
                content(palette)
            }
        }

        SynopsisTopFade(
            backdrop, origin, palette.wash,
            Modifier.fillMaxWidth().height(toolbarHeight + 16.dp).graphicsLayer {
                alpha = if (listState.firstVisibleItemIndex > 0) 1f else {
                    val threshold = titleHeightPx
                    ((listState.firstVisibleItemScrollOffset - threshold * .55f) / (threshold * .30f).coerceAtLeast(1f))
                        .coerceIn(0f, 1f)
                }
            },
        )
        SynopsisToolbar(
            backdrop, origin, title, showCollapsedTitle, showShare, onBack, onRefresh, onExplore,
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).height(52.dp),
        )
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
private fun SynopsisWordmark(title: String, logo: String?, maxHeight: Dp) {
    val text: @Composable () -> Unit = {
        Text(
            title, Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.displayLarge, color = Color.White,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
    if (logo == null) text() else SubcomposeAsyncImage(
        logo, title, contentScale = ContentScale.Fit,
        loading = { text() }, error = { text() },
        success = { SubcomposeAsyncImageContent(Modifier.fillMaxWidth(.82f).height(maxHeight)) },
    )
}

@Composable
private fun SynopsisToolbar(
    backdrop: GraphicsLayer?,
    origin: Offset,
    title: String,
    showCollapsedTitle: Boolean,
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
        val collapsedAlpha by animateFloatAsState(
            targetValue = if (showCollapsedTitle) 1f else 0f,
            animationSpec = MomeMotion.Header,
            label = "synopsisCollapsedTitle",
        )
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            if (collapsedAlpha > 0.01f) {
                SynopsisGlassSurface(
                    backdrop,
                    origin,
                    Modifier
                        .height(44.dp)
                        .graphicsLayer {
                            alpha = collapsedAlpha
                            val s = 0.92f + 0.08f * collapsedAlpha
                            scaleX = s
                            scaleY = s
                        }
                        .padding(horizontal = 16.dp),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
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
