package com.tmplayer.ui.browse

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** O-03: a video's page opens in stages, what the eye sees first. */
@OptIn(ExperimentalTestApi::class)
class DetailStageTest {

    private fun stages(atOnce: Boolean): List<Int> {
        val seen = mutableListOf<Int>()
        runComposeUiTest {
            var painted by mutableStateOf(false)
            setContent {
                val stage = rememberDetailStage("page", painted, atOnce)
                SideEffect { if (seen.lastOrNull() != stage) seen += stage }
            }
            waitForIdle()
            // Nothing advances before the page paints.
            assertEquals(1, seen.size)
            painted = true
            waitForIdle()
        }
        return seen
    }

    @Test
    fun `a page opened afresh goes header, words, rows`() {
        assertEquals(listOf(DetailStage.HEADER, DetailStage.WORDS, DetailStage.ALL), stages(atOnce = false))
    }

    @Test
    fun `a page come back to is whole at once`() {
        assertEquals(listOf(DetailStage.ALL), stages(atOnce = true))
    }
}
