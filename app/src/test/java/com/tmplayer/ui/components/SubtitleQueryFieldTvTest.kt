package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * Android TV, online subtitle search: the keyboard could not be dismissed, Back and Enter brought
 * it back and the results could not be picked. The box is closed until OK or Enter is pressed on it,
 * Enter while typing submits and leaves for Search, and the arrows reach what is under the box.
 * Back and the text input session are [com.tmplayer.ui.TvFieldKeyboardTest]'s.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SubtitleQueryFieldTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private var searches = 0

    private fun tv() {
        FormFactor.override(true)
        searches = 0
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    var q by remember { mutableStateOf("batman") }
                    SubtitleQueryField(q, { q = it }, "Title", "Search", onSearch = { searches++ })
                    Text("Result", Modifier.testTag("result").clickable {})
                }
            }
        }
        val root = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        rule.waitForIdle()
        rule.onNodeWithTag(SUBTITLE_QUERY_TAG).requestFocus()
        rule.onNodeWithTag(SUBTITLE_QUERY_TAG).assertIsFocused()
    }

    private fun press(tag: String, key: Key) {
        rule.onNodeWithTag(tag, useUnmergedTree = true).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `Enter opens the box first, and only then searches and leaves it`() {
        tv()
        press(SUBTITLE_QUERY_TAG, Key.Enter)
        assertEquals(0, searches)
        press(SUBTITLE_QUERY_TAG, Key.Enter)
        assertEquals(1, searches)
        rule.onNodeWithTag(SUBTITLE_SEARCH_TAG).assertIsFocused()
    }

    @Test
    fun `the arrows reach the results under the box`() {
        tv()
        press(SUBTITLE_QUERY_TAG, Key.DirectionDown)
        press(SUBTITLE_SEARCH_TAG, Key.DirectionDown)
        rule.onNodeWithTag("result").assertIsFocused()
    }
}
