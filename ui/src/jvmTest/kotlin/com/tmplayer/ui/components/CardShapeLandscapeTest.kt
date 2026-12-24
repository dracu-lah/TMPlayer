package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SeriesProgress
import com.tmplayer.ui.browse.SeriesArt
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Card shape set to Landscape: a poster card is 16:9 with its name on the art; Portrait stays 2:3. */
class CardShapeLandscapeTest {
    @get:Rule
    val compose = createComposeRule()

    private val names = listOf(
        "Harbour Notes and the very long name of the season that follows it",
        "ملاحظات الميناء والموسم الطويل جدا الذي يليه",
        "തുറമുഖത്തെ കുറിപ്പുകളും അതിന് ശേഷമുള്ള നീണ്ട കാലവും",
    )

    private fun page(landscape: Boolean, width: Dp, font: Float) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalLandscapeCards provides landscape, LocalDensity provides Density(density.density, font)) {
                TmMaterialTheme(dark = true) {
                    Column(Modifier.testTag("page").background(Tone.background).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            names.forEachIndexed { i, name ->
                                SeriesArt(showNamed(name, i + 1L), SeriesProgress(0, 1, null), Modifier.width(width).testTag("card$i"), poster = true)
                            }
                        }
                        // A film's card: the art and the mark, as the grids lay them.
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            names.forEach { name ->
                                if (landscape) {
                                    Box(Modifier.width(width).aspectRatio(16f / 9f)) {
                                        LandscapeArt(null, null, null, 0, CoverArt.of(1L, name), Modifier.fillMaxSize())
                                        LandscapeMark(name, null, Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                        CardSkeleton(rememberShimmer(), width, poster = true, caption = CardCaption.entries.first())
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
    }

    private fun shape(): Float {
        val bounds = compose.onNodeWithTag("card0").getBoundsInRoot()
        return (bounds.right - bounds.left) / (bounds.bottom - bounds.top)
    }

    private fun landscape(name: String, width: Dp, font: Float) {
        page(true, width, font)
        compose.waitForIdle()
        assertEquals(16f / 9f, shape(), 0.02f)
        compose.shot(name)
    }

    @Test fun phone() = landscape("landscape-phone", 200.dp, 1f)

    @Test fun phoneLargeText() = landscape("landscape-phone-font13", 200.dp, 1.3f)

    @Test fun phoneLargestText() = landscape("landscape-phone-font2", 200.dp, 2f)

    @Test fun television() = landscape("landscape-tv", 208.dp, 1f)

    @Test fun desktop() = landscape("landscape-desktop", 260.dp, 1f)

    @Test
    fun portraitKeepsTwoByThree() {
        page(false, 126.dp, 1f)
        compose.waitForIdle()
        assertEquals(2f / 3f, shape(), 0.02f)
        compose.shot("portrait-long-names")
    }
}
