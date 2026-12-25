package com.tmplayer.data

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * [runCatching] for code that suspends: a cancelled coroutine is rethrown instead of being caught
 * as a failure. A plain `runCatching` around a suspend call turns the cancellation of the screen
 * that asked into a null or a default, and the loop around it carries on asking for a screen that
 * is gone (the episode lookup kept paging a chat after the player closed).
 */
suspend inline fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Throwable) {
        Result.failure(e)
    }

/**
 * [runCatchingCancellable] for a Compose scroll or animation: the viewer's own scroll, drag or key
 * press stops one with a CancellationException while the coroutine that asked lives on, and what
 * follows it must still run. Rethrown only when the coroutine itself is cancelled.
 */
suspend inline fun <T> runCatchingInterruptible(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (stopped: CancellationException) {
        currentCoroutineContext().ensureActive()
        Result.failure(stopped)
    } catch (e: Throwable) {
        Result.failure(e)
    }
