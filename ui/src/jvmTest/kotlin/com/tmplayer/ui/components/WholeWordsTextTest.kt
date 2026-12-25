package com.tmplayer.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WholeWordsTextTest {

    @get:Rule
    val compose = createComposeRule()

    private fun layout(word: String, width: Dp): TextLayoutResult {
        compose.setContent { WholeWordsText(AnnotatedString(word), maxLines = 4, modifier = Modifier.width(width).testTag("title")) }
        compose.waitForIdle()
        val found = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("title").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        return found.single()
    }

    @Test
    fun `a word wider than its line is never broken`() {
        val shown = layout("Benachrichtigungen", 90.dp)
        assertEquals(1, shown.lineCount)
        assertFalse(breaksInsideAWord(shown))
    }

    @Test
    fun `words still wrap at their spaces`() {
        val shown = layout("Privacy and lock", 80.dp)
        assertTrue(shown.lineCount > 1)
        assertFalse(breaksInsideAWord(shown))
    }
}
