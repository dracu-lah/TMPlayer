package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.online.MetaExtras
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A phone's carousel facts: the score opens the one line, and only genres and the kind give way. */
class FeaturedFactsRowTest {

    @get:Rule
    val compose = createComposeRule()

    private var width by mutableStateOf(393)
    private var font by mutableStateOf(1f)
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private var extras by mutableStateOf<MetaExtras?>(null)

    private val pick = FeaturedPick(
        ShelfEntry.File(
            MediaItem(
                chatId = 1, messageId = 1, fileId = 1, title = "A Quiet Harbour 2024", sizeBytes = 1,
                durationSec = 130 * 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
                fileName = "A.Quiet.Harbour.2024.mkv",
            ),
        ),
    )

    private val scored = MetaExtras(genres = listOf("Drama", "Thriller"), runtimeMin = 130, rating = 8.1)

    private fun show() = compose.setContent {
        TmMaterialTheme(dark = true) {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, font),
                LocalLayoutDirection provides direction,
            ) {
                // The page's 16 dp at each side.
                Box(Modifier.width((width - 32).dp)) {
                    FeaturedInfo(pick, meta = null, extras = extras, scoreOnFacts = true)
                }
            }
        }
    }

    private fun bounds(text: String): Rect? = compose
        .onAllNodes(hasText(text, substring = true), useUnmergedTree = true)
        .fetchSemanticsNodes().singleOrNull()?.boundsInRoot

    private fun row(): Rect = compose
        .onAllNodes(androidx.compose.ui.test.hasTestTag(FEATURED_FACTS_TAG), useUnmergedTree = true)
        .fetchSemanticsNodes().single().boundsInRoot

    private fun star(): Rect? = compose
        .onAllNodes(androidx.compose.ui.test.hasContentDescription("8.1", substring = true), useUnmergedTree = true)
        .fetchSemanticsNodes().singleOrNull()?.boundsInRoot

    @Test
    fun atEveryWidthAndTextSizeTheScoreYearAndLengthStay() {
        extras = scored
        show()
        for (w in listOf(320, 360, 393)) for (f in listOf(1f, 1.3f, 2f)) {
            width = w
            font = f
            compose.waitForIdle()
            val at = "$w at $f"
            val row = row()
            val score = checkNotNull(star()) { "no score at $at" }
            val year = checkNotNull(bounds("2024")) { "no year at $at" }
            val length = checkNotNull(bounds("2h")) { "no length at $at" }
            for (part in listOf(score, year, length)) {
                assertTrue("$at: $part outside $row", part.left >= row.left && part.right <= row.right + 0.5f)
            }
            assertTrue("$at: the score does not come first", score.left < year.left || score.top < year.top)
            // Drama goes before the kind ("Video" or "Series"), Thriller before Drama.
            if (bounds("Thriller") != null) assertTrue(at, bounds("Drama") != null)
            if (bounds("Drama") != null) assertTrue(at, bounds("Video") != null)
            if (f == 1f) assertEquals("$at: not one line", year.top, length.top, 0.5f)
        }
    }

    @Test
    fun theNarrowestLargestLineDropsBothGenres() {
        extras = scored
        width = 320
        font = 2f
        show()
        compose.waitForIdle()
        assertEquals(null, bounds("Drama"))
        assertEquals(null, bounds("Thriller"))
    }

    @Test
    fun withNoScoreTheLineStartsAtTheYear() {
        extras = scored.copy(rating = null)
        show()
        compose.waitForIdle()
        assertEquals(null, star())
        val year = checkNotNull(bounds("2024"))
        assertEquals(row().left, year.left, 0.5f)
    }

    @Test
    fun aLateScoreMovesNothingUnderOrAboveIt() {
        show()
        compose.waitForIdle()
        val before = row()
        extras = scored
        compose.waitForIdle()
        assertTrue(star() != null)
        assertEquals(before.top, row().top, 0f)
        assertEquals(before.height, row().height, 0f)
    }

    @Test
    fun rightToLeftTheScoreIsAtTheRight() {
        extras = scored
        direction = LayoutDirection.Rtl
        show()
        compose.waitForIdle()
        assertTrue(checkNotNull(star()).left > checkNotNull(bounds("2024")).left)
    }
}
