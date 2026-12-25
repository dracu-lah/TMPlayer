package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.Cover
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The television detail page's description reads on any picture: 4.5:1 against a white one all
 * the way to the end of its column, while the far end of the picture is left as it is.
 */
class TvStoryContrastTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun descriptionReadsOverAWhitePictureToTheEndOfItsColumn() {
        var ink = Color.Unspecified
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalTvRowOverride provides true) {
                TmMaterialTheme(dark = true) {
                    ink = Tone.text
                    Box(Modifier.size(960.dp, 400.dp).testTag("stage")) {
                        PageBackdrop(
                            BackdropSource(null, 0, Cover("x", null, 0)),
                            Modifier.size(960.dp, 400.dp),
                            fromStart = true,
                            art = Modifier.drawWithContent { drawRect(Color.White) },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        val map = compose.onNodeWithTag("stage").captureToImage().toPixelMap()
        val textEnd = (Tv.SafeH + TV_STORY_WIDTH - 6.dp).value.toInt()
        for (x in Tv.SafeH.value.toInt()..textEnd step 8) {
            val ratio = (ink.luminance() + 0.05f) / (map[x, 120].luminance() + 0.05f)
            assertTrue("$ratio:1 at $x of $textEnd", ratio >= 4.5f)
        }
        assertTrue("the far end stays bright: ${map[950, 120]}", map[950, 120].red >= 0.95f)
    }
}
