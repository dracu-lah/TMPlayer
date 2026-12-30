package com.tmplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.ui.browse.ListNameDialog
import com.tmplayer.ui.lock.RenameProfile
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Test

/** A name typed into a question is not lost to a press beside it; an untouched one closes as before. */
@OptIn(ExperimentalTestApi::class)
class TypedWordsStayTest {

    private var closed = 0

    private fun ComposeUiTest.show(question: @Composable () -> Unit) {
        setContent { TmMaterialTheme(dark = true) { Box(Modifier.fillMaxSize()) { question() } } }
        waitForIdle()
    }

    private fun ComposeUiTest.pressBeside() {
        val roots = onAllNodes(isRoot())
        roots[roots.fetchSemanticsNodes().lastIndex].performMouseInput { click(Offset(3f, 3f)) }
        waitForIdle()
    }

    private fun ComposeUiTest.check(question: @Composable () -> Unit, typed: Boolean) {
        show(question)
        if (typed) onAllNodes(hasSetTextAction())[0].performTextReplacement("Weekend")
        waitForIdle()
        pressBeside()
        assertEquals(if (typed) 0 else 1, closed)
    }

    private val list: @Composable () -> Unit = { ListNameDialog("Rename list", "Later", "Save", onSave = {}, onDismiss = { closed++ }) }
    private val profile: @Composable () -> Unit = { RenameProfile("Sam", onSave = {}, onDismiss = { closed++ }) }

    @Test
    fun `an untouched list name closes on a press beside it`() = runComposeUiTest { check(list, typed = false) }

    @Test
    fun `a typed list name stays`() = runComposeUiTest { check(list, typed = true) }

    @Test
    fun `an untouched profile name closes on a press beside it`() = runComposeUiTest { check(profile, typed = false) }

    @Test
    fun `a typed profile name stays`() = runComposeUiTest { check(profile, typed = true) }
}
