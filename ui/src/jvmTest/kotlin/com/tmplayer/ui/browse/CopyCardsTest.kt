package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.VersionChoices
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The versions list as cards: the copy playing selected by default, grouped by resolution, safe on missing data, the remote walking it. */
@OptIn(ExperimentalTestApi::class)
class CopyCardsTest {

    @get:Rule
    val compose = createComposeRule()

    private var nextId = 1L

    private fun copy(name: String, size: Long = 1_500_000_000, chat: Long = 7, caption: String = "") = MediaItem(
        chatId = chat, messageId = nextId++, fileId = 0, title = name, sizeBytes = size, durationSec = 2600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000 + nextId.toInt(),
        fileName = name, caption = caption,
    )

    private fun choicesOf(playing: MediaItem, vararg all: MediaItem) = VersionChoices.of(all.toList(), currentId = playing.id, allowed = null)

    private val s get() = L.messages

    @Test
    fun `rows group by resolution, the sharpest first, unknown last`() {
        val rows = VersionChoices.of(
            listOf(
                copy("Film.2020.720p.WEB-DL.mkv"), copy("Film.2020.2160p.HEVC.mkv"), copy("Film.2020.1080p.BluRay.mkv"),
                copy("Film.2020.1080p.WEB-DL.mkv"), copy("Film.2020.480p.mkv"), copy("zzz.mkv", size = 0),
            ),
            allowed = null,
        ).rows
        val groups = groupCopyRows(rows, s)
        assertEquals(listOf("4K", "1080p", "720p", s.detailCopyGroupLower), groups.take(4).map { it.label })
        assertEquals(2, groups.first { it.label == "1080p" }.rows.size)
        assertEquals(rows.size, groups.sumOf { it.rows.size })
    }

    @Test
    fun `a heading in the middle of nowhere and an empty list make no groups`() {
        assertTrue(groupCopyRows(emptyList(), s).isEmpty())
        assertEquals(-1, copyGroupKey(null))
        assertEquals(-1, copyGroupKey(-5))
        assertEquals(0, copyGroupKey(480))
        assertEquals(2160, copyGroupKey(4320))
    }

    @Test
    fun `lines take one or two cards by the width and an odd one stays alone`() {
        val groups = groupCopyRows(
            VersionChoices.of(List(3) { copy("Film.2020.1080p.$it.mkv", size = 1_000_000_000L + it) }, allowed = null).rows,
            s,
        )
        val one = copyListEntries(groups, 1).filterIsInstance<CopyEntry.Line>()
        val two = copyListEntries(groups, 2).filterIsInstance<CopyEntry.Line>()
        assertTrue(one.all { it.rows.size == 1 })
        assertEquals(listOf(2, 1), two.map { it.rows.size })
    }

    @Test
    fun `the card holds the sound, size and chips, and nothing for what is not known`() {
        val c = copy("Film.2020.1080p.WEB-DL.HEVC.HDR10.DDP5.1.Malayalam.mkv")
        val row = VersionChoices.of(listOf(c), allowed = null).rows.single()
        val model = copyCardModel(row, listOf(c), datesDiffer = false, chat = "Film Club", started = false, watched = false, playing = true, s = s)
        assertTrue(model.title.contains("Malayalam"))
        assertEquals("Film Club", model.chat)
        assertTrue(model.chips.any { it.kind == CopyChipKind.Playing })
        assertTrue(model.chips.any { it.kind == CopyChipKind.Codec && it.text == "HEVC" })
        assertTrue(model.chips.any { it.kind == CopyChipKind.Hdr })
    }

    @Test
    fun `a garbage name, no size and no chat still make a readable card`() {
        val junk = copy("\u0000\uD83D\uDE00" + "x".repeat(400) + ".mkv", size = 0)
        val row = VersionChoices.of(listOf(junk), allowed = null).rows.single()
        val model = copyCardModel(row, listOf(junk), datesDiffer = false, chat = null, started = false, watched = false, playing = false, s = s)
        assertEquals(s.detailCopyOther, model.title)
        assertNull(model.size)
        assertNull(model.chat)
        // The chat list is process-wide state that other tests fill; start from none known.
        ChatBriefs.remember(emptyList())
        assertNull(ChatBriefs.of(junk.chatId, null))
        assertNull(ChatBriefs.of(junk.chatId, "   "))
        assertEquals("Club", ChatBriefs.of(junk.chatId, "Club")?.title)
    }

    private var focusManager: FocusManager? = null

    /** What a D-pad arrow does: the framework's own focus search in that direction. */
    private fun move(direction: FocusDirection) {
        compose.runOnIdle { focusManager?.moveFocus(direction) }
        compose.waitForIdle()
    }

    private fun show(playing: MediaItem, all: List<MediaItem>, tv: Boolean, width: Int, chosen: FocusRequester? = null, onChoose: (MediaItem) -> Unit = {}) {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                Box(Modifier.width(width.dp)) {
                    val choices = remember { choicesOf(playing, *all.toTypedArray()) }
                    CopyChooser(
                        header = false, item = playing.copy(versions = all), choices = choices, chatTitle = "Film Club",
                        started = { false }, chosenFocus = chosen, tv = tv, onChoose = onChoose,
                    )
                }
            }
        }
    }

    @Test
    fun `the copy playing is selected by default and a tap picks another`() {
        val a = copy("Film.2020.2160p.mkv")
        val b = copy("Film.2020.1080p.mkv")
        val c = copy("Film.2020.720p.mkv")
        var chosen: MediaItem? = null
        show(b, listOf(a, b, c), tv = false, width = 400) { chosen = it }
        compose.waitForIdle()
        compose.onNodeWithTag(COPY_PLAYING_TAG).assertIsSelected()
        assertEquals(1, compose.onAllNodesWithTag(COPY_PLAYING_TAG).fetchSemanticsNodes().size)
        assertEquals(2, compose.onAllNodesWithTag(COPY_CARD_TAG).fetchSemanticsNodes().size)
        compose.onNodeWithText(s.playerPlaying).assertExists()
        assertTrue(compose.onAllNodesWithText("4K").fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodesWithTag(COPY_CARD_TAG).onFirst().performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1000)
        assertEquals(a.id, chosen?.id)
    }

    @Test
    fun `the remote lands on the copy playing and walks down the cards in order`() {
        val a = copy("Film.2020.2160p.mkv")
        val b = copy("Film.2020.1080p.mkv")
        val c = copy("Film.2020.720p.mkv")
        val focus = FocusRequester()
        show(a, listOf(a, b, c), tv = true, width = 500, chosen = focus)
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        compose.onNodeWithTag(COPY_PLAYING_TAG).assertIsFocused()
        move(FocusDirection.Down)
        compose.waitForIdle()
        val cards = compose.onAllNodesWithTag(COPY_CARD_TAG)
        cards[0].assertIsFocused()
        move(FocusDirection.Down)
        compose.waitForIdle()
        cards[1].assertIsFocused()
        move(FocusDirection.Up)
        compose.waitForIdle()
        cards[0].assertIsFocused()
    }

    @Test
    fun `a wide list puts two cards side by side and the remote crosses between them`() {
        val a = copy("Film.2020.1080p.WEB-DL.mkv", size = 2_000_000_000)
        val b = copy("Film.2020.1080p.BluRay.mkv", size = 3_000_000_000)
        val focus = FocusRequester()
        show(a, listOf(a, b), tv = true, width = 1000, chosen = focus)
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        compose.onNodeWithTag(COPY_PLAYING_TAG).assertIsFocused()
        // The larger file sorts first, so the copy playing is the right-hand card.
        move(FocusDirection.Left)
        compose.waitForIdle()
        compose.onNodeWithTag(COPY_CARD_TAG).assertIsFocused()
    }
}
