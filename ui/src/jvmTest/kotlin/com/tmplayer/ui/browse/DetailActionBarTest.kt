package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The bar below Play on wide layouts holds Watch later, Watched, Trailer or Share and More (at most
 * [MAX_PRIORITY_ACTIONS]); an upright phone's row ([UprightDetailRowTest]) leaves Trailer and Share
 * to More. Either way each other action is a line of the More sheet.
 */
class DetailActionBarTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = null
    }

    private val item = MediaItem(
        chatId = 7L,
        messageId = 90L,
        fileId = 90,
        title = "Harbour.Notes.2024.1080p.mkv",
        sizeBytes = 1_100_000_000L,
        durationSec = 5_000,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_700_000_000,
        fileName = "Harbour.Notes.2024.1080p.mkv",
    )

    private fun rows(opened: MutableList<DetailAction> = mutableListOf()): List<DetailRow> {
        fun row(action: DetailAction, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) =
            DetailRow(action, label, icon, onSelect = { opened += action })
        return listOf(
            row(DetailAction.Play, L.commonPlay, TmIcons.Play),
            row(DetailAction.Download, L.gridDownload, TmIcons.Download),
            row(DetailAction.AddWatchLater, L.detailWatchLaterAdd, TmIcons.Clock),
            row(DetailAction.MarkWatched, L.gridMarkWatched, TmIcons.Check),
            row(DetailAction.Share, L.commonShare, TmIcons.Share),
            row(DetailAction.AddToList, L.listsAddTo, TmIcons.List),
            row(DetailAction.OpenChat, L.detailOpenChat("Archive"), TmIcons.ArrowForward),
            row(DetailAction.FixVideo, L.fixTitle, TmIcons.Edit),
            row(DetailAction.SplitCopy, L.gridNotSameVideo, TmIcons.Remove),
        )
    }

    @Test
    fun `the model keeps four actions, More last, and sends the rest to More`() {
        val model = actionBarModel(rows(), episodes = null, trailer = null, unmatched = false)
        assertEquals(DetailAction.Download, model.download?.action)
        assertTrue(model.hasMore)
        assertEquals(
            listOf(DetailAction.AddWatchLater, DetailAction.MarkWatched, DetailAction.Share),
            model.bar.map { it.action },
        )
        assertTrue(model.bar.size + 1 <= MAX_PRIORITY_ACTIONS)
        assertEquals(
            listOf(DetailAction.AddToList, DetailAction.OpenChat, DetailAction.FixVideo, DetailAction.SplitCopy),
            model.more.map { it.action },
        )
    }

    @Test
    fun `a trailer takes Share's place and a trimmed trailer-less action lands in More`() {
        val trailer = DetailRow(DetailAction.Play, L.metadataTrailer, TmIcons.Play, onSelect = {})
        val model = actionBarModel(rows(), episodes = null, trailer = trailer, unmatched = false)
        assertEquals(MAX_PRIORITY_ACTIONS - 1, model.bar.size)
        assertEquals(L.metadataTrailer, model.bar.first().label)
        assertTrue("Share is in More", model.more.any { it.action == DetailAction.Share })
    }

    @Test
    fun `every secondary row stays reachable in the bar or More`() {
        val all = rows()
        val model = actionBarModel(all, episodes = null, trailer = null, unmatched = false)
        val reachable = (listOfNotNull(model.download) + model.bar + model.more).map { it.action }.toSet()
        all.drop(1).forEach { assertTrue("${it.action} is reachable", it.action in reachable) }
    }

    @Test
    fun `a phone in portrait keeps Share in More and every More entry opens`() {
        Motion.reduced = true
        val opened = mutableListOf<DetailAction>()
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalUprightRowOverride provides true) {
              TmMaterialTheme(dark = true) {
                Box(Modifier.size(411.dp, 891.dp)) {
                    MediaDetailScreen(item = item, chatTitle = "Archive", watched = null, finished = false, rows = rows(opened), onClose = {}, onOpenItem = {})
                }
              }
            }
        }
        compose.waitForIdle()
        val barTags = listOf(DetailAction.AddWatchLater, DetailAction.MarkWatched).map { PRIORITY_ACTION_TAG_PREFIX + it }
        barTags.forEach { compose.onNodeWithTag(it).assertIsDisplayed() }
        compose.onNodeWithTag("${PRIORITY_ACTION_TAG_PREFIX}more-overflow").assertIsDisplayed().performClick()
        compose.waitForIdle()
        listOf(L.commonShare, L.listsAddTo, L.fixTitle, L.gridNotSameVideo).forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText(L.listsAddTo).performClick()
        compose.waitForIdle()
        assertTrue(DetailAction.AddToList in opened)
        assertFalse(DetailAction.FixVideo in opened)
    }

    @Test
    fun `a television keeps every button on Play's row and sends Share to More`() {
        Motion.reduced = true
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalTvRowOverride provides true) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        MediaDetailScreen(item = item, chatTitle = "Archive", watched = null, finished = false, rows = rows(), onClose = {}, onOpenItem = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        val play = compose.onNodeWithTag(PLAY_PILL_TAG).fetchSemanticsNode().boundsInRoot
        listOf(DetailAction.Download, DetailAction.AddWatchLater, DetailAction.MarkWatched, "more-overflow").forEach {
            val bounds = compose.onNodeWithTag(PRIORITY_ACTION_TAG_PREFIX + it).fetchSemanticsNode().boundsInRoot
            assertEquals("$it", play.top, bounds.top, 1f)
            assertEquals("$it", play.height, bounds.height, 1f)
        }
        compose.onNodeWithText(L.detailRoundWatchLater).assertIsDisplayed()
        compose.onNodeWithTag("${PRIORITY_ACTION_TAG_PREFIX}more-overflow").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(L.commonShare).assertIsDisplayed()
    }

    @Test
    fun `a missing fact leaves no orphan separator dot`() {
        val variants = mapOf(
            "gaps" to listOf(Fact(""), Fact("2024"), Fact("  "), Fact("1h 52m"), Fact("")),
            "clean" to listOf(Fact("2024"), Fact("1h 52m")),
            "lone-gap" to listOf(Fact(""), Fact("2024")),
            "lone" to listOf(Fact("2024")),
        )
        compose.setContent {
            TmMaterialTheme(dark = true) {
                androidx.compose.foundation.layout.Column {
                    variants.forEach { (name, facts) -> Box(Modifier.testTag(name)) { FactLine(facts) } }
                }
            }
        }
        compose.waitForIdle()
        fun width(name: String) = compose.onNodeWithTag(name).fetchSemanticsNode().size.width.toFloat()
        assertEquals("blank facts add no dot or gap", width("clean"), width("gaps"), 0.5f)
        assertEquals("one fact has no dot at all", width("lone"), width("lone-gap"), 0.5f)
    }

    @Test
    fun `a copy picked on the page keeps the visit, another video starts a new one`() {
        val visit = CopyVisit("a")
        visit.picking()
        visit.see("b")
        assertEquals("a copy pick is the same page: focus and scroll stay", "a", visit.key)
        visit.settle()
        visit.see("c")
        assertEquals("another video is a new page", "c", visit.key)
        visit.see("c")
        assertEquals("c", visit.key)
    }

    @Test
    fun `Resume of a held download stands beside Play with Cancel next to it, neither in More`() {
        fun row(action: DetailAction) = DetailRow(action, action.name, TmIcons.Download, onSelect = {})
        val held = actionBarModel(listOf(row(DetailAction.Play), row(DetailAction.ResumeDownload), row(DetailAction.CancelDownload)), null, null, false)
        assertEquals(DetailAction.ResumeDownload, held.download?.action)
        assertEquals(DetailAction.CancelDownload, held.cancel?.action)
        assertTrue(held.more.isEmpty() && held.bar.isEmpty())
        val running = actionBarModel(listOf(row(DetailAction.Play), row(DetailAction.CancelDownload)), null, null, false)
        assertEquals(DetailAction.CancelDownload, running.download?.action)
        assertEquals(null, running.cancel)
    }
}
