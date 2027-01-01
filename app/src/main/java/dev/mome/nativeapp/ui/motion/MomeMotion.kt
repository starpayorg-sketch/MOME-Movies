package dev.mome.nativeapp.ui.screens

import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * Semantic motion groups calibrated from Mochy's spring architecture:
 * - [bounces] is false where overshoot would clip negatively or peek dismissed sheets back up.
 */
internal enum class MomeMotionGroup(
    val seconds: Float,
    val bounce: Float = 0f,
    val bounces: Boolean = true,
) {
    SHEETS(seconds = 0.42f, bounce = 0.05f, bounces = true),
    PLAYER(seconds = 0.46f, bounce = 0f, bounces = false),
    PAGES(seconds = 0.40f, bounce = 0.05f, bounces = true),
    BARS(seconds = 0.38f, bounce = 0.05f, bounces = true),
    TABS(seconds = 0.38f, bounce = 0.08f, bounces = true),
    TAPS(seconds = 0.30f, bounce = 0.10f, bounces = true),
    FADES(seconds = 0.32f, bounce = 0f, bounces = false),
    ;

    private val omega: Float get() = (2.0 * PI / seconds).toFloat()
    val stiffness: Float get() = omega * omega
    val dampingRatio: Float get() = if (bounces) (1f - bounce).coerceIn(0.45f, 1f) else 1f
}

/**
 * Shared spring and tween specifications across screens so cards, chrome, and sheets
 * move with one coherent physical weight.
 */
internal object MomeMotion {
    val Sheet: FiniteAnimationSpec<Float> = spec(MomeMotionGroup.SHEETS, threshold = 0.0005f)
    val SheetAway: FiniteAnimationSpec<Float> = spec(MomeMotionGroup.SHEETS, threshold = 0.0005f, steady = true)
    val SheetSize: FiniteAnimationSpec<IntSize> = spec(MomeMotionGroup.SHEETS, threshold = null, steady = true)
    val PlayerSheet: FiniteAnimationSpec<Float> = spec(MomeMotionGroup.PLAYER, threshold = 0.0005f, steady = true)
    val PlayerDp: FiniteAnimationSpec<Dp> = spec(MomeMotionGroup.PLAYER, threshold = 0.05.dp, steady = true)
    val NavSlide: FiniteAnimationSpec<IntOffset> = spec(MomeMotionGroup.PAGES, threshold = null)
    val NavFade: FiniteAnimationSpec<Float> = tween(
        durationMillis = (MomeMotionGroup.PAGES.seconds * 0.9f * 1000f).roundToInt(),
        easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
    )
    val Header: FiniteAnimationSpec<Float> = spec(MomeMotionGroup.BARS, threshold = 0.001f)
    val Morph: FiniteAnimationSpec<Float> = spec(MomeMotionGroup.TABS, threshold = 0.0005f)
    val Snappy: FiniteAnimationSpec<Float> = spec(MomeMotionGroup.TAPS, threshold = 0.001f)
    val PressTilt: FiniteAnimationSpec<Float> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f)
    val FastOutCubic: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val OvershootPop: Easing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
    val TravelArc: Easing = CubicBezierEasing(0.30f, 1.22f, 0.50f, 1f)

    fun <T> spec(
        group: MomeMotionGroup,
        threshold: T? = null,
        steady: Boolean = false,
        lengthScale: Float = 1f,
    ): FiniteAnimationSpec<T> {
        val damping = if (steady || !group.bounces) 1f else group.dampingRatio
        val stiffness = group.stiffness / (lengthScale * lengthScale)
        return spring(dampingRatio = damping, stiffness = stiffness, visibilityThreshold = threshold)
    }

    fun <T> quickTween(durationMs: Int = 260, easing: Easing = FastOutCubic): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMs, easing = easing)
}

@Immutable
internal data class MomeMotionTokens(
    val idleScale: Float = 1f,
    val pressedScale: Float = 0.97f,
    val cardMaxTiltDeg: Float = 6.5f,
) {
    companion object {
        val Default = MomeMotionTokens()
    }
}

internal fun smoothstepF(edge0: Float, edge1: Float, x: Float): Float {
    val span = (edge1 - edge0).coerceAtLeast(1e-5f)
    val t = ((x - edge0) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Immutable
internal data class PosterLaunchOrigin(
    val id: Long,
    val artwork: String,
    val rootRect: Rect,
    val cornerRadiusDp: Float = 14f,
    val timestampMs: Long = SystemClock.uptimeMillis(),
)

/**
 * Coordinates card-to-hero shared element unfurl transitions across navigation steps.
 */
internal object MomePosterLaunchRegistry {
    @Volatile
    private var nextId: Long = 1L

    @Volatile
    private var pending: PosterLaunchOrigin? = null

    fun record(rect: Rect?, cornerRadiusDp: Float = 14f, artwork: String = "") {
        if (rect == null || rect.width < 8f || rect.height < 8f) return
        pending = PosterLaunchOrigin(
            id = nextId++,
            artwork = artwork,
            rootRect = rect,
            cornerRadiusDp = cornerRadiusDp,
            timestampMs = SystemClock.uptimeMillis(),
        )
    }

    fun hasFresh(maxAgeMs: Long = 1_000L): Boolean {
        val item = pending ?: return false
        return (SystemClock.uptimeMillis() - item.timestampMs) <= maxAgeMs
    }

    fun consumeFresh(maxAgeMs: Long = 1_000L): PosterLaunchOrigin? {
        val item = pending ?: return null
        pending = null
        return item.takeIf { (SystemClock.uptimeMillis() - it.timestampMs) <= maxAgeMs }
    }
}

@Immutable
internal data class PlayPortalSnapshot(
    val id: Long,
    val title: String,
    val artwork: String,
    val stickerUrl: String?,
    val stickerRect: Rect?,
    val playOrigin: Offset,
    val accentColor: Color,
    val timestampMs: Long = SystemClock.uptimeMillis(),
)

/**
 * Coordinates hero wordmark/sticker handoff from Movie Page portal ignition into the loading overlay.
 */
internal object MomePlayPortalRegistry {
    @Volatile
    private var nextId: Long = 1L

    @Volatile
    private var pending: PlayPortalSnapshot? = null

    fun record(
        title: String,
        artwork: String,
        stickerUrl: String?,
        stickerRect: Rect?,
        playOrigin: Offset,
        accentColor: Color,
    ): PlayPortalSnapshot {
        val snap = PlayPortalSnapshot(
            id = nextId++,
            title = title,
            artwork = artwork,
            stickerUrl = stickerUrl,
            stickerRect = stickerRect?.takeIf { it.width > 4f && it.height > 4f },
            playOrigin = playOrigin,
            accentColor = accentColor,
            timestampMs = SystemClock.uptimeMillis(),
        )
        pending = snap
        return snap
    }

    fun hasFresh(maxAgeMs: Long = 1_600L): Boolean {
        val item = pending ?: return false
        return (SystemClock.uptimeMillis() - item.timestampMs) <= maxAgeMs
    }

    fun peekFresh(maxAgeMs: Long = 1_600L): PlayPortalSnapshot? {
        val item = pending ?: return null
        return item.takeIf { (SystemClock.uptimeMillis() - it.timestampMs) <= maxAgeMs }
    }

    fun consumeFresh(maxAgeMs: Long = 1_600L): PlayPortalSnapshot? {
        val item = pending ?: return null
        pending = null
        return item.takeIf { (SystemClock.uptimeMillis() - it.timestampMs) <= maxAgeMs }
    }

    fun clear() {
        pending = null
    }
}
