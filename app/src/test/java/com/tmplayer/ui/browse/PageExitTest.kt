package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page left behind outlives the slide, unseen and untouchable, and is gone soon after it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port")
class PageExitTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    /** Root() needs a signed in Telegram to run, so its use of the two is read from the source. */
    @Test
    fun `the phone's bar pages use the exit and go deaf`() {
        val source = java.io.File("src/main/java/com/tmplayer/MainActivity.kt").readText()
        val pages = source.substringBefore("label = \"phoneScreen\"").substringAfterLast("AnimatedContent(") +
            source.substringAfter("label = \"phoneScreen\"").substringBefore("TelegramLinkHost(")
        assertTrue("barPageExit()" in pages)
        assertTrue(".deafWhile {" in pages)
    }

    @Test
    fun `the old page is composed until the slide ends and takes no touch`() {
        var page by mutableIntStateOf(0)
        var gone = false
        var clicks = 0
        rule.setContent {
            AnimatedContent(
                targetState = page,
                transitionSpec = { fadeIn(Motion.standard(Motion.Normal)) togetherWith barPageExit() },
                label = "test",
            ) { shown ->
                Box(Modifier.size(200.dp).deafWhile { transition.targetState == EnterExitState.PostExit }) {
                    if (shown == 0) {
                        DisposableEffect(Unit) { onDispose { gone = true } }
                        Box(Modifier.testTag("old").size(200.dp).clickable { clicks++ })
                    }
                }
            }
        }
        rule.onNodeWithTag("old").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(1, clicks)
        rule.mainClock.autoAdvance = false
        // Sent at once, so the slide starts on the next frame and the times below are its own.
        rule.runOnUiThread {
            page = 1
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeBy(190)
        assertFalse(gone)
        rule.onNodeWithTag("old").performTouchInput { click() }
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, clicks)
        var more = 0
        while (!gone && more < 2000) {
            rule.mainClock.advanceTimeByFrame()
            more += 16
        }
        assertTrue("gone $more ms later", more <= 112)
        rule.mainClock.autoAdvance = true
    }
}
