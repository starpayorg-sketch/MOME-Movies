package dev.mome.nativeapp.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PathMeasure
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SplashTraceEase = CubicBezierEasing(0.32f, 0f, 0.15f, 1f)
private val SplashSettleEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Handcrafted Mochy-style launch choreography on pure obsidian black:
 * 1. Precision vector trace around the exact Sadify play triangle outline (`ic_launcher_mark`).
 * 2. Smooth white fill bloom + three staggered center-outward cinema/audio bars with damped spring.
 * 3. Single crisp specular sweep + de-blurred wordmark lock (`Sadify`).
 * 4. Soft optical blur dissolve revealing the pre-warmed Home screen in under ~950ms.
 */
@Composable
internal fun MomeSplashScreen(
    onRevealUnderlay: () -> Unit = {},
    onSplashFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val outlineTrace = remember { Animatable(0f) }
    val fillBloom = remember { Animatable(0f) }
    val bar0 = remember { Animatable(0f) }
    val bar1 = remember { Animatable(0f) }
    val bar2 = remember { Animatable(0f) }
    val wordmarkProgress = remember { Animatable(0f) }
    val sheenProgress = remember { Animatable(-0.25f) }
    val markScale = remember { Animatable(0.92f) }
    val exitProgress = remember { Animatable(0f) }

    SplashSystemBarsSync(isLightBackground = false)

    LaunchedEffect(Unit) {
        coroutineScope {
            launch {
                outlineTrace.animateTo(1f, tween(durationMillis = 360, easing = SplashTraceEase))
            }
            launch {
                markScale.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 320f))
            }
            launch {
                delay(160L)
                fillBloom.animateTo(1f, tween(durationMillis = 250, easing = FastOutSlowInEasing))
            }
            launch {
                delay(200L)
                bar0.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 420f))
            }
            launch {
                delay(255L)
                bar1.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 420f))
            }
            launch {
                delay(310L)
                bar2.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 420f))
            }
            launch {
                delay(280L)
                wordmarkProgress.animateTo(1f, tween(durationMillis = 280, easing = SplashSettleEase))
            }
            launch {
                delay(360L)
                sheenProgress.animateTo(1.25f, tween(durationMillis = 300, easing = FastOutSlowInEasing))
            }
        }

        delay(100L)
        onRevealUnderlay()
        exitProgress.animateTo(1f, tween(durationMillis = 260, easing = SplashSettleEase))
        onSplashFinished()
    }

    val markPath = remember { buildSadifyMarkNativePath() }
    val markMeasure = remember(markPath) { PathMeasure(markPath, false) }
    val traceNative = remember { Path() }
    val traceScaled = remember { Path() }
    val fillMatrix = remember { Matrix() }
    val scaledMarkPath = remember { Path() }
    val inkBars = Color(0xFF212121)

    val exitVal = exitProgress.value
    val overlayAlpha = (1f - exitVal).coerceIn(0f, 1f)
    val contentBlurPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && exitVal > 0.02f) {
        exitVal * 16f
    } else 0f

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {},
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = overlayAlpha }
                .background(Color.Black),
        ) {
            // Subtle monochromatic optical sheen behind the badge (never neon gradients)
            Canvas(Modifier.fillMaxSize()) {
                val glowRadius = size.minDimension * 0.45f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.055f * (0.4f + 0.6f * fillBloom.value)),
                        0.6f to Color.White.copy(alpha = 0.015f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.5f, size.height * 0.46f),
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = Offset(size.width * 0.5f, size.height * 0.46f),
                )
            }
        }

        Column(
            modifier = Modifier
                .graphicsLayer {
                    val s = markScale.value * (1f + exitVal * 0.12f)
                    scaleX = s
                    scaleY = s
                    alpha = overlayAlpha
                    renderEffect = momeCachedBlurEffect(contentBlurPx)
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(modifier = Modifier.size(124.dp)) {
                val w = size.width
                val h = size.height
                val scale = w / 292f
                val tileAlpha = (outlineTrace.value * 1.4f).coerceIn(0f, 1f)
                val corner = CornerRadius(30.dp.toPx(), 30.dp.toPx())

                // Matte obsidian badge plate matching SadifyAppBadge
                drawRoundRect(
                    color = Color(0xFF1A1A1A).copy(alpha = tileAlpha),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.11f * tileAlpha),
                    cornerRadius = corner,
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Exact outline path scaled cleanly into Canvas px
                fillMatrix.reset()
                fillMatrix.setScale(scale, scale)
                scaledMarkPath.reset()
                markPath.transform(fillMatrix, scaledMarkPath)

                // 1. Traced white outline perimeter
                val tTrace = outlineTrace.value.coerceIn(0f, 1f)
                if (tTrace > 0.005f) {
                    traceNative.reset()
                    markMeasure.getSegment(0f, markMeasure.length * tTrace, traceNative, true)
                    traceScaled.reset()
                    traceNative.transform(fillMatrix, traceScaled)
                    val outlineFade = (1f - fillBloom.value * 0.85f).coerceIn(0.15f, 1f)
                    drawPath(
                        path = traceScaled.asComposePath(),
                        color = Color.White.copy(alpha = outlineFade),
                        style = Stroke(
                            width = 6f * scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // 2. Solid white play triangle bloom + diagonal specular glint
                val bloom = fillBloom.value.coerceIn(0f, 1f)
                if (bloom > 0.01f) {
                    val composeMark = scaledMarkPath.asComposePath()
                    drawPath(
                        path = composeMark,
                        color = Color.White.copy(alpha = bloom),
                    )
                    drawPath(
                        path = composeMark,
                        color = inkBars.copy(alpha = bloom),
                        style = Stroke(width = 19f * scale, join = StrokeJoin.Round),
                    )

                    val sheen = sheenProgress.value
                    if (sheen in -0.25f..1.25f) {
                        clipPath(composeMark) {
                            val sx = sheen * w
                            drawRect(
                                brush = Brush.linearGradient(
                                    0f to Color.Transparent,
                                    0.42f to Color.White.copy(alpha = 0.0f),
                                    0.50f to Color(0xFFD8DAE0).copy(alpha = 0.42f),
                                    0.58f to Color.White.copy(alpha = 0.0f),
                                    1f to Color.Transparent,
                                    start = Offset(sx - 0.30f * w, 0f),
                                    end = Offset(sx + 0.30f * w, h),
                                ),
                            )
                        }
                    }
                }

                // 3. Staggered 3 internal cinema/audio bars (`ic_launcher_mark` exact geometry)
                val off = 28.5f
                val strokeBar = 11f * scale
                fun drawBar(xCoord: Float, topY: Float, botY: Float, animVal: Float) {
                    val p = animVal.coerceIn(0f, 1f)
                    if (p <= 0.01f) return
                    val midY = (topY + botY) * 0.5f + off
                    val halfSpan = (botY - topY) * 0.5f * p
                    val x = (xCoord + off) * scale
                    drawLine(
                        color = inkBars.copy(alpha = p.coerceIn(0f, 1f)),
                        start = Offset(x, (midY - halfSpan) * scale),
                        end = Offset(x, (midY + halfSpan) * scale),
                        strokeWidth = strokeBar,
                        cap = StrokeCap.Round,
                    )
                }
                drawBar(95f, 104f, 132f, bar0.value)
                drawBar(111f, 94f, 142f, bar1.value)
                drawBar(127f, 108f, 128f, bar2.value)
            }

            Spacer(Modifier.height(18.dp))

            val wProg = wordmarkProgress.value
            val wordBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wProg < 0.99f) {
                (1f - wProg) * 10f
            } else 0f
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = wProg
                    translationY = (1f - wProg) * 8.dp.toPx()
                    renderEffect = momeCachedBlurEffect(wordBlur)
                },
            ) {
                Text(
                    text = "Sadify",
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp,
                )
            }
        }
    }
}

private fun buildSadifyMarkNativePath(): Path = Path().apply {
    val tx = 28.5f
    val ty = 28.5f
    moveTo(163.5f + tx, 96.3493f + ty)
    cubicTo(180.167f + tx, 105.972f + ty, 180.167f + tx, 130.028f + ty, 163.5f + tx, 139.651f + ty)
    lineTo(108f + tx, 171.694f + ty)
    cubicTo(91.3333f + tx, 181.316f + ty, 70.5f + tx, 169.288f + ty, 70.5f + tx, 150.043f + ty)
    lineTo(70.5f + tx, 85.9569f + ty)
    cubicTo(70.5f + tx, 66.7119f + ty, 91.3333f + tx, 54.6838f + ty, 108f + tx, 64.3063f + ty)
    lineTo(163.5f + tx, 96.3493f + ty)
    close()
}

@Composable
private fun SplashSystemBarsSync(isLightBackground: Boolean) {
    val view = LocalView.current
    val activity = remember(view) { view.context.findSplashActivity() }

    LaunchedEffect(activity, isLightBackground) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = isLightBackground
        controller.isAppearanceLightNavigationBars = isLightBackground
    }

    DisposableEffect(activity) {
        onDispose {
            val window = activity?.window ?: return@onDispose
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }
}

private tailrec fun Context.findSplashActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findSplashActivity()
    else -> null
}
