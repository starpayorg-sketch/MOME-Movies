package dev.mome.nativeapp.ui.screens

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Tactile Multi-Primitive LRA Haptics (MochyHaptics pattern)
// ---------------------------------------------------------------------------

internal enum class MomeHapticCue {
    TAP,
    TICK,
    PLAY,
    PAUSE,
    SKIP,
    LIKE,
    UNLIKE,
    TOGGLE_ON,
    TOGGLE_OFF,
    SHEET_OPEN,
    CONFIRM,
}

@Stable
internal class MomeHaptics(private val view: View?) {
    private val prefs = view?.context?.applicationContext?.getSharedPreferences("style", Context.MODE_PRIVATE)
    private val vibrator: Vibrator? = view?.context?.applicationContext?.resolveMomeVibrator()
    private val hasVibrator: Boolean = vibrator?.hasVibrator() == true
    private val hasAmplitude: Boolean = hasVibrator && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        runCatching { vibrator?.hasAmplitudeControl() == true }.getOrDefault(false)
    private val supportsBasicPrimitives: Boolean = hasVibrator && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        runCatching {
            vibrator?.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_TICK,
            ) == true
        }.getOrDefault(false)
    private val supportsRichPrimitives: Boolean = supportsBasicPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        runCatching {
            vibrator?.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_THUD,
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            ) == true
        }.getOrDefault(false)

    @Volatile private var lastFiredMs = 0L
    @Volatile private var lastCue: MomeHapticCue? = null

    fun play(cue: MomeHapticCue) {
        if (prefs?.getBoolean("hapticFeedback", true) == false) return
        val now = SystemClock.uptimeMillis()
        val minGap = if (cue == MomeHapticCue.TICK) 8L else 18L
        if (now - lastFiredMs < minGap && (lastCue == cue || cue == MomeHapticCue.TAP || cue == MomeHapticCue.TICK)) return
        lastFiredMs = now
        lastCue = cue

        val vib = vibrator
        if (hasVibrator && vib != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val played = runCatching {
                val effect = buildEffect(cue) ?: return@runCatching false
                vibrateEffect(vib, effect)
                true
            }.getOrDefault(false)
            if (played) return
        }
        view?.performHapticFeedback(
            when (cue) {
                MomeHapticCue.TICK -> HapticFeedbackConstants.CLOCK_TICK
                MomeHapticCue.CONFIRM, MomeHapticCue.LIKE -> HapticFeedbackConstants.CONFIRM
                else -> HapticFeedbackConstants.KEYBOARD_TAP
            },
        )
    }

    private fun buildEffect(cue: MomeHapticCue): VibrationEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        if (supportsBasicPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return buildPrimitiveEffect(cue)
        }
        val duration = when (cue) {
            MomeHapticCue.TICK -> 6L
            MomeHapticCue.TAP, MomeHapticCue.TOGGLE_OFF, MomeHapticCue.UNLIKE -> 9L
            MomeHapticCue.PLAY, MomeHapticCue.PAUSE, MomeHapticCue.SKIP, MomeHapticCue.TOGGLE_ON, MomeHapticCue.SHEET_OPEN -> 14L
            MomeHapticCue.LIKE, MomeHapticCue.CONFIRM -> 18L
        }
        val amp = if (hasAmplitude) {
            when (cue) {
                MomeHapticCue.TICK -> 48
                MomeHapticCue.TAP -> 85
                MomeHapticCue.PLAY, MomeHapticCue.LIKE, MomeHapticCue.CONFIRM -> 160
                else -> 120
            }
        } else VibrationEffect.DEFAULT_AMPLITUDE
        return VibrationEffect.createOneShot(duration, amp)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun buildPrimitiveEffect(cue: MomeHapticCue): VibrationEffect {
        val click = VibrationEffect.Composition.PRIMITIVE_CLICK
        val tick = VibrationEffect.Composition.PRIMITIVE_TICK
        val thud = if (supportsRichPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibrationEffect.Composition.PRIMITIVE_THUD
        } else click
        val lowTick = if (supportsRichPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK
        } else tick

        val comp = VibrationEffect.startComposition()
        when (cue) {
            MomeHapticCue.TAP -> comp.addPrimitive(tick, 0.30f)
            MomeHapticCue.TICK -> comp.addPrimitive(lowTick, 0.22f)
            MomeHapticCue.PLAY -> {
                comp.addPrimitive(tick, 0.24f)
                comp.addPrimitive(click, 0.56f, 18)
            }
            MomeHapticCue.PAUSE -> comp.addPrimitive(click, 0.42f)
            MomeHapticCue.SKIP -> {
                comp.addPrimitive(click, 0.40f)
                comp.addPrimitive(tick, 0.26f, 24)
            }
            MomeHapticCue.LIKE -> {
                comp.addPrimitive(tick, 0.32f)
                comp.addPrimitive(thud, 0.68f, 22)
            }
            MomeHapticCue.UNLIKE -> comp.addPrimitive(lowTick, 0.26f)
            MomeHapticCue.TOGGLE_ON -> comp.addPrimitive(click, 0.50f)
            MomeHapticCue.TOGGLE_OFF -> comp.addPrimitive(lowTick, 0.34f)
            MomeHapticCue.SHEET_OPEN -> comp.addPrimitive(thud, 0.42f)
            MomeHapticCue.CONFIRM -> comp.addPrimitive(click, 0.58f)
        }
        return comp.compose()
    }

    @Suppress("DEPRECATION")
    @RequiresApi(Build.VERSION_CODES.O)
    private fun vibrateEffect(vib: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vib.vibrate(effect, VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build())
        } else {
            vib.vibrate(effect)
        }
    }
}

private fun Context.resolveMomeVibrator(): Vibrator? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
}.getOrNull()

@Composable
internal fun rememberMomeHaptics(): MomeHaptics {
    val view = LocalView.current
    return remember(view) { MomeHaptics(view) }
}

// ---------------------------------------------------------------------------
// 3D Corner Press Tilt + Cached Finger Touch Lamp
// ---------------------------------------------------------------------------

private class PressLampHolder {
    var normalized: Offset = Offset.Zero
    var touchPx: Offset = Offset.Zero
    var bounds: IntSize = IntSize.Zero
}

internal fun Modifier.press3DTouchLamp(
    maxTilt: Float = 6.5f,
    pressedScale: Float = 0.97f,
    lampStrength: Float = 0.16f,
    hoverLiftScale: Float = 1.014f,
    enabled: Boolean = true,
): Modifier = composed {
    if (!enabled) return@composed this
    val light = isMomeLightMode
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    val hover = remember { Animatable(0f) }
    val holder = remember { PressLampHolder() }

    this
        .pointerInput(enabled) {
            val slop = viewConfiguration.touchSlop
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val change = ev.changes.firstOrNull() ?: continue
                    val size = this.size
                    if (size.width > 0 && size.height > 0) {
                        holder.bounds = size
                    }
                    when (ev.type) {
                        PointerEventType.Enter -> {
                            holder.touchPx = change.position
                            scope.launch { hover.animateTo(1f, MomeMotion.Snappy) }
                        }
                        PointerEventType.Move -> {
                            if (change.pressed) {
                                holder.touchPx = change.position
                            } else if (hover.value > 0f || hover.targetValue > 0f) {
                                holder.touchPx = change.position
                                if (size.width > 0 && size.height > 0) {
                                    holder.normalized = Offset(
                                        x = ((change.position.x / size.width) * 2f - 1f).coerceIn(-1f, 1f),
                                        y = ((change.position.y / size.height) * 2f - 1f).coerceIn(-1f, 1f),
                                    )
                                }
                            }
                        }
                        PointerEventType.Exit -> {
                            scope.launch { hover.animateTo(0f, MomeMotion.Snappy) }
                        }
                        PointerEventType.Press -> {
                            val down = ev.changes.firstOrNull { it.pressed } ?: continue
                            val startPos = down.position
                            holder.touchPx = startPos
                            if (size.width > 0 && size.height > 0) {
                                holder.normalized = Offset(
                                    x = ((startPos.x / size.width) * 2f - 1f).coerceIn(-1f, 1f),
                                    y = ((startPos.y / size.height) * 2f - 1f).coerceIn(-1f, 1f),
                                )
                            }
                            scope.launch { press.animateTo(1f, MomeMotion.PressTilt) }
                            var dragCancelled = false
                            while (true) {
                                val nextEv = awaitPointerEvent(PointerEventPass.Initial)
                                val active = nextEv.changes.firstOrNull { it.id == down.id } ?: break
                                if (!active.pressed) break
                                holder.touchPx = active.position
                                val moved = abs(active.position.x - startPos.x) > slop * 1.4f ||
                                    abs(active.position.y - startPos.y) > slop * 1.4f
                                if (!dragCancelled && (moved || active.isConsumed)) {
                                    dragCancelled = true
                                    scope.launch { press.animateTo(0f, MomeMotion.PressTilt) }
                                }
                            }
                            scope.launch { press.animateTo(0f, MomeMotion.PressTilt) }
                        }
                    }
                }
            }
        }
        .graphicsLayer {
            val p = press.value.coerceIn(0f, 1f)
            val h = hover.value.coerceIn(0f, 1f) * (1f - p)
            if (p > 0.002f || h > 0.002f) {
                val lift = 1f + (hoverLiftScale - 1f) * h
                val s = lerp(lift, pressedScale, p)
                scaleX = s
                scaleY = s
                val tiltAmt = p + h * 0.28f
                rotationX = -holder.normalized.y * maxTilt * tiltAmt
                rotationY = holder.normalized.x * maxTilt * tiltAmt
                cameraDistance = (holder.bounds.width.takeIf { it > 0 }?.toFloat() ?: 900f) * 3f
                transformOrigin = TransformOrigin.Center
            }
        }
        .drawWithCache {
            val reach = maxOf(size.maxDimension * 1.18f, 64.dp.toPx())
            val effectiveStrength = if (light) lampStrength * 0.65f else lampStrength
            val lampColor = if (light) Color.Black else Color.White
            val lamp = Brush.radialGradient(
                0f to lampColor.copy(alpha = effectiveStrength),
                0.22f to lampColor.copy(alpha = effectiveStrength * 0.72f),
                0.45f to lampColor.copy(alpha = effectiveStrength * 0.36f),
                0.70f to lampColor.copy(alpha = effectiveStrength * 0.11f),
                0.88f to lampColor.copy(alpha = effectiveStrength * 0.02f),
                1f to Color.Transparent,
                center = Offset.Zero,
                radius = reach.coerceAtLeast(1f),
            )
            onDrawWithContent {
                drawContent()
                val lit = maxOf(press.value.coerceIn(0f, 1f), hover.value.coerceIn(0f, 1f) * 0.55f)
                if (lit > 0.005f && lampStrength > 0f) {
                    val touch = holder.touchPx
                    translate(touch.x, touch.y) {
                        drawRect(lamp, topLeft = -touch, size = size, alpha = lit)
                    }
                }
            }
        }
}

// ---------------------------------------------------------------------------
// Anticipation Squash Play/Pause Vector Morph (Optical Triangle Centroid)
// ---------------------------------------------------------------------------

@Composable
internal fun MomePlayPauseGlyph(
    playing: Boolean,
    size: Dp = 26.dp,
    color: Color = Color.White,
) {
    val squash = remember { Animatable(1f) }
    var showsPause by remember { mutableStateOf(playing) }

    LaunchedEffect(playing) {
        if (playing == showsPause && squash.value == 1f) return@LaunchedEffect
        squash.animateTo(0.50f, tween(durationMillis = 105, easing = FastOutLinearInEasing))
        showsPause = playing
        squash.animateTo(1f, spring(dampingRatio = 0.38f, stiffness = 430f))
    }

    Canvas(Modifier.size(size)) {
        val s = squash.value
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val unit = this.size.minDimension / 24f
        withTransform({ scale(s, s, Offset(cx, cy)) }) {
            if (showsPause) {
                val barW = 5.2f * unit
                val barH = 15.2f * unit
                val gap = 3.2f * unit
                val radius = CornerRadius(barW / 2f, barW / 2f)
                drawRoundRect(color, Offset(cx - gap / 2f - barW, cy - barH / 2f), Size(barW, barH), radius)
                drawRoundRect(color, Offset(cx + gap / 2f, cy - barH / 2f), Size(barW, barH), radius)
            } else {
                // Optically shift play triangle slightly right (+1.25 units) for true visual centering
                val shift = 1.25f * unit
                val p = Path().apply {
                    moveTo(cx + shift - 5.6f * unit, cy - 7.8f * unit)
                    lineTo(cx + shift + 7.6f * unit, cy)
                    lineTo(cx + shift - 5.6f * unit, cy + 7.8f * unit)
                    close()
                }
                drawPath(p, color)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Kinetic Rolling Odometer Digits (Mochy OdometerText pattern)
// ---------------------------------------------------------------------------

@Composable
internal fun MomeOdometerText(
    value: String,
    fontSize: TextUnit = 12.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
    color: Color = Color.White,
    animateOnEntry: Boolean = false,
    staggerMs: Int = 34,
    modifier: Modifier = Modifier,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        value.forEachIndexed { idx, ch ->
            if (ch.isDigit()) {
                OdometerDigitCell(ch.digitToInt(), fontSize, fontWeight, color, idx, animateOnEntry, staggerMs)
            } else {
                Text(
                    text = ch.toString(),
                    fontSize = fontSize,
                    fontWeight = fontWeight,
                    color = color,
                )
            }
        }
    }
}

@Composable
private fun OdometerDigitCell(
    targetDigit: Int,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    color: Color,
    slotIndex: Int,
    animateOnEntry: Boolean,
    staggerMs: Int,
) {
    val density = LocalDensity.current
    val digitH = with(density) { fontSize.toDp() * 1.25f }
    val digitW = with(density) { fontSize.toDp() * 0.62f }
    val digitHPx = with(density) { digitH.toPx() }
    val anim = remember(slotIndex) { Animatable(if (animateOnEntry) 0f else targetDigit.toFloat()) }
    var firstMount by remember(slotIndex) { mutableStateOf(animateOnEntry) }

    LaunchedEffect(targetDigit) {
        val duration = if (firstMount) {
            if (staggerMs > 0) delay((slotIndex * staggerMs).toLong())
            firstMount = false
            520
        } else {
            360
        }
        anim.animateTo(
            targetValue = targetDigit.toFloat(),
            animationSpec = tween(durationMillis = duration, easing = MomeMotion.FastOutCubic),
        )
    }

    Box(
        modifier = Modifier
            .width(digitW)
            .height(digitH)
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.20f to Color.Black,
                        0.80f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val v = anim.value
        val frac = v - v.toInt()
        for (d in 0..9) {
            val delta = d - v
            if (delta in -1.2f..1.2f) {
                val yDp = with(density) { (delta * digitHPx).toDp() }
                val a = (1f - abs(delta)).coerceIn(0f, 1f)
                val punch = 1f + abs(frac) * 0.06f
                Text(
                    text = d.toString(),
                    style = TextStyle(fontSize = fontSize, fontWeight = fontWeight, color = color.copy(alpha = a)),
                    modifier = Modifier
                        .offset(y = yDp)
                        .graphicsLayer {
                            scaleX = punch
                            scaleY = punch
                        },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Clipped Full-Length Capsule Seekbar + Tactile Swell (LookSlider pattern)
// ---------------------------------------------------------------------------

@Composable
internal fun MomeCapsuleSeekBar(
    position: Long,
    duration: Long,
    buffered: Long,
    seekable: Boolean,
    barHeight: Dp = 4.dp,
    drawAtBottom: Boolean = false,
    isLoading: Boolean = false,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubStop: (Long, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberMomeHaptics()
    var dragging by remember { mutableStateOf(false) }
    var dragMs by remember { mutableStateOf(0L) }
    var lastDetent by remember { mutableStateOf(-1) }
    val held by animateFloatAsState(if (dragging) 1f else 0f, MomeMotion.Snappy, label = "seekSwell")

    val activeMs = if (dragging) dragMs else position
    val playedFraction = if (duration > 0L) (activeMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (duration > 0L) (buffered.toFloat() / duration).coerceIn(playedFraction, 1f) else 0f
    val currentDuration by rememberUpdatedState(duration)
    val isSeekable by rememberUpdatedState(seekable)

    Canvas(
        modifier = modifier
            .semantics { contentDescription = "Playback position" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!isSeekable || currentDuration <= 0L) return@awaitEachGesture
                    down.consume()
                    fun xToMs(x: Float) = ((x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) * currentDuration).toLong()
                    var latest = xToMs(down.position.x)
                    dragging = true
                    dragMs = latest
                    lastDetent = (playedFraction * 20f).toInt()
                    haptics.play(MomeHapticCue.TICK)
                    onScrubStart(latest)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            val next = xToMs(change.position.x)
                            if (next != latest) {
                                latest = next
                                dragMs = next
                                val bucket = ((next.toFloat() / currentDuration.coerceAtLeast(1L)) * 20f).toInt()
                                if (bucket != lastDetent) {
                                    lastDetent = bucket
                                    haptics.play(MomeHapticCue.TICK)
                                }
                                onScrubMove(next)
                            }
                        }
                        onScrubStop(latest, false)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        onScrubStop(latest, true)
                        throw cancelled
                    } finally {
                        dragging = false
                    }
                }
            },
    ) {
        val restH = barHeight.toPx()
        val swellH = (barHeight + 4.dp).toPx()
        val h = lerp(restH, swellH, held)
        val top = if (drawAtBottom) size.height - h else (size.height - h) / 2f
        val radius = CornerRadius(h / 2f, h / 2f)

        // Track bed
        drawRoundRect(
            color = Color.White.copy(alpha = 0.20f),
            topLeft = Offset(0f, top),
            size = Size(size.width, h),
            cornerRadius = radius,
        )

        // Buffered track clipped cleanly from full capsule
        if (bufferedFraction > 0.002f) {
            clipRect(right = size.width * bufferedFraction) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.34f),
                    topLeft = Offset(0f, top),
                    size = Size(size.width, h),
                    cornerRadius = radius,
                )
            }
        }

        // Played track clipped from a full-length bar so low percentages never squash round ends
        val playEnd = size.width * playedFraction
        if (playEnd > 0.5f) {
            clipRect(right = playEnd) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, h),
                    cornerRadius = radius,
                )
            }
        }

        // Subtle thumb halo strictly while scrubbing (zero permanent dot at rest)
        if (held > 0.02f && seekable) {
            val headCenter = Offset(playEnd.coerceIn(h / 2f, size.width - h / 2f), top + h / 2f)
            drawCircle(
                color = Color.White.copy(alpha = 0.26f * held),
                radius = (11.dp.toPx()) * held,
                center = headCenter,
            )
            drawCircle(
                color = Color.White,
                radius = (h * 0.85f) * held,
                center = headCenter,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Bookmark Save Micro-Burst Animation (Mochy LikeBurst essence)
// ---------------------------------------------------------------------------

internal data class MomeBurstEvent(val id: Long)

@Composable
internal fun MomeLikeBurstOverlay(
    triggerCount: Int,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val bursts = remember { mutableStateListOf<MomeBurstEvent>() }
    var lastCount by remember { mutableStateOf(triggerCount) }

    LaunchedEffect(triggerCount) {
        if (triggerCount > lastCount) {
            val ev = MomeBurstEvent(SystemClock.uptimeMillis())
            bursts.add(ev)
            delay(560L)
            bursts.remove(ev)
        }
        lastCount = triggerCount
    }

    bursts.forEach { burst ->
        MomeBurstParticles(burst, accent, modifier)
    }
}

@Composable
private fun MomeBurstParticles(burst: MomeBurstEvent, accent: Color, modifier: Modifier) {
    val progress = remember(burst.id) { Animatable(0f) }
    LaunchedEffect(burst.id) {
        progress.animateTo(1f, tween(durationMillis = 520, easing = MomeMotion.OvershootPop))
    }
    Canvas(modifier.fillMaxSize()) {
        val p = progress.value.coerceIn(0f, 1.2f)
        val alpha = (1f - (p / 1.05f)).coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, size.height / 2f)
        val reach = size.minDimension * (0.45f + 0.55f * p)
        val count = 7
        for (i in 0 until count) {
            val ang = (2.0 * PI * i / count) - PI / 2.0
            val pos = Offset(center.x + cos(ang).toFloat() * reach, center.y + sin(ang).toFloat() * reach)
            val particleColor = if (i % 2 == 0) accent else Color.White
            drawCircle(
                color = particleColor.copy(alpha = alpha * 0.85f),
                radius = (2.4.dp.toPx() * (1f - p * 0.5f)).coerceAtLeast(0.5f),
                center = pos,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Mochy Tactile Draggable Switch (Thumb swells & clears when held/moved)
// ---------------------------------------------------------------------------

@Composable
internal fun MomeLookSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberMomeHaptics()
    val scope = rememberCoroutineScope()
    val place = remember { Animatable(if (checked) 1f else 0f) }
    val held = remember { Animatable(0f) }
    val currentChecked by rememberUpdatedState(checked)
    val slideSpec = remember { MomeMotion.spec<Float>(MomeMotionGroup.TABS, threshold = 0.001f) }

    LaunchedEffect(checked) {
        place.animateTo(if (checked) 1f else 0f, slideSpec)
    }

    val width = 48.dp
    val height = 28.dp
    val interactionSource = remember { MutableInteractionSource() }
    val light = isMomeLightMode
    val trackOnColor = if (light) Color(0xFF111216) else Color.White
    val trackOffColor = if (light) Color(0xFFD5D7DE) else Color(0xFF3A3B40)
    val thumbOnColor = if (light) Color.White else Color.Black
    val thumbOffColor = Color.White

    Box(
        modifier = modifier
            .size(width, height)
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = enabled,
                state = rememberDraggableState { delta ->
                    scope.launch {
                        val travel = (width - height).value.coerceAtLeast(1f) * 3f
                        place.snapTo((place.value + delta / travel).coerceIn(0f, 1f))
                    }
                },
                onDragStarted = {
                    scope.launch { held.animateTo(1f, MomeMotion.Snappy) }
                },
                onDragStopped = {
                    val next = place.value > 0.5f
                    scope.launch { held.animateTo(0f, MomeMotion.Snappy) }
                    if (next != currentChecked) {
                        haptics.play(if (next) MomeHapticCue.TOGGLE_ON else MomeHapticCue.TOGGLE_OFF)
                        onCheckedChange(next)
                    } else {
                        scope.launch { place.animateTo(if (currentChecked) 1f else 0f, slideSpec) }
                    }
                },
            )
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { next ->
                    haptics.play(if (next) MomeHapticCue.TOGGLE_ON else MomeHapticCue.TOGGLE_OFF)
                    onCheckedChange(next)
                },
            )
            .drawBehind {
                val p = place.value.coerceIn(0f, 1f)
                val h = held.value.coerceIn(0f, 1f)
                val trackColor = lerp(trackOffColor, trackOnColor, p).let {
                    if (enabled) it else it.copy(alpha = it.alpha * 0.45f)
                }
                val r = CornerRadius(this.size.height / 2f, this.size.height / 2f)
                drawRoundRect(trackColor, Offset.Zero, this.size, r)

                // Hairline inner rim
                drawRoundRect(
                    color = if (light) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f),
                    topLeft = Offset(1f, 1f),
                    size = Size(this.size.width - 2f, this.size.height - 2f),
                    cornerRadius = r,
                    style = Stroke(width = MomeChromeTokens.ChromeOutlineWidthPx),
                )

                val pad = 3.dp.toPx()
                val baseThumb = this.size.height - pad * 2f
                val swell = 1f + 0.16f * h
                val thumbSize = baseThumb * swell
                val minCx = pad + baseThumb / 2f
                val maxCx = this.size.width - pad - baseThumb / 2f
                val cx = lerp(minCx, maxCx, p)
                val cy = this.size.height / 2f
                val thumbColor = lerp(thumbOffColor, thumbOnColor, p).copy(
                    alpha = (1f - 0.30f * h) * (if (enabled) 1f else 0.55f),
                )
                drawCircle(
                    color = thumbColor,
                    radius = thumbSize / 2f,
                    center = Offset(cx, cy),
                )
            },
    )
}

// ---------------------------------------------------------------------------
// Reusable Optical Liquid Lens Pill Track (reuses momeHeldLens AGSL shader)
// ---------------------------------------------------------------------------

@Immutable
internal data class MomeLensSegmentStyle(
    val cornerDp: Float = 20f,
    val trackBg: Color,
    val trackBorder: Color,
    val pillFill: Brush,
    val pillBorder: Color,
    val insetDp: Float = 3f,
    val bend: Float = 0.14f,
    val ends: Float = 0.18f,
    val shade: Float = 0.10f,
    val body: Float = 0.06f,
)

@Composable
internal fun <T> MomeLiquidLensTrack(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    style: MomeLensSegmentStyle,
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(2.dp),
    pillModifier: (item: T, active: Boolean) -> Modifier = { _, _ -> Modifier },
    itemContent: @Composable (item: T, active: Boolean) -> Unit,
) {
    if (items.isEmpty()) return
    val haptics = rememberMomeHaptics()
    val density = LocalDensity.current
    val insetPx = with(density) { style.insetDp.dp.toPx() }
    val cornerPx = with(density) { style.cornerDp.dp.toPx() }
    val pillCornerPx = with(density) { (style.cornerDp - style.insetDp).coerceAtLeast(6f).dp.toPx() }
    val segmentBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    LaunchedEffect(items.size) {
        segmentBounds.keys.filter { it >= items.size }.forEach { segmentBounds.remove(it) }
    }

    val activeIdx = items.indexOf(selected).coerceAtLeast(0)
    var heldIdx by remember { mutableStateOf<Int?>(null) }
    val lensActive = heldIdx != null
    val focusIdx = heldIdx ?: activeIdx
    val targetPair = segmentBounds[activeIdx]
    val focusPair = segmentBounds[focusIdx] ?: targetPair

    val animLeft by animateFloatAsState(
        targetValue = targetPair?.first ?: 0f,
        animationSpec = MomeMotion.Morph,
        label = "lensPillLeft",
    )
    val animRight by animateFloatAsState(
        targetValue = targetPair?.second ?: 0f,
        animationSpec = MomeMotion.Morph,
        label = "lensPillRight",
    )
    val lensLeft by animateFloatAsState(
        targetValue = focusPair?.first ?: 0f,
        animationSpec = MomeMotion.Snappy,
        label = "lensFocusLeft",
    )
    val lensRight by animateFloatAsState(
        targetValue = focusPair?.second ?: 0f,
        animationSpec = MomeMotion.Snappy,
        label = "lensFocusRight",
    )
    val lensAmount by animateFloatAsState(
        targetValue = if (lensActive) 1f else 0f,
        animationSpec = MomeMotion.Snappy,
        label = "lensTrackAmount",
    )

    val latestItems by rememberUpdatedState(items)
    val latestActiveIdx by rememberUpdatedState(activeIdx)
    val latestOnSelect by rememberUpdatedState(onSelect)

    fun segmentIndexAt(x: Float): Int? {
        if (segmentBounds.isEmpty()) return null
        segmentBounds.entries.firstOrNull { (_, lr) -> x >= lr.first && x <= lr.second }?.let { return it.key }
        return segmentBounds.entries.minByOrNull { (_, lr) ->
            val mid = (lr.first + lr.second) * 0.5f
            abs(x - mid)
        }?.key
    }

    val shape = RoundedCornerShape(style.cornerDp.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(style.trackBg)
            .chromeHairline(cornerRadiusDp = style.cornerDp, color = style.trackBorder)
            .pointerInput(items.size) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val list = latestItems
                    val startIdx = segmentIndexAt(down.position.x)?.takeIf { it in list.indices }
                        ?: return@awaitEachGesture
                    heldIdx = startIdx
                    var currentIdx = startIdx
                    var scrubbing = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!change.pressed) {
                                if (!scrubbing) {
                                    val upIdx = segmentIndexAt(change.position.x)?.takeIf { it in list.indices } ?: currentIdx
                                    if (upIdx != latestActiveIdx) {
                                        haptics.play(MomeHapticCue.TICK)
                                        latestOnSelect(list[upIdx])
                                    } else {
                                        haptics.play(MomeHapticCue.TAP)
                                    }
                                }
                                change.consume()
                                break
                            }
                            if (!scrubbing && abs(dx) > slop && abs(dx) >= abs(dy)) {
                                scrubbing = true
                            }
                            if (scrubbing) {
                                change.consume()
                                val hit = segmentIndexAt(change.position.x)?.takeIf { it in list.indices }
                                if (hit != null && hit != currentIdx) {
                                    currentIdx = hit
                                    heldIdx = hit
                                    haptics.play(MomeHapticCue.TICK)
                                    latestOnSelect(list[hit])
                                }
                            }
                        }
                    } finally {
                        heldIdx = null
                    }
                }
            },
    ) {
        // Liquid glass lens distortion layer + animated active pill surface behind text
        Box(
            modifier = Modifier
                .matchParentSize()
                .momeHeldLens {
                    if (lensAmount < 0.02f || focusPair == null || lensRight - lensLeft < 4f) null
                    else {
                        MomeLens(
                            box = Rect(
                                left = (lensLeft - 2f).coerceAtLeast(insetPx),
                                top = insetPx,
                                right = (lensRight + 2f).coerceAtMost(size.width - insetPx),
                                bottom = (size.height - insetPx).coerceAtLeast(insetPx + 2f),
                            ),
                            amount = lensAmount,
                            bend = style.bend,
                            ends = style.ends,
                            shade = style.shade,
                            body = style.body,
                        )
                    }
                }
                .drawBehind {
                    val hasBounds = targetPair != null && animRight - animLeft > 2f
                    if (!hasBounds) return@drawBehind
                    val left = animLeft.coerceIn(insetPx, (size.width - insetPx).coerceAtLeast(insetPx))
                    val right = animRight.coerceIn(left + 2f, size.width.coerceAtLeast(left + 2f))
                    val top = insetPx
                    val pillH = (size.height - insetPx * 2f).coerceAtLeast(2f)
                    val r = CornerRadius(pillCornerPx.coerceAtMost(cornerPx), pillCornerPx.coerceAtMost(cornerPx))
                    drawRoundRect(
                        brush = style.pillFill,
                        topLeft = Offset(left, top),
                        size = Size(right - left, pillH),
                        cornerRadius = r,
                    )
                    drawRoundRect(
                        color = style.pillBorder,
                        topLeft = Offset(left + 0.5f, top + 0.5f),
                        size = Size((right - left - 1f).coerceAtLeast(1f), (pillH - 1f).coerceAtLeast(1f)),
                        cornerRadius = r,
                        style = Stroke(width = MomeChromeTokens.ChromeOutlineWidthPx),
                    )
                },
        )

        Row(
            modifier = Modifier
                .selectableGroup()
                .padding(style.insetDp.dp),
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { idx, item ->
                val active = item == selected
                Box(
                    modifier = pillModifier(item, active)
                        .onGloballyPositioned { coords ->
                            val x = coords.positionInParent().x
                            val w = coords.size.width.toFloat()
                            val next = (x + insetPx) to (x + insetPx + w)
                            if (segmentBounds[idx] != next && w > 0f) {
                                segmentBounds[idx] = next
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    itemContent(item, active)
                }
            }
        }
    }
}
