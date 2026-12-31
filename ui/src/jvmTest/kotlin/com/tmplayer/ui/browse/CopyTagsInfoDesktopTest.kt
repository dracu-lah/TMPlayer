package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The computer's info icon: a tooltip on hover, kept open by a click, shut by Escape. */
@OptIn(ExperimentalTestApi::class)
class CopyTagsInfoDesktopTest {
    @get:Rule
    val compose = createComposeRule()

    @After
    fun restore() {
        Motion.reduced = false
    }

    private val note = "WEB-DL note"

    private fun show(notes: List<String>) {
        Motion.reduced = true
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CopyTagsInfo(notes) }
            }
        }
        compose.waitForIdle()
    }

    private fun open() = compose.onAllNodes(hasTestTag(COPY_TAGS_PANEL_TAG)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun noLabelsNoIcon() {
        show(emptyList())
        compose.onNodeWithTag(COPY_TAGS_INFO_TAG).assertDoesNotExist()
    }

    @Test
    fun hoverShowsAndLeavingHides() {
        show(listOf(note))
        val icon = compose.onNodeWithTag(COPY_TAGS_INFO_TAG)
        icon.assertContentDescriptionEquals(Translator.english().detailCopyTagsHeading)
        icon.performMouseInput { moveTo(center) }
        compose.waitForIdle()
        compose.onNodeWithText(note).assertExists()
        icon.performMouseInput { moveTo(Offset(-200f, -200f)) }
        compose.waitForIdle()
        assertEquals(false, open())
    }

    @Test
    fun aClickKeepsItOpenAndEscapeClosesIt() {
        show(listOf(note))
        val icon = compose.onNodeWithTag(COPY_TAGS_INFO_TAG)
        icon.performClick()
        compose.waitForIdle()
        icon.performMouseInput { moveTo(Offset(-200f, -200f)) }
        compose.waitForIdle()
        assertEquals(true, open())
        compose.onNodeWithTag(COPY_TAGS_PANEL_TAG).performKeyInput { pressKey(Key.Escape) }
        compose.waitForIdle()
        assertEquals(false, open())
    }
}
