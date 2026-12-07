package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlin.math.PI
import kotlin.math.cos
import kotlin.time.TimeSource

/** How a clay picture moves: not at all, a slow float, or a settle on first show and then the float. */
enum class ClayMotion { Still, Float, SettleThenFloat }

/**
 * The figures of the clay pictures' idle motion, as plain functions so a test can hold them without
 * drawing anything (owner, 2026-12-07: transparent cut-outs that float gently, the heart and the
 * medal settle in once).
 */
object ClayArtMotion {
    /** One float, up and back down. */
    const val FLOAT_MS = 3_000L

    /** How far the picture rises at the top of the float. */
    val Rise: Dp = 5.dp

    /** The size a settling picture starts at, before its spring brings it to 1. */
    const val SETTLE_FROM = 0.86f

    /** After a D-pad key the float stands still this long, so nothing moves while focus travels. */
    const val HOLD_AFTER_KEY_MS = 400L

    /**
     * How far up (0 to 1 of [Rise]) the picture is [elapsedMs] into its float: 0 at the start, 1
     * halfway, back to 0 after [FLOAT_MS]. A cosine, so it eases at both ends and never jumps.
     */
    fun lift(elapsedMs: Long): Float {
        val phase = ((elapsedMs % FLOAT_MS + FLOAT_MS) % FLOAT_MS).toDouble() / FLOAT_MS
        return (0.5 - 0.5 * cos(2 * PI * phase)).toFloat()
    }

    /** Whether [motion] moves at all, given whether this composition may move ([rememberMotionAllowed]). */
    fun moves(motion: ClayMotion, allowed: Boolean): Boolean = allowed && motion != ClayMotion.Still
}

/**
 * When the last D-pad key went by, for the clay pictures of one page: a picture's float pauses for
 * [ClayArtMotion.HOLD_AFTER_KEY_MS] after it, so the only thing moving while the remote's focus
 * travels is the focus. A page sets it with [Modifier.holdClayOnKeys]; without one nothing holds.
 */
@Stable
class ClayHold {
    internal var lastKeyNanos by mutableLongStateOf(Long.MIN_VALUE)

    /** Called for every arrow key the page sees. */
    fun noteKey(nowNanos: Long) {
        lastKeyNanos = nowNanos
    }

    /** True while a key went by within the hold. */
    fun holding(nowNanos: Long): Boolean =
        lastKeyNanos != Long.MIN_VALUE && nowNanos - lastKeyNanos < ClayArtMotion.HOLD_AFTER_KEY_MS * 1_000_000L
}

/** The page's [ClayHold]; null where no page set one. */
val LocalClayHold = staticCompositionLocalOf<ClayHold?> { null }

/** Notes every arrow and select key that passes through this node in [hold], without taking it. */
fun Modifier.holdClayOnKeys(hold: ClayHold, clock: () -> Long = ::clayNanos): Modifier =
    onPreviewKeyEvent { event ->
        if (event.key in DPAD_KEYS) hold.noteKey(clock())
        false
    }

private val DPAD_KEYS = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Tab,
)

/**
 * A transparent clay cut-out on the page's own surface, no tile behind it, at [size], moving as
 * [motion] says: an endless float of [ClayArtMotion.Rise] over [ClayArtMotion.FLOAT_MS], and for
 * [ClayMotion.SettleThenFloat] a spring from [ClayArtMotion.SETTLE_FROM] to full size on first show.
 *
 * Every animated value is read in the layer phase, so a frame of motion composes nothing: the page
 * around it is never recomposed by it. Nothing moves when the viewer or the system asks for less
 * motion, on a low-end device ([rememberMotionAllowed]), or for [ClayArtMotion.HOLD_AFTER_KEY_MS]
 * after a D-pad key on a page with a [LocalClayHold].
 *
 * [painter] null draws [fallback] instead, still: the slot a picture fills once its resource is
 * added (the clay pictures have no shared resource folder yet; see the sponsor plan's S2 notes).
 * The picture is decoration ([contentDescription] null) unless it says something the words beside
 * it do not.
 */
@Composable
fun ClayArt(
    painter: Painter?,
    size: Dp,
    modifier: Modifier = Modifier,
    motion: ClayMotion = ClayMotion.Float,
    contentDescription: String? = null,
    fallback: @Composable () -> Unit = {},
) {
    val allowed = rememberMotionAllowed()
    // A stand-in (no picture yet) never moves, so it runs no frame loop either.
    val moves = painter != null && ClayArtMotion.moves(motion, allowed)
    val hold = LocalClayHold.current
    val rise = with(LocalDensity.current) { ClayArtMotion.Rise.toPx() }
    val lift = remember { mutableFloatStateOf(0f) }
    val settle = remember { Animatable(if (moves && motion == ClayMotion.SettleThenFloat) ClayArtMotion.SETTLE_FROM else 1f) }
    val latestHold by rememberUpdatedState(hold)

    if (moves) {
        LaunchedEffect(motion) {
            if (motion == ClayMotion.SettleThenFloat) settle.animateTo(1f, Motion.Springs.slowSpatial())
        }
        LaunchedEffect(Unit) {
            // The float's own clock: it only advances while nothing holds it, so a held picture
            // picks up where it stood instead of jumping.
            var elapsedMs = 0L
            // The infinite-animation clock: a UI test's idle check does not wait on it.
            var last = withInfiniteAnimationFrameNanos { it }
            while (true) {
                val now = withInfiniteAnimationFrameNanos { it }
                val step = ((now - last) / 1_000_000L).coerceIn(0L, MAX_FRAME_MS)
                last = now
                if (latestHold?.holding(clayNanos()) != true) elapsedMs += step
                lift.floatValue = ClayArtMotion.lift(elapsedMs)
            }
        }
    } else {
        // Motion turned off while it floated: stand still at rest.
        LaunchedEffect(Unit) {
            lift.floatValue = 0f
            settle.snapTo(1f)
        }
    }

    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (painter == null) {
            fallback()
        } else {
            Image(
                painter = painter,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size).graphicsLayer {
                    translationY = -lift.floatValue * rise
                    val s = settle.value
                    scaleX = s
                    scaleY = s
                    alpha = ((s - ClayArtMotion.SETTLE_FROM) / (1f - ClayArtMotion.SETTLE_FROM)).coerceIn(0f, 1f)
                },
            )
        }
    }
}

private val clayOrigin = TimeSource.Monotonic.markNow()

/** A monotonic clock in nanoseconds for [ClayHold], the same on every platform. */
internal fun clayNanos(): Long = clayOrigin.elapsedNow().inWholeNanoseconds

/** A frame longer than this (the app in the background) moves the float on by this much only. */
private const val MAX_FRAME_MS = 100L
