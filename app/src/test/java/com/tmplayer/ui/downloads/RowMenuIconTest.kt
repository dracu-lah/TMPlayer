package com.tmplayer.ui.downloads

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The icons of a row's More menu are seen on the dark theme. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class RowMenuIconTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @Test fun `the share icon is drawn light`() {
        rule.setContent {
            TMPlayerTheme { Box(Modifier.background(Tone.background)) { RowMenuIcon(TmIcons.Share, danger = false) } }
        }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val light = (0 until bitmap.width).any { x ->
            (0 until bitmap.height).any { y -> android.graphics.Color.luminance(bitmap.getPixel(x, y)) > 0.4f }
        }
        assertTrue("no light pixel", light)
    }
}
