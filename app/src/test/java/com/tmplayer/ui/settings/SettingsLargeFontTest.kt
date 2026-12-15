package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SupportReminder
import com.tmplayer.ui.DrainMainLooperRule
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.LogBundle
import com.tmplayer.data.ReportSender.State
import com.tmplayer.ui.theme.TmMaterialTheme

/**
 * Settings' own dialogs and cards at the smallest phone width and the largest system font (200%):
 * every button stays on the screen and none is drawn over another.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsLargeFontTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private val counters = SupportReminder.Counters(completedWatches = 7, watchTimeMs = 11L * 60 * 60 * 1000)

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp-port-night-xhdpi")
    fun `the support window keeps its buttons on the screen at a 200 percent font`() {
        FormFactor.override(false)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 2f)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        CoffeeDialog(counters, asking = true, onLater = {}, onNever = {})
                    }
                }
            }
        }
        rule.waitForIdle()
        val words = com.tmplayer.i18n.L
        val labels = listOf(words.supportSponsorGithub, words.supportStarGithub, words.supportDontShow, words.supportMaybeLater)
        val width = rule.activity.resources.displayMetrics.widthPixels.toFloat()
        val rects = labels.map { label ->
            val node = rule.onAllNodesWithText(label).onFirst().fetchSemanticsNode()
            node.boundsInRoot
        }
        rects.forEachIndexed { i, r ->
            assertTrue("${labels[i]} $r runs off the left", r.left >= 0f)
            assertTrue("${labels[i]} $r runs off the right of $width", r.right <= width)
            assertTrue("${labels[i]} has a width", r.width > 0f)
        }
        // Sponsor and Star: one beside the other or one under the other, never over each other.
        assertTrue("Sponsor and Star overlap", !rects[0].overlaps(rects[1]))
        assertTrue("the last two overlap", !rects[2].overlaps(rects[3]))
        assertEquals(4, rects.size)
    }

    private fun cards(content: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(false)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 2f)) {
                TMPlayerTheme { Box(Modifier.fillMaxSize().background(Tone.background)) { content() } }
            }
        }
        rule.waitForIdle()
    }

    private fun assertButtonsFit(vararg labels: String) {
        val width = rule.activity.resources.displayMetrics.widthPixels.toFloat()
        val rects = labels.map { rule.onAllNodesWithText(it).onFirst().fetchSemanticsNode().boundsInRoot }
        rects.forEachIndexed { i, r ->
            assertTrue("${labels[i]} $r is off the screen of $width", r.left >= 0f && r.right <= width)
        }
        for (a in rects.indices) for (b in a + 1 until rects.size) {
            assertTrue("${labels[a]} overlaps ${labels[b]}", !rects[a].overlaps(rects[b]))
        }
        // Whole words: a button reads on one line, it is the row that wraps.
        for (label in labels) {
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            val _ = rule.onAllNodesWithText(label).onFirst().fetchSemanticsNode().config
                .getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            assertEquals("$label wraps inside its button", 1, results.first().lineCount)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp-port-night-xhdpi")
    fun `the language notice keeps both buttons whole at a 200 percent font`() {
        cards { LanguageNoticeCard(language = "es", onKeep = {}, onChange = {}) }
        val w = com.tmplayer.i18n.L
        assertButtonsFit(w.commonChange, w.languageKeep)
    }

    // Moved from SendToDeveloperPanelTest: same tests, same assertions.
    /**
     * U19: Send to developer asks with the safe press focused, as its comment always said and as the
     * title report and every confirm do: an OK meant for something else never sends the report. The
     * buttons stand in one order with the other panels, Cancel then Send report.
     */

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the question lands on Cancel, not on Send report`() {
        FormFactor.override(true)
        val report = LogBundle.Result(
            text = "report",
            bytes = 2048,
            parts = listOf(LogBundle.Part(LogBundle.Kind.DEVICE, 1)),
            droppedSessions = 0,
            droppedLogLines = 0,
        )
        var state by mutableStateOf<State>(State.Confirm(report))
        rule.setContent {
            TmMaterialTheme(dark = true) {
                SendPanel(state = state, onSend = {}, onCancelSend = {}, onClose = {}, onAgain = {})
            }
        }
        rule.waitForIdle()
        // The panel's window as a television's: out of touch mode and holding focus, which
        // Robolectric does not give a dialog by itself. Then the step's focus is asked again.
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val roots = (global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<android.view.View>).toList()
        val panel = roots.last().parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            panel, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            panel, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        state = State.Sending(report)
        rule.waitForIdle()
        state = State.Confirm(report)
        rule.waitForIdle()
        rule.onNodeWithText("Cancel").assertIsFocused()
        rule.onNodeWithText("Send report").assertIsNotFocused()
        // Cancel first, Send report last at the end edge.
        val cancel = rule.onNodeWithText("Cancel").fetchSemanticsNode().boundsInRoot
        val send = rule.onNodeWithText("Send report").fetchSemanticsNode().boundsInRoot
        assertTrue("Cancel stands before Send report", cancel.right <= send.left)
    }
}
