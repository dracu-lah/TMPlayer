package com.tmplayer.player

import com.tmplayer.data.PlayerEngine

/**
 * A switch of engine in the middle of a video that never starts. Mi TV stick, 2026-12-06: VLC picked
 * in the engine sheet sat on its spinner, and the way out started the video again from 0. An engine
 * that has not reached Ready [READY_TIMEOUT_MS] after the switch gives way to the engine before it,
 * at the place the switch carried. Pure, so the rule is tested alone.
 */
object EngineStartWatch {

    /** How long the engine switched to has to reach Ready. */
    const val READY_TIMEOUT_MS = 20_000L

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

}
