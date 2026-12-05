package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * keepTopInSight on Android's Compose: focus on a first row that fits brings the list back to its
 * top, so the heading above it is not left cut. The desktop's IntentModifiersTest checks the same on
 * Compose Multiplatform; the modifier hears the focused row through bring-into-view on both, since
 * Compose 1.13 made onFocusedBoundsChanged a no-op.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class KeepTopInSightTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        Motion.television = false
    }

    @Test
    fun `focus on a first row that fits brings the list back to its top`() = topComesBack(television = false)

    @Test
    fun `on a television the list jumps back to its top`() = topComesBack(television = true)

    @Test
    fun `a row that would not fit on the first screen leaves the list where it is`() {
        val state = LazyListState()
        rule.setContent {
            LazyColumn(Modifier.size(200.dp, 300.dp).keepTopInSight(state), state = state) {
                item { Box(Modifier.fillMaxWidth().height(100.dp)) }
                items(20) { row -> Box(Modifier.fillMaxWidth().height(80.dp).testTag("row$row").focusable()) }
            }
        }
        rule.runOnIdle { state.requestScrollToItem(0, 40) }
        rule.waitForIdle()
        // Row 2's foot with the list at its top: 100 + 3 x 80 = 340 dp, past the 300 dp list.
        rule.onNodeWithTag("row2").requestFocus()
        rule.waitForIdle()
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(true, state.firstVisibleItemScrollOffset > 0)
    }

    private fun topComesBack(television: Boolean) {
        Motion.television = television
        val state = LazyListState()
        rule.setContent {
            LazyColumn(Modifier.size(200.dp, 300.dp).keepTopInSight(state), state = state) {
                // A heading that takes no focus, then rows that do.
                item { Box(Modifier.fillMaxWidth().height(100.dp)) }
                items(20) { row -> Box(Modifier.fillMaxWidth().height(80.dp).testTag("row$row").focusable()) }
            }
        }
        rule.runOnIdle { state.requestScrollToItem(0, 40) }
        rule.waitForIdle()
        assertEquals(40, state.firstVisibleItemScrollOffset)
        rule.onNodeWithTag("row0").requestFocus()
        rule.waitForIdle()
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(0, state.firstVisibleItemScrollOffset)
    }
}
