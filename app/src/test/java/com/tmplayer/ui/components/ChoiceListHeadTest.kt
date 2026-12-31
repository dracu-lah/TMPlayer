package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A long television picker walked down and back up shows its first section's heading again. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class ChoiceListHeadTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    @Test
    fun `Up to the first line scrolls back to the top`() = upToTheTop(groups = null)

    @Test
    fun `a list in cards scrolls back to the top too`() = upToTheTop(groups = List(12) { it / 4 })

    private fun upToTheTop(groups: List<Int>?) {
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.height(320.dp)) {
                    val places = groups?.let { cardPlaces(it) { line -> line % 4 == 0 } }
                    ChoiceList(groups = groups) {
                        ChoiceSection("Heading")
                        repeat(12) { line -> ChoiceLine(title = "Line $line", place = places?.get(line), onClick = {}) }
                    }
                }
            }
        }
        rule.waitForIdle()
        // A window the remote works in, as on a television.
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        fun line(n: Int) = rule.onNode(hasText("Line $n") and hasClickAction())
        fun press(key: Key) {
            rule.onNode(isFocused()).performKeyInput { pressKey(key) }
            rule.waitForIdle()
        }
        line(0).requestFocus()
        rule.waitForIdle()
        repeat(11) { press(Key.DirectionDown) }
        line(11).assertIsFocused()
        repeat(11) { press(Key.DirectionUp) }
        line(0).assertIsFocused()
        val scroll = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertEquals("the heading is back", 0f, scroll.value(), 0f)
    }
}
