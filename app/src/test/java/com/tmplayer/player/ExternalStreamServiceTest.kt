package com.tmplayer.player

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The promise startForegroundService() makes (Sentry TMPLAYER-ANDROID-4T, Android 13): the service
 * is in the foreground as soon as it exists, and a start that only stops it still gets there first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExternalStreamServiceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the service is in the foreground the moment it is created, before any start command`() {
        val service = Robolectric.buildService(ExternalStreamService::class.java).create().get()
        assertNotNull(shadowOf(service).lastForegroundNotification)
        assertFalse(shadowOf(service).isForegroundStopped)
    }

    @Test
    fun `a start that only says stop still goes to the foreground first`() {
        val stop = Intent(context, ExternalStreamService::class.java).setAction("com.tmplayer.player.EXTERNAL_STOP")
        val controller = Robolectric.buildService(ExternalStreamService::class.java, stop).create().startCommand(0, 1)
        assertNotNull(shadowOf(controller.get()).lastForegroundNotification)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }
}
