package com.tmplayer.player

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.Bookmark
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The list of a video's bookmarks offers the one just deleted back. */
@RunWith(RobolectricTestRunner::class)
class BookmarksUndoLineTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `the deleted bookmark is offered back with Undo`() {
        var undone = 0
        rule.setContent {
            TMPlayerTheme {
                BookmarksSheet(
                    bookmarks = emptyList(),
                    onAdd = {},
                    onPick = {},
                    onDismiss = {},
                    onClose = {},
                    removed = Bookmark(-100L, 1L, 10L, 10_000L, "Lemma"),
                    onUndo = { undone++ },
                )
            }
        }
        rule.onNodeWithText("Lemma", substring = true).assertIsDisplayed()
        rule.onNodeWithText(L.searchUndo).performClick()
        rule.runOnIdle { assertEquals(1, undone) }
    }
}
