package com.tmplayer.ui.settings

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The question before a heavy effect the television has off for speed: Keep off has the remote first. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SpeedAskTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    @Test
    fun `Keep off is focused first and nothing is turned on by opening it`() {
        FormFactor.override(true)
        var turnedOn = 0
        rule.setContent {
            TmMaterialTheme(dark = true) {
                SpeedAskDialog(SpeedAsk("Turn on animations?") { turnedOn++ }, onClose = {})
            }
        }
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
        }
        rule.waitForIdle()
        rule.onNode(hasText("Keep off")).assertIsFocused()
        assertEquals(0, turnedOn)
    }
}
