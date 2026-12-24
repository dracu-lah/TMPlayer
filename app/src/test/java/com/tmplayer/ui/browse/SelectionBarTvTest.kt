package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The television's selection header (build 15): five pills are wider than the screen, so the count
 * got no width, stood one letter a line and left a blank band over the grid.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SelectionBarTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun show(language: String, rtl: Boolean = false): List<String> {
        FormFactor.override(true)
        Motion.reduced = true
        val s = Translator.load(language)
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(
                    LocalStrings provides s,
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Column(Modifier.fillMaxSize().background(Tone.background)) {
                        Box(Modifier.fillMaxWidth().testTag("bar")) {
                            SelectionBar(
                                count = 1, onDownload = {}, onSelectAll = {}, onCancel = {},
                                edge = 48.dp, onMark = {}, shown = 360,
                            )
                        }
                        Box(Modifier.testTag("grid").size(200.dp).focusable())
                    }
                }
            }
        }
        rule.waitForIdle()
        return listOf(s.gridSelectedCount(1), s.commonCancel, s.gridDownload, s.gridSelectAllShown(360), s.gridMarkWatched, s.gridMarkUnwatched)
    }

    /** The count is one line, and every pill lies whole inside the edges, none over another. */
    private fun assertLaidOut(words: List<String>) {
        val density = rule.density.density
        val count = rule.onNodeWithText(words[0]).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        count.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertEquals("the count's lines", 1, layouts.single().lineCount)
        assertTrue("the count has no width", count.boundsInRoot.width > 0f)
        val pills = words.drop(1).map { rule.onNodeWithText(it).fetchSemanticsNode() }
        val width = 960 * density
        for ((node, word) in pills.zip(words.drop(1))) {
            val b = node.boundsInRoot
            assertTrue("$word cut: $b", b.width >= node.size.width - 1f && b.left >= 48 * density - 1f && b.right <= width - 48 * density + 1f)
        }
        for (i in pills.indices) for (j in i + 1 until pills.size) {
            assertTrue("${words[i + 1]} over ${words[j + 1]}", !pills[i].boundsInRoot.overlaps(pills[j].boundsInRoot))
        }
    }

    @Test
    fun `English fits, the bar no taller than two rows`() {
        val words = show("en")
        assertLaidOut(words)
        val density = rule.density.density
        assertTrue(rule.onNodeWithText(words[0]).fetchSemanticsNode().boundsInRoot.height <= 40 * density)
        val bar = rule.onNodeWithTag("bar").fetchSemanticsNode().boundsInRoot
        assertTrue("the bar is ${bar.height / density} dp tall", bar.height <= 170 * density)
    }

    @Test
    fun `German wraps its actions whole`() = assertLaidOut(show("de"))

    @Test
    fun `right to left keeps everything inside the edges`() = assertLaidOut(show("ar", rtl = true))

    @Test
    fun `the remote goes up from the grid to a pill, to Cancel, and back down`() {
        val words = show("en")
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
        fun press(key: Key) {
            rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
            rule.waitForIdle()
        }
        rule.onNodeWithTag("grid").requestFocus()
        press(Key.DirectionUp)
        rule.onNodeWithText(words[2]).assertIsFocused()
        press(Key.DirectionUp)
        rule.onNodeWithText(words[1]).assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNodeWithTag("grid").assertIsFocused()
    }
}
