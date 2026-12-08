package com.tmplayer.data

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/**
 * The notification question in context ([FirstUseAsks], 2026-12-08): at the first download or the
 * first finished video, once, with one line on why before the system's question and one on the way
 * back after a no. The first run's notifications page is gone, so nothing else asks by itself.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class NotificationAskOnceTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private var launched = 0

    @After
    fun tearDown() {
        NotificationAsk.launcher = null
        FirstUseAsks.reset()
        app.getSharedPreferences("once", 0).edit().clear().apply()
    }

    private fun wire() {
        launched = 0
        NotificationAsk.launcher = { launched++ }
    }

    @Test
    @Config(sdk = [33])
    fun theLineOnWhyComesFirstThenTheSystemsQuestionOnce() {
        wire()
        assertTrue(NotificationAsk.requestOnce(rule.activity, "why", "way back"))
        assertEquals("why", ShadowToast.getTextOfLatestToast())
        assertEquals("the line is read before the question covers it", 0, launched)
        assertTrue("the shell is told a first use question is up", FirstUseAsks.up)
        // The question follows a moment later.
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(1, launched)
        // A second ask while the first is on its way, or after an answer, does nothing.
        assertFalse(NotificationAsk.requestOnce(rule.activity, "why", "way back"))
        NotificationAsk.answered(rule.activity, granted = true)
        assertFalse(FirstUseAsks.up)
        assertFalse(NotificationAsk.requestOnce(rule.activity, "why", "way back"))
        assertEquals(1, launched)
    }

    @Test
    @Config(sdk = [33])
    fun aNoShowsTheWayBackOnce() {
        wire()
        assertTrue(NotificationAsk.requestOnce(rule.activity, "why", "way back"))
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        NotificationAsk.answered(rule.activity, granted = false)
        assertEquals("way back", ShadowToast.getTextOfLatestToast())
        assertTrue(NotificationAsk.asked(rule.activity))
        assertFalse("never again by itself", NotificationAsk.requestOnce(rule.activity, "why", "way back"))
    }

    @Test
    @Config(sdk = [33])
    fun anythingAskedBeforeIsNotAskedAgain() {
        // The old first run page, the Settings switch or an earlier install wrote the mark.
        wire()
        NotificationAsk.answered(rule.activity)
        assertFalse(NotificationAsk.requestOnce(rule.activity, "why", "way back"))
        assertEquals(0, launched)
        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test
    @Config(sdk = [32])
    fun androidTwelveAndOlderHaveNoQuestionSoNothingIsSaid() {
        wire()
        assertFalse(NotificationAsk.requestOnce(rule.activity, "why", "way back"))
        assertEquals(0, ShadowToast.shownToastCount())
        assertFalse(FirstUseAsks.up)
        assertEquals(0, launched)
    }

    @Test
    @Config(sdk = [33])
    fun aContextThatIsNotAnActivityIsLeftAlone() {
        // The background download planner has only the application: no window for the question.
        wire()
        assertFalse(NotificationAsk.requestOnce(app, "why", "way back"))
        assertEquals(0, launched)
        assertFalse(shadowOf(app).nextStartedActivity != null)
    }
}
