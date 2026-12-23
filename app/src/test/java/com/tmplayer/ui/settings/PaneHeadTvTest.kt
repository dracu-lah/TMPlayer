package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.keepTopInSight
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A page of the television's pane that runs past it by less than its heading gets its head back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class PaneHeadTvTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    @Test
    fun `Up to a first row already in view brings the head back from the list's end`() {
        FormFactor.override(true)
        lateinit var state: LazyListState
        rule.setContent {
            state = rememberLazyListState()
            val crumb = remember { SettingsBreadcrumb() }.also { it.state = state }
            CompositionLocalProvider(LocalSettingsBreadcrumb provides crumb) {
                PaneBringIntoView(enabled = true) {
                    // A 100 dp head and five 56 dp rows in 360 dp: 20 dp past it.
                    LazyColumn(
                        Modifier.height(360.dp).keepTopInSight(state, footRoom = PANE_FOOT_ROOM, focusedRow = { crumb.focusedItem }),
                        state = state,
                    ) {
                        settingsGroups {
                            settingsNote { Box(Modifier.fillMaxWidth().height(100.dp)) }
                            repeat(5) { row ->
                                item { Box(Modifier.fillMaxWidth().height(56.dp).testTag("row$row").focusable()) }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("row0").requestFocus()
        fun press(key: Key) {
            rule.onNode(isFocused()).performKeyInput { pressKey(key) }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
        }
        repeat(4) { press(Key.DirectionDown) }
        rule.onNodeWithTag("row4").assertIsFocused()
        assertTrue("the list is at its end", !state.canScrollForward)
        repeat(4) { press(Key.DirectionUp) }
        rule.onNodeWithTag("row0").assertIsFocused()
        assertEquals("the head shows whole", 0, state.firstVisibleItemScrollOffset)
    }
}
