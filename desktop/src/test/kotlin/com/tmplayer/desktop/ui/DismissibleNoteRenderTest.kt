package com.tmplayer.desktop.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.CardIds
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.components.DismissibleNote
import com.tmplayer.ui.components.ProvideNotes
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** A [DismissibleNote] in a real composition: its close takes focus (the remote's D-pad), and a close is kept. */
@OptIn(ExperimentalTestApi::class)
class DismissibleNoteRenderTest {
    private val dataStore = SettingsStore.openDataStore(Files.createTempDirectory("tm-note").resolve(SettingsStore.FILE_NAME).toFile())

    /** A new [SettingsStore] over the same file: what a restart sees. */
    private fun store() = SettingsStore(dataStore)

    @Test
    fun `the close button is focusable, closes the note and is remembered`() = runComposeUiTest {
        val settings = store()
        setContent { TmMaterialTheme(dark = true) { ProvideNotes(settings) { DismissibleNote(CardIds.NOTE_SORT_LOADED, "A note") } } }
        waitUntil(timeoutMillis = 5_000L) { onAllNodesWithText("A note").fetchSemanticsNodes().size == 1 }
        val close = onNode(hasClickAction())
        close.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused))
        close.performClick()
        waitUntil(timeoutMillis = 5_000L) { onAllNodesWithText("A note").fetchSemanticsNodes().isEmpty() }
        waitUntil(timeoutMillis = 5_000L) { runBlocking { settings.cardDismissed(CardIds.NOTE_SORT_LOADED).first() } }
        assertTrue(runBlocking { settings.cardDismissed(CardIds.NOTE_SORT_LOADED).first() })
    }

    @Test
    fun `a note closed before does not show again`() = runComposeUiTest {
        val settings = store()
        runBlocking { settings.dismissCard(CardIds.NOTE_AUTO_SAVED) }
        setContent { TmMaterialTheme(dark = true) { ProvideNotes(settings) { DismissibleNote(CardIds.NOTE_AUTO_SAVED, "Gone") } } }
        waitForIdle()
        Thread.sleep(300)
        waitForIdle()
        assertEquals(0, onAllNodesWithText("Gone").fetchSemanticsNodes().size)
    }

    @Test
    fun `a note closed in one run is still closed when the store is recreated`() {
        runComposeUiTest {
            setContent { TmMaterialTheme(dark = true) { ProvideNotes(store()) { DismissibleNote(CardIds.NOTE_SELECTION_MIX, "Once") } } }
            waitUntil(timeoutMillis = 5_000L) { onAllNodesWithText("Once").fetchSemanticsNodes().size == 1 }
            onNode(hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000L) { runBlocking { store().cardDismissed(CardIds.NOTE_SELECTION_MIX).first() } }
        }
        runComposeUiTest {
            setContent { TmMaterialTheme(dark = true) { ProvideNotes(store()) { DismissibleNote(CardIds.NOTE_SELECTION_MIX, "Once") } } }
            waitForIdle()
            Thread.sleep(300)
            waitForIdle()
            assertEquals("a fresh run does not show it", 0, onAllNodesWithText("Once").fetchSemanticsNodes().size)
        }
    }

    @Test
    fun `without a store a note shows and closes for the visit`() = runComposeUiTest {
        setContent { TmMaterialTheme(dark = true) { DismissibleNote(CardIds.NOTE_SORT_LOADED, "No store") } }
        waitUntil(timeoutMillis = 5_000L) { onAllNodesWithText("No store").fetchSemanticsNodes().size == 1 }
        onNode(hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000L) { onAllNodesWithText("No store").fetchSemanticsNodes().isEmpty() }
    }
}
