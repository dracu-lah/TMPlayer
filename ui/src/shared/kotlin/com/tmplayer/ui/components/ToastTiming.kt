package com.tmplayer.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one rule for how long a toast stays, on the phone, the desktop and the TV (HX117): nothing
 * stays until clicked. Material's own snackbar defaults to [SnackbarDuration.Indefinite] when it
 * carries an action, and a host that draws a snackbar itself has no timer at all, so every toast
 * path asks this instead.
 *
 * - 4 s for a plain line, 4 s plus 70 ms for each character past 40 when it is long (a line of
 *   about 100 characters stays 8 s).
 * - 8 s at least when it carries an action (Undo), so a viewer who reads it first can still reach it.
 * - 10 s for an error with an action (Retry), and 10 s is the most any toast stays.
 * - A remote (TV) is read from the sofa and walked to: 1.5 times as long, 12 s at most.
 *
 * The desktop also pauses the timer while the mouse is over the toast ([TICK_MS] steps).
 */
object ToastTiming {
    const val BASE_MS = 4_000L
    const val WITH_ACTION_MS = 8_000L
    const val ERROR_ACTION_MS = 10_000L
    const val CAP_MS = 10_000L
    const val REMOTE_CAP_MS = 12_000L
    const val FREE_CHARS = 40
    const val PER_CHAR_MS = 70L

    /** How often the desktop's timer looks at whether the mouse is over the toast. */
    const val TICK_MS = 50L

    fun durationMs(text: String, hasAction: Boolean, kind: ToastKind = ToastKind.Info, remote: Boolean = false): Long {
        val length = BASE_MS + maxOf(0, text.length - FREE_CHARS) * PER_CHAR_MS
        val ms = when {
            hasAction && kind == ToastKind.Error -> ERROR_ACTION_MS
            hasAction -> maxOf(WITH_ACTION_MS, length)
            else -> length
        }.coerceAtMost(CAP_MS)
        return if (remote) (ms * 3 / 2).coerceAtMost(REMOTE_CAP_MS) else ms
    }
}

/**
 * [SnackbarHostState.showSnackbar] that ends by itself after [ToastTiming.durationMs], for a host
 * that is Material's own SnackbarHost (whose default for a message with an action never ends).
 * Returns [SnackbarResult.Dismissed] when it timed out.
 */
suspend fun SnackbarHostState.showTimed(message: String, actionLabel: String? = null, kind: ToastKind = ToastKind.Info): SnackbarResult =
    withTimeoutOrNull(ToastTiming.durationMs(message, actionLabel != null, kind)) {
        showSnackbar(message, actionLabel, duration = SnackbarDuration.Indefinite)
    } ?: SnackbarResult.Dismissed
