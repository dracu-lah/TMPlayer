package com.tmplayer.ui.components

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

class JumpTargetInterruptTest {

    private object Frames : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(0L)
    }

    @Test
    fun `a scroll the viewer interrupts still lights the row`() = runBlocking(Frames) {
        val target = JumpTarget()
        target.placed = true
        target.bringRow = { throw CancellationException("the viewer scrolled") }
        launch { target.arrive(focus = false) }.join()
        assertEquals(1, target.flashes)
    }

    @Test
    fun `a cancelled arrival stops at the scroll`() = runBlocking(Frames) {
        val target = JumpTarget()
        target.placed = true
        target.bringRow = { awaitCancellation() }
        launch(start = CoroutineStart.UNDISPATCHED) { target.arrive(focus = false) }.cancelAndJoin()
        assertEquals(0, target.flashes)
    }
}
