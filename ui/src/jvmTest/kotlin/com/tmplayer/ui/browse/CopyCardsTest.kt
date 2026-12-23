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
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SplitPieces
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
        val model = copyCardModel(row, listOf(c), datesDiffer = false, chat = "Film Club", started = false, watched = false, s = s)
        assertTrue(model.title.contains("Malayalam"))
        assertEquals("Film Club", model.chat)
        assertTrue(model.chips.none { it.text == s.detailCopyBest || it.text == s.playerPlaying })
        assertTrue(model.chips.any { it.kind == CopyChipKind.Codec && it.text == "HEVC" })
        assertTrue(model.chips.any { it.kind == CopyChipKind.Hdr })
    }

    @Test
    fun `a garbage name, no size and no chat still make a readable card`() {
        val junk = copy("\u0000\uD83D\uDE00" + "x".repeat(400) + ".mkv", size = 0)
        val row = VersionChoices.of(listOf(junk), allowed = null).rows.single()
        val model = copyCardModel(row, listOf(junk), datesDiffer = false, chat = null, started = false, watched = false, s = s)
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
        compose.onNodeWithText(s.playerPlaying).assertDoesNotExist()
        compose.onNodeWithText(s.detailCopyBest).assertDoesNotExist()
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
    fun `a wide list off the television puts two cards side by side and the arrows cross between them`() {
        val a = copy("Film.2020.1080p.WEB-DL.mkv", size = 2_000_000_000)
        val b = copy("Film.2020.1080p.BluRay.mkv", size = 3_000_000_000)
        val focus = FocusRequester()
        show(a, listOf(a, b), tv = false, width = 1000, chosen = focus)
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        compose.onNodeWithTag(COPY_PLAYING_TAG).assertIsFocused()
        // The larger file sorts first, so the copy playing is the right-hand card.
        move(FocusDirection.Left)
        move(FocusDirection.Left)
        compose.onNodeWithTag(COPY_CARD_TAG).assertIsFocused()
    }

    @Test
    fun `what every card shares is left off and the details keep it`() {
        val a = copy("Film.2020.1080p.WEB-DL.HEVC.mkv", size = 2_000_000_000, caption = "Full caption of the post")
        val b = copy("Film.2020.1080p.BluRay.HEVC.mkv", size = 3_000_000_000)
        val rows = VersionChoices.of(listOf(a, b), allowed = null).rows
        val models = withoutShared(
            rows.map { copyCardModel(it, listOf(a, b), datesDiffer = false, chat = "Film Club", started = false, watched = false, s = s) },
        )
        assertTrue(models.all { it.chat == null })
        assertTrue(models.all { it.length == null })
        assertTrue(models.all { m -> m.chips.none { it.text == "HEVC" } })
        assertTrue(models.any { m -> m.chips.any { it.kind == CopyChipKind.Source } })
        val d = models.first { it.details.caption != null }.details
        assertEquals("Full caption of the post", d.caption)
        assertTrue(d.fileName.endsWith(".mkv"))
        assertTrue(d.facts.any { it.second == "Film Club" })
        assertTrue(d.facts.any { it.second.contains("HEVC") })
        // One card alone keeps everything.
        val alone = copyCardModel(rows.first(), listOf(a), datesDiffer = false, chat = "Film Club", started = false, watched = false, s = s)
        assertEquals("Film Club", withoutShared(listOf(alone)).single().chat)
    }

    @Test
    fun `details of a garbage copy are readable and never throw`() {
        val junk = copy("\u0000" + "y".repeat(500), size = 0)
        val row = VersionChoices.of(listOf(junk), allowed = null).rows.single()
        val d = copyDetails(row, null, s)
        assertTrue(d.fileName.isNotEmpty())
        assertNull(d.caption)
    }

    @Test
    fun `the remote reaches the more button with Right, OK opens the details and Left comes back`() {
        val a = copy("Film.2020.1080p.WEB-DL.mkv", size = 2_000_000_000, caption = "Caption here")
        val b = copy("Film.2020.720p.mkv", size = 1_000_000_000)
        val focus = FocusRequester()
        show(a, listOf(a, b), tv = true, width = 500, chosen = focus)
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        compose.onNodeWithTag(COPY_PLAYING_TAG).assertIsFocused()
        compose.onAllNodesWithTag(COPY_MORE_TAG).assertCountEquals(2)
        move(FocusDirection.Right)
        compose.onAllNodesWithTag(COPY_MORE_TAG).onFirst().assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.onNodeWithText("Caption here").assertExists()
        compose.onNodeWithTag(COPY_DETAILS_TAG).assertExists()
    }

    @Test
    fun `a television puts one card a line across the whole width`() {
        val a = copy("Film.2020.1080p.WEB-DL.mkv", size = 2_000_000_000)
        val b = copy("Film.2020.1080p.BluRay.mkv", size = 3_000_000_000)
        show(a, listOf(a, b), tv = true, width = 1000)
        val playing = compose.onNodeWithTag(COPY_PLAYING_TAG).getUnclippedBoundsInRoot()
        val other = compose.onNodeWithTag(COPY_CARD_TAG).getUnclippedBoundsInRoot()
        assertTrue(other.bottom <= playing.top)
        // The card's own stop, then the three dots and their end room, make the 1000 dp.
        assertEquals(1000f - 52f, (playing.right - playing.left).value, 6f)
    }

    @Test
    fun `a card holds the name as written in Telegram, else the caption's first line, else none`() {
        fun model(c: MediaItem): CopyCardModel {
            val row = VersionChoices.of(listOf(c), allowed = null).rows.single()
            return copyCardModel(row, listOf(c), datesDiffer = false, chat = "Film Club", started = false, watched = false, s = s)
        }
        assertEquals("Film 2020.mkv", model(copy("Film\n2020\u202E.mkv")).telegramName)
        assertEquals("The first line", model(copy("", caption = "\n \u200F\nThe first line\nThe second")).telegramName)
        assertNull(model(copy("\u202E", caption = " \n ")).telegramName)
        assertTrue(model(copy("y".repeat(5000))).telegramName!!.length <= 200)
        val parts = SplitPieces.joined(listOf(copy("Film.2020.mkv.001"), copy("Film.2020.mkv.002")))
        assertEquals("Film.2020.mkv", model(parts).telegramName)
    }

    @Test
    fun `a television's cards each name their chat and name the file, and one chat with no picture wears its letter`() {
        ChatBriefs.remember(emptyList())
        val a = copy("Film.2020.1080p.WEB-DL.mkv", size = 2_000_000_000)
        val b = copy("Film.2020.720p.mkv", size = 1_000_000_000)
        show(a, listOf(a, b), tv = true, width = 800)
        // The same chat for both: a phone leaves it off, a television names it on each.
        compose.onAllNodesWithText("Film Club", substring = true, useUnmergedTree = true).assertCountEquals(2)
        compose.onAllNodesWithText("F", useUnmergedTree = true).assertCountEquals(2)
        compose.onAllNodesWithTag(COPY_NAME_TAG, useUnmergedTree = true).assertCountEquals(2)
        compose.onNodeWithText("Film.2020.720p.mkv", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a card with no name has no empty line, and a phone's card shows none`() {
        val a = copy("Film.2020.1080p.WEB-DL.mkv", size = 2_000_000_000)
        val b = copy("Film.2020.720p.mkv", size = 1_000_000_000)
        show(a, listOf(a, b), tv = false, width = 400)
        compose.onAllNodesWithTag(COPY_NAME_TAG, useUnmergedTree = true).assertCountEquals(0)
    }
}
