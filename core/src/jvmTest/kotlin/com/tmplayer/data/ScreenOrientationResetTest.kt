package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

/**
 * Movies and shows open sideways for everybody (user, 2026-12-07): a rotation choice saved before
 * that is dropped once, and only a press of the rotate button after it is remembered.
 */
class ScreenOrientationResetTest {

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-orient").resolve(SettingsStore.FILE_NAME).toFile()),
    )

    @Test
    fun `a choice saved before the reset is dropped once`() = runBlocking {
        val settings = store()
        settings.setScreenOrientation("Portrait")
        assertNull(settings.screenOrientationNow())
        // Read again, it stays gone.
        assertNull(settings.screenOrientationNow())
    }

    @Test
    fun `a choice made after the reset is remembered`() = runBlocking {
        val settings = store()
        assertNull(settings.screenOrientationNow())
        settings.setScreenOrientation("Follow")
        assertEquals("Follow", settings.screenOrientationNow())
    }

    @Test
    fun `a fresh install has no saved choice`() = runBlocking {
        assertNull(store().screenOrientationNow())
    }
}
