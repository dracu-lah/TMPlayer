package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowsRefreshTest {

    private val calls = mutableListOf<Boolean>()
    private var mains = true
    private var accept = true
    private val boost = WindowsRefresh.Boost({ calls += it; accept }, { mains })

    private fun update(focused: Boolean = true, minimised: Boolean = false, closed: Boolean = false) =
        boost.update(focused, minimised, closed)

    @Test
    fun eachTrueHasExactlyOneFalse() {
        update()
        update()
        update(focused = false)
        update(focused = false)
        update()
        update(minimised = true)
        update()
        update(closed = true)
        update(closed = true)
        assertEquals(listOf(true, false, true, false, true, false), calls)
    }

    @Test
    fun noBoostOnBatteryAndItEndsWhenThePlugIsPulled() {
        mains = false
        update()
        assertEquals(emptyList<Boolean>(), calls)
        mains = true
        update()
        mains = false
        update()
        assertEquals(listOf(true, false), calls)
    }

    @Test
    fun aRefusedCallIsNotCounted() {
        accept = false
        update()
        update(focused = false)
        assertEquals(listOf(true), calls)
    }

    @Test
    fun aCallThatThrowsDoesNotEscape() {
        WindowsRefresh.Boost({ throw UnsatisfiedLinkError("missing") }, { true }).update(true, false, false)
        WindowsRefresh.Boost({ true }, { throw UnsatisfiedLinkError("missing") }).update(true, false, false)
    }

    @Test
    fun onlyMainsWithoutBatterySaver() {
        assertTrue(WindowsRefresh.onMains(1, 0))
        assertFalse(WindowsRefresh.onMains(0, 0))
        assertFalse(WindowsRefresh.onMains(255, 0))
        assertFalse(WindowsRefresh.onMains(1, 1))
    }

    @Test
    fun offUnlessSwitchedOnAndOnlyOnWindows() {
        assertFalse(WindowsRefresh.enabled(windows = true, switch = null))
        assertFalse(WindowsRefresh.enabled(windows = true, switch = "off"))
        assertFalse(WindowsRefresh.enabled(windows = false, switch = "on"))
        assertTrue(WindowsRefresh.enabled(windows = true, switch = "on"))
    }
}
