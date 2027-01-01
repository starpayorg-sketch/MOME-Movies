package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Applies smoothstep alpha feathering along scrollable viewport edges so scrolled items
 * dissolve cleanly instead of stopping at a hard rectangular clip.
 */
internal fun Modifier.momeEdgeFade(
    horizontal: Boolean,
    startFadeDp: Dp = if (horizontal) 14.dp else 0.dp,
    endFadeDp: Dp = if (horizontal) 22.dp else 28.dp,
): Modifier {
    if (startFadeDp <= 0.dp && endFadeDp <= 0.dp) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val dim = if (horizontal) size.width else size.height
            if (dim <= 2f) {
                onDrawWithContent { drawContent() }
            } else {
                val startFrac = (startFadeDp.toPx() / dim).coerceIn(0f, 0.22f)
                val endFrac = (endFadeDp.toPx() / dim).coerceIn(0f, 0.28f)
                val stops = buildList<Pair<Float, Color>> {
                    if (startFrac > 0.002f) {
                        add(0f to Color.Transparent)
                        val steps = 6
                        for (s in 1..steps) {
                            val t = s / steps.toFloat()
                            val eased = t * t * (3f - 2f * t)
                            add((t * startFrac) to Color.Black.copy(alpha = eased))
                        }
                    } else {
                        add(0f to Color.Black)
                    }
                    if (endFrac > 0.002f) {
                        val edgeStart = (1f - endFrac).coerceAtLeast(startFrac + 0.02f)
                        add(edgeStart to Color.Black)
                        val steps = 7
                        for (s in 1..steps) {
                            val t = s / steps.toFloat()
                            val rem = 1f - t
                            val eased = rem * rem * (3f - 2f * rem)
                            add((edgeStart + t * (1f - edgeStart)) to Color.Black.copy(alpha = eased))
                        }
                    } else {
                        add(1f to Color.Black)
                    }
                }.toTypedArray()
                val mask = if (horizontal) Brush.horizontalGradient(*stops) else Brush.verticalGradient(*stops)
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            }
        }
}

@Composable
internal fun Modifier.springEdge(
    horizontal: Boolean = false,
    anchorTop: Boolean = false,
    fadeEdges: Boolean = true,
    startFadeDp: Dp = if (horizontal) 14.dp else 0.dp,
    endFadeDp: Dp = if (horizontal) 22.dp else 30.dp,
): Modifier {
    val scope = rememberCoroutineScope()
    val limit = with(LocalDensity.current) { 112.dp.toPx() }
    var offset by remember { mutableFloatStateOf(0f) }
    val connection = remember(horizontal, limit) {
        object : NestedScrollConnection {
            var recovery: Job? = null
            fun component(value: Offset) = if (horizontal) value.x else value.y
            fun vector(value: Float) = if (horizontal) Offset(value, 0f) else Offset(0f, value)
            fun release(velocity: Float) {
                if (offset == 0f || recovery?.isActive == true) return
                recovery = scope.launch {
                    animate(offset, 0f, velocity.coerceIn(-350f, 350f),
                        spring(dampingRatio = .58f, stiffness = 85f)) { value, _ -> offset = value }
                }
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = component(available)
                if (source != NestedScrollSource.UserInput || delta == 0f) return Offset.Zero
                recovery?.cancel()
                if (delta * offset >= 0f) return Offset.Zero
                val used = delta.coerceIn(-abs(offset), abs(offset))
                offset += used
                return vector(used)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val delta = component(available)
                if (source != NestedScrollSource.UserInput || delta == 0f) return Offset.Zero
                offset = (offset + delta * .55f / (1f + abs(offset) / limit)).coerceIn(-limit, limit)
                return vector(delta)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset == 0f) return Velocity.Zero
                val speed = if (horizontal) available.x else available.y
                release(speed * .12f)
                return if (horizontal) Velocity(speed, 0f) else Velocity(0f, speed)
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val speed = if (horizontal) available.x else available.y
                if (offset == 0f) offset = (speed * .035f).coerceIn(-limit / 3, limit / 3)
                release(speed * .1f)
                return Velocity.Zero
            }
        }
    }
    val edgeFader = if (fadeEdges) Modifier.momeEdgeFade(horizontal, startFadeDp, endFadeDp) else Modifier
    return clipToBounds()
        .then(edgeFader)
        .nestedScroll(connection)
        .graphicsLayer {
            when {
                horizontal -> translationX = offset
                anchorTop && offset > 0f -> {
                    val stretch = (offset / limit).coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = 1f + stretch * 0.025f
                    scaleY = 1f + stretch * 0.075f
                }
                else -> translationY = offset
            }
        }
}
