package dev.mome.nativeapp.ui.screens

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sqrt

internal data class SynopsisPalette(
    val wash: Color,
    val accent: Color,
    val topShade: Float,
    val glare: Float = 0f,
    val cornerLeft: Color = wash,
    val cornerRight: Color = accent,
)

private object SynopsisPaletteCache {
    val lru = LruCache<String, SynopsisPalette>(96)
}

@Composable
internal fun rememberSynopsisPalette(artwork: String, background: Color): SynopsisPalette {
    val context = LocalContext.current
    val lightMode = isMomeLightMode
    val defaultAccent = if (lightMode) Color(0xFF111216) else Color.White
    val cacheKey = "$artwork:$lightMode:${background.value}"
    val cachedInitial = remember(cacheKey) { SynopsisPaletteCache.lru.get(cacheKey) }
    val fallback = remember(background, lightMode, cachedInitial) {
        cachedInitial ?: SynopsisPalette(background, defaultAccent, 0.28f, 0f, background, defaultAccent.copy(alpha = 0.24f))
    }
    val sampled by produceState(fallback, artwork, background, lightMode) {
        SynopsisPaletteCache.lru.get(cacheKey)?.let {
            value = it
            return@produceState
        }
        value = fallback
        if (artwork.isBlank()) return@produceState
        val request = ImageRequest.Builder(context).data(artwork).size(64).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@produceState
        val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@produceState
        val computed = withContext(Dispatchers.Default) { synopsisColors(bitmap, lightMode) }
        SynopsisPaletteCache.lru.put(cacheKey, computed)
        value = computed
    }
    val wash by animateColorAsState(sampled.wash, MomeMotion.quickTween(280), label = "Synopsis background")
    val accent by animateColorAsState(sampled.accent, MomeMotion.quickTween(280), label = "Synopsis accent")
    val left by animateColorAsState(sampled.cornerLeft, MomeMotion.quickTween(360), label = "Corner left")
    val right by animateColorAsState(sampled.cornerRight, MomeMotion.quickTween(360), label = "Corner right")
    return SynopsisPalette(wash, accent, sampled.topShade, sampled.glare, left, right)
}

private fun synopsisColors(bitmap: Bitmap, lightMode: Boolean = false): SynopsisPalette {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val hsl = FloatArray(3)
    var red = 0f
    var green = 0f
    var blue = 0f
    var bottomCount = 0
    var topLight = 0f
    var topCount = 0
    var glareHits = 0
    var leftRed = 0f; var leftGreen = 0f; var leftBlue = 0f; var leftCount = 0
    var rightRed = 0f; var rightGreen = 0f; var rightBlue = 0f; var rightCount = 0
    val buckets = HashMap<Int, Int>()

    for (index in pixels.indices) {
        val pixel = pixels[index]
        if (android.graphics.Color.alpha(pixel) < 128) continue
        val x = index % width
        val y = index / width
        val r = ((pixel shr 16) and 0xFF) / 255f
        val g = ((pixel shr 8) and 0xFF) / 255f
        val b = (pixel and 0xFF) / 255f

        if (y >= height * 0.80f) {
            red += r; green += g; blue += b; bottomCount++
        }
        if (y < height * 0.16f) {
            val luma255 = (54 * ((pixel shr 16) and 0xFF) + 183 * ((pixel shr 8) and 0xFF) + 19 * (pixel and 0xFF)) shr 8
            if (luma255 >= 194) glareHits++
            topLight += Color(pixel).luminance()
            topCount++
        }
        if (x < width / 2 && y < height / 2) {
            leftRed += r; leftGreen += g; leftBlue += b; leftCount++
        } else if (x >= width / 2 && y < height / 2) {
            rightRed += r; rightGreen += g; rightBlue += b; rightCount++
        }
        val swatch = pixel and 0x00F0F0F0
        buckets[swatch] = (buckets[swatch] ?: 0) + 1
    }

    val bandSize = bottomCount.coerceAtLeast(1)
    val edge = Color(red / bandSize, green / bandSize, blue / bandSize)
    androidx.core.graphics.ColorUtils.colorToHSL(edge.toArgb(), hsl)
    val wash = if (lightMode) {
        Color.hsl(hsl[0], hsl[1].coerceAtMost(0.36f), hsl[2].coerceIn(0.91f, 0.96f))
    } else {
        // Deeper cinema obsidian floor so white typography stays effortlessly legible
        Color.hsl(hsl[0], hsl[1].coerceIn(0.08f, 0.45f), hsl[2].coerceIn(0.075f, 0.155f))
    }

    val key = buckets.maxByOrNull { (swatch, count) ->
        androidx.core.graphics.ColorUtils.colorToHSL(swatch or 0xFF000000.toInt(), hsl)
        val luminanceWeight = 1f - abs(hsl[2] - 0.54f)
        hsl[1] * sqrt(count.toFloat()) * luminanceWeight
    }?.key
    val defaultAccent = if (lightMode) Color(0xFF111216) else Color.White
    val accent = if (key == null) {
        defaultAccent
    } else {
        androidx.core.graphics.ColorUtils.colorToHSL(key or 0xFF000000.toInt(), hsl)
        if (hsl[1] < 0.17f) defaultAccent else if (lightMode) {
            Color.hsl(hsl[0], hsl[1].coerceAtLeast(0.55f), hsl[2].coerceIn(0.24f, 0.40f))
        } else {
            Color.hsl(hsl[0], hsl[1].coerceIn(0.35f, 0.85f), hsl[2].coerceIn(0.66f, 0.80f))
        }
    }

    val glareRatio = ((glareHits.toFloat() / topCount.coerceAtLeast(1)) - 0.28f) / 0.48f
    val glare = glareRatio.coerceIn(0f, 1f)
    val shade = (0.20f + 0.45f * (topLight / topCount.coerceAtLeast(1)) + 0.18f * glare).coerceIn(0.20f, 0.72f)
    val leftRaw = if (leftCount > 0) Color(leftRed / leftCount, leftGreen / leftCount, leftBlue / leftCount) else wash
    val rightRaw = if (rightCount > 0) Color(rightRed / rightCount, rightGreen / rightCount, rightBlue / rightCount) else accent

    return SynopsisPalette(
        wash = wash,
        accent = accent,
        topShade = shade,
        glare = glare,
        cornerLeft = boostGlowTone(leftRaw, accent, lightMode),
        cornerRight = boostGlowTone(rightRaw, accent, lightMode),
    )
}

private fun boostGlowTone(raw: Color, fallback: Color, lightMode: Boolean): Color {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(raw.toArgb(), hsl)
    if (hsl[1] < 0.12f) {
        androidx.core.graphics.ColorUtils.colorToHSL(fallback.toArgb(), hsl)
    }
    val l = if (lightMode) hsl[2].coerceIn(0.45f, 0.65f) else hsl[2].coerceIn(0.30f, 0.56f)
    return Color.hsl(hsl[0], hsl[1].coerceIn(0.25f, 0.75f), l)
}

@Composable
internal fun SynopsisGlassSurface(
    backdrop: GraphicsLayer?,
    origin: Offset,
    modifier: Modifier = Modifier,
    tintAlpha: Float = if (backdrop == null) 0.78f else 0.52f,
    content: @Composable () -> Unit,
) {
    val baseFill = MomeChromeTokens.DarkChromeTint.copy(alpha = tintAlpha)
    Box(
        modifier
            .clip(CircleShape)
            .chromeHairline(cornerRadiusDp = -1f, color = Color.White.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        if (backdrop != null) {
            BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = true)
        }
        Box(
            Modifier
                .matchParentSize()
                .background(baseFill)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.09f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.16f),
                        ),
                    ),
                )
                .frostGrainOverlay(),
        )
        content()
    }
}

@Composable
internal fun SynopsisTopFade(
    backdrop: GraphicsLayer?,
    origin: Offset,
    wash: Color,
    modifier: Modifier,
) {
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val fade = Brush.verticalGradient(*smoothstepColorStops(Color.Black, 0.52f, 1.0f, 1f, steps = 12, invert = true))
                onDrawWithContent {
                    drawContent()
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            },
    ) {
        if (backdrop != null) {
            BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = false)
        }
        Box(
            Modifier
                .matchParentSize()
                .background(wash.copy(alpha = if (backdrop == null) 0.94f else MomeChromeTokens.FrostTintAlpha))
                .frostGrainOverlay(),
        )
    }
}

private const val BackdropSampleDownscale = 3

@RequiresApi(31)
private fun buildBackdropSampleEffect(
    width: Int,
    height: Int,
    density: Float,
    lens: Boolean,
    shaderCache: Any?,
): RenderEffect? = runCatching {
    val k = BackdropSampleDownscale.toFloat()
    val sw = ((width + BackdropSampleDownscale - 1) / BackdropSampleDownscale).coerceAtLeast(1)
    val sh = ((height + BackdropSampleDownscale - 1) / BackdropSampleDownscale).coerceAtLeast(1)
    val radius = ((if (lens) 9f else 22f) * density / k).coerceAtLeast(1f)
    val blur = momeBlurEffect(radius)
    if (lens && Build.VERSION.SDK_INT >= 33 && shaderCache != null && sw > 1 && sh > 1) {
        setMomeAgslUniform(shaderCache, "extent", sw.toFloat(), sh.toFloat())
        setMomeAgslUniform(shaderCache, "strength", (3.2f * density) / k)
        val refract = momeAgslEffect(shaderCache, "content")
        return@runCatching momeChainEffect(refract, blur).asComposeRenderEffect()
    }
    blur.asComposeRenderEffect()
}.getOrNull()

private val sharedSynopsisLensShader: Any? by lazy {
    if (Build.VERSION.SDK_INT >= 33) createMomeAgsl(synopsisLensShader) else null
}

@Composable
internal fun BackdropSample(layer: GraphicsLayer, origin: Offset, modifier: Modifier, lens: Boolean = true) {
    var position by remember { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val effect = remember(bounds, density, lens) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || bounds.width <= 0 || bounds.height <= 0) null
        else buildBackdropSampleEffect(bounds.width, bounds.height, density, lens, sharedSynopsisLensShader)
    }
    Box(
        modifier
            .clipToBounds()
            .onGloballyPositioned { coords ->
                val p = coords.positionInRoot()
                if (abs(p.x - position.x) >= 0.5f || abs(p.y - position.y) >= 0.5f) {
                    position = p
                }
            }
            .onSizeChanged { bounds = it },
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val w = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
                    val h = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
                    val sw = ((w + BackdropSampleDownscale - 1) / BackdropSampleDownscale).coerceAtLeast(1)
                    val sh = ((h + BackdropSampleDownscale - 1) / BackdropSampleDownscale).coerceAtLeast(1)
                    val small = measurable.measure(Constraints.fixed(sw, sh))
                    layout(w, h) {
                        small.placeWithLayer(0, 0) {
                            scaleX = BackdropSampleDownscale.toFloat()
                            scaleY = BackdropSampleDownscale.toFloat()
                            transformOrigin = TransformOrigin(0f, 0f)
                            clip = true
                        }
                    }
                }
                .graphicsLayer { renderEffect = effect },
        ) {
            if (layer.size.width > 0 && layer.size.height > 0) {
                val invScale = 1f / BackdropSampleDownscale.toFloat()
                val offset = position - origin
                scale(invScale, invScale, pivot = Offset.Zero) {
                    translate(-offset.x, -offset.y) { drawLayer(layer) }
                }
            }
        }
    }
}

private const val synopsisLensShader = """
    uniform shader content;
    uniform float2 extent;
    uniform float strength;

    half4 main(float2 p) {
        float r = min(extent.x, extent.y) * 0.5;
        float2 centered = p - extent * 0.5;
        float halfStraight = max(0.0, extent.x * 0.5 - r);
        float nearest = clamp(centered.x, -halfStraight, halfStraight);
        float2 radial = float2(centered.x - nearest, centered.y);
        float radialDist = length(radial);
        float rim = smoothstep(r * 0.50, r, radialDist);
        float2 shift = radial / max(radialDist, 0.01) * strength * rim * rim;
        float2 lo = float2(0.0);
        float2 hi = extent - float2(1.0);
        half4 mid = content.eval(clamp(p - shift, lo, hi));
        half4 red = content.eval(clamp(p - shift * 1.22, lo, hi));
        half4 blue = content.eval(clamp(p - shift * 0.78, lo, hi));
        return half4(red.r, mid.g, blue.b, mid.a);
    }
"""
