package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowsTimerTest {
    private val calls = ArrayList<String>()

    private fun timer(accepts: Boolean = true) = WindowsTimer(
        begin = { calls.add("begin"); accepts },
        end = { calls.add("end") },
    )

    @Test
    fun callsStayInPairs() {
        val t = timer()
        t.hold(false)
        t.hold(true)
        t.hold(true)
        t.hold(false)
        t.hold(false)
        t.hold(true)
        t.close()
        t.close()
        assertEquals(listOf("begin", "end", "begin", "end"), calls)
    }

    @Test
    fun aRefusedRequestIsNotGivenBack() {
        val t = timer(accepts = false)
        t.hold(true)
        t.close()
        assertEquals(listOf("begin"), calls)
    }

    @Test
    fun aMissingLibraryIsOnlyLogged() {
        val t = WindowsTimer(begin = { throw UnsatisfiedLinkError("winmm") }, end = {})
        t.hold(true)
        t.close()
    }
}
