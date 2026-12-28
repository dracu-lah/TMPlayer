package com.tmplayer.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.VideoFaceting
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A search's pages can add no card: the list asks for a few by itself, then waits for the viewer. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class IdleLoadsTest {

    @get:Rule val compose = createComposeRule()

    private var asked = 0

    /** A list too short to scroll whose every page adds nothing. */
    private fun show() {
        var loading by mutableStateOf(false)
        val load = {
            asked++
            loading = true
        }
        compose.setContent {
            val list = rememberLazyListState()
            val idle = rememberIdleLoads(Unit, load)
            LaunchedEffect(loading) { loading = false }
            LazyColumn(state = list, modifier = Modifier.size(300.dp).movesList(idle).testTag("list")) {
                item { androidx.compose.foundation.layout.Box(Modifier.size(40.dp)) }
            }
            LoadMoreAhead(list, enabled = !loading, idle = idle, onLoadMore = load)
        }
        compose.waitForIdle()
    }

    @Test
    fun `it stops by itself and a wheel or a drag asks on`() {
        show()
        assertEquals(VideoFaceting.IDLE_LOADS, asked)
        compose.onNodeWithTag("list").performMouseInput { scroll(5f) }
        compose.waitForIdle()
        assertEquals("the move's page and the cap after it", VideoFaceting.IDLE_LOADS * 2 + 1, asked)
        compose.onNodeWithTag("list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals(VideoFaceting.IDLE_LOADS * 3 + 2, asked)
    }

    @Test
    fun `a new place starts the count over`() {
        val idle = IdleLoads()
        repeat(VideoFaceting.IDLE_LOADS) { assertEquals(true, idle.may(0)) }
        assertEquals(false, idle.may(0))
        assertEquals(true, idle.may(1))
    }
}
