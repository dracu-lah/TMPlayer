package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.Translator
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The video page and its menus say each fact once. */
@OptIn(ExperimentalTestApi::class)
class DetailWordsTest {

    private val s = Translator.english()

    @Before
    fun still() {
        Motion.reduced = true
    }

    @After
    fun moving() {
        Motion.reduced = false
    }

    private val item = MediaItem(
        chatId = 7, messageId = 9, fileId = 9, title = "Harbour.Notes.2020.1080p.HEVC.DDP5.1.mkv", sizeBytes = 900_000_000,
        durationSec = 3000, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000,
        fileName = "Harbour.Notes.2020.1080p.HEVC.DDP5.1.mkv",
    )

    private fun match(title: String, year: Int?) = MetaInfo(provider = MetaProvider.Tmdb, id = "1", kind = MetaKind.Film, title = title, year = year)

    @Test
    fun `the match is named only when its name or year differs from the file`() {
        assertNull(matchedAsLine(match("Harbour Notes", 2020), item, s))
        assertNull(matchedAsLine(match("HARBOUR  Notes!", null), item, s))
        assertEquals(s.detailMatchedAs("Harbour Lights", "2020"), matchedAsLine(match("Harbour Lights", 2020), item, s))
        assertEquals(s.detailMatchedAs("Harbour Notes", "1998"), matchedAsLine(match("Harbour Notes", 1998), item, s))
        // No match: nothing about the file name.
        assertNull(matchedAsLine(null, item, s))
    }

    @Test
    fun `a video from a chat that forbids saving has no line about it, only the greyed Download`() = runComposeUiTest {
        val rows = listOf(
            DetailRow(DetailAction.Play, s.commonPlay, TmIcons.Play, onSelect = {}),
            detailRow(DetailAction.DownloadNotAllowed, s, null, "Archive", onSelect = {}),
        )
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFloatingChromeOverride provides true) {
                    MediaDetailScreen(item.copy(canBeSaved = false), "Archive", null, false, rows, onClose = {}, modifier = Modifier.fillMaxSize())
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(s.gridDownload, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText(s.detailProtected).assertCountEquals(0)
        // Nor the line on what was read from the file name.
        onAllNodesWithText(s.detailFromNameNote).assertCountEquals(0)
    }

    @Test
    fun `a phone's More sheet is one line a row, keeping the room left`() = runComposeUiTest {
        val rows = listOf(
            detailRow(DetailAction.AddToList, s, null, "Archive", onSelect = {}),
            detailRow(DetailAction.Download, s, null, "Archive", onSelect = {}, free = "4 GB free"),
        )
        setContent { TmMaterialTheme(dark = true) { DetailMoreSheet(title = "Harbour Notes", rows = rows, onDismiss = {}, oneLine = true) } }
        onAllNodesWithText(s.listsAddToDetail).assertCountEquals(0)
        onNodeWithText("4 GB free").assertExists()
        // A screen reader still hears the whole line.
        onNode(hasContentDescription(s.listsAddToDetail, substring = true)).assertExists()
    }

    @Test
    fun `a phone's show menu drops the second lines and keeps the count`() = runComposeUiTest {
        val episodes = (1..3).map { item.copy(messageId = 30L + it, fileId = 30 + it, title = "Harbour.Notes.S01E0$it.mkv", fileName = "Harbour.Notes.S01E0$it.mkv") }
        val series = SeriesShelf.arrange(episodes).filterIsInstance<ShelfEntry.Show>().single().series
        val actions = ShowActions(watchLater = false, onWatchLater = {}, onAddToList = {}, chatTitle = "Archive", onOpenChat = {})
        setContent { TmMaterialTheme(dark = true) { ShowMenu(series, SeriesWatch({ null }, { false }), actions, onDismiss = {}, onOpen = {}, oneLine = true) } }
        onAllNodesWithText(s.detailWatchLaterAddDetail).assertCountEquals(0)
        onAllNodesWithText(s.listsAddToDetail).assertCountEquals(0)
        onAllNodesWithText(s.detailOpenChatDetail).assertCountEquals(0)
        onNodeWithText(s.seriesSummary(1, 3)).assertExists()
    }
}
