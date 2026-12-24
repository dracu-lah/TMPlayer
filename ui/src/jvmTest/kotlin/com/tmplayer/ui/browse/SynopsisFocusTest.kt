package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A focused description is a filled box with room round its words, and the words never move for it. */
class SynopsisFocusTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theFillReachesPastTheWordsAndFocusMovesNothing() {
        val story = "A long account of the harbour and the boats that leave it. ".repeat(12)
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.padding(40.dp).width(320.dp)) { Synopsis(story) }
            }
        }
        fun words() = compose.onNodeWithText(story, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val rest = words()
        compose.onNode(hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        assertEquals(rest, words())
        val box = compose.onNode(hasClickAction()).fetchSemanticsNode().boundsInRoot
        val room = with(compose.density) { 8.dp.toPx() }
        assertTrue("$box round $rest", rest.left - box.left >= room && box.right - rest.right >= room && rest.top - box.top >= room)
    }
}
