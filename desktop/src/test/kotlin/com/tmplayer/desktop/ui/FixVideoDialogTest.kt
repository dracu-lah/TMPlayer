package com.tmplayer.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.MatchChoice
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PosterPick
import com.tmplayer.data.VideoCorrection
import com.tmplayer.ui.browse.FixVideoState
import com.tmplayer.ui.browse.rememberFixVideoState
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A video for the "Fix this video" dialog's tests and shots: a film whose name reads as "Night Train (2019)". */
internal fun fixFixture(): MediaItem = MediaItem(
    chatId = -100L, messageId = 42, fileId = 42, title = "Night.Train.2019.1080p.WEB-DL.mkv", sizeBytes = 1_000_000,
    durationSec = 5_400, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1,
    fileName = "Night.Train.2019.1080p.WEB-DL.mkv", caption = "",
)

/** "Fix this video" on the desktop (2026-12-05): keyboard first, nothing changes by itself, the report is opt in. */
@OptIn(ExperimentalTestApi::class)
class FixVideoDialogTest {

    @Test
    fun `it opens on the name field with the app's reading and Automatic marked, and the report off`() = runComposeUiTest {
        lateinit var state: FixVideoState
        setContent {
            TmMaterialTheme(dark = true) {
                state = rememberFixVideoState(fixFixture(), null, null, canReportTitle = true)
                FixVideoDialog(state, onSave = {}, onDismiss = {})
            }
        }
        waitForIdle()
        onNodeWithTag("fix-name").assertIsFocused()
        assertEquals("Night Train (2019)", state.fix.name)
        onNodeWithTag("fix-auto").assertIsSelected()
        onNodeWithTag("fix-none").assertIsNotSelected()
        // Nothing new to send yet, so there is no tick to press.
        assertTrue(onAllNodes(androidx.compose.ui.test.hasTestTag("fix-report")).fetchSemanticsNodes().isEmpty())
        assertFalse(state.fix.report)
    }

    @Test
    fun `a stored no match opens marked as it is, and Save with nothing touched writes nothing new`() = runComposeUiTest {
        lateinit var state: FixVideoState
        var saves = 0
        val stored = VideoCorrection(wrongMatch = true, title = "Mine")
        setContent {
            TmMaterialTheme(dark = true) {
                state = rememberFixVideoState(fixFixture(), stored, null, canReportTitle = false)
                FixVideoDialog(state, onSave = { saves++ }, onDismiss = {})
            }
        }
        waitForIdle()
        onNodeWithTag("fix-none").assertIsSelected()
        assertEquals("Mine", state.fix.name)
        onNodeWithTag("fix-save").performClick()
        onNodeWithTag("fix-save").performClick()
        waitForIdle()
        // A second press while the first is written is the same press.
        assertEquals(1, saves)
        assertFalse(state.fix.changed)
        assertEquals(stored, state.fix.applyTo(stored))
    }

    @Test
    fun `typing a title offers the report, unticked, and Enter saves the new name with the match kept`() = runComposeUiTest {
        lateinit var state: FixVideoState
        var saves = 0
        val stored = VideoCorrection(pick = PosterPick(5))
        setContent {
            TmMaterialTheme(dark = true) {
                state = rememberFixVideoState(fixFixture(), stored, null, canReportTitle = true)
                FixVideoDialog(state, onSave = { saves++ }, onDismiss = {})
            }
        }
        waitForIdle()
        onNodeWithTag("fix-pick").assertIsSelected()
        onNodeWithTag("fix-name").performTextClearance()
        onNodeWithTag("fix-name").performTextInput("Night Train (2020)")
        waitForIdle()
        val tick = onNodeWithTag("fix-report")
        assertEquals(androidx.compose.ui.state.ToggleableState.Off, tick.fetchSemanticsNode().config[SemanticsProperties.ToggleableState])
        tick.performClick()
        waitForIdle()
        assertEquals("Night Train (2020)", state.fix.reportTitle())
        onNodeWithTag("fix-name").requestFocus()
        onNodeWithTag("fix-name").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, saves)
        assertEquals(VideoCorrection(title = "Night Train (2020)", pick = PosterPick(5)), state.fix.applyTo(stored))
    }

    @Test
    fun `No match, then Automatic, each save one state and never a pick with wrong`() = runComposeUiTest {
        lateinit var state: FixVideoState
        val stored = VideoCorrection(pick = PosterPick(5), separate = true)
        setContent {
            TmMaterialTheme(dark = true) {
                state = rememberFixVideoState(fixFixture(), stored, null, canReportTitle = false)
                FixVideoDialog(state, onSave = {}, onDismiss = {})
            }
        }
        waitForIdle()
        onNodeWithTag("fix-none").performClick()
        waitForIdle()
        onNodeWithTag("fix-none").assertIsSelected()
        assertEquals(VideoCorrection(separate = true, wrongMatch = true), state.fix.applyTo(stored))
        onNodeWithTag("fix-auto").performClick()
        waitForIdle()
        assertEquals(MatchChoice.Automatic, state.fix.match)
        val auto = state.fix.applyTo(stored)
        assertNull(auto.pick)
        assertFalse(auto.wrongMatch)
        assertTrue(auto.separate)
    }

    @Test
    fun `Choose the right title opens the list over the dialog and leaves the match until a title is picked`() = runComposeUiTest {
        lateinit var state: FixVideoState
        setContent {
            TmMaterialTheme(dark = true) {
                state = rememberFixVideoState(fixFixture(), null, null, canReportTitle = false)
                FixVideoDialog(state, onSave = {}, onDismiss = {})
            }
        }
        waitForIdle()
        onNodeWithTag("fix-pick").performClick()
        waitForIdle()
        assertTrue(state.picking)
        assertEquals(MatchChoice.Automatic, state.fix.match)
        // Closing the list (Escape, Cancel) is a step back to the dialog, which is still there.
        runOnIdle { state.picking = false }
        waitForIdle()
        onNodeWithTag("fix-auto").assertIsSelected()
    }

    @Test
    fun `Your own picture, a refusal is said in words, a chosen one offers Remove, and Remove takes it back`() = runComposeUiTest {
        lateinit var state: FixVideoState
        setContent {
            TmMaterialTheme(dark = true) {
                state = rememberFixVideoState(fixFixture(), null, null, canReportTitle = false)
                FixVideoDialog(state, onSave = {}, onDismiss = {})
            }
        }
        waitForIdle()
        onNodeWithTag("fix-own").assertExists()
        assertTrue(onAllNodes(androidx.compose.ui.test.hasTestTag("fix-own-remove")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(androidx.compose.ui.test.hasTestTag("fix-own-preview")).fetchSemanticsNodes().isEmpty())
        // A file that is not a picture: refused in words, nothing is held, nothing to save.
        runOnIdle { state.chooseOwn(com.tmplayer.ui.browse.OwnPosterPrep.Refused(com.tmplayer.ui.browse.OwnPosterFault.Type)) }
        waitForIdle()
        assertEquals(com.tmplayer.ui.browse.OwnPosterFault.Type, state.ownFault)
        assertFalse(state.fix.changed)
        assertTrue(onAllNodes(androidx.compose.ui.test.hasTestTag("fix-own-remove")).fetchSemanticsNodes().isEmpty())
        // A good one: the preview and Remove appear, the correction changes, and Remove undoes it.
        runOnIdle { state.chooseOwn(com.tmplayer.ui.browse.OwnPosterPrep.Ready(byteArrayOf(1, 2, 3), null)) }
        waitForIdle()
        assertNull(state.ownFault)
        assertTrue(state.fix.changed)
        onNodeWithTag("fix-own-remove").assertExists()
        onNodeWithTag("fix-own-preview").assertExists()
        assertTrue(state.fix.applyTo(VideoCorrection()).ownPoster)
        onNodeWithTag("fix-own-remove").performClick()
        waitForIdle()
        assertFalse(state.fix.changed)
        assertFalse(state.fix.applyTo(VideoCorrection()).ownPoster)
        assertTrue(onAllNodes(androidx.compose.ui.test.hasTestTag("fix-own-remove")).fetchSemanticsNodes().isEmpty())
    }
}
