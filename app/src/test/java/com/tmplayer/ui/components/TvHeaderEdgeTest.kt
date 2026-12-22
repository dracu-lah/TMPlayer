package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * N3: a header that carries [tvHeaderEdge] (the TV top bar, the Settings header and the chat grid
 * header all do) keeps a standing notice its gap under it, also when the header arrives, changes
 * height or leaves while the notice stands. Uses the Compose rule on purpose: a bare Robolectric
 * activity never runs the draw pass that re-measures after a state read in layout changes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeaderEdgeTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var header by mutableStateOf<Dp?>(null)

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun assertCardTop(why: String, expected: Dp) {
        rule.waitForIdle()
        val top = rule.onNodeWithTag("card").fetchSemanticsNode().boundsInRoot.top
        assertEquals(why, expected.value, top / rule.activity.resources.displayMetrics.density, 1f)
    }

    @Test
    fun `a standing notice follows the header as it arrives, grows and leaves`() {
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    header?.let { Box(Modifier.fillMaxWidth().height(it).tvHeaderEdge()) }
                    Box(Modifier.tvNoticePlacement(TvNoticeStack.Priority.Toast)) {
                        Box(Modifier.size(300.dp, 60.dp).testTag("card"))
                    }
                }
            }
        }
        assertCardTop("no header: the safe area", Tv.SafeV)
        rule.runOnUiThread { header = 96.dp }
        assertCardTop("under the header that arrived", 96.dp + ToastLayout.Gap)
        rule.runOnUiThread { header = 140.dp }
        assertCardTop("under the taller header", 140.dp + ToastLayout.Gap)
        rule.runOnUiThread { header = null }
        assertCardTop("the header left: the safe area again", Tv.SafeV)
        assertEquals("edge cleared with the header", 0, TvHeaderEdge.px)
    }

    /** A dialog is a window of its own: the header behind it does not push its notices down. */
    @Test
    fun `a notice in a dialog keeps to the safe area, not under the header behind it`() {
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(96.dp).tvHeaderEdge())
                    Dialog(
                        onDismissRequest = {},
                        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Box(Modifier.tvNoticePlacement(TvNoticeStack.Priority.Toast)) {
                                Box(Modifier.size(300.dp, 60.dp).testTag("card"))
                            }
                        }
                    }
                }
            }
        }
        assertCardTop("the safe area of the dialog", Tv.SafeV)
    }
}
