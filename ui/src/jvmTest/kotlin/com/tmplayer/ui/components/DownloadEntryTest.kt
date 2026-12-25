package com.tmplayer.ui.components

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DownloadEntryTest {
    @get:Rule val compose = createComposeRule()

    /** A video page over file 1 composes for its own file's progress and no other's. */
    @Test
    fun `another file's progress composes the page no times, its own once`() {
        val active = mutableStateOf(mapOf(1 to 10, 2 to 10))
        var page = 0
        var whole = 0
        compose.setContent {
            Whole(active) { whole++ }
            Page(active) { page++ }
        }
        compose.waitForIdle()
        fun step(map: Map<Int, Int>): Pair<Int, Int> {
            val before = page to whole
            compose.runOnIdle { active.value = map }
            compose.waitForIdle()
            return page - before.first to whole - before.second
        }
        // Left: the page as it is now. Right: as it was, reading the map in its body.
        assertEquals(0 to 1, step(mapOf(1 to 10, 2 to 20)))
        assertEquals(1 to 1, step(mapOf(1 to 20, 2 to 20)))
        assertEquals(1 to 1, step(mapOf(2 to 20)))
    }

    @androidx.compose.runtime.Composable
    private fun Page(active: androidx.compose.runtime.State<Map<Int, Int>>, composed: () -> Unit) {
        rememberFromDownloads(active, 1) { it[1] }.value
        SideEffect(composed)
    }

    @androidx.compose.runtime.Composable
    private fun Whole(active: androidx.compose.runtime.State<Map<Int, Int>>, composed: () -> Unit) {
        active.value[1]
        SideEffect(composed)
    }
}
