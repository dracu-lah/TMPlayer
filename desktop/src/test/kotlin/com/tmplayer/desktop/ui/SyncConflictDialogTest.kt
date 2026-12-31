package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.waitUntilExactlyOneExists
import com.tmplayer.data.SyncChoice
import com.tmplayer.data.SyncConflict
import com.tmplayer.data.SyncSide
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.LocalRemoteArrows
import com.tmplayer.ui.components.SyncConflictChoices
import com.tmplayer.ui.components.SyncConflictDialog
import com.tmplayer.ui.components.SyncConflictTags
import com.tmplayer.ui.i18n.ProvideStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The question asked when this device and the sync file disagree (HX96), as the computer draws it:
 * the other device by name with its counts, the recommended answer first, each answer handed back,
 * Esc and "Ask me next time" put it off, and under a remote (big-screen mode) the first answer takes
 * the remote and Down walks the others.
 */
@OptIn(ExperimentalTestApi::class)
class SyncConflictDialogTest {

    private val asked = SyncConflict(
        "Mi TV", 1_780_000_000_000L, SyncSide(3, 1, 2), SyncSide(4, 0, 1), firstSync = true,
        onlyHere = SyncSide(2, 1, 0), onlyThere = SyncSide(12, 0, 0),
    )

    @Test
    fun theWordsAndEachAnswer() = runComposeUiTest {
        var chosen: SyncChoice? = null
        var later = 0
        var open by mutableStateOf(true)
        setContent {
            ProvideStrings {
                if (open) SyncConflictDialog(asked, onChoose = { chosen = it; open = false }, onLater = { later++; open = false })
            }
        }
        waitUntilExactlyOneExists(hasTestTag(SyncConflictTags.MERGE), 10_000)
        onNodeWithText(L.syncplaceConflictTitle).assertExists()
        onNodeWithText(L.syncplaceConflictMessage).assertExists()
        onNodeWithText(L.syncplaceConflictThere("Mi TV")).assertExists()
        onNodeWithText(L.syncplaceConflictHereDetail(L.syncplaceConflictShortCounts(3, 1, 2))).assertExists()
        onNodeWithText(L.syncplaceConflictShortCounts(4, 0, 1), substring = true).assertExists()
        onNodeWithText(L.syncplaceConflictMergeDetail).assertExists()
        // "Use Mi TV" takes what only this device has from every device: it asks once more, with the
        // counts, and Back goes back to the three answers (HX96 review).
        onNodeWithTag(SyncConflictTags.THERE).performClick()
        waitForIdle()
        assertNull(chosen)
        onNodeWithText(L.syncplaceConflictConfirmTitle).assertExists()
        onNodeWithText(L.syncplaceConflictConfirmThere(L.syncplaceConflictCounts(2, 1, 0))).assertExists()
        onNodeWithTag(SyncConflictTags.BACK).performClick()
        waitForIdle()
        onNodeWithTag(SyncConflictTags.MERGE).assertExists()
        onNodeWithTag(SyncConflictTags.HERE).performClick()
        waitForIdle()
        onNodeWithText(L.syncplaceConflictConfirmHere(L.syncplaceConflictCounts(12, 0, 0))).assertExists()
        onNodeWithTag(SyncConflictTags.BACK).performClick()
        waitForIdle()
        onNodeWithTag(SyncConflictTags.THERE).performClick()
        waitForIdle()
        mainClock.advanceTimeBy(400)
        onNodeWithTag(SyncConflictTags.CONFIRM).performClick()
        waitForIdle()
        assertEquals(SyncChoice.TakeThere, chosen)
        assertEquals(0, later)

        // Merge loses nothing: one press.
        chosen = null
        open = true
        waitUntilExactlyOneExists(hasTestTag(SyncConflictTags.MERGE), 10_000)
        onNodeWithTag(SyncConflictTags.MERGE).performClick()
        waitForIdle()
        assertEquals(SyncChoice.Merge, chosen)

        chosen = null
        open = true
        waitUntilExactlyOneExists(hasTestTag(SyncConflictTags.LATER), 10_000)
        onNodeWithTag(SyncConflictTags.LATER).performClick()
        waitForIdle()
        assertNull(chosen)
        assertEquals(1, later)
    }

    /** The answers stay on screen until the stored question is gone: a second press there does nothing. */
    @Test
    fun anAnswerIsHandedBackOnce() = runComposeUiTest {
        val chosen = mutableListOf<SyncChoice>()
        setContent {
            ProvideStrings {
                Column { SyncConflictChoices(asked, onChoose = { chosen += it }) }
            }
        }
        onNodeWithTag(SyncConflictTags.HERE).performClick()
        waitForIdle()
        mainClock.advanceTimeBy(400)
        onNodeWithTag(SyncConflictTags.CONFIRM).performClick()
        onNodeWithTag(SyncConflictTags.CONFIRM).performClick()
        waitForIdle()
        assertEquals(listOf(SyncChoice.KeepHere), chosen)
    }

    /** A double tap on an answer lands its second tap where "Remove them" is drawn: it must remove nothing. */
    @Test
    fun removeThemIgnoresAPressTheMomentItAppears() = runComposeUiTest {
        val chosen = mutableListOf<SyncChoice>()
        setContent {
            ProvideStrings {
                Column { SyncConflictChoices(asked, onChoose = { chosen += it }) }
            }
        }
        onNodeWithTag(SyncConflictTags.THERE).performClick()
        onNodeWithTag(SyncConflictTags.CONFIRM).performClick()
        waitForIdle()
        assertEquals(emptyList<SyncChoice>(), chosen)
        mainClock.advanceTimeBy(400)
        onNodeWithTag(SyncConflictTags.CONFIRM).performClick()
        waitForIdle()
        assertEquals(listOf(SyncChoice.TakeThere), chosen)
    }

    /** The question still up a while after an answer means the answer was not stored: it can be given again. */
    @Test
    fun anAnswerThatDidNotTakeCanBeGivenAgain() = runComposeUiTest {
        val chosen = mutableListOf<SyncChoice>()
        setContent {
            ProvideStrings {
                Column { SyncConflictChoices(asked, onChoose = { chosen += it }) }
            }
        }
        onNodeWithTag(SyncConflictTags.MERGE).performClick()
        onNodeWithTag(SyncConflictTags.MERGE).performClick()
        waitForIdle()
        assertEquals(listOf(SyncChoice.Merge), chosen)
        mainClock.advanceTimeBy(2_500)
        onNodeWithTag(SyncConflictTags.MERGE).performClick()
        waitForIdle()
        assertEquals(listOf(SyncChoice.Merge, SyncChoice.Merge), chosen)
    }

    @Test
    fun underARemoteTheRecommendedAnswerTakesFocusAndEscPutsItOff() = runComposeUiTest {
        var chosen: SyncChoice? = null
        var later = 0
        var open by mutableStateOf(true)
        setContent {
            ProvideStrings {
                CompositionLocalProvider(LocalRemoteArrows provides true) {
                    if (open) SyncConflictDialog(asked, onChoose = { chosen = it; open = false }, onLater = { later++; open = false })
                }
            }
        }
        waitUntilExactlyOneExists(hasTestTag(SyncConflictTags.MERGE), 10_000)
        waitForIdle()
        onNodeWithTag(SyncConflictTags.MERGE).assertIsFocused()
        onNodeWithTag(SyncConflictTags.MERGE).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag(SyncConflictTags.HERE).assertIsFocused()
        onNodeWithTag(SyncConflictTags.HERE).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertNull(chosen)
        assertEquals(1, later)
    }

    @Test
    fun underARemoteTheSecondPressStartsOnBackAndBackReturnsToTheAnswer() = runComposeUiTest {
        var chosen: SyncChoice? = null
        setContent {
            ProvideStrings {
                CompositionLocalProvider(LocalRemoteArrows provides true) {
                    SyncConflictDialog(asked, onChoose = { chosen = it }, onLater = {})
                }
            }
        }
        waitUntilExactlyOneExists(hasTestTag(SyncConflictTags.MERGE), 10_000)
        waitForIdle()
        onNodeWithTag(SyncConflictTags.MERGE).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag(SyncConflictTags.HERE).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        // The safe press is the one under the remote.
        onNodeWithTag(SyncConflictTags.BACK).assertIsFocused()
        onNodeWithTag(SyncConflictTags.BACK).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithTag(SyncConflictTags.HERE).assertIsFocused()
        assertNull(chosen)
        onNodeWithTag(SyncConflictTags.HERE).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithTag(SyncConflictTags.BACK).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag(SyncConflictTags.CONFIRM).assertIsFocused()
        mainClock.advanceTimeBy(400)
        onNodeWithTag(SyncConflictTags.CONFIRM).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(SyncChoice.KeepHere, chosen)
    }
}
