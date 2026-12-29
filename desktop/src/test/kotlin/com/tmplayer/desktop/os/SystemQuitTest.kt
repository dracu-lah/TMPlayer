package com.tmplayer.desktop.os

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class SystemQuitTest {
    @Test
    fun `the window's quit runs once and the process ends however it goes`() {
        val quits = CountDownLatch(1)
        val ended = CountDownLatch(1)
        var count = 0
        SystemQuit.quit = {
            count++
            quits.countDown()
        }
        SystemQuit.asked("TERM", exit = { ended.countDown() }, graceMs = 50)
        SystemQuit.asked("INT", exit = { error("asked twice") }, graceMs = 50)
        assertTrue(quits.await(5, TimeUnit.SECONDS))
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertEquals(1, count)
        SystemQuit.quit = null
    }
}
