package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The picture memory halves where memory is short, not where Fast mode asks for smaller posters. */
class PictureBudgetTest {

    @After
    fun tearDown() {
        DeviceMemory.short = false
        Thumbnails.light = false
    }

    @Test
    fun `smaller posters keep the whole budget, a device short of memory takes half`() {
        DeviceMemory.short = false
        Thumbnails.light = false
        val whole = Thumbnails.budget()
        Thumbnails.light = true
        assertEquals(whole, Thumbnails.budget())
        DeviceMemory.short = true
        assertEquals(whole / 2, Thumbnails.budget())
        Thumbnails.light = false
        assertEquals(whole / 2, Thumbnails.budget())
    }
}
