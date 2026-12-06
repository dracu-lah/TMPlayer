package com.tmplayer.player

import com.tmplayer.data.PlayerEngine

/**
 * A native engine that never starts. Mi TV stick, 2026-12-06: VLC picked in the engine sheet sat on
 * its spinner for 28 s ("failed to create audio output" in libVLC's log), and the way out started the
 * video again from 0. The watch has two steps and ends by [READY_TIMEOUT_MS] at the latest: at
 * [OUTPUT_RETRY_MS] libVLC starts again once with the other audio output (OpenSL ES or AudioTrack),
 * and at [READY_TIMEOUT_MS] an engine that is still not Ready gives way to the engine before it, at
 * the place the switch carried, or, with none before it (a first start, an engine that failed), ends
 * on the failure sheet with the other engine as its answer. Pure, so the rule is tested alone.
 */
object EngineStartWatch {

    /** How long the engine switched to has to reach Ready, the retry with the other audio output included. */
    const val READY_TIMEOUT_MS = 15_000L

    /** Where libVLC, still not Ready, starts again with the other audio output. */
    const val OUTPUT_RETRY_MS = 6_000L

    /** What the watch does at a given moment. */
    sealed interface Step {
        /** Nothing yet: the engine started, is still in time, or is not watched. */
        data object Wait : Step

        /** libVLC starts again, once, with the other audio output. */
        data object RetryOtherOutput : Step

        /** The engine before it plays on. */
        data class BackTo(val engine: PlayerEngine) : Step

        /** No engine to go back to: the failure sheet, with the other engine offered. */
        data object Fail : Step
    }

    /** Whether a switch from [previous] to [target] for [reason] is watched at all. */
    fun watched(previous: PlayerEngine?, target: PlayerEngine, reason: EngineReason): Boolean = when {
        previous == null || previous == target -> false
        // The engine before failed to decode this video: going back to it is no way out.
        reason == EngineReason.SwitchedAfterFailure -> false
        // A way back is never watched itself, so two engines never take turns.
        reason == EngineReason.StartTimedOut -> false
        else -> true
    }

    /**
     * The engine to go back to: [previous] once [waitedMs] reached [READY_TIMEOUT_MS] with no Ready
     * seen since the switch, else null (it started, it is still in time, or the switch is not watched).
     */
    fun fallBack(previous: PlayerEngine?, target: PlayerEngine, reason: EngineReason, readySeen: Boolean, waitedMs: Long): PlayerEngine? {
        if (!watched(previous, target, reason) || readySeen || waitedMs < READY_TIMEOUT_MS) return null
        return previous
    }

    /**
     * Whether an engine start is watched at all: a native engine ([target] is not ExoPlayer) always
     * is, so a first start in VLC (or one after ExoPlayer failed) that sits on its spinner ends on the
     * failure sheet too. A switch to ExoPlayer is watched as [watched] says.
     */
    fun startWatched(previous: PlayerEngine?, target: PlayerEngine, reason: EngineReason): Boolean =
        watched(previous, target, reason) ||
            (target != PlayerEngine.ExoPlayer && previous != target && reason != EngineReason.StartTimedOut)

    /**
     * The step at [waitedMs] since the start. [outputRetried] is true once libVLC started again with the
     * other audio output, so that happens once. A clock gone backwards is still in time.
     */
    fun step(
        previous: PlayerEngine?,
        target: PlayerEngine,
        reason: EngineReason,
        readySeen: Boolean,
        waitedMs: Long,
        outputRetried: Boolean,
    ): Step {
        if (!startWatched(previous, target, reason) || readySeen || waitedMs < OUTPUT_RETRY_MS) return Step.Wait
        if (waitedMs < READY_TIMEOUT_MS) {
            return if (target == PlayerEngine.Vlc && !outputRetried) Step.RetryOtherOutput else Step.Wait
        }
        val back = fallBack(previous, target, reason, readySeen, waitedMs)
        return if (back != null) Step.BackTo(back) else Step.Fail
    }

}
