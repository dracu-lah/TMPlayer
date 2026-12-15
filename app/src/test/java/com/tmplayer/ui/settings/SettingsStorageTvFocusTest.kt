package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.FormFactor
import com.tmplayer.data.FreeUpReview
import com.tmplayer.data.StorageChart
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.StorageForm
import com.tmplayer.ui.components.StorageUsage
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Storage use under a television remote (UR-07): the remote lands on Clear, Up walks the parts, OK
 * ticks one, Down goes parts, then Clear, then Choose videos, and nothing on the way is a dead stop.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SettingsStorageTvFocusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private val mb = 1024L * 1024
    private val gb = 1024 * mb

    private val figures = StorageChart.Figures(
        downloads = 3 * gb, unfinished = 900 * mb, recent = 1 * gb, unmatched = 2 * gb, pictures = 40 * mb,
        deviceTotal = 16 * gb, deviceFree = 4 * gb,
    )

    /** The page's own sections: whole groups, no items. */
    private val sections = listOf(
        FreeUpReview.Section(FreeUpReview.Group.Unfinished, 900 * mb),
        FreeUpReview.Section(FreeUpReview.Group.Recent, 1 * gb),
        FreeUpReview.Section(FreeUpReview.Group.Unmatched, 2 * gb),
        FreeUpReview.Section(FreeUpReview.Group.Pictures, 40 * mb),
        FreeUpReview.Section(FreeUpReview.Group.Downloads, 3 * gb),
    )

    private var cleared = 0
    private val landing = FocusRequester()

    private fun show(onlyDownloads: Boolean = false) {
        FormFactor.override(true)
        val parts = if (onlyDownloads) sections.takeLast(1) else sections
        rule.setContent {
            TMPlayerTheme {
                var picks by remember { mutableStateOf(FreeUpReview.initial(parts)) }
                Box(Modifier.fillMaxSize().background(Tone.background).verticalScroll(rememberScrollState())) {
                    StorageUsage(
                        figures = figures,
                        measured = true,
                        sections = parts,
                        picks = picks,
                        onPicks = { picks = it },
                        onClear = { cleared++ },
                        onChoose = {},
                        form = StorageForm.Tv,
                        clearFocus = landing.takeIf { !onlyDownloads },
                        firstRowFocus = landing.takeIf { onlyDownloads },
                    )
                }
            }
        }
        rule.waitForIdle()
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
        // The page's landing: the request the Storage page makes once its pane is up.
        rule.runOnUiThread { landing.requestFocus() }
        rule.waitForIdle()
    }

    private fun press(tag: String, key: Key, index: Int? = null) {
        val node = if (index == null) rule.onNodeWithTag(tag) else rule.onAllNodesWithTag(tag)[index]
        node.performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `the remote lands on Clear when something is ticked`() {
        show()
        rule.onNodeWithTag("usage-clear").assertIsFocused()
    }

    @Test
    fun `Up from Clear walks the parts and Down walks back to Clear then Choose videos`() {
        show()
        val rows = rule.onAllNodesWithTag("usage-row").fetchSemanticsNodes().size
        assertEquals(5, rows)
        press("usage-clear", Key.DirectionUp)
        rule.onAllNodesWithTag("usage-row")[rows - 1].assertIsFocused()
        repeat(rows - 1) { press("usage-row", Key.DirectionUp, index = rows - 1 - it) }
        rule.onAllNodesWithTag("usage-row")[0].assertIsFocused()
        repeat(rows - 1) { press("usage-row", Key.DirectionDown, index = it) }
        press("usage-row", Key.DirectionDown, index = rows - 1)
        rule.onNodeWithTag("usage-clear").assertIsFocused()
        press("usage-clear", Key.DirectionDown)
        rule.onNodeWithTag("usage-choose").assertIsFocused()
        press("usage-choose", Key.DirectionUp)
        rule.onNodeWithTag("usage-clear").assertIsFocused()
    }

    @Test
    fun `OK ticks Downloads and Clear then counts it, OK on Clear clears`() {
        show()
        val last = rule.onAllNodesWithTag("usage-row").fetchSemanticsNodes().size - 1
        rule.onAllNodesWithTag("usage-row")[last].requestFocus()
        rule.onAllNodesWithTag("usage-row")[last].performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        // Everything is ticked now, so the button counts the downloads too.
        val before = cleared
        rule.onNodeWithTag("usage-clear").requestFocus()
        rule.onNodeWithTag("usage-clear").performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(before + 1, cleared)
    }

    @Test
    fun `with only Downloads the button is off and Down from the row still reaches Choose videos`() {
        show(onlyDownloads = true)
        // The landing is the first part, near the donut.
        rule.onAllNodesWithTag("usage-row")[0].assertIsFocused()
        press("usage-row", Key.DirectionDown, index = 0)
        // Clear is off, so the remote steps over it to Choose videos rather than stopping dead.
        rule.onNodeWithTag("usage-choose").assertIsFocused()
        assertEquals(0, cleared)
    }

    @Test
    fun `Clear asks first whenever Downloads is ticked, though the page's parts have no items`() {
        val ticked = FreeUpReview.Picks(setOf(FreeUpReview.id(FreeUpReview.Group.Downloads, FreeUpReview.WHOLE)))
        // The item-less sections make the review's own question blind to it.
        assertEquals(false, FreeUpReview.asksFirst(ticked, sections))
        assertEquals(true, downloadsTicked(ticked, sections))
        assertEquals(false, downloadsTicked(FreeUpReview.initial(sections), sections))
        assertEquals(false, downloadsTicked(FreeUpReview.Picks(emptySet()), sections))
    }
}
