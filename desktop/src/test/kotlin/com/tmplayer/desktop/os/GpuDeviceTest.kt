package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GpuDeviceTest {

    private class Direct3D(private val device: Long)

    private class OpenGl

    private val name = Direct3D::class.java.name

    private fun address(redrawer: Any?, windows: Boolean = true, first: Long = 7, second: Long = 7) =
        GpuDevice.addressOf(redrawer, windows, name) { _, offset -> if (offset == 16L) first else second }

    @Test
    fun readsTheDeviceBothSlotsAgreeOn() {
        assertEquals(7L, address(Direct3D(100)))
    }

    @Test
    fun givesNoneOnOtherSystemsOrRenderers() {
        assertNull(address(Direct3D(100), windows = false))
        assertNull(address(null))
        assertNull(address(OpenGl()))
        assertNull(GpuDevice.addressOf(Direct3D(100), true) { _, _ -> 7 })
    }

    @Test
    fun givesNoneWhenTheLayoutIsNotTheKnownOne() {
        assertNull(address(Direct3D(100), second = 8))
        assertNull(address(Direct3D(100), first = 0, second = 0))
        assertNull(address(Direct3D(0)))
    }

    @Test
    fun aFailingReadGivesNone() {
        assertNull(GpuDevice.addressOf(Direct3D(100), true, name) { _, _ -> error("bad address") })
    }
}
