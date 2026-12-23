package com.tmplayer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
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
}
