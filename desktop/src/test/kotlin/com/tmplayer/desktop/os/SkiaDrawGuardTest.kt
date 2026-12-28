package com.tmplayer.desktop.os

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skiko.SkikoRenderDelegate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class SkiaDrawGuardTest {

    /** Shaped as Skiko's redrawers are: a private lock field. */
    private class FakeRedrawer {
        private val drawLock = Any()
        fun lock(): Any = drawLock
    }

    private class Direct3DRedrawer

    private val canvas = Canvas(Bitmap().apply { allocN32Pixels(1, 1) })
    private val warnings = mutableListOf<String>()
    private var drawn = 0
    private var held: Any? = null
    private var heldIt = false

    private val inner = object : SkikoRenderDelegate {
        override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) {
            drawn++
            heldIt = held?.let(Thread::holdsLock) == true
        }
    }

    private fun guard(redrawer: () -> Any?, delegate: SkikoRenderDelegate = inner) =
        SkiaDrawGuard(delegate, redrawer) { warnings += it }

    private fun SkiaDrawGuard.draw() = onRender(canvas, 1, 1, 0)

    @Test
    fun drawsUnderTheRedrawersLock() {
        val redrawer = FakeRedrawer()
        held = redrawer.lock()
        guard({ redrawer }).draw()
        assertTrue(heldIt)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun waitsWhileTheDrawThreadHoldsTheLock() {
        val redrawer = FakeRedrawer()
        val guard = guard({ redrawer })
        val taken = CountDownLatch(1)
        val release = CountDownLatch(1)
        val drawThread = thread { synchronized(redrawer.lock()) { taken.countDown(); release.await() } }
        assertTrue(taken.await(5, TimeUnit.SECONDS))
        val eventThread = thread { guard.draw() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (eventThread.state != Thread.State.BLOCKED && System.nanoTime() < deadline) Thread.onSpinWait()
        assertEquals(Thread.State.BLOCKED, eventThread.state)
        assertEquals(0, drawn)
        release.countDown()
        eventThread.join(5_000)
        drawThread.join(5_000)
        assertEquals(1, drawn)
    }

    @Test
    fun aRedrawerWithoutTheLockGoesStraightThrough() {
        guard({ Any() }).draw()
        guard({ null }).draw()
        assertEquals(2, drawn)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun aLockingRedrawerWithoutItsFieldIsSaidOnce() {
        val redrawers = listOf(Direct3DRedrawer(), Direct3DRedrawer())
        var at = 0
        val guard = guard({ redrawers[at++ % 2] })
        repeat(4) { guard.draw() }
        assertEquals(4, drawn)
        assertEquals(1, warnings.size)
    }

    @Test
    fun aFailingReadDrawsAsBeforeAndIsSaidOnce() {
        val guard = guard({ throw NoSuchMethodException("getRedrawer") })
        repeat(3) { guard.draw() }
        assertEquals(3, drawn)
        assertEquals(1, warnings.size)
    }

    @Test
    fun aReplacedRedrawerUsesTheNewLock() {
        val first = FakeRedrawer()
        val second = FakeRedrawer()
        var now = first
        val guard = guard({ now })
        held = first.lock()
        guard.draw()
        assertTrue(heldIt)
        now = second
        held = second.lock()
        guard.draw()
        assertTrue(heldIt)
    }

    @Test
    fun aThrowingDrawingFreesTheLock() {
        val redrawer = FakeRedrawer()
        val failing = object : SkikoRenderDelegate {
            override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) = error("drawing failed")
        }
        val failed = runCatching { guard({ redrawer }, failing).draw() }.exceptionOrNull()
        assertEquals("drawing failed", failed?.message)
        assertFalse(Thread.holdsLock(redrawer.lock()))
    }

    @Test
    fun onlyWindowsIsGuarded() {
        val empty = java.awt.Container()
        assertTrue(SkiaDrawGuard.install(empty, windows = false))
        assertFalse(SkiaDrawGuard.install(empty, windows = true))
    }

    @Test
    fun aBlockRunsUnderAFreeLock() {
        val lock = Any()
        var under = false
        SkiaDrawGuard.holding(lock) { under = Thread.holdsLock(lock) }
        assertTrue(under)
        SkiaDrawGuard.holding(null) { drawn++ }
        assertEquals(1, drawn)
    }

    @Test
    fun aStuckLockSkipsTheBlockRatherThanHang() {
        val lock = Any()
        val taken = CountDownLatch(1)
        val release = CountDownLatch(1)
        val stuck = thread { synchronized(lock) { taken.countDown(); release.await() } }
        assertTrue(taken.await(5, TimeUnit.SECONDS))
        SkiaDrawGuard.holding(lock, waitMs = 50) { drawn++ }
        assertEquals(0, drawn)
        release.countDown()
        stuck.join(5_000)
    }

    /** A Skiko update that renames or drops the lock must fail here, not silently unguard the video. */
    @Test
    fun skikoStillHasTheLock() {
        for (name in SkiaDrawGuard.LOCKING) {
            val type = Class.forName("org.jetbrains.skiko.redrawer.$name", false, javaClass.classLoader)
            type.getDeclaredField("drawLock")
        }
        org.jetbrains.skiko.SkiaLayer::class.java.getMethod("getRedrawer\$skiko")
    }
}
