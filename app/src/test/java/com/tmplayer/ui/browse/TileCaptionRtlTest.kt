package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A card's second line in Arabic kept "270" at one end and its unit at the other (TV walk, 2026-12-24). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TileCaptionRtlTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun rightToLeftEachFactIsOneIsolatedRun() {
        val size = "270 \u0645.\u0628"
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    TileCaption("Weekend Clips  \u00B7  $size", TextStyle.Default, { Color.White })
                }
            }
        }
        rule.onNodeWithText("\u2068Weekend Clips\u2069  \u00B7  \u2068$size\u2069").assertExists()
    }
}
