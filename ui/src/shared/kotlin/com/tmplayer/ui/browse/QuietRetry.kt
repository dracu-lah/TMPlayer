package com.tmplayer.ui.browse

import com.tmplayer.data.Td
import com.tmplayer.data.TelegramLink
import com.tmplayer.data.TransientRetry
import com.tmplayer.data.WorkStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The line to Telegram as a view model's retries see it: awaited before a try, read for the status words. */
internal interface RetryLine {
    /** Returns once the line is up. */
    suspend fun await()
    fun networkUp(): Boolean
    fun connected(): Boolean

    /** Emits each time the line comes up (connection Ready, network back): the count of tries starts again. */
    val ups: Flow<Boolean>

    /** TDLib's own connection state. */
    object Telegram : RetryLine {
        override suspend fun await() {
            Td.connected.first { it }
        }
        override fun networkUp(): Boolean = Td.link.value != TelegramLink.WaitingForNetwork
        override fun connected(): Boolean = Td.connected.value
        override val ups: Flow<Boolean> get() = Td.connected
    }

    /** A source that never needs the line (the pages come from a test's own source). */
    object None : RetryLine {
        override suspend fun await() = Unit
        override fun networkUp(): Boolean = true
        override fun connected(): Boolean = true
        override val ups: Flow<Boolean> = emptyFlow()
    }
}

/**
 * The view models' side of [TransientRetry]: the line to Telegram is awaited before each try, the
 * status line follows the connection while a try waits, and the count starts again when the
 * connection becomes Ready. A load that fails for a reason that passes never shows an error before
 * the tries are used up.
 */
internal class QuietRetry(
    scope: CoroutineScope,
    val rule: TransientRetry = TransientRetry(),
    private val line: RetryLine = RetryLine.Telegram,
) {
    init {
        scope.launch { line.ups.filter { it }.collect { rule.reset() } }
    }

    /** The status while a try waits: following the connection state. */
    fun status(): WorkStatus = WorkStatus.following(networkUp = line.networkUp(), connected = line.connected())

    /** Returns once the line is up. */
    suspend fun awaitLine() = line.await()

    /**
     * Whether [error] will be tried again: when it will, [say] gets the status for the wait, the
     * wait passes and the line is awaited, and the caller runs its load again. False when the
     * failure is not transient or the tries are used up.
     */
    suspend fun again(error: Throwable?, say: (WorkStatus) -> Unit): Boolean {
        val wait = rule.nextWaitMs(error) ?: return false
        say(status())
        delay(wait)
        line.await()
        return true
    }
}
