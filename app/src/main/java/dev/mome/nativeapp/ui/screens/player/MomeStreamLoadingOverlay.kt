package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import kotlin.math.roundToInt

/**
 * Animated cinema loading overlay displayed while finding/buffering streams.
 * Floats the title's transparent PNG logo sticker over dimmed poster art with a smooth percentage bar.
 */
@Composable
internal fun MomeStreamLoadingOverlay(
    visible: Boolean,
    title: String,
    logoUrl: String,
    imdbId: String,
    posterArt: String,
    progress: Float,
    statusText: String,
    palette: SynopsisPalette?,
    fullscreen: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val portalSnap = remember { MomePlayPortalRegistry.consumeFresh() }
    val portalActive = portalSnap?.stickerRect != null
    var targetStickerBounds by remember(portalSnap?.id) { mutableStateOf<Rect?>(null) }
    val portalFly = remember(portalSnap?.id) { Animatable(if (portalActive) 0f else 1f) }
    LaunchedEffect(portalSnap?.id, targetStickerBounds != null) {
        if (portalActive && targetStickerBounds != null && portalFly.value < 1f) {
            portalFly.animateTo(1f, MomeMotion.PlayerSheet)
        }
    }

    val effectiveArt = posterArt.ifBlank { portalSnap?.artwork.orEmpty() }
    val resolvedStickerUrl = remember(logoUrl, imdbId, portalSnap?.stickerUrl) {
        synopsisLogoUrl(logoUrl, imdbId) ?: portalSnap?.stickerUrl
    }
    val posterRequest = remember(effectiveArt, context) {
        ImageRequest.Builder(context)
            .data(effectiveArt)
            .size(720, 480)
            .crossfade(220)
            .build()
    }
    val stickerRequest = remember(resolvedStickerUrl, context) {
        resolvedStickerUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(640, 260)
                .crossfade(240)
                .build()
        }
    }

    val clampedTarget = progress.coerceIn(0.06f, 0.99f)
    val smoothProgress by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = tween(durationMillis = 360, easing = MomeMotion.FastOutCubic),
        label = "streamLoadProgress",
    )

    val floatTransition = rememberInfiniteTransition(label = "stickerFloatAnim")
    val floatYDp by floatTransition.animateFloat(
        initialValue = -4.5f,
        targetValue = 4.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "stickerFloatY",
    )
    val breathScale by floatTransition.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.025f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "stickerBreathScale",
    )
    val sheenOffset by floatTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "barSheenSweep",
    )

    val accentGlow = palette?.accent?.takeIf { it.alpha > 0.1f }
        ?: portalSnap?.accentColor?.takeIf { it.alpha > 0.1f }
        ?: Color(0xFFE50914)
    val washColor = palette?.wash?.copy(alpha = 0.94f) ?: Color(0xFF0A0B0F)
    val chromeBloom = if (portalActive) smoothstepF(0.18f, 0.88f, portalFly.value) else 1f
    val floatMix = if (portalActive) smoothstepF(0.70f, 1f, portalFly.value) else 1f

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220, easing = MomeMotion.FastOutCubic)),
        exit = fadeOut(tween(280, easing = MomeMotion.FastOutCubic)) +
            scaleOut(targetScale = 1.04f, animationSpec = tween(260, easing = MomeMotion.FastOutCubic)),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF090A0E)),
            contentAlignment = Alignment.Center,
        ) {
            if (effectiveArt.isNotBlank()) {
                AsyncImage(
                    model = posterRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.24f * chromeBloom),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.65f),
                            0.5f to washColor.copy(alpha = 0.72f * chromeBloom),
                            1f to Color.Black.copy(alpha = 0.92f),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentGlow.copy(alpha = 0.22f * chromeBloom),
                                Color.Transparent,
                            ),
                            radius = if (fullscreen) 700f else 480f,
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .widthIn(max = if (fullscreen) 380.dp else 300.dp)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val fallbackWordmark: @Composable () -> Unit = {
                    Text(
                        text = title.ifBlank { "Loading Stream" },
                        color = Color.White,
                        fontSize = if (fullscreen) 24.sp else 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Stationary layout anchor measures true resting slot in root coordinates for portal flight
                Box(
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            if (coords.isAttached && targetStickerBounds == null) {
                                targetStickerBounds = coords.boundsInRoot()
                            }
                        }
                        .padding(bottom = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            val src = portalSnap?.stickerRect
                            val dst = targetStickerBounds
                            if (portalActive && src != null && dst != null && dst.width > 4f) {
                                val t = MomeMotion.FastOutCubic.transform(portalFly.value.coerceIn(0f, 1f))
                                val initScale = (src.width / dst.width).coerceIn(0.35f, 1.85f)
                                val dx = (src.center.x - dst.center.x) * (1f - t)
                                val dy = (src.center.y - dst.center.y) * (1f - t)
                                val s = lerp(initScale, 1f, t) * lerp(1f, breathScale, floatMix)
                                translationX = dx
                                translationY = dy + floatYDp * density * floatMix
                                scaleX = s
                                scaleY = s
                                alpha = 1f
                            } else if (portalActive) {
                                alpha = 0f
                            } else {
                                translationY = floatYDp * density
                                scaleX = breathScale
                                scaleY = breathScale
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (stickerRequest == null) {
                            fallbackWordmark()
                        } else {
                            SubcomposeAsyncImage(
                                model = stickerRequest,
                                contentDescription = title,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.Center,
                                loading = { fallbackWordmark() },
                                error = { fallbackWordmark() },
                                success = {
                                    SubcomposeAsyncImageContent(
                                        modifier = Modifier.widthIn(max = if (fullscreen) 260.dp else 200.dp)
                                            .height(if (fullscreen) 92.dp else 68.dp),
                                    )
                                },
                            )
                        }
                    }
                }

                // Smooth progress track with moving light sheen
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .graphicsLayer {
                            alpha = chromeBloom
                            translationY = (1f - chromeBloom) * 10.dp.toPx()
                        }
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                ) {
                    val fillWidth = maxWidth * smoothProgress
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(smoothProgress)
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        accentGlow.copy(alpha = 0.85f),
                                        Color.White.copy(alpha = 0.96f),
                                    ),
                                ),
                            ),
                    ) {
                        val sheenPx = with(androidx.compose.ui.platform.LocalDensity.current) { fillWidth.toPx().coerceAtLeast(40f) }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color.White.copy(alpha = 0.65f),
                                            Color.Transparent,
                                        ),
                                        start = Offset((sheenOffset - 0.25f) * sheenPx, 0f),
                                        end = Offset((sheenOffset + 0.25f) * sheenPx, 0f),
                                    ),
                                ),
                        )
                    }
                }

                // Status step label + exact load percentage
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = chromeBloom },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = statusText.ifBlank { "Finding best stream…" },
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(smoothProgress * 100f).roundToInt().coerceIn(1, 99)}%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
