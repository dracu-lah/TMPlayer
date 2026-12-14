package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * T3.23: episode stills and cast photos fade in independently over [Motion.Normal] as each arrives
 * (no group swap), while cached images on mount and TV render at once without fading.
 */
class FadeOverTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    private fun redChannelAtCenter(tag: String): Int {
        val img = compose.onNodeWithTag(tag).captureToImage().toAwtImage()
        val rgb = img.getRGB(img.width / 2, img.height / 2)
        return (rgb shr 16) and 0xFF
    }

    @Test
    fun `cached target draws at full opacity on frame one while late target fades independently over Motion Normal`() {
        var first by mutableStateOf("cached")
        var second by mutableStateOf("empty")

        compose.mainClock.autoAdvance = false
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Column {
                    FadeOver(target = first, modifier = Modifier.size(40.dp).testTag("first")) { state ->
                        Box(Modifier.size(40.dp).background(if (state == "cached") Color.Red else Color.Black))
                    }
                    FadeOver(target = second, modifier = Modifier.size(40.dp).testTag("second")) { state ->
                        Box(Modifier.size(40.dp).background(if (state == "loaded") Color.Red else Color.Black))
                    }
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()

        // Cached image on mount: drawn at full opacity immediately (no fade).
        assertTrue("cached image starts at full red", redChannelAtCenter("first") >= 245)
        assertEquals("unloaded slot starts black", 0, redChannelAtCenter("second"))

        // Second image arrives later: fades independently over Motion.Normal without disturbing the first.
        second = "loaded"
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy((Motion.Normal / 6).toLong())
        val midRed = redChannelAtCenter("second")
        assertTrue("mid-fade opacity is between 0 and full ($midRed)", midRed in 20..240)
        assertTrue("first cached slot stays untouched ($first)", redChannelAtCenter("first") >= 245)

        compose.mainClock.advanceTimeBy(Motion.Normal.toLong() + 32L)
        assertTrue("fade completes at full red", redChannelAtCenter("second") >= 245)
    }

    @Test
    fun `television focus style snaps late images immediately with zero fade`() {
        var state by mutableStateOf("empty")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFocusStyle provides FocusStyle.tv(highContrast = false)) {
                TmMaterialTheme(dark = true) {
                    FadeOver(target = state, modifier = Modifier.size(40.dp).testTag("tv-slot")) { current ->
                        Box(Modifier.size(40.dp).background(if (current == "loaded") Color.Red else Color.Black))
                    }
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        state = "loaded"
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertTrue("TV snaps immediately without mid-fade", redChannelAtCenter("tv-slot") >= 245)
    }
}
