package com.tmplayer.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.EndScreenRows
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.player.PLAYER_END_BACK_TAG
import com.tmplayer.ui.player.PLAYER_END_CARD_TAG
import com.tmplayer.ui.player.PLAYER_END_MORE_TAG
import com.tmplayer.ui.player.PLAYER_END_NEXT_EPISODE_TAG
import com.tmplayer.ui.player.PLAYER_END_NEXT_TAG
import com.tmplayer.ui.player.PLAYER_END_RECENT_TAG
import com.tmplayer.ui.player.PLAYER_END_REPLAY_TAG
import com.tmplayer.ui.player.PlayerEndActions
import com.tmplayer.ui.player.PlayerEndScreen
import com.tmplayer.ui.player.PlayerEndState
import com.tmplayer.ui.player.playerEndTileTag
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screen after the last video (HX107) at each form factor, by machine: a phone upright and
 * on its side (480 dp high, three rows), a 1920 television with the remote's keys, and the
 * desktop window. The card is never clipped, the rows scroll to, Replay has the focus first, Down
 * and Right move as the remote does, a press on a card plays it, and a right to left layout
 * mirrors. Pictures land in build/end-screens.
 */
@OptIn(ExperimentalTestApi::class)
class PlayerEndScreenTest {

    private var next = 1L

    private fun video(name: String) = MediaItem(
        chatId = 7, messageId = next++, fileId = 0, title = name, sizeBytes = 1_000_000, durationSec = 2400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000_000 - next.toInt(),
        fileName = "$name.mkv",
    )

    private val more = (1..5).map { video("Quiet.Harbour.20${10 + it}.1080p") }
    private val recent = (1..4).map { video("Glass.Garden.20${20 + it}.1080p") }
    private val upNext = video("Red.Lantern.S01E01.1080p")

    private fun state(
        title: String = "S2 E9",
        show: String? = "Harbour Notes",
        rows: EndScreenRows.Rows = EndScreenRows.Rows(more, recent, EndScreenRows.NextSeries("Red Lantern", upNext, 8)),
    ) = PlayerEndState(title, show, episode = show != null, rows = rows)

    /** What a remote's arrow does on Android is the focus manager's move in that direction. */
    private var focus: androidx.compose.ui.focus.FocusManager? = null

    private fun ComposeUiTest.move(direction: androidx.compose.ui.focus.FocusDirection) {
        runOnIdle { focus!!.moveFocus(direction) }
        waitForIdle()
    }

    private class Taps {
        val played = mutableListOf<String>()
        var replays = 0
        var backs = 0
        val actions = PlayerEndActions(onReplay = { replays++ }, onBack = { backs++ }, onPlay = { played += it.id })
    }

    private fun ComposeUiTest.open(
        state: PlayerEndState,
        taps: Taps = Taps(),
        rtl: Boolean = false,
    ) {
        setContent {
            PlayerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF203040)).testTag("window")) {
                        focus = androidx.compose.ui.platform.LocalFocusManager.current
                        PlayerEndScreen(state, taps.actions, focusReplay = true)
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.shot(name: String) {
        val dir = File("build/end-screens").apply { mkdirs() }
        val image = onAllNodes(isRoot())[0].captureToImage()
        assertTrue("$name drew nothing", image.width > 0 && image.height > 0)
        runCatching {
            javax.imageio.ImageIO.write(image.toAwtImage(), "png", File(dir, "$name.png"))
        }
    }

    private fun ComposeUiTest.insideWindow(tag: String) {
        val window = onNodeWithTag("window").fetchSemanticsNode().boundsInRoot
        val box = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$tag $box inside $window", box.left >= window.left - 1 && box.right <= window.right + 1)
    }

    @Test
    fun `a phone upright shows the card first, Replay focused, and the three rows`() = runDesktopComposeUiTest(360, 800) {
        open(state())
        onNodeWithTag(PLAYER_END_REPLAY_TAG).assertIsFocused()
        onNodeWithText("You finished S2 E9").assertIsDisplayed()
        onNodeWithText("Harbour Notes").assertIsDisplayed()
        onNodeWithText("Back to the series").assertIsDisplayed()
        insideWindow(PLAYER_END_CARD_TAG)
        for (row in listOf(PLAYER_END_MORE_TAG, PLAYER_END_RECENT_TAG, PLAYER_END_NEXT_TAG)) onNodeWithTag(row).assertIsDisplayed()
        shot("phone-portrait")
    }

    @Test
    fun `a phone on its side, 480 high, keeps the card whole and scrolls to the last row`() = runDesktopComposeUiTest(800, 480) {
        open(state())
        val window = onNodeWithTag("window").fetchSemanticsNode().boundsInRoot
        val card = onNodeWithTag(PLAYER_END_CARD_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the card is whole in the window: $card in $window", card.top >= window.top - 1 && card.bottom <= window.bottom + 1)
        shot("phone-landscape")
        onNodeWithTag(PLAYER_END_NEXT_TAG).performScrollTo().assertIsDisplayed()
        shot("phone-landscape-scrolled")
    }

    @Test
    fun `a television focuses Replay, Down goes into the first row and Right along it`() = runDesktopComposeUiTest(1920, 1080) {
        open(state())
        onNodeWithTag(PLAYER_END_REPLAY_TAG).assertIsFocused()
        // Replay and Back stand side by side: Right reaches Back, Left comes back.
        move(androidx.compose.ui.focus.FocusDirection.Right)
        onNodeWithTag(PLAYER_END_BACK_TAG).assertIsFocused()
        move(androidx.compose.ui.focus.FocusDirection.Left)
        onNodeWithTag(PLAYER_END_REPLAY_TAG).assertIsFocused()
        move(androidx.compose.ui.focus.FocusDirection.Down)
        onNodeWithTag(playerEndTileTag(more[0])).assertIsFocused()
        move(androidx.compose.ui.focus.FocusDirection.Right)
        onNodeWithTag(playerEndTileTag(more[1])).assertIsFocused()
        move(androidx.compose.ui.focus.FocusDirection.Down)
        assertTrue(
            "Down from the first row lands in the second",
            recent.any { runCatching { onNodeWithTag(playerEndTileTag(it)).assertIsFocused() }.isSuccess },
        )
        shot("tv-1920")
    }

    @Test
    fun `the desktop window shows the same screen, Enter on Replay replays`() = runDesktopComposeUiTest(1280, 720) {
        val taps = Taps()
        open(state(), taps)
        onNodeWithTag(PLAYER_END_REPLAY_TAG).performKeyInput { pressKey(Key.Enter) }
        assertEquals(1, taps.replays)
        onNodeWithTag(PLAYER_END_BACK_TAG).performClick()
        assertEquals(1, taps.backs)
        shot("desktop-1280")
    }

    @Test
    fun `pressing a card plays that video`() = runDesktopComposeUiTest(1280, 720) {
        val taps = Taps()
        open(state(), taps)
        onNodeWithTag(playerEndTileTag(recent[2])).performScrollTo().performClick()
        assertEquals(listOf(recent[2].id), taps.played)
        onNodeWithTag(PLAYER_END_NEXT_TAG).performScrollTo()
        onNodeWithTag(playerEndTileTag(upNext)).performClick()
        assertEquals(upNext.id, taps.played.last())
    }

    @Test
    fun `a film says Back, and with no other videos only the card is left`() = runDesktopComposeUiTest(360, 800) {
        open(state(title = "Night Train", show = null, rows = EndScreenRows.Rows()))
        onNodeWithText("You finished Night Train").assertIsDisplayed()
        onNodeWithText("Back").assertIsDisplayed()
        for (row in listOf(PLAYER_END_MORE_TAG, PLAYER_END_RECENT_TAG, PLAYER_END_NEXT_TAG)) {
            assertEquals(0, onAllNodesWithTag(row).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun `an empty Recently added hides its row and the other rows stay`() = runDesktopComposeUiTest(360, 800) {
        open(state(rows = EndScreenRows.Rows(more, emptyList(), null)))
        assertEquals(0, onAllNodesWithTag(PLAYER_END_RECENT_TAG).fetchSemanticsNodes().size)
        onNodeWithTag(PLAYER_END_MORE_TAG).assertIsDisplayed()
    }

    @Test
    fun `a whole series watched says so`() = runDesktopComposeUiTest(360, 800) {
        open(state(rows = EndScreenRows.Rows(seriesComplete = true)))
        onNodeWithText("You have watched the whole series.").assertIsDisplayed()
    }

    @Test
    fun `a very long title stays inside the window and the buttons stay reachable`() = runDesktopComposeUiTest(360, 640) {
        open(state(title = "x".repeat(400), show = "y".repeat(300)))
        insideWindow(PLAYER_END_CARD_TAG)
        onNodeWithTag(PLAYER_END_REPLAY_TAG).assertIsDisplayed()
        onNodeWithTag(PLAYER_END_BACK_TAG).assertIsDisplayed()
    }

    @Test
    fun `right to left puts Replay at the right and the rows still scroll to the last card`() = runDesktopComposeUiTest(800, 480) {
        open(state(), rtl = true)
        val replay = onNodeWithTag(PLAYER_END_REPLAY_TAG).fetchSemanticsNode().boundsInRoot
        val back = onNodeWithTag(PLAYER_END_BACK_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("Replay ($replay) starts at the right of Back ($back)", replay.left > back.left)
        onNodeWithTag(PLAYER_END_NEXT_TAG).performScrollTo().assertIsDisplayed()
        shot("phone-landscape-rtl")
    }

    @Test
    fun `with autoplay off a next episode button sits under Replay and Back, and Down from them reaches it first`() = runDesktopComposeUiTest(1280, 720) {
        val taps = Taps()
        val following = video("Harbour.Notes.S02E10.1080p")
        open(PlayerEndState("S2 E9", "Harbour Notes", episode = true, rows = EndScreenRows.Rows(more), next = following, nextLabel = "S02E10"), taps)
        onNodeWithTag(PLAYER_END_REPLAY_TAG).assertIsFocused()
        move(androidx.compose.ui.focus.FocusDirection.Down)
        onNodeWithTag(PLAYER_END_NEXT_EPISODE_TAG).assertIsFocused()
        onNodeWithTag(PLAYER_END_NEXT_EPISODE_TAG).performClick()
        assertEquals(listOf(following.id), taps.played)
        move(androidx.compose.ui.focus.FocusDirection.Down)
        onNodeWithTag(playerEndTileTag(more[0])).assertIsFocused()
    }
}
