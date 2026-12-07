package com.tmplayer.ui.components

import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's first focus (issue #43b): a window that opens refuses the first asks, so the ask is
 * repeated after a pause. The pause is a clock a test advances, not the real 60 ms, so the harness
 * can say exactly when the window is ready and see the focus land.
 */
class FocusRetryTest {

    /** A clock the test turns: every wait ends when [tick] is called. */
    private class ManualPause : FocusPause {
        private var gate = CompletableDeferred<Unit>()
        var waits = 0
            private set
        val waited = mutableListOf<Long>()

        override suspend fun wait(ms: Long) {
            waits++
            waited += ms
            val mine = gate
            mine.await()
        }

        fun tick() {
            val old = gate
            gate = CompletableDeferred()
            old.complete(Unit)
        }
    }

    private val requester = FocusRequester()

    @Test
    fun `the ask is repeated each tick until the window takes it, then stops`() = runBlocking {
        val clock = ManualPause()
        val answers = ArrayDeque(listOf(false, false, true))
        var asked = 0
        val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            assertTrue(requestFocusWhenReady(requester, clock, ask = { asked++; answers.removeFirst() }))
        }
        assertEquals("nothing is asked before the first pause ends", 0, asked)
        clock.tick(); kotlinx.coroutines.yield()
        assertEquals(1, asked)
        clock.tick(); kotlinx.coroutines.yield()
        assertEquals(2, asked)
        clock.tick(); kotlinx.coroutines.yield()
        job.join()
        assertEquals(3, asked)
        assertEquals(listOf(FOCUS_RETRY_MS, FOCUS_RETRY_MS, FOCUS_RETRY_MS), clock.waited)
    }

    @Test
    fun `a window that never takes the focus is asked a bounded number of times`() = runBlocking {
        var asked = 0
        val instant = FocusPause { }
        assertFalse(requestFocusWhenReady(requester, instant, ask = { asked++; false }))
        assertEquals(FOCUS_ATTEMPTS, asked)
        asked = 0
        // Absurd counts are held to a sane limit, and zero or negative ask nothing.
        assertFalse(requestFocusWhenReady(requester, instant, attempts = 1_000_000, ask = { asked++; false }))
        assertTrue(asked in 1..100)
        asked = 0
        assertFalse(requestFocusWhenReady(requester, instant, attempts = 0, ask = { asked++; false }))
        assertFalse(requestFocusWhenReady(requester, instant, attempts = -4, ask = { asked++; false }))
        assertEquals(0, asked)
    }

    @Test
    fun `an ask that throws counts as refused and the next one goes on`() = runBlocking {
        var asked = 0
        val instant = FocusPause { }
        val taken = requestFocusWhenReady(requester, instant, ask = {
            asked++
            if (asked < 3) error("FocusRequester is not initialized") else true
        })
        assertTrue(taken)
        assertEquals(3, asked)
        // A negative pause is no pause, never a throw.
        assertTrue(requestFocusWhenReady(requester, instant, pauseMs = -5, ask = { true }))
    }

    @Test
    fun `a cancelled job stops asking at once`() = runBlocking {
        val clock = ManualPause()
        var asked = 0
        val job: Job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            requestFocusWhenReady(requester, clock, ask = { asked++; false })
        }
        clock.tick(); kotlinx.coroutines.yield()
        assertEquals(1, asked)
        job.cancelAndJoin()
        clock.tick(); kotlinx.coroutines.yield()
        assertEquals("nothing is asked after the picker is gone", 1, asked)
    }
}
