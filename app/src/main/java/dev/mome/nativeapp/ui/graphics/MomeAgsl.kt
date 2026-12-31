package dev.mome.nativeapp.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Random
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------
// API-isolated RuntimeShader plumbing: kept typed as Any? so Android 7-12
// never resolves android.graphics.RuntimeShader at class load time.
// ---------------------------------------------------------------------------

@RequiresApi(33)
internal fun createMomeAgsl(source: String): Any? = runCatching {
    android.graphics.RuntimeShader(source)
}.getOrNull()

@RequiresApi(33)
internal fun setMomeAgslUniform(shader: Any?, name: String, v1: Float) {
    (shader as? android.graphics.RuntimeShader)?.setFloatUniform(name, v1)
}

@RequiresApi(33)
internal fun setMomeAgslUniform(shader: Any?, name: String, v1: Float, v2: Float) {
    (shader as? android.graphics.RuntimeShader)?.setFloatUniform(name, v1, v2)
}

@RequiresApi(33)
internal fun setMomeAgslUniform(shader: Any?, name: String, v1: Float, v2: Float, v3: Float) {
    (shader as? android.graphics.RuntimeShader)?.setFloatUniform(name, v1, v2, v3)
}

@RequiresApi(33)
internal fun setMomeAgslUniform(shader: Any?, name: String, v1: Float, v2: Float, v3: Float, v4: Float) {
    (shader as? android.graphics.RuntimeShader)?.setFloatUniform(name, v1, v2, v3, v4)
}

@RequiresApi(33)
internal fun setMomeAgslColorUniform(shader: Any?, name: String, colorInt: Int) {
    (shader as? android.graphics.RuntimeShader)?.setColorUniform(name, colorInt)
}

@RequiresApi(33)
internal fun setMomeAgslUniformArray(shader: Any?, name: String, values: FloatArray) {
    (shader as? android.graphics.RuntimeShader)?.setFloatUniform(name, values)
}

@RequiresApi(33)
internal fun asMomePaintShader(shader: Any): Shader = shader as android.graphics.RuntimeShader

@RequiresApi(33)
internal fun momeAgslEffect(shader: Any, inputName: String): android.graphics.RenderEffect =
    android.graphics.RenderEffect.createRuntimeShaderEffect(shader as android.graphics.RuntimeShader, inputName)

@RequiresApi(31)
internal fun momeBlurEffect(radius: Float): android.graphics.RenderEffect =
    android.graphics.RenderEffect.createBlurEffect(radius.coerceAtLeast(0.5f), radius.coerceAtLeast(0.5f), Shader.TileMode.CLAMP)

@RequiresApi(31)
internal fun momeChainEffect(outer: android.graphics.RenderEffect, inner: android.graphics.RenderEffect): android.graphics.RenderEffect =
    android.graphics.RenderEffect.createChainEffect(outer, inner)

private val cachedComposeBlurs = java.util.concurrent.ConcurrentHashMap<Int, RenderEffect>()

internal fun momeCachedBlurEffect(radius: Float, tileMode: Shader.TileMode = Shader.TileMode.CLAMP): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || radius <= 0.5f) return null
    val capped = if (Build.VERSION.SDK_INT <= 34) radius.coerceAtMost(54f) else radius
    val quant = when {
        capped <= 16f -> 0.5f
        capped <= 32f -> 1f
        else -> 2f
    }
    val step = (capped / quant).roundToInt().coerceAtLeast(1)
    val key = step * 100 + (quant * 10).toInt() + tileMode.ordinal
    return cachedComposeBlurs.getOrPut(key) {
        val r = step * quant
        momePlatformCachedBlur(r, tileMode).asComposeRenderEffect()
    }
}

@RequiresApi(31)
private fun momePlatformCachedBlur(radius: Float, tileMode: Shader.TileMode): android.graphics.RenderEffect =
    android.graphics.RenderEffect.createBlurEffect(radius, radius, tileMode)

// ---------------------------------------------------------------------------
// Frosted Chrome Constants & Anti-Banding Seeded Grain
// ---------------------------------------------------------------------------

internal object MomeChromeTokens {
    val DarkChromeTint = Color(0xFF131313)
    const val FrostTintAlpha = 0.78f
    const val ChromeOutlineWidthPx = 2f
    val DarkOutlineColor = Color.White.copy(alpha = 0.055f)
    val LightOutlineColor = Color.Black.copy(alpha = 0.075f)
    const val FrostGrainAlpha = 0.035f
    private const val GrainTileSize = 64

    val GrainBrush: ShaderBrush by lazy {
        val random = Random(0x6A55)
        val pixels = IntArray(GrainTileSize * GrainTileSize) {
            val alpha = random.nextInt(256) shl 24
            if (random.nextBoolean()) alpha or 0xFFFFFF else alpha
        }
        val tile = Bitmap.createBitmap(pixels, GrainTileSize, GrainTileSize, Bitmap.Config.ARGB_8888)
        ShaderBrush(ImageShader(tile.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
}

internal fun Modifier.frostGrainOverlay(alpha: Float = MomeChromeTokens.FrostGrainAlpha): Modifier =
    drawWithContent {
        drawContent()
        if (!isMomeLightMode && alpha > 0f) {
            drawRect(brush = MomeChromeTokens.GrainBrush, alpha = alpha)
        }
    }

/**
 * Draws a crisp 2px physical hairline inset by 1px inside bounds so rounded clipping
 * never shaves off half the rim, preventing thick 1dp-2dp AI glass borders.
 */
internal fun Modifier.chromeHairline(
    cornerRadiusDp: Float = -1f,
    color: Color? = null,
    alpha: Float = 1f,
): Modifier = drawWithContent {
    drawContent()
    val strokeColor = color ?: if (isMomeLightMode) MomeChromeTokens.LightOutlineColor else MomeChromeTokens.DarkOutlineColor
    if (alpha <= 0.01f || strokeColor.alpha <= 0.004f) return@drawWithContent
    val wPx = MomeChromeTokens.ChromeOutlineWidthPx
    val inset = wPx / 2f
    val innerW = (size.width - wPx).coerceAtLeast(1f)
    val innerH = (size.height - wPx).coerceAtLeast(1f)
    val radiusPx = if (cornerRadiusDp < 0f) innerH / 2f else (cornerRadiusDp * density - inset).coerceAtLeast(0f)
    drawRoundRect(
        color = strokeColor,
        topLeft = Offset(inset, inset),
        size = Size(innerW, innerH),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        alpha = alpha,
        style = Stroke(width = wPx),
    )
}

// ---------------------------------------------------------------------------
// Multi-stop Smoothstep Gradient Generators (Zero Horizontal Gradient Creases)
// ---------------------------------------------------------------------------

internal fun smoothstepColorStops(
    color: Color,
    startFrac: Float,
    fullFrac: Float,
    peakAlpha: Float,
    steps: Int = 12,
    invert: Boolean = false,
): Array<Pair<Float, Color>> {
    val result = ArrayList<Pair<Float, Color>>(steps + 3)
    if (!invert) {
        if (startFrac > 0f) result.add(0f to Color.Transparent)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val eased = t * t * (3f - 2f * t)
            result.add((startFrac + (fullFrac - startFrac) * t).coerceIn(0f, 1f) to color.copy(alpha = peakAlpha * eased))
        }
        if (fullFrac < 1f) result.add(1f to color.copy(alpha = peakAlpha))
    } else {
        if (startFrac > 0f) result.add(0f to color.copy(alpha = peakAlpha))
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val eased = 1f - t * t * (3f - 2f * t)
            result.add((startFrac + (fullFrac - startFrac) * t).coerceIn(0f, 1f) to color.copy(alpha = peakAlpha * eased))
        }
        if (fullFrac < 1f) result.add(1f to Color.Transparent)
    }
    return result.toTypedArray()
}

// ---------------------------------------------------------------------------
// Quadratic Progressive Variable Blur (AGSL on API 33+, Smooth Fallback API 31+)
// ---------------------------------------------------------------------------

private val sharedVariableBlurHorizShader: Any? by lazy {
    if (Build.VERSION.SDK_INT >= 33) createMomeAgsl(VARIABLE_BLUR_AGSL) else null
}

private val sharedVariableBlurVertShader: Any? by lazy {
    if (Build.VERSION.SDK_INT >= 33) createMomeAgsl(VARIABLE_BLUR_AGSL) else null
}

private const val TapsPerSide = 5

private fun tapWeight(i: Int): Float = exp(-0.145f * i * i)

private fun variableTapLoop(): String {
    val sb = StringBuilder()
    for (i in 1..TapsPerSide) {
        val w = java.lang.String.format(java.util.Locale.US, "%.6f", tapWeight(i))
        sb.append("q1 = p + stepVec * $i.0; q2 = p - stepVec * $i.0; ")
        sb.append("in1 = inside(q1, edge) * $w; in2 = inside(q2, edge) * $w; ")
        sb.append("sum += float4(content.eval(q1)) * in1 + float4(content.eval(q2)) * in2; ")
        sb.append("total += in1 + in2;\n")
    }
    return sb.toString()
}

private val VARIABLE_BLUR_AGSL = """
uniform shader content;
uniform float2 dir;
uniform float2 size;
uniform float maxRadius;
uniform float growDown;
uniform float startFrac;
uniform float ramp;

float inside(float2 q, float2 edge) {
    float2 a = clamp(q * edge, 0.0, 1.0) * clamp((size - q) * edge, 0.0, 1.0);
    return a.x * a.y;
}

half4 main(float2 p) {
    float u = growDown > 0.5 ? (p.y / max(size.y, 1.0)) : (1.0 - p.y / max(size.y, 1.0));
    float s = clamp(startFrac, 0.0, 0.92);
    float t = clamp((u - s) / max(ramp, 0.01), 0.0, 1.0);
    float radius = maxRadius * t * t;
    if (radius < 0.35) return content.eval(p);
    float stepPx = max(radius * 0.34, 0.5);
    float2 stepVec = dir * stepPx;
    float2 edge = float2(1.0) / max(stepVec, float2(1.0));
    float4 sum = float4(content.eval(p));
    float total = 1.0;
    float2 q1; float2 q2; float in1; float in2;
    ${variableTapLoop()}
    return half4(sum / max(total, 0.001));
}
"""

private val cachedProgressiveBlurs = LruCache<String, RenderEffect>(24)

@RequiresApi(33)
internal fun buildProgressiveBlurEffect(
    width: Float,
    height: Float,
    maxRadius: Float,
    growDown: Boolean,
    ramp: Float,
    startFrac: Float = 0f,
): RenderEffect? = runCatching {
    if (width < 2f || height < 2f || maxRadius < 0.5f) return@runCatching null
    val clampedRadius = maxRadius.coerceAtMost(40f)
    val clampedStart = startFrac.coerceIn(0f, 0.92f)
    val clampedRamp = ramp.coerceIn(0.05f, 1f)
    val qw = ((width / 8f).roundToInt() * 8).coerceAtLeast(8)
    val qh = ((height / 8f).roundToInt() * 8).coerceAtLeast(8)
    val cacheKey = "$qw:$qh:${clampedRadius.roundToInt()}:${if (growDown) 1 else 0}:${(clampedStart * 100f).roundToInt()}:${(clampedRamp * 100f).roundToInt()}"
    cachedProgressiveBlurs.get(cacheKey)?.let { return@runCatching it }

    val shaderH = sharedVariableBlurHorizShader ?: return@runCatching null
    val shaderV = sharedVariableBlurVertShader ?: return@runCatching null
    val grow = if (growDown) 1f else 0f
    setMomeAgslUniform(shaderH, "size", width, height)
    setMomeAgslUniform(shaderH, "maxRadius", clampedRadius)
    setMomeAgslUniform(shaderH, "growDown", grow)
    setMomeAgslUniform(shaderH, "startFrac", clampedStart)
    setMomeAgslUniform(shaderH, "ramp", clampedRamp)
    setMomeAgslUniform(shaderH, "dir", 1f, 0f)
    val horiz = momeAgslEffect(shaderH, "content")

    setMomeAgslUniform(shaderV, "size", width, height)
    setMomeAgslUniform(shaderV, "maxRadius", clampedRadius)
    setMomeAgslUniform(shaderV, "growDown", grow)
    setMomeAgslUniform(shaderV, "startFrac", clampedStart)
    setMomeAgslUniform(shaderV, "ramp", clampedRamp)
    setMomeAgslUniform(shaderV, "dir", 0f, 1f)
    val vert = momeAgslEffect(shaderV, "content")
    momeChainEffect(vert, horiz).asComposeRenderEffect().also { cachedProgressiveBlurs.put(cacheKey, it) }
}.getOrNull()

/**
 * Applies a Mochy-style quadratic progressive blur starting at [startFrac] (leaving [0..startFrac]
 * razor sharp) and growing smoothly over [ramp] (0..1) on API 33+.
 */
internal fun Modifier.progressiveVerticalBlur(
    maxRadiusDp: Float,
    growDown: Boolean = true,
    ramp: Float = 0.85f,
    startFrac: Float = 0f,
): Modifier = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) this else this.graphicsLayer {
    val maxPx = (maxRadiusDp * density).coerceAtLeast(0f)
    val q = (maxPx / 2f).roundToInt() * 2f
    renderEffect = if (q >= 1f) buildProgressiveBlurEffect(size.width, size.height, q, growDown, ramp, startFrac) else null
}

// ---------------------------------------------------------------------------
// Held Thumb Liquid Glass Refraction Lens (Off-main-thread compile + Lazy Layer)
// ---------------------------------------------------------------------------

internal data class MomeLens(
    val box: Rect,
    val amount: Float,
    val bend: Float = 0.16f,
    val ends: Float = 0.20f,
    val shade: Float = 0.14f,
    val body: Float = 0.08f,
)

private val sharedMomeLens: Lazy<Any?> = lazy {
    if (Build.VERSION.SDK_INT >= 33) createMomeAgsl(MOME_LENS_AGSL) else null
}

internal fun Modifier.momeHeldLens(at: DrawScope.() -> MomeLens?): Modifier =
    if (Build.VERSION.SDK_INT >= 33) this then MomeLensElement(at) else this

private data class MomeLensElement(val at: DrawScope.() -> MomeLens?) : ModifierNodeElement<MomeLensNode>() {
    override fun create() = MomeLensNode(at)
    override fun update(node: MomeLensNode) {
        node.at = at
    }
}

private class MomeLensNode(var at: DrawScope.() -> MomeLens?) : Modifier.Node(), DrawModifierNode {
    private var layer: GraphicsLayer? = null

    override fun onAttach() {
        if (Build.VERSION.SDK_INT >= 33 && !sharedMomeLens.isInitialized()) {
            coroutineScope.launch(Dispatchers.Default) { sharedMomeLens.value }
        }
    }

    override fun onDetach() {
        layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        layer = null
    }

    override fun ContentDrawScope.draw() {
        val lens = at()
        val effect = if (lens == null || lens.amount < 0.01f || Build.VERSION.SDK_INT < 33 || size.width < 2f || size.height < 2f) {
            null
        } else {
            buildMomeLensEffect(lens, ceil(12.dp.toPx()), 1.dp.toPx(), 7.dp.toPx())
        }
        if (effect == null) {
            drawContent()
            return
        }
        val room = ceil(12.dp.toPx())
        val held = layer ?: requireGraphicsContext().createGraphicsLayer().also { layer = it }
        held.record(size = IntSize(ceil(size.width + room * 2f).toInt(), ceil(size.height + room * 2f).toInt())) {
            translate(room, room) { this@draw.drawContent() }
        }
        held.topLeft = IntOffset(-room.roundToInt(), -room.roundToInt())
        held.renderEffect = effect
        drawLayer(held)
    }
}

@RequiresApi(33)
private fun buildMomeLensEffect(lens: MomeLens, room: Float, line: Float, soft: Float): RenderEffect? = runCatching {
    val shader = sharedMomeLens.value ?: return@runCatching null
    setMomeAgslUniform(shader, "box", lens.box.left + room, lens.box.top + room, lens.box.right + room, lens.box.bottom + room)
    setMomeAgslUniform(shader, "bend", lens.ends * lens.box.height * lens.amount, lens.bend * lens.box.height * lens.amount)
    setMomeAgslUniform(shader, "amount", lens.amount.coerceAtMost(1f))
    setMomeAgslUniform(shader, "shade", lens.shade)
    setMomeAgslUniform(shader, "body", lens.body)
    setMomeAgslUniform(shader, "line", line)
    setMomeAgslUniform(shader, "soft", soft.coerceAtLeast(1f))
    momeAgslEffect(shader, "content").asComposeRenderEffect()
}.getOrNull()

private const val MOME_LENS_AGSL = """
uniform shader content;
uniform float4 box;
uniform float2 bend;
uniform float amount;
uniform float shade;
uniform float body;
uniform float line;
uniform float soft;

half4 main(float2 p) {
    float2 middle = (box.xy + box.zw) * 0.5;
    float2 reach = (box.zw - box.xy) * 0.5;
    float pillRadius = reach.y;
    float2 from = p - middle;
    float2 out2 = max(abs(from) - reach + pillRadius, float2(0.0));
    float far = length(out2);
    float edge = far - pillRadius;
    half4 plain = content.eval(p);
    float fall = clamp(1.0 - max(edge, 0.0) / max(soft, 1.0), 0.0, 1.0);
    float dark = 0.18 * amount * fall * fall;
    half4 outside = half4(plain.rgb * half(1.0 - dark), plain.a + half(dark) * (half(1.0) - plain.a));
    if (edge > 1.0) return outside;

    float2 edgeNormal = far > 0.001 ? out2 / far * sign(from) : float2(0.0);
    float u = clamp(far / max(pillRadius, 1.0), 0.0, 1.0);
    float2 pull = edgeNormal * bend * (1.0 - sqrt(max(1.0 - u * u, 0.0)));
    float split = 0.095 * abs(edgeNormal.x);
    half4 seen = content.eval(p + pull);
    half4 red = (content.eval(p + pull * (1.0 + split)) + content.eval(p + pull * (1.0 + split * 2.0)) + seen) / half(3.0);
    half4 blue = (content.eval(p + pull * (1.0 - split)) + content.eval(p + pull * (1.0 - split * 2.0)) + seen) / half(3.0);
    half4 glass = half4(red.r, seen.g, blue.b, max(seen.a, max(red.r, max(seen.g, blue.b))));

    float down = clamp((p.y - box.y) / max(box.w - box.y, 1.0), 0.0, 1.0);
    float dim = shade * amount * max(1.0 - smoothstep(0.2, 0.55, down), abs(edgeNormal.x) * u * u);
    glass.rgb *= half(1.0 - dim);
    half veil = half(body * amount) * (half(1.0) - glass.a);
    glass = half4(glass.rgb + half3(veil), glass.a + veil);

    half4 back = content.eval(p - edgeNormal * pillRadius * 0.36);
    float flat2 = edgeNormal.y * edgeNormal.y * (1.0 - smoothstep(0.25, 1.0, abs(from.x) / max(reach.x, 1.0)));
    half grey = dot(back.rgb, half3(0.3, 0.55, 0.15));
    half3 rim = mix(back.rgb, half3(grey), half(0.72 * flat2)) * half(0.78 + 0.9 * flat2) + half3(half(0.08 * edgeNormal.y * edgeNormal.y));
    half on = half((1.0 - smoothstep(line * 0.4, line * 1.3, -edge)) * amount);
    glass = half4(mix(glass.rgb, min(rim, half3(1.0)), on), mix(glass.a, half(1.0), on));

    half cover = half(clamp(0.5 - edge, 0.0, 1.0));
    return mix(outside, glass, cover);
}
"""

// ---------------------------------------------------------------------------
// Ambient Cover Grid Backdrop (100s harmonic loop, 1/4 res, 30Hz paced)
// ---------------------------------------------------------------------------

private val sharedAmbientBackdropShader: Any? by lazy {
    if (Build.VERSION.SDK_INT >= 33) createMomeAgsl(AMBIENT_BACKDROP_AGSL) else null
}

private const val AmbientLoopSeconds = 100f
private const val AmbientDownscale = 4
private const val AmbientStepsPerSecond = 30f

private const val AMBIENT_BACKDROP_AGSL = """
uniform float2 resolution;
uniform float time;
uniform float4 grid[16];

const float TAU = 6.2831853;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(resolution, float2(1.0));
    float t = time * TAU / 100.0;
    float2 c = uv - 0.5;
    c.x *= resolution.x / max(resolution.y, 1.0);
    float a = 0.28 * sin(t) + 0.10 * sin(t * 3.0 + 1.1);
    float s = 1.0 + 0.06 * sin(t * 2.0 + 0.6);
    c = float2(c.x * cos(a) - c.y * sin(a), c.x * sin(a) + c.y * cos(a)) / s;
    c += 0.055 * float2(sin(c.y * 4.5 + t * 2.0), cos(c.x * 4.0 - t * 3.0));
    c += 0.03 * float2(sin((c.x + c.y) * 7.0 - t * 4.0), cos((c.x - c.y) * 6.0 + t * 5.0));
    float2 g = clamp((c + 0.5) * 4.0 - 0.5, -0.7, 3.7);
    float3 col = float3(0.0);
    float sum = 0.0001;
    for (int i = 0; i < 16; i++) {
        float fi = float(i);
        float row = floor(fi / 4.0);
        float2 d = g - float2(fi - row * 4.0, row);
        float w = exp(-dot(d, d) * 1.25);
        col += grid[i].rgb * w;
        sum += w;
    }
    col /= sum;
    col *= 1.0 - 0.24 * smoothstep(0.5, 1.0, uv.y);
    float grain = fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453);
    col += (grain - 0.5) / 255.0;
    return half4(half3(col), 1.0);
}
"""

internal fun buildGrid16FromColors(wash: Color, accent: Color): FloatArray {
    val grid = FloatArray(16 * 4)
    val mid = Color(
        red = (wash.red * 0.72f + accent.red * 0.28f).coerceIn(0f, 1f),
        green = (wash.green * 0.72f + accent.green * 0.28f).coerceIn(0f, 1f),
        blue = (wash.blue * 0.72f + accent.blue * 0.28f).coerceIn(0f, 1f),
    )
    val deep = Color(
        red = (wash.red * 0.52f).coerceIn(0f, 1f),
        green = (wash.green * 0.52f).coerceIn(0f, 1f),
        blue = (wash.blue * 0.52f).coerceIn(0f, 1f),
    )
    for (idx in 0 until 16) {
        val c = when (idx) {
            1, 4, 6, 9 -> mid
            2, 5, 11 -> accent.copy(red = (accent.red * 0.58f), green = (accent.green * 0.58f), blue = (accent.blue * 0.58f))
            12, 13, 14, 15 -> deep
            else -> wash
        }
        grid[idx * 4] = c.red
        grid[idx * 4 + 1] = c.green
        grid[idx * 4 + 2] = c.blue
        grid[idx * 4 + 3] = 1f
    }
    return grid
}

@Composable
internal fun MomeAmbientBackdrop(
    wash: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    animateClock: Boolean = true,
) {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animateClock) {
        if (!animateClock) return@LaunchedEffect
        val startNanos = withFrameNanos { it }
        while (isActive) {
            withFrameNanos { now ->
                time.floatValue = (((now - startNanos) / 1_000_000L) % (AmbientLoopSeconds * 1000f).toLong()) / 1000f
            }
            kotlinx.coroutines.delay(30L)
        }
    }
    val step by remember { derivedStateOf { floor(time.floatValue * AmbientStepsPerSecond) } }
    val shader = sharedAmbientBackdropShader
    val smoothWash by animateColorAsState(wash, MomeMotion.quickTween(650), label = "ambWash")
    val smoothAccent by animateColorAsState(accent, MomeMotion.quickTween(650), label = "ambAccent")

    Spacer(
        modifier = modifier
            .layout { measurable, constraints ->
                val w = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
                val h = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
                val small = measurable.measure(
                    Constraints.fixed(
                        ((w + AmbientDownscale - 1) / AmbientDownscale).coerceAtLeast(1),
                        ((h + AmbientDownscale - 1) / AmbientDownscale).coerceAtLeast(1),
                    ),
                )
                layout(w, h) {
                    small.placeWithLayer(0, 0) {
                        scaleX = AmbientDownscale.toFloat()
                        scaleY = AmbientDownscale.toFloat()
                        transformOrigin = TransformOrigin(0f, 0f)
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                }
            }
            .then(
                if (shader != null && Build.VERSION.SDK_INT >= 33) {
                    Modifier.drawWithCache {
                        val brush = ShaderBrush(asMomePaintShader(shader))
                        onDrawBehind {
                            val grid = buildGrid16FromColors(smoothWash, smoothAccent)
                            setMomeAgslUniform(shader, "resolution", size.width, size.height)
                            setMomeAgslUniform(shader, "time", step / AmbientStepsPerSecond)
                            setMomeAgslUniformArray(shader, "grid", grid)
                            drawRect(brush)
                        }
                    }
                } else {
                    Modifier.drawWithCache {
                        val radius = size.maxDimension * 0.6f
                        val orb = Brush.radialGradient(
                            colors = listOf(smoothAccent.copy(alpha = 0.28f), smoothWash),
                            center = Offset(size.width * 0.22f, size.height * 0.28f),
                            radius = radius.coerceAtLeast(1f),
                        )
                        onDrawBehind {
                            drawRect(smoothWash)
                            drawRect(orb)
                        }
                    }
                },
            ),
    )
}

// ---------------------------------------------------------------------------
// Dual-Corner Dithered Top Ambient Glow (Mochy HomeTopGlow architecture)
// ---------------------------------------------------------------------------

private const val GlowStopCount = 12
private val GlowPositions = FloatArray(GlowStopCount + 1) { it / GlowStopCount.toFloat() }

@Composable
internal fun MomeHomeTopGlow(
    leftColor: Color,
    rightColor: Color,
    visibility: () -> Float,
    modifier: Modifier = Modifier,
) {
    val left by animateColorAsState(leftColor, MomeMotion.quickTween(650), label = "topGlowL")
    val right by animateColorAsState(rightColor, MomeMotion.quickTween(650), label = "topGlowR")
    val leftPaint = remember { Paint().apply { isDither = true } }
    val rightPaint = remember { Paint().apply { isDither = true } }
    val currentVis by rememberUpdatedState(visibility)

    Spacer(
        modifier = modifier
            .graphicsLayer {
                alpha = currentVis().coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f || (left.alpha <= 0.005f && right.alpha <= 0.005f)) {
                    return@drawWithCache onDrawBehind {}
                }
                leftPaint.shader = buildCornerGlowShader(left, w * 0.08f, w, h)
                rightPaint.shader = buildCornerGlowShader(right, w * 0.92f, w, h)
                onDrawBehind {
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRect(0f, 0f, w, h, leftPaint)
                        canvas.nativeCanvas.drawRect(0f, 0f, w, h, rightPaint)
                    }
                }
            },
    )
}

private fun buildCornerGlowShader(color: Color, centerX: Float, width: Float, height: Float): Shader {
    val rgb = color.copy(alpha = 1f).toArgb()
    val peak = 0.55f
    val stops = IntArray(GlowStopCount + 1) { i ->
        val rem = 1f - GlowPositions[i]
        val falloff = rem * rem * (3f - 2f * rem)
        ColorUtils.setAlphaComponent(rgb, (color.alpha * peak * falloff * 255f).roundToInt().coerceIn(0, 255))
    }
    return RadialGradient(centerX, 0f, height.coerceAtLeast(1f), stops, GlowPositions, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply { setScale((width * 0.95f) / height.coerceAtLeast(1f), 1f, centerX, 0f) })
    }
}
