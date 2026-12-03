package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.ShowMarks
import com.tmplayer.i18n.L
import com.tmplayer.ui.browse.ShowActions
import com.tmplayer.ui.browse.SeriesPanel
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.i18n.ProvideStrings
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HX108 on the desktop: holding an episode's card opens its menu, Mark this and earlier and Mark
 * following name how many episodes they change, a pick marks at once (the host's Undo line follows),
 * and a show page with no mark actions keeps the platform's own menu for the hold.
 */
@OptIn(ExperimentalTestApi::class)
class EpisodeMarksMenuTest {

    private var nextId = 1L

    private fun video(name: String): MediaItem {
        val id = nextId++
        return MediaItem(
            chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 400_000_000,
            durationSec = 2600, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = (1000 - id).toInt(), fileName = name,
        )
    }

    private val series = SeriesShelf.arrange((1..6).map { video("Harbour.Notes.S01E0$it.mkv") })
        .filterIsInstance<ShelfEntry.Show>().single().series

    @Test
    fun `a hold on an episode opens its marks, naming how many episodes, and a pick marks once`() = runComposeUiTest {
        val marked = mutableListOf<ShowMarks.Choice>()
        val more = mutableListOf<MediaItem>()
        setContent {
            ProvideStrings {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(1280.dp, 900.dp)) {
                        SeriesPanel(
                            series, SeriesWatch(point = { null }, finished = { false }), onPlay = {},
                            modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 32.dp),
                            onLongClick = { more += it },
                            showActions = ShowActions(onMark = { marked += it }, chatTitle = "Shows"),
                        )
                    }
                }
            }
        }
        // The page holds its first frame up to 200 ms for the caches (rememberFirstPaint).
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performScrollToIndex(4)
        waitForIdle()
        onAllNodesWithText("S1 E3", substring = true)[0].performTouchInput { longClick() }
        waitForIdle()
        onNodeWithText(L.seriesMarkThrough).assertExists()
        onNodeWithText(L.seriesMarkFollowing).assertExists()
        onAllNodesWithText(L.messages.seriesEpisodesCount(3)).assertCountEquals(2)
        // The video's own menu is one line away, and was not opened by the hold.
        assertTrue(more.isEmpty())

        onNodeWithText(L.seriesMarkThrough).performClick()
        waitForIdle()
        assertEquals(listOf(ShowMarks.Scope.Through to 3), marked.map { it.scope to it.count })
        onAllNodesWithText(L.seriesMarkThrough).assertCountEquals(0)

        onAllNodesWithText("S1 E3", substring = true)[0].performTouchInput { longClick() }
        waitForIdle()
        onNodeWithText(L.commonMoreOptions).performClick()
        waitForIdle()
        assertEquals(1, more.size)
        assertEquals(1, marked.size)
    }

    @Test
    fun `without mark actions the hold is the platform's menu, as it was`() = runComposeUiTest {
        val more = mutableListOf<MediaItem>()
        setContent {
            ProvideStrings {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(1280.dp, 900.dp)) {
                        SeriesPanel(
                            series, SeriesWatch(point = { null }, finished = { false }), onPlay = {},
                            modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 32.dp),
                            onLongClick = { more += it },
                        )
                    }
                }
            }
        }
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performScrollToIndex(4)
        waitForIdle()
        onAllNodesWithText("S1 E3", substring = true)[0].performTouchInput { longClick() }
        waitForIdle()
        assertEquals(1, more.size)
        onAllNodesWithText(L.seriesMarkThrough).assertCountEquals(0)
    }
}
