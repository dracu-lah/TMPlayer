package com.tmplayer.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.isUnspecified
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

    @Test
    fun `a title gets its full size back when its line grows wider`() {
        var width by mutableStateOf(90.dp)
        compose.setContent { WholeWordsText(AnnotatedString("Benachrichtigungen"), maxLines = 4, modifier = Modifier.width(width).testTag("title")) }
        val narrow = shown().layoutInput.style.fontSize.value
        width = 400.dp
        val wide = shown().layoutInput.style.fontSize
        assertTrue("$narrow against $wide", wide.isUnspecified || wide.value > narrow)
    }

    private fun shown(): TextLayoutResult {
        compose.waitForIdle()
        val found = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("title").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        return found.single()
    }
}
