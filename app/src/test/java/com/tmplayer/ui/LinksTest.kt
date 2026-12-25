package com.tmplayer.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LinksTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val started get() = shadowOf(activity).nextStartedActivity

    private val session = "android.support.customtabs.extra.SESSION"

    /** Past the time in which a second press counts as the first. */
    @Before
    fun later() {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
    }

    @Test
    fun `an information page opens as a tab in the screen's own task, in the app's colours`() {
        LinkGround.argb = 0xFF101014.toInt()
        LinkGround.dark = true
        // A theme wrapper around the activity, as Compose hands out.
        assertTrue(openWeb(ContextWrapper(activity), "https://tmplayer.org/privacy/"))
        val intent = started
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertTrue(intent.extras!!.containsKey(session))
        assertNull(intent.extras!!.getBinder(session))
        assertEquals(0xFF101014.toInt(), intent.getIntExtra("android.support.customtabs.extra.TOOLBAR_COLOR", 0))
        assertEquals(2, intent.getIntExtra("androidx.browser.customtabs.extra.COLOR_SCHEME", 0))
        assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun `an outside address, and any address from others, gets no tab`() {
        assertTrue(openWeb(activity, "https://t.me/tmplayer_chat"))
        assertFalse(started.hasExtra(session))
        assertTrue(openWeb(activity, "https://tmplayer.org/", outside = true))
        val intent = started
        assertFalse(intent.hasExtra(session))
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `two presses open one tab, and a later one opens again`() {
        assertTrue(openWeb(activity, "https://tmplayer.org/legal/"))
        assertTrue(openWeb(activity, "https://tmplayer.org/legal/"))
        started
        assertNull(started)
        later()
        assertTrue(openWeb(activity, "https://tmplayer.org/legal/"))
        assertEquals("https://tmplayer.org/legal/", started.dataString)
    }

    @Test
    fun `with nothing to open it, it says so, and the next press tries again`() {
        val none = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                throw ActivityNotFoundException()
            }
        }
        assertFalse(openWeb(none, "https://tmplayer.org/support/"))
        assertFalse(openWeb(none, "https://tmplayer.org/support/"))
        // The shared screens are told by a throw, as Compose's own handler does.
        assertThrows(IllegalArgumentException::class.java) { AppUriHandler(none).openUri("https://tmplayer.org/translate/") }
    }
}
