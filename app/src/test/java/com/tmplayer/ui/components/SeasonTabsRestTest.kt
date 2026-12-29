package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SeriesSeason
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.REMOTE_REST_MS
import com.tmplayer.ui.browse.SeasonTabs
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A television's season tabs load only the season the remote rests on, and Down takes it at once. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SeasonTabsRestTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val picked = mutableListOf<Int>()
    private var chosen by mutableStateOf(1)

    /** The season whose list the remote went down into. */
    private var entered = 0

    @After
    fun reset() = FormFactor.override(false)

    private fun show() {
        // The tabs ask which device this is, not the qualifiers: a remote's rest applies to a television.
        FormFactor.override(true)
        val seasons = (1..12).map { SeriesSeason(it, emptyList()) }
        compose.setContent {
            // A remote, not a finger: in touch mode a tab takes no focus.
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            TmMaterialTheme(dark = true) {
                Column {
                    SeasonTabs(seasons, chosen, { picked += it; chosen = it })
                    val shown = chosen
                    androidx.compose.runtime.key(shown) {
                        Box(Modifier.size(200.dp, 80.dp).testTag("list").onFocusChanged { if (it.isFocused) entered = shown }.focusable())
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Season 1").requestFocus()
        compose.onNodeWithText("Season 1").assertIsFocused()
        compose.mainClock.advanceTimeBy(REMOTE_REST_MS * 2)
        picked.clear()
    }

    private fun press(key: Key) = compose.onRoot().performKeyInput { pressKey(key) }

    @Test
    fun `seasons passed over are not loaded`() {
        show()
        compose.mainClock.autoAdvance = false
        repeat(7) {
            press(Key.DirectionRight)
            compose.mainClock.advanceTimeBy(REMOTE_REST_MS / 3)
        }
        assertEquals(emptyList<Int>(), picked)
        compose.mainClock.advanceTimeBy(REMOTE_REST_MS * 2)
        assertEquals(listOf(8), picked)
    }

    @Test
    fun `down at once lands in the season under the remote`() {
        show()
        compose.mainClock.autoAdvance = false
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeByFrame()
        press(Key.DirectionDown)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("list").assertIsFocused()
        assertEquals(2, chosen)
        assertEquals(2, entered)
    }
}
