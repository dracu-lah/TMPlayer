package com.tmplayer.desktop.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.FormatFacts
import com.tmplayer.ui.components.FormatBadge
import com.tmplayer.ui.components.FormatBadgeRow
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Test

/** The hollow badge (read from the file name) says why it is hollow: its accessibility label carries the note. */
@OptIn(ExperimentalTestApi::class)
class FormatBadgeExplainTest {
    private val hollow = FormatFacts.Tag(FormatFacts.Kind.Codec, "HEVC", fromName = true)
    private val solid = FormatFacts.Tag(FormatFacts.Kind.Codec, "H264")

    @Test
    fun `an explaining hollow badge is labelled with the file name note`() = runComposeUiTest {
        var note = ""
        setContent { TmMaterialTheme(dark = true) { note = LocalStrings.current.detailFromNameNote; FormatBadge(hollow, explain = true) } }
        waitForIdle()
        assertEquals(1, onAllNodesWithContentDescription("HEVC, $note").fetchSemanticsNodes().size)
    }

    @Test
    fun `a solid badge and a badge not asked to explain carry no note`() = runComposeUiTest {
        var note = ""
        setContent {
            TmMaterialTheme(dark = true) {
                note = LocalStrings.current.detailFromNameNote
                FormatBadge(solid, explain = true)
                FormatBadge(hollow)
            }
        }
        waitForIdle()
        assertEquals(0, onAllNodesWithContentDescription("H264, $note").fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithContentDescription("HEVC, $note").fetchSemanticsNodes().size)
    }

    @Test
    fun `a badge row explains its hollow badges by default`() = runComposeUiTest {
        var note = ""
        setContent { TmMaterialTheme(dark = true) { note = LocalStrings.current.detailFromNameNote; FormatBadgeRow(listOf(solid, hollow)) } }
        waitForIdle()
        assertEquals(1, onAllNodesWithContentDescription("HEVC, $note").fetchSemanticsNodes().size)
    }
}
