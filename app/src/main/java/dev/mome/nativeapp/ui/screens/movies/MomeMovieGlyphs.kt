package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class MomeGlyphKind {
    Play,
    Download,
    Bookmark,
    Explore,
    Back,
    Share,
    More,
    Gallery,
    Close,
}

/**
 * Optical lens Play button with soft rotating shutter rim sheen and sculpted cinema prism cutout.
 */
@Composable
internal fun MomeHeroPlayGlyphCanvas(
    accent: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "heroPlayAperture")
    val rimAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "apertureRimDeg",
    )
    val glowPulse by transition.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "apertureGlow",
    )

    Canvas(
        modifier = modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
            alpha = if (enabled) 1f else 0.48f
        },
    ) {
        val d = size.minDimension
        val r = d * 0.43f
        val center = Offset(size.width / 2f, size.height / 2f)

        // Outer ambient optical iris ring
        rotate(degrees = rimAngle, pivot = center) {
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.04f),
                        accent.copy(alpha = glowPulse),
                        Color.White.copy(alpha = 0.55f),
                        accent.copy(alpha = 0.06f),
                    ),
                    center = center,
                ),
                radius = d * 0.485f,
                center = center,
                style = Stroke(width = d * 0.028f, cap = StrokeCap.Round),
            )
        }

        // Crisp convex luminous center lens
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White,
                    Color(0xFFEAEEF5),
                ),
            ),
            radius = r,
            center = center,
        )

        // Subtle inner rim highlight
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.72f),
                    Color.Black.copy(alpha = 0.08f),
                ),
            ),
            radius = r - d * 0.014f,
            center = center,
            style = Stroke(width = d * 0.018f),
        )

        // Sculpted rounded-corner cinema play prism knocked cleanly from center
        val unit = d * 0.62f / 24f
        val ox = center.x - 12f * unit + 0.9f * unit
        val oy = center.y - 12f * unit
        val prism = Path().apply {
            moveTo(ox + 7.4f * unit, oy + 6.4f * unit)
            cubicTo(
                ox + 7.4f * unit, oy + 5.0f * unit,
                ox + 8.9f * unit, oy + 4.3f * unit,
                ox + 10.1f * unit, oy + 5.0f * unit,
            )
            lineTo(ox + 18.6f * unit, oy + 10.6f * unit)
            cubicTo(
                ox + 19.7f * unit, oy + 11.3f * unit,
                ox + 19.7f * unit, oy + 12.7f * unit,
                ox + 18.6f * unit, oy + 13.4f * unit,
            )
            lineTo(ox + 10.1f * unit, oy + 19.0f * unit)
            cubicTo(
                ox + 8.9f * unit, oy + 19.7f * unit,
                ox + 7.4f * unit, oy + 19.0f * unit,
                ox + 7.4f * unit, oy + 17.6f * unit,
            )
            close()
        }
        drawPath(prism, Color.Black, blendMode = BlendMode.Clear)
    }
}

/**
 * Bespoke procedural optical glyphs for Movie Page action bar, toolbar, and cards.
 */
@Composable
internal fun MomeCreativeGlyph(
    kind: MomeGlyphKind,
    color: Color = Color.White,
    accent: Color = MomeButtonTint,
    active: Boolean = false,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    val activeMix by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = MomeMotion.Morph,
        label = "glyphActiveMix",
    )

    Canvas(modifier = modifier.size(size)) {
        val u = this.size.minDimension / 24f
        scale(u, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.95f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val thin = Stroke(width = 1.45f, cap = StrokeCap.Round, join = StrokeJoin.Round)

            when (kind) {
                MomeGlyphKind.Play -> {
                    val prism = Path().apply {
                        moveTo(7.4f, 5.8f)
                        cubicTo(7.4f, 4.4f, 8.9f, 3.7f, 10.1f, 4.4f)
                        lineTo(19.0f, 10.5f)
                        cubicTo(20.1f, 11.2f, 20.1f, 12.8f, 19.0f, 13.5f)
                        lineTo(10.1f, 19.6f)
                        cubicTo(8.9f, 20.3f, 7.4f, 19.6f, 7.4f, 18.2f)
                        close()
                    }
                    drawPath(prism, color)
                }

                MomeGlyphKind.Download -> {
                    val arrowBounce = activeMix * 1.6f
                    // Sculpted chamfered tray at base
                    val tray = Path().apply {
                        moveTo(4.2f, 14.5f)
                        lineTo(4.2f, 17.6f)
                        cubicTo(4.2f, 19.1f, 5.3f, 20.2f, 6.8f, 20.2f)
                        lineTo(17.2f, 20.2f)
                        cubicTo(18.7f, 20.2f, 19.8f, 19.1f, 19.8f, 17.6f)
                        lineTo(19.8f, 14.5f)
                    }
                    drawPath(tray, color, style = stroke)
                    // Subtle tray core energy bar
                    drawLine(
                        color = accent.copy(alpha = 0.72f),
                        start = Offset(8.5f, 17.4f),
                        end = Offset(15.5f, 17.4f),
                        strokeWidth = 1.65f,
                        cap = StrokeCap.Round,
                    )
                    // Winged drop arrow
                    drawLine(
                        color = color,
                        start = Offset(12f, 3.8f + arrowBounce),
                        end = Offset(12f, 13.6f + arrowBounce),
                        strokeWidth = 2.0f,
                        cap = StrokeCap.Round,
                    )
                    val head = Path().apply {
                        moveTo(7.8f, 10.2f + arrowBounce)
                        lineTo(12f, 14.4f + arrowBounce)
                        lineTo(16.2f, 10.2f + arrowBounce)
                    }
                    drawPath(head, color, style = stroke)
                }

                MomeGlyphKind.Bookmark -> {
                    val ribbon = Path().apply {
                        moveTo(6.2f, 4.4f)
                        cubicTo(6.2f, 3.5f, 6.9f, 2.8f, 7.8f, 2.8f)
                        lineTo(16.2f, 2.8f)
                        cubicTo(17.1f, 2.8f, 17.8f, 3.5f, 17.8f, 4.4f)
                        lineTo(17.8f, 20.2f)
                        cubicTo(17.8f, 20.9f, 17.0f, 21.3f, 16.4f, 20.8f)
                        lineTo(12f, 17.4f)
                        lineTo(7.6f, 20.8f)
                        cubicTo(7.0f, 21.3f, 6.2f, 20.9f, 6.2f, 20.2f)
                        close()
                    }
                    if (activeMix > 0.02f) {
                        val topY = 21.4f - activeMix * 19.0f
                        clipRect(left = 0f, top = topY, right = 24f, bottom = 24f) {
                            drawPath(
                                ribbon,
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color(0xFFFF4D73), Color(0xFFE0204C)),
                                ),
                            )
                        }
                    }
                    drawPath(
                        ribbon,
                        color = if (activeMix > 0.55f) Color.White else color,
                        style = stroke,
                    )
                    // Inner micro notch star/plus fades cleanly on toggle
                    if (activeMix < 0.85f) {
                        val a = 1f - activeMix
                        drawLine(
                            color = color.copy(alpha = a),
                            start = Offset(12f, 7.5f),
                            end = Offset(12f, 12.1f),
                            strokeWidth = 1.7f,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = color.copy(alpha = a),
                            start = Offset(9.7f, 9.8f),
                            end = Offset(14.3f, 9.8f),
                            strokeWidth = 1.7f,
                            cap = StrokeCap.Round,
                        )
                    } else {
                        val a = ((activeMix - 0.5f) * 2f).coerceIn(0f, 1f)
                        val fold = Path().apply {
                            moveTo(9.4f, 9.8f)
                            lineTo(11.3f, 11.7f)
                            lineTo(14.8f, 8.0f)
                        }
                        drawPath(fold, Color.White.copy(alpha = a), style = thin)
                    }
                }

                MomeGlyphKind.Explore -> {
                    // Celestial tilted orbital compass + four-point lens flare star
                    drawCircle(
                        color = color.copy(alpha = 0.88f),
                        radius = 8.4f,
                        center = Offset(12f, 12f),
                        style = stroke,
                    )
                    val diamond = Path().apply {
                        moveTo(12f, 6.2f)
                        quadraticBezierTo(12.6f, 11.4f, 17.8f, 12f)
                        quadraticBezierTo(12.6f, 12.6f, 12f, 17.8f)
                        quadraticBezierTo(11.4f, 12.6f, 6.2f, 12f)
                        quadraticBezierTo(11.4f, 11.4f, 12f, 6.2f)
                        close()
                    }
                    drawPath(diamond, color.copy(alpha = 0.94f))
                    drawCircle(color = accent, radius = 1.6f, center = Offset(18.6f, 5.4f))
                }

                MomeGlyphKind.Back -> {
                    val chevron = Path().apply {
                        moveTo(14.8f, 5.6f)
                        cubicTo(14.8f, 5.6f, 8.4f, 11.2f, 8.4f, 12f)
                        cubicTo(8.4f, 12.8f, 14.8f, 18.4f, 14.8f, 18.4f)
                    }
                    drawPath(chevron, color, style = Stroke(width = 2.25f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }

                MomeGlyphKind.Share -> {
                    // Open upward cradle + aerodynamic lift arrow
                    val cradle = Path().apply {
                        moveTo(5.0f, 13.8f)
                        lineTo(5.0f, 17.6f)
                        cubicTo(5.0f, 19.0f, 6.1f, 20.1f, 7.5f, 20.1f)
                        lineTo(16.5f, 20.1f)
                        cubicTo(17.9f, 20.1f, 19.0f, 19.0f, 19.0f, 17.6f)
                        lineTo(19.0f, 13.8f)
                    }
                    drawPath(cradle, color, style = stroke)
                    drawLine(
                        color = color,
                        start = Offset(12f, 15.0f),
                        end = Offset(12f, 4.4f),
                        strokeWidth = 2.0f,
                        cap = StrokeCap.Round,
                    )
                    val tip = Path().apply {
                        moveTo(8.2f, 7.9f)
                        lineTo(12f, 4.1f)
                        lineTo(15.8f, 7.9f)
                    }
                    drawPath(tip, color, style = stroke)
                }

                MomeGlyphKind.More -> {
                    drawCircle(color.copy(alpha = 0.78f), 1.45f, Offset(6.2f, 12f))
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(10.2f, 10.45f),
                        size = Size(3.6f, 3.1f),
                        cornerRadius = CornerRadius(1.55f, 1.55f),
                    )
                    drawCircle(color.copy(alpha = 0.78f), 1.45f, Offset(17.8f, 12f))
                }

                MomeGlyphKind.Gallery -> {
                    // Layered 35mm cinema card stack + light spark
                    drawRoundRect(
                        color = color.copy(alpha = 0.45f),
                        topLeft = Offset(5.6f, 3.6f),
                        size = Size(14.8f, 11.4f),
                        cornerRadius = CornerRadius(2.6f, 2.6f),
                        style = thin,
                    )
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(3.4f, 7.2f),
                        size = Size(15.0f, 12.2f),
                        cornerRadius = CornerRadius(2.8f, 2.8f),
                        style = stroke,
                    )
                    val peak = Path().apply {
                        moveTo(5.6f, 16.8f)
                        lineTo(9.8f, 12.3f)
                        lineTo(12.6f, 15.0f)
                        lineTo(14.6f, 13.0f)
                        lineTo(16.6f, 16.8f)
                    }
                    drawPath(peak, color, style = thin)
                    drawCircle(color = accent, radius = 1.4f, center = Offset(8.0f, 10.8f))
                }

                MomeGlyphKind.Close -> {
                    drawLine(color, Offset(6.2f, 6.2f), Offset(17.8f, 17.8f), 2.1f, StrokeCap.Round)
                    drawLine(color, Offset(17.8f, 6.2f), Offset(6.2f, 17.8f), 2.1f, StrokeCap.Round)
                }
            }
        }
    }
}
