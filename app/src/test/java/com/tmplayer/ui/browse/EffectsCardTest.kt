package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.TmTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Home's weak device card: the D-pad path through it and a picture of it on each screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EffectsCardTest {

    @get:Rule
    val rule = createComposeRule()

    private var used = 0

    private fun show(above: FocusRequester) {
        rule.setContent {
            TmTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        androidx.compose.material3.Button(onClick = {}, modifier = Modifier.focusRequester(above)) { androidx.compose.material3.Text("Carousel") }
                        EffectsCard(onUse = { used++ }, onClose = {}, start = 48.dp, end = 48.dp)
                        androidx.compose.material3.Button(onClick = {}) { androidx.compose.material3.Text("Row") }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val out = File("../design/animations-setting-2026-12-23").apply { mkdirs() }
        rule.onRoot().captureToImage().asAndroidBitmap().let { bitmap ->
            File(out, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-television-mdpi")
    fun `on a television Down reaches it, OK answers and the remote goes on to the row`() {
        val above = FocusRequester()
        show(above)
        rule.runOnIdle { above.requestFocus() }
        rule.onNodeWithText("Carousel").assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithText(L.settingsEffectsCardUse).assertIsFocused()
        shot("card-tv-540.png")
        rule.onNodeWithText(L.settingsEffectsCardUse).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(1, used)
        rule.onNodeWithText("Row").assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-television-xhdpi")
    fun `card at 1080p`() {
        show(FocusRequester())
        shot("card-tv-1080.png")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xhdpi")
    fun `card on a phone`() {
        show(FocusRequester())
        shot("card-phone.png")
    }
}
