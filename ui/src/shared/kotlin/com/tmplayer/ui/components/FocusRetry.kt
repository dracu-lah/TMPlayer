package com.tmplayer.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * What a focus retry waits with between two asks. Real time in the app ([Real]); a test provides its
 * own through [LocalFocusPause], so it decides when the next ask comes (after the dialog's window
 * has been handed the focus) instead of racing a 60 ms timer.
 */
fun interface FocusPause {
    suspend fun wait(ms: Long)

    companion object {
        val Real = FocusPause { delay(it) }
    }
}

val LocalFocusPause = staticCompositionLocalOf { FocusPause.Real }

/** How often and how long apart a window that opens gets asked for its first focus. */
const val FOCUS_ATTEMPTS = 5
const val FOCUS_RETRY_MS = 60L

private const val MAX_FOCUS_ATTEMPTS = 50

/**
 * Puts the focus on [requester] once its window can take it: waits [pauseMs] with [pause] (a new
 * window takes a frame or two to be laid out and handed the focus), asks, and asks again after
 * another pause when the answer is false or the ask throws (a request before the node is laid out
 * does), up to [attempts] times. Returns whether an ask was accepted. A cancelled job stops at once.
 */
suspend fun requestFocusWhenReady(
    requester: FocusRequester,
    pause: FocusPause = FocusPause.Real,
    attempts: Int = FOCUS_ATTEMPTS,
    pauseMs: Long = FOCUS_RETRY_MS,
    ask: (FocusRequester) -> Boolean = { it.requestFocus() },
): Boolean {
    repeat(attempts.coerceIn(0, MAX_FOCUS_ATTEMPTS)) {
        pause.wait(pauseMs.coerceAtLeast(0))
        val taken = try {
            ask(requester)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (taken) return true
    }
    return false
}
