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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SeriesProgress
import com.tmplayer.ui.browse.DetailListRow
import com.tmplayer.ui.browse.DetailRowFacts
import com.tmplayer.ui.browse.HomeSource
import com.tmplayer.ui.browse.HomeViewModel
import com.tmplayer.ui.browse.SavedCardShape
import com.tmplayer.ui.browse.SeriesArt
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun page(landscape: Boolean, width: Dp, font: Float, names: List<String> = this.names) {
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
                        // A film's card: the art and the mark, as the grids lay them; a portrait one's cover carries the name.
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            names.forEach { name ->
                                Box(Modifier.width(width).aspectRatio(if (landscape) 16f / 9f else 2f / 3f)) {
                                    if (landscape) {
                                        LandscapeArt(null, null, null, 0, CoverArt.of(1L, name), Modifier.fillMaxSize())
                                        LandscapeMark(name, null, Modifier.fillMaxSize())
                                    } else {
                                        GeneratedCover(CoverArt.of(1L, name).copy(title = name), Modifier.fillMaxSize(), compact = false, showTitle = true)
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

    private fun landscape(name: String, width: Dp, font: Float, clear: Dp = 6.dp, names: List<String> = this.names) {
        page(true, width, font, names)
        compose.waitForIdle()
        assertEquals(16f / 9f, shape(), 0.02f)
        compose.shot(name)
        clearOfTheTop(clear)
    }

    /** No name touches the top edge of its card, on a show's or a film's. */
    private fun clearOfTheTop(clear: Dp) {
        val titles = compose.onAllNodesWithTag(WIDE_CARD_TITLE_TAG, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(names.size * 2, titles.size)
        val cards = names.indices.map { compose.onNodeWithTag("card$it").fetchSemanticsNode().boundsInRoot }
        val height = cards.first().height
        // A film's card sits one row under the show's, the same height and one gap down.
        val tops = listOf(cards.first().top, cards.first().bottom + with(compose.density) { 12.dp.toPx() })
        for (title in titles) {
            val top = title.positionInRoot.y
            val cardTop = tops.last { it <= top + 0.5f }
            assertTrue("name at ${top - cardTop} px of $height", top - cardTop >= with(compose.density) { clear.toPx() })
        }
    }

    /** The smallest television card, a compact cover at the largest text. */
    @Test fun smallestTelevisionCard() = landscape("landscape-tv-compact-font2", 150.dp, 2f)

    /** A cold start: the saved shape holds until the setting is read, then the read one does. */
    @Test
    fun savedShapeUntilTheSettingIsRead() {
        val model = HomeViewModel(NoHomeSource)
        model.noteLandscape(true)
        var read by mutableStateOf<Boolean?>(null)
        var drawn: Boolean? = null
        compose.setContent {
            CompositionLocalProvider(LocalCardShapeRead provides read) {
                SavedCardShape(model) { drawn = LocalLandscapeCards.current }
            }
        }
        compose.waitForIdle()
        assertEquals(true, drawn)
        read = false
        compose.waitForIdle()
        assertEquals(false, drawn)
        assertEquals(false, model.savedLandscape.value)
    }

    /** A Details row's frame is 2:3, so what is drawn into it stays a portrait card. */
    @Test
    fun detailsRowKeepsPortraitArt() {
        compose.mainClock.autoAdvance = false
        var inside: Boolean? = null
        compose.setContent {
            CompositionLocalProvider(LocalLandscapeCards provides true) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.testTag("page").background(Tone.background).width(420.dp).padding(12.dp)) {
                        DetailListRow(
                            facts = DetailRowFacts(title = names.first(), year = 2019, runtime = "1 season, 1 ep"),
                            art = { art ->
                                inside = LocalLandscapeCards.current
                                SeriesArt(showNamed(names.first(), 1L), SeriesProgress(0, 1, null), art.testTag("rowArt"), compact = true, poster = true, clip = false)
                            },
                            large = false,
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.shot("landscape-details-row")
        assertEquals(false, inside)
        val art = compose.onNodeWithTag("rowArt", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(2f / 3f, (art.right - art.left) / (art.bottom - art.top), 0.02f)
        compose.onAllNodesWithTag(WIDE_CARD_TITLE_TAG, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun phone() = landscape("landscape-phone", 200.dp, 1f)

    @Test fun phoneLargeText() = landscape("landscape-phone-font13", 200.dp, 1.3f)

    // 8 dp, not 6: another machine's fonts draw the same names a few pixels taller.
    @Test fun phoneLargestText() = landscape("landscape-phone-font2", 200.dp, 2f, clear = 8.dp)

    @Test fun beyondTheLargestText() = landscape("landscape-phone-font215", 200.dp, 2.15f, clear = 8.dp)

    @Test fun smallestCardBeyondTheLargestText() = landscape("landscape-tv-compact-font215", 150.dp, 2.15f)

    /** Stacked marks over and under the letters, taller than any of the names above. */
    @Test fun tallLettersAtLargestText() = landscape(
        "landscape-phone-tall-font2", 200.dp, 2f, clear = 8.dp,
        names = listOf(
            "ที่นี่ผู้ใหญ่น้ำท่วมฟุ้งปู่ย่าตั้งใจอยู่ที่นี่ตลอดฤดูร้อนที่ยาวนาน",
            "မြန်မာနိုင်ငံ ခရီးသွားမှတ်တမ်း အပိုင်းရှည် ဒုတိယတွဲ",
            "ഒറ്റപ്പെട്ട ദ്വീപിലെ സ്ത്രീകളുടെ കഷ്ടപ്പാടുകൾ രണ്ടാം ഭാഗം",
        ),
    )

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

private object NoHomeSource : HomeSource {
    override suspend fun chatMedia(chatId: Long): List<com.tmplayer.data.MediaItem> = emptyList()
    override suspend fun recentMedia(): List<com.tmplayer.data.MediaItem> = emptyList()
    override suspend fun mediaItem(chatId: Long, messageId: Long): com.tmplayer.data.MediaItem? = null
    override suspend fun wholeOnDevice(item: com.tmplayer.data.MediaItem) = false
}
