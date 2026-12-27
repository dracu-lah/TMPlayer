package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Settings category list: descriptions wrap at large text instead of ending in dots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h1600dp-port-xhdpi")
class SettingsSubtitleWrapTest {

    @get:Rule(order = 0)
    val drain = DrainMainLooperRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        Motion.reduced = false
    }

    private fun layouts(font: Float): List<TextLayoutResult> {
        FormFactor.override(false)
        Motion.reduced = true
        RuntimeEnvironment.setFontScale(font)
        rule.setContent {
            TMPlayerTheme { SettingsScreen(chats = emptyList(), onLoggedOut = {}, accountFolders = emptyList()) }
        }
        repeat(8) {
            Thread.sleep(80)
            rule.waitForIdle()
        }
        val withLayout = SemanticsMatcher("has a text layout") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }
        val results = mutableListOf<TextLayoutResult>()
        rule.onAllNodes(withLayout, useUnmergedTree = true).fetchSemanticsNodes().forEach {
            val _ = it.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        }
        assertTrue("the list has its rows", results.size > 8)
        return results
    }

    private fun cut(results: List<TextLayoutResult>) = results
        .filter { r -> (0 until r.lineCount).any(r::isLineEllipsized) }
        .map { it.layoutInput.text.text }

    @Test
    fun `no description is cut at a larger text size`() = assertEquals(emptyList<String>(), cut(layouts(1.3f)))

    @Test
    fun `no description is cut at twice the text size`() = assertEquals(emptyList<String>(), cut(layouts(2f)))

    @Test
    fun `at the usual size a description keeps to one line`() {
        val long = layouts(1f).filter { (0 until it.lineCount).any(it::isLineEllipsized) }
        assertTrue(long.all { it.lineCount == 1 })
    }
}
