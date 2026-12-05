package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The subtitle look's shared controls (T15): the sample frame at a phone's, a television's and a desktop's
 * size and at the system font 1.3, the dragged line, the slider under a remote (Left and Right step it, Down
 * leaves it, it stops at its ends) and the long German and Arabic names on it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SubtitleControlsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val dp1: Float get() = rule.activity.resources.displayMetrics.density

    private fun bounds(description: String): Rect = rule.onAllNodes(hasContentDescription(description)).onFirst().fetchSemanticsNode().boundsInRoot

    // ---- the sample frame per form factor -----------------------------------------------------

    private data class Spec(val width: Int, val height: Int, val fontScale: Float, val style: SubtitleStyle)

    private var spec by mutableStateOf(Spec(360, 640, 1f, SubtitleStyle()))
    private var shown = false

    /** One composition for the whole test: [spec] changes between the looks. */
    private fun frameAt(width: Int, height: Int, fontScale: Float, style: SubtitleStyle, tv: Boolean = false) {
        FormFactor.override(tv)
        Motion.reduced = true
        spec = Spec(width, height, fontScale, style)
        if (!shown) {
            shown = true
            rule.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, spec.fontScale)) {
                    TMPlayerTheme {
                        Box(Modifier.size(spec.width.dp, spec.height.dp)) {
                            SubtitlePreview(spec.style, onPosition = { })
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun assertFrameAndLine(width: Int, style: SubtitleStyle) {
        val frame = bounds("Sample subtitle. Drag up or down to move the subtitles")
        assertTrue("the frame is 16:9 and no wider than 560 dp: $frame", kotlin.math.abs(frame.width / frame.height - 16f / 9f) < 0.02f)
        assertTrue("the frame fits its column", frame.width <= width * dp1 + 1f)
        assertTrue("the frame is no wider than 560 dp", frame.width <= 560 * dp1 + 1f)
        val line = rule.onAllNodes(hasText("This is how subtitles will look.")).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("the line stays inside its frame: $line in $frame", line.left >= frame.left - 1f && line.right <= frame.right + 1f && line.top >= frame.top - 1f && line.bottom <= frame.bottom + 1f)
    }

    @Test
    fun `the sample frame on a phone, a television and a desktop, at the default look and the largest and highest`() {
        val biggest = SubtitleStyle().withSizePercent(300).withPositionPercent(50).withBoxOpacity(47).withEdgeOpacity(30)
        for ((width, height, tv) in listOf(Triple(360, 640, false), Triple(960, 540, true), Triple(1280, 800, false))) {
            for (style in listOf(SubtitleStyle(), biggest, SubtitleStyle().withSizePercent(50).withPositionPercent(0))) {
                frameAt(width, height, 1f, style, tv)
                assertFrameAndLine(width, style)
            }
        }
    }

    @Test
    fun `the sample frame at the system font 1_3`() {
        for (width in listOf(360, 960, 1280)) {
            frameAt(width, 700, 1.3f, SubtitleStyle().withSizePercent(300).withPositionPercent(50))
            assertFrameAndLine(width, SubtitleStyle())
        }
    }

    @Test
    fun `dragging the sample line up reports a height between the bottom and the middle`() {
        val heights = mutableListOf<Int>()
        rule.setContent { TMPlayerTheme { Box(Modifier.size(360.dp, 400.dp)) { SubtitlePreview(SubtitleStyle(), onPosition = { heights += it }) } } }
        rule.waitForIdle()
        rule.onAllNodes(hasContentDescription("Sample subtitle. Drag up or down to move the subtitles")).onFirst().performTouchInput { swipeUp(startY = bottom - 1f, endY = top + 1f) }
        rule.waitForIdle()
        assertTrue("the drag reported heights: $heights", heights.isNotEmpty())
        assertTrue("every height is held between 0 and ${SubtitleStyle.POSITION_MAX}: $heights", heights.all { it in 0..SubtitleStyle.POSITION_MAX })
        assertEquals("a drag to the top of the frame is the middle", SubtitleStyle.POSITION_MAX, heights.last())
    }

    @Test
    fun `a preview with no drag handler has no drag description`() {
        rule.setContent { TMPlayerTheme { Box(Modifier.size(300.dp, 300.dp)) { SubtitlePreview(SubtitleStyle()) } } }
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodes(hasContentDescription("Sample subtitle. Drag up or down to move the subtitles")).fetchSemanticsNodes().size)
        assertNotNull(rule.onAllNodes(hasText("This is how subtitles will look.")).fetchSemanticsNodes().firstOrNull())
    }

    // ---- the slider under a remote ------------------------------------------------------------

    private fun focusedState(): String? = rule.onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `Left and Right step the slider, Down leaves it, and it stops at its ends`() {
        FormFactor.override(true)
        Motion.reduced = true
        var value by mutableStateOf(60)
        var next by mutableStateOf(0)
        rule.setContent {
            TMPlayerTheme {
                Column {
                    SubtitleSliderRow(title = "Edge opacity", value = value, range = 0..100, figure = "$value%", onChange = { value = it }, step = 10)
                    SubtitleSliderRow(title = "Box", value = next, range = 0..100, figure = "$next%", onChange = { next = it }, step = 10)
                }
            }
        }
        rule.waitForIdle()
        rule.onAllNodes(hasContentDescription("Edge opacity")).onFirst().requestFocus()
        rule.waitForIdle()
        assertEquals("60%", focusedState())
        press(Key.DirectionRight)
        assertEquals(70, value)
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        assertEquals(50, value)
        repeat(12) { press(Key.DirectionLeft) }
        assertEquals("stops at 0", 0, value)
        repeat(12) { press(Key.DirectionRight) }
        assertEquals("stops at 100", 100, value)
        // Down leaves the slider for the next one, and the value stays.
        press(Key.DirectionDown)
        assertEquals("the next slider has the remote", "0%", focusedState())
        assertEquals(100, value)
    }

    @Test
    fun `a long German name and an Arabic name on the slider keep the figure and the slider on screen`() {
        val german = "Deckkraft des Hintergrundrahmens hinter dem Untertitel in Prozent einstellen"
        val arabic = "شفافية الإطار الخلفي للترجمة بالنسبة المئوية"
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var title by mutableStateOf(german)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f), LocalLayoutDirection provides direction) {
                TMPlayerTheme { Box(Modifier.size(360.dp, 300.dp)) { SubtitleSliderRow(title = title, value = 40, range = 0..100, figure = "40%", onChange = { }, hint = "Hinweis") } }
            }
        }
        for ((dir, name) in listOf(LayoutDirection.Ltr to german, LayoutDirection.Rtl to arabic, LayoutDirection.Rtl to german)) {
            direction = dir
            title = name
            rule.waitForIdle()
            val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
            val slider = bounds(name)
            val texts = rule.onAllNodes(hasText(name)).fetchSemanticsNodes().map { it.boundsInRoot }
            val figure = rule.onAllNodes(hasText("40%")).onFirst().fetchSemanticsNode().boundsInRoot
            assertTrue("$dir: the name and the figure are inside the screen: $texts and $figure in $root", texts.all { it.left >= -1f && it.right <= root.right + 1f } && figure.left >= -1f && figure.right <= root.right + 1f)
            assertTrue("$dir: the slider is inside the screen: $slider in $root", // The slider's node reports its thumb's width beyond the track (10 dp a side).
                slider.left >= root.left - 12 * dp1 && slider.right <= root.right + 12 * dp1)
            assertTrue("the slider is at least 44 dp tall (Material's own): ${slider.height}", slider.height >= 44 * dp1 - 1f)
            assertTrue("the figure is on screen", rule.onAllNodes(hasText("40%")).fetchSemanticsNodes().isNotEmpty())
        }
    }
}
