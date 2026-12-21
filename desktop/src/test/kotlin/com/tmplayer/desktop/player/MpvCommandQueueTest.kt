package com.tmplayer.desktop.player

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.SwingUtilities
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class MpvCommandQueueTest {
    @Test
    fun jobsRunInOrderOnOneThreadOffTheEdt() {
        val q = MpvCommandQueue("test-mpv")
        val seen = CopyOnWriteArrayList<Int>()
        val threads = CopyOnWriteArrayList<String>()
        val done = CountDownLatch(200)
        repeat(200) { i -> q.post { seen += i; threads += Thread.currentThread().name; done.countDown() } }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals((0 until 200).toList(), seen.toList())
        assertEquals(setOf("test-mpv"), threads.toSet())
        assertFalse(SwingUtilities.isEventDispatchThread())
        q.close()
    }

    @Test
    fun closeStopsRunAndRejectsLaterCalls() {
        val q = MpvCommandQueue("test-mpv-close")
        val ran = AtomicInteger()
        val started = CountDownLatch(1)
        q.post { started.countDown(); Thread.sleep(100); ran.incrementAndGet() }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        q.close()
        // The running job finished before close returned.
        assertEquals(1, ran.get())
        assertTrue(q.isClosed)
        assertFalse(q.post { ran.incrementAndGet() })
        Thread.sleep(50)
        assertEquals(1, ran.get())
    }

    @Test
    fun queuedJobsDoNotRunAfterClose() {
        val q = MpvCommandQueue("test-mpv-drop")
        val ran = AtomicInteger()
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        q.post { started.countDown(); gate.await(1, TimeUnit.SECONDS) }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        repeat(5) { q.post { ran.incrementAndGet() } }
        q.close()
        gate.countDown()
        Thread.sleep(50)
        assertEquals(0, ran.get())
    }

    @Test
    fun aThrowingJobIsReportedAndTheNextOneRuns() {
        val failures = CopyOnWriteArrayList<Throwable>()
        val q = MpvCommandQueue("test-mpv-fail", onFailure = { failures += it })
        val done = CountDownLatch(1)
        q.post { error("boom") }
        q.post { done.countDown() }
        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertEquals(1, failures.size)
        q.close()
    }

    @Test
    fun renderLineNamesApiAndBackendAndNeverThrows() {
        val line = RenderInfo.line(null, "SOFTWARE", "SOFTWARE_FAST", "D3D11ReadbackSurfaceBackend")
        assertTrue("D3D11ReadbackSurfaceBackend" in line && "SKIKO_RENDER_API=unset" in line)
        assertTrue(RenderInfo.describe(null).startsWith("Render:"))
        assertTrue(RenderInfo.describe(Any()).contains("surface=unknown"))
    }

    @Test
    fun seekThenPlayKeepOrderEvenWhenTheSeekIsSlow() {
        val q = MpvCommandQueue("test-mpv-order")
        val seen = CopyOnWriteArrayList<String>()
        val done = CountDownLatch(2)
        // A fake UI thread: runs handed blocks in order.
        val edt = java.util.concurrent.Executors.newSingleThreadExecutor()
        val toEdt: (Runnable) -> Unit = { r -> edt.execute(r) }
        q.postThenEdt({ seen += "seekTo"; done.countDown() }, { Thread.sleep(100) }, toEdt)
        q.postThenEdt({ seen += "play"; done.countDown() }, {}, toEdt)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("seekTo", "play"), seen.toList())
        q.close()
        edt.shutdown()
    }

    @Test
    fun closeThenRunsActionOnlyAfterRunningJobEnds() {
        val q = MpvCommandQueue("test-mpv-closethen")
        val order = CopyOnWriteArrayList<String>()
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        q.post { started.countDown(); Thread.sleep(800); order += "job" }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        val t0 = System.nanoTime()
        q.closeThen { order += "destroy"; finished.countDown() }
        assertTrue("closeThen must not block", (System.nanoTime() - t0) / 1_000_000 < 400)
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("job", "destroy"), order.toList())
    }
}
