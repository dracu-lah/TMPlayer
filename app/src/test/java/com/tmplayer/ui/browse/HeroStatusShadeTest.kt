package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** White status icons over a white hero: the shade takes the picture down behind them and no further. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-xxhdpi")
class HeroStatusShadeTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the status icons stand on a darkened picture and the rest is untouched`() {
        rule.setContent {
            Box(Modifier.size(100.dp, 100.dp).background(Color.White).testTag("hero")) { HeroStatusShade(32.dp) }
        }
        rule.waitForIdle()
        val bitmap = rule.onNodeWithTag("hero").captureToImage().asAndroidBitmap()
        val density = rule.activity.resources.displayMetrics.density
        fun red(dp: Int) = android.graphics.Color.red(bitmap.getPixel(bitmap.width / 2, (dp * density).toInt()))
        assertTrue("behind the clock: ${red(12)}", red(12) < 170)
        assertTrue("just below the status bar: ${red(34)}", red(34) == 255)
        assertTrue("further down: ${red(60)}", red(60) == 255)
    }

    @Test
    fun `with no status bar over the picture there is no shade`() {
        rule.setContent {
            Box(Modifier.size(100.dp, 100.dp).background(Color.White)) { HeroStatusShade(0.dp) }
        }
        rule.onNodeWithTag(HERO_STATUS_SHADE_TAG).assertDoesNotExist()
    }
}
