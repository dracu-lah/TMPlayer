package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.data.PerfLog
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion

/**
 * "Jump first, glide after" (docs/agents/tv-lists.md, Television). The list or page takes its final
 * place in one step, one layout; in the same frame the layer that holds it is put back by the
 * distance it moved, and that translation runs to 0. During the run nothing is composed, measured
 * or laid out: only a layer property changes. A real scroll laid out every frame cost 20 to 130 ms
 * a frame on a 1 GB television.
 */
object Glide {
    /** A step Left or Right in a row. */
    const val RowMs = Motion.Short

    /** A step Up or Down, a page or a list. */
    const val PageMs = Motion.Short

    /** A held key's glide is at rest this soon after the release. */
    const val HeldMs = Motion.Short

    /** The furthest a row glides: one card. */
    val RowMax = 138.dp

    /** The furthest a page or a list glides. */
    val PageMax = 48.dp

    /** [current] with [distance] added, held to [max] either way; garbage adds nothing. */
    fun add(current: Float, distance: Float, max: Float): Float {
        if (!distance.isFinite() || !max.isFinite() || max <= 0f) return current
        return (current + distance).coerceIn(-max, max)
    }

    /** Where a glide that started [from] stands after [elapsedMs] of [durationMs], on [Motion.Settle]. */
    fun at(from: Float, elapsedMs: Float, durationMs: Int): Float {
        if (durationMs <= 0 || elapsedMs >= durationMs) return 0f
        return from * (1f - Motion.Settle.transform((elapsedMs / durationMs).coerceAtLeast(0f)))
    }
}

/**
 * Gives gliding up where the device cannot keep it: [SlowFrames] frames over [SlowMs] in one glide
 * end it, and [SlowGlides] such glides running make every later step a cut. One per visit of a
 * screen; the layers of that screen share it.
 */
class GlideGate {
    private var slow = 0
    private var slowRunning = 0

    /** Steps no longer glide on this visit. */
    val cut: Boolean get() = slowRunning >= SlowGlides

    /** One frame of a glide, [millis] after the last; true where the glide ends here. */
    fun frame(millis: Float): Boolean {
        if (millis <= SlowMs) return false
        slow++
        if (slow < SlowFrames) return false
        slow = 0
        slowRunning++
        // Said in the performance log, so a glide that stops moving on a weak television is seen.
        PerfLog.note(if (cut) "glide off for this visit after $slowRunning slow glides running" else "glide cut on slow frames ($slowRunning running)")
        return true
    }

    /** A new glide from rest: slow frames are counted per glide. */
    fun begin() {
        slow = 0
    }

    /** A glide came to rest by itself, so the run of slow ones is over. */
    fun rested() {
        slowRunning = 0
    }

    companion object {
        const val SlowMs = 50f
        const val SlowFrames = 2
        const val SlowGlides = 3
    }
}

/**
 * The glide of one layer, one axis: never two on the same layer. Call [step] in the key's own
 * handler, right after the jump (`scrollToItem`); draw it with [Modifier.glide]; get it from
 * [rememberGlide], which drives it.
 */
@Stable
class GlideState(val gate: GlideGate = GlideGate()) {
    /** How far the layer still stands from its final place, in pixels along the reading direction. */
    var offset: Float by mutableFloatStateOf(0f)
        private set

    /** Counts the glides started, which is what wakes the frame loop from rest. */
    internal var starts: Int by mutableIntStateOf(0)
        private set

    var running: Boolean = false
        private set

    /** False under Reduce motion or the system's animations off: every step is a cut. */
    var allowed: Boolean = true
        set(value) {
            field = value
            if (!value) stop()
        }

    private var from = 0f
    private var elapsed = 0f
    private var duration = 0
    private var lastNanos: Long? = null
    private var newStep = false
    private var held = 0

    /**
     * The content has just jumped [distancePx] forward (towards the end, in reading order; negative
     * backward), so the layer starts that far back and glides in. A step during a glide adds its
     * distance, held to [maxPx], so nothing queues. [ageMs] is the time since the key event.
     * [held] repeats of a held key glide on every other step at most; the others are cuts.
     */
    fun step(
        distancePx: Float,
        maxPx: Float,
        durationMs: Int,
        ageMs: Long = 0,
        held: Boolean = false,
    ) {
        this.held = if (held) this.held + 1 else 0
        if (!allowed || gate.cut || durationMs <= 0 || this.held % 2 != 0) return
        val next = Glide.add(offset, distancePx, maxPx)
        if (next == offset) return
        from = next
        duration = if (held) minOf(durationMs, Glide.HeldMs) else durationMs
        elapsed = ageMs.coerceIn(0, duration.toLong()).toFloat()
        offset = Glide.at(from, elapsed, duration)
        if (offset == 0f) {
            stop()
            return
        }
        newStep = true
        if (!running) {
            running = true
            gate.begin()
            starts++
        }
    }

    /**
     * One frame at [frameNanos]. The time run is the frames' own, so a long one shows the glide
     * further on, never from the start again.
     */
    fun frame(frameNanos: Long) {
        if (!running) return
        val millis = lastNanos?.let { (frameNanos - it) / 1_000_000f } ?: 0f
        lastNanos = frameNanos
        if (gate.frame(millis)) {
            stop()
            return
        }
        // The first frame of a step shows where the step put it: the time before it was not its own.
        if (newStep) {
            newStep = false
            return
        }
        elapsed += millis
        offset = Glide.at(from, elapsed, duration)
        if (offset == 0f) {
            gate.rested()
            stop()
        }
    }

    /** At rest at once: no frames are asked for after this. */
    fun stop() {
        offset = 0f
        from = 0f
        lastNanos = null
        newStep = false
        running = false
    }

    /** Asks for frames only while gliding. */
    internal suspend fun run() {
        snapshotFlow { starts }.collect {
            while (running) withFrameNanos { frame(it) }
        }
    }
}

/** A [GlideState] driven by this composition. Pass one [gate] to every layer of a screen. */
@Composable
fun rememberGlide(gate: GlideGate = remember { GlideGate() }): GlideState {
    val state = remember(gate) { GlideState(gate) }
    // A slide, so only at Full: Subtle has short fades and the focus growth alone.
    val allowed = rememberMotion() == Effects.Full
    SideEffect { state.allowed = allowed }
    LaunchedEffect(state) { state.run() }
    return state
}

/**
 * The layer [state] glides: [horizontal] for a row (mirrored where the page reads right to left),
 * else up and down. Put it inside the frame that must not move, and lay the content out one card
 * wider on each side.
 */
@Composable
fun Modifier.glide(state: GlideState, horizontal: Boolean): Modifier {
    val sign = if (horizontal && LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return graphicsLayer {
        if (horizontal) translationX = sign * state.offset else translationY = state.offset
    }
}
