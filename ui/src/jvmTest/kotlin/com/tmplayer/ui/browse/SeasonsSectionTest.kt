package com.tmplayer.ui.browse

import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import com.tmplayer.ui.components.LocalToastHost
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.i18n.L
import com.tmplayer.online.KnownMedia
import com.tmplayer.online.MetaEpisode
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetaSeason
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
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

    private val show = MetaInfo(provider = MetaProvider.Tmdb, id = "1", kind = MetaKind.Show, title = "Harbour Lights")

    private val extras = MetaExtras(seasonList = listOf(MetaSeason(1, 3, "2020-01-01"), MetaSeason(2, 3, "2021-01-01")))

    @Before
    fun nothingKnown() {
        // The toast's queue runs on Main, which a test has only when it says so.
        Dispatchers.setMain(Dispatchers.Unconfined)
        KnownMedia.clear()
    }

    @After
    fun putBack() {
        WholeSeries.search = telegram
        KnownMedia.clear()
        Dispatchers.resetMain()
    }

    private fun page(items: List<MediaItem>) = MediaPage(items, MediaCursors(), endReached = true)

    private val toasts = SnackbarHostState()

    private fun ComposeUiTest.open(item: MediaItem) {
        PageQueries.cache.remove { it == QueryKey.SeriesOf(item.id) }
        setContent {
            CompositionLocalProvider(LocalToastHost provides toasts) {
                TmMaterialTheme(dark = true) { SeasonsSection(item, meta = null, extras = extras, onOpenItem = {}) }
            }
        }
    }

    private fun ComposeUiTest.untilText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `a lone episode in two versions is there, and the rest is missing only once the chat was searched`() = runComposeUiTest {
        val copies = listOf(video(1, "Harbour.Lights.S02E02.1080p.mkv", 51), video(2, "Harbour.Lights.S02E02.720p.mkv", 51))
        KnownMedia.note(copies)
        val answer = CompletableDeferred<MediaPage?>()
        WholeSeries.search = { _, _, _, _ -> answer.await() }
        open(copies[0])
        untilText(L.detailLookingForMore)
        onNodeWithText(L.detailInChatCount(1, 3)).assertExists()
        onAllNodesWithText(L.detailNotInChat).assertCountEquals(0)

        answer.complete(page(copies + video(3, "Harbour.Lights.S02E01.mkv", 51)))
        untilText(L.detailInChatCount(2, 3))
        // Told once, by the greyed row and the count.
        onNode(hasStateDescription(L.detailNotInChat)).performClick()
        waitUntil(timeoutMillis = 10_000) { toasts.currentSnackbarData?.visuals?.message == L.detailNotInChat }
    }

    @Test
    fun `a chat that could not be searched is not said to lack anything`() = runComposeUiTest {
        WholeSeries.search = { _, _, _, _ -> null }
        open(video(1, "Harbour.Lights.S02E02.mkv", 52))
        untilText(L.detailMoreUnknown)
        onNodeWithText(L.detailInChatCount(1, 3)).assertExists()
        onAllNodesWithText(L.detailNotInChat).assertCountEquals(0)
    }

    @Test
    fun `the chat is searched once however many episodes its pages bring`() = runComposeUiTest {
        val first = video(1, "Harbour.Lights.S02E01.mkv", 54)
        val pages = (2..3).map { video(it.toLong(), "Harbour.Lights.S02E0$it.mkv", 54) } +
            (1..3).map { video(it + 3L, "Harbour.Lights.S01E0$it.mkv", 54) }
        KnownMedia.note(listOf(first))
        var reads = 0
        WholeSeries.search = { _, _, cursors, _ ->
            reads++
            val from = cursors.video.toInt()
            val found = listOf(pages[from])
            // As the repository does with every page it reads, then a real wait for the page to hear of it.
            KnownMedia.note(found)
            withContext(Dispatchers.Default) { delay(200) }
            val end = from + 1 == pages.size
            MediaPage(found, MediaCursors(video = from + 1L, videoDone = end, documentDone = end, animationDone = end), endReached = end)
        }
        open(first)
        waitUntil(timeoutMillis = 30_000) {
            onAllNodesWithText(L.detailInChatCount(3, 3)).fetchSemanticsNodes().size == 2 &&
                onAllNodesWithText(L.detailLookingForMore).fetchSemanticsNodes().isEmpty()
        }
        println("page reads: $reads for ${pages.size} pages")
        assertEquals(pages.size, reads)
    }

    @Test
    fun `an episode arriving above keeps the focus on the episode it was on`() = runComposeUiTest {
        val opened = video(3, "Harbour.Lights.S02E03.mkv", 55)
        KnownMedia.note(listOf(opened))
        var reads = 0
        val never = CompletableDeferred<MediaPage?>()
        WholeSeries.search = { _, _, _, _ ->
            reads++
            never.await()
        }
        open(opened)
        untilText(L.detailLookingForMore)
        onNodeWithText("S02E03", substring = true).performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithText("S02E03", substring = true).assertIsFocused()

        KnownMedia.note(listOf(video(2, "Harbour.Lights.S02E02.mkv", 55)))
        // Listed while the one search is still out.
        untilText(L.detailInChatCount(2, 3))
        onNodeWithText("S02E02", substring = true).assertExists()
        onNodeWithText("S02E03", substring = true).assertIsFocused()
        assertEquals(1, reads)
    }

    @Test
    fun `a season pack posted after a complete search still holds its season`() = runComposeUiTest {
        val episodes = listOf(video(1, "Harbour.Lights.S02E01.mkv", 57), video(2, "Harbour.Lights.S02E02.mkv", 57))
        KnownMedia.note(episodes)
        WholeSeries.search = { _, _, _, _ -> page(episodes) }
        open(episodes[0])
        untilText(L.detailInChatCount(2, 3))
        onNodeWithText(L.detailNotInChat).assertExists()

        KnownMedia.note(listOf(video(3, "Harbour.Lights.Season.1.Complete.1080p.mkv", 57)))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(L.detailNotInChat).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `choosing a season moves no chip`() = runComposeUiTest {
        WholeSeries.search = { _, _, _, _ -> error("nothing to search for") }
        val pack = video(1, "Harbour.Lights.Season.2.Complete.1080p.mkv", 59)
        setContent { TmMaterialTheme(dark = true) { SeasonsSection(pack, show, extras, onOpenItem = {}) } }
        untilText("S02E03")
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        fun widths() = onAllNodes(tab).fetchSemanticsNodes().map { it.boundsInRoot.width to it.boundsInRoot.left }
        val before = widths()
        onAllNodes(tab)[0].performClick()
        untilText("S01E01")
        assertEquals(before, widths())
    }

    @Test
    fun `an unnumbered video opens on the season its title was matched to`() = runComposeUiTest {
        opensOnSeasonTwo(show.copy(titleSeason = 2))
    }

    @Test
    fun `an unnumbered video opens on the season of its matched episode`() = runComposeUiTest {
        opensOnSeasonTwo(show.copy(episode = MetaEpisode(2, 1, "Tide", airDate = "2021-01-01")))
    }

    private fun ComposeUiTest.opensOnSeasonTwo(matched: MetaInfo) {
        setContent { TmMaterialTheme(dark = true) { SeasonsSection(video(1, "Harbour Lights.mkv", 58), matched, extras, onOpenItem = {}) } }
        untilText("S02E01")
        onAllNodesWithText("S01E01", substring = true).assertCountEquals(0)
    }

    @Test
    fun `a season pack's page lists the show's episodes and calls none missing`() = runComposeUiTest {
        WholeSeries.search = { _, _, _, _ -> error("nothing to search for") }
        val pack = video(1, "Harbour.Lights.Season.2.Complete.1080p.mkv", 56)
        setContent { TmMaterialTheme(dark = true) { SeasonsSection(pack, show, extras, onOpenItem = {}) } }
        untilText("S02E03")
        onAllNodesWithText(L.detailNotInChat).assertCountEquals(0)
    }

    @Test
    fun `a video with no number lists the episodes and calls none missing`() = runComposeUiTest {
        setContent { TmMaterialTheme(dark = true) { SeasonsSection(video(1, "Harbour Lights.mkv", 53), show, extras, onOpenItem = {}) } }
        untilText("S01E01")
        onAllNodesWithText(L.detailNotInChat).assertCountEquals(0)
    }
}
