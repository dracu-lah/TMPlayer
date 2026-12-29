package com.tmplayer.ui.browse

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.i18n.L
import com.tmplayer.online.KnownMedia
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaSeason
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * The episode list on the page of an episode whose show the app has read no more of: the chat is
 * searched before anything is called missing, and the open episode never is.
 */
@OptIn(ExperimentalTestApi::class)
class SeasonsSectionTest {

    private val telegram = WholeSeries.search

    private fun video(id: Long, name: String, chat: Long) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 800_000_000, durationSec = 3000,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    private val extras = MetaExtras(seasonList = listOf(MetaSeason(1, 3, "2020-01-01"), MetaSeason(2, 3, "2021-01-01")))

    @Before
    fun nothingKnown() = KnownMedia.clear()

    @After
    fun putBack() {
        WholeSeries.search = telegram
        KnownMedia.clear()
    }

    private fun page(items: List<MediaItem>) = MediaPage(items, MediaCursors(), endReached = true)

    private fun ComposeUiTest.open(item: MediaItem) {
        PageQueries.cache.remove { it == QueryKey.SeriesOf(item.id) }
        setContent { TmMaterialTheme(dark = true) { SeasonsSection(item, meta = null, extras = extras, onOpenItem = {}) } }
    }

    private fun ComposeUiTest.untilText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `a lone episode in two versions is there, and the rest is missing only once the chat was searched`() = runComposeUiTest {
        val copies = listOf(video(1, "Harbour.Lights.S02E02.1080p.mkv", 51), video(2, "Harbour.Lights.S02E02.720p.mkv", 51))
        KnownMedia.note(copies)
        val answer = CompletableDeferred<MediaPage?>()
        WholeSeries.search = { _, _, _, _ -> answer.await() }
        open(copies[0])
        untilText(L.detailLookingForMore)
        onNodeWithText(L.detailInChatCount(1, 3)).assertExists()
        onAllNodesWithText(L.detailMissingBadge).assertCountEquals(0)
        onAllNodesWithText(L.detailNotInChat).assertCountEquals(0)

        answer.complete(page(copies + video(3, "Harbour.Lights.S02E01.mkv", 51)))
        untilText(L.detailMissingCount(1))
        onNodeWithText(L.detailInChatCount(2, 3)).assertExists()
        onAllNodesWithText(L.detailMissingBadge).assertCountEquals(1)
    }

    @Test
    fun `a chat that could not be searched is not said to lack anything`() = runComposeUiTest {
        WholeSeries.search = { _, _, _, _ -> null }
        open(video(1, "Harbour.Lights.S02E02.mkv", 52))
        untilText(L.detailMoreUnknown)
        onNodeWithText(L.detailInChatCount(1, 3)).assertExists()
        onAllNodesWithText(L.detailMissingBadge).assertCountEquals(0)
        onAllNodesWithText(L.detailNotInChat).assertCountEquals(0)
    }

    @Test
    fun `a video that is no episode of the show lists nothing`() = runComposeUiTest {
        val show = com.tmplayer.online.MetaInfo(
            provider = com.tmplayer.online.MetaProvider.Tmdb, id = "1", kind = com.tmplayer.online.MetaKind.Show, title = "Harbour Lights",
        )
        setContent { TmMaterialTheme(dark = true) { SeasonsSection(video(1, "Harbour Lights.mkv", 53), show, extras, onOpenItem = {}) } }
        waitForIdle()
        onAllNodesWithText(L.detailMissingBadge).assertCountEquals(0)
        onAllNodesWithText(L.detailNotInChat).assertCountEquals(0)
    }
}
