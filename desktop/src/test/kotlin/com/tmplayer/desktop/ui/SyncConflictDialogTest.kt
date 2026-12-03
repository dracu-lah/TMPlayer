package com.tmplayer.desktop.ui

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

    private val asked = SyncConflict("Mi TV", 1_780_000_000_000L, SyncSide(3, 1, 2), SyncSide(4, 0, 1), firstSync = true)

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
        onNodeWithText(L.syncplaceConflictMessageFirst).assertExists()
        onNodeWithText(L.syncplaceConflictThere("Mi TV")).assertExists()
        onNodeWithText(L.syncplaceConflictCounts(3, 1, 2), substring = true).assertExists()
        onNodeWithTag(SyncConflictTags.THERE).performClick()
        waitForIdle()
        assertEquals(SyncChoice.TakeThere, chosen)
        assertEquals(0, later)

        chosen = null
        open = true
        waitUntilExactlyOneExists(hasTestTag(SyncConflictTags.LATER), 10_000)
        onNodeWithTag(SyncConflictTags.LATER).performClick()
        waitForIdle()
        assertNull(chosen)
        assertEquals(1, later)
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
}
