package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings search: the result pressed and the page's own row carry the same title, so for a moment
 * both are the target. The result leaving must not clear the mark the page's row has set, or the
 * walk to it goes past and ends at the page's foot.
 */
@OptIn(ExperimentalTestApi::class)
class JumpTargetHandoverTest {

    @Test
    fun `an old copy that leaves keeps the new one found`() = runComposeUiTest {
        val target = JumpTarget()
        var old by mutableStateOf(true)
        var new by mutableStateOf(false)
        setContent {
            Row {
                Box(Modifier.size(20.dp)) { if (old) Box(Modifier.size(10.dp).jumpTarget(target)) }
                Box(Modifier.size(20.dp)) { if (new) Box(Modifier.size(10.dp).jumpTarget(target)) }
            }
        }
        waitForIdle()
        new = true
        waitForIdle()
        old = false
        waitForIdle()
        assertTrue(target.placed)
        new = false
        waitForIdle()
        assertFalse(target.placed)
    }
}
