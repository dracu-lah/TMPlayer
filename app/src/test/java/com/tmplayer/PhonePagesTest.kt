package com.tmplayer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's page changes: leaving a page that opens with no travel dims nothing already on screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class PhonePagesTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.level = Effects.Full
    }

    @Test
    fun `the page left stays whole as the next one starts`() {
        var screen by mutableStateOf<Screen>(Screen.About)
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black).testTag("window")) {
                PhonePages(screen, pickedTab = null, reducedMotion = false, endSign = 1) { shown ->
                    Box(Modifier.fillMaxSize().background(if (shown == Screen.About) Color.Red else Color.Blue))
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            screen = Screen.Settings
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val image = compose.onNodeWithTag("window").captureToImage().toPixelMap()
        val middle = image[image.width / 2, image.height / 2]
        assertEquals("the whole host was dimmed: $middle", true, middle.red > 0.6f || middle.blue > 0.6f)
    }

    /** The leaving page's left edge 60 ms into Back from a folder, and whether it is gone by the end. */
    private fun closeFolder(reducedMotion: Boolean): Pair<Float, Boolean> {
        var screen by mutableStateOf<Screen>(Screen.Folder(3))
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                PhonePages(screen, pickedTab = null, reducedMotion = reducedMotion, endSign = 1) { shown ->
                    Box(Modifier.fillMaxSize().testTag(if (shown is Screen.Folder) "folder" else "home"))
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            screen = Screen.Chats
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(60)
        compose.onNodeWithTag("home").assertExists()
        val left = compose.onNodeWithTag("folder").fetchSemanticsNode().positionInRoot.x
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.advanceTimeByFrame()
        val gone = compose.onAllNodesWithTag("folder").fetchSemanticsNodes().isEmpty()
        return left to gone
    }

    @Test
    fun `the page a Back gesture left is whole again when opened before the change ends`() {
        var screen by mutableStateOf<Screen>(Screen.Folder(3))
        val pageBack = mutableFloatStateOf(0f)
        compose.setContent {
            PhonePages(screen, pickedTab = null, reducedMotion = false, endSign = 1, pageBack = pageBack) { Box(Modifier.fillMaxSize()) }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        fun show(next: Screen) = compose.runOnUiThread {
            screen = next
            Snapshot.sendApplyNotifications()
        }
        compose.runOnUiThread {
            pageBack.floatValue = 1f
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        show(Screen.Chats)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(60)
        show(Screen.Folder(3))
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0f, pageBack.floatValue)
    }

    @Test
    fun `a folder leaves the way it came`() {
        val (left, gone) = closeFolder(reducedMotion = false)
        assertTrue("the folder did not move toward the end: $left", left > 0f)
        assertTrue(gone)
    }

    @Test
    fun `a folder leaves with a fade and no move when motion is reduced`() {
        val (left, gone) = closeFolder(reducedMotion = true)
        assertEquals(0f, left)
        assertTrue(gone)
    }
}
