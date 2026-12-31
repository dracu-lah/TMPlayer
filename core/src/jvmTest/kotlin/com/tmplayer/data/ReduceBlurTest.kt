package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ReduceBlurTest {
    @Test
    fun `a choice by hand beats the device and reduced animations`() {
        for (off in listOf(false, true)) for (full in listOf(false, true)) {
            assertEquals(true, ReduceBlur.glass(BlurChoice.On, off, full))
            assertEquals(false, ReduceBlur.glass(BlurChoice.Off, off, full))
            assertEquals(true, ReduceBlur.pictures(BlurChoice.On, off))
            assertEquals(false, ReduceBlur.pictures(BlurChoice.Off, off))
        }
    }

    @Test
    fun `Automatic keeps the old look and follows the device`() {
        assertEquals(false, ReduceBlur.glass(BlurChoice.Automatic, deviceOff = false, effectsFull = true))
        // Animations reduced took the glass away before this setting, and never the backdrops.
        assertEquals(true, ReduceBlur.glass(BlurChoice.Automatic, deviceOff = false, effectsFull = false))
        assertEquals(false, ReduceBlur.pictures(BlurChoice.Automatic, deviceOff = false))
        assertEquals(true, ReduceBlur.glass(BlurChoice.Automatic, deviceOff = true, effectsFull = true))
        assertEquals(true, ReduceBlur.pictures(BlurChoice.Automatic, deviceOff = true))
    }

    @Test
    fun `a phone that only cannot blur between windows keeps its glass`() {
        assertEquals(false, ReduceBlur.androidDeviceOff(crossWindow = false, switchedOff = false, powerSave = false))
        assertEquals(true, ReduceBlur.androidDeviceOff(crossWindow = false, switchedOff = true, powerSave = false))
        assertEquals(true, ReduceBlur.androidDeviceOff(crossWindow = false, switchedOff = false, powerSave = true))
        assertEquals(false, ReduceBlur.androidDeviceOff(crossWindow = true, switchedOff = true, powerSave = true))
    }

    @Test
    fun `anything stored that is not a choice reads as Automatic`() {
        for (junk in listOf(null, "", "ON", "true", "x".repeat(10_000))) assertEquals(BlurChoice.Automatic, BlurChoice.of(junk))
        for (choice in BlurChoice.entries) assertEquals(choice, BlurChoice.of(choice.stored))
    }

    @Test
    fun `the choice is this device's own and Back to the defaults forgets it`() = runBlocking {
        val settings = SettingsStore(SettingsStore.openDataStore(Files.createTempDirectory("tm-blur").toFile().resolve(SettingsStore.FILE_NAME)))
        assertEquals(BlurChoice.Automatic, settings.blurChoice.first())
        settings.setBlurChoice(BlurChoice.On)
        settings.clearEverything()
        assertEquals(BlurChoice.On, settings.blurChoice.first())
        val before = settings.resetAppearance()
        assertEquals(BlurChoice.Automatic, settings.blurChoice.first())
        settings.restoreAppearance(before)
        assertEquals(BlurChoice.On, settings.blurChoice.first())
        settings.restoreEntries { mapOf("reduce_blur" to "sparkly") }
        assertEquals(BlurChoice.Automatic, settings.blurChoice.first())
        assertTrue("reduce_blur" in AccountKeys.DEVICE)
    }
}
