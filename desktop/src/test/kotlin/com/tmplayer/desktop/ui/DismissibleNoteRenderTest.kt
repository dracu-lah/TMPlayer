package com.tmplayer.desktop.ui

import androidx.compose.runtime.CompositionLocalProvider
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
import com.tmplayer.ui.components.LocalNoteStore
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
    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-note").resolve(SettingsStore.FILE_NAME).toFile()),
    )

    @Test
    fun `the close button is focusable, closes the note and is remembered`() = runComposeUiTest {
        val settings = store()
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalNoteStore provides settings) {
                    DismissibleNote(CardIds.NOTE_SORT_LOADED, "A note")
                }
            }
        }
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
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalNoteStore provides settings) { DismissibleNote(CardIds.NOTE_AUTO_SAVED, "Gone") }
            }
        }
        waitForIdle()
        Thread.sleep(300)
        waitForIdle()
        assertEquals(0, onAllNodesWithText("Gone").fetchSemanticsNodes().size)
    }
}
