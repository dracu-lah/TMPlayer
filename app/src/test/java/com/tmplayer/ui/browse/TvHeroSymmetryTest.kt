package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.online.HeroLogoState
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
import kotlin.math.abs

/**
 * The hero's symmetry (TH-1): every element on the start edge stands at 48 dp, the last dot ends at
 * 912, the ink of each pair of blocks is 18 dp apart, the pills are one height with the dots on
 * their middle line, and Play never moves, at both television sizes, three font sizes and both
 * reading directions. Ink is measured from a render on the page's flat ground.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroSymmetryTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private class Case(
        val name: String,
        val title: String,
        val logo: HeroLogoState = HeroLogoState.Name,
        val facts: HeroFacts = facts(),
        val desc: String = LONG,
    )

    private data class Frame(val window: Pair<Int, Int>, val font: Float, val rtl: Boolean)

    private var shown by mutableStateOf<Pair<Case, Frame>?>(null)
    private var ground = 0

    private fun cases(): List<Case> = listOf(
        Case("wide logo", "Tidewater Clerks", flatLogo(8.7f)),
        Case("square logo", "Kitewright", flatLogo(1.65f)),
        Case("name", "Harvest of Small Bells"),
        Case("long name", "The Remarkable and Rather Mistaken Travels of Two Lost Old Sailors Ahead"),
        Case("no description", "Orbit Nine", desc = ""),
        Case("no facts", "Orbit Nine", facts = NO_FACTS),
        Case("logo only", "Orbit Nine", flatLogo(3.5f), NO_FACTS, ""),
        Case("name only", "Orbit Nine", facts = NO_FACTS, desc = ""),
        Case("logo and desc", "Orbit Nine", flatLogo(3.5f), NO_FACTS),
        Case("logo and facts", "Orbit Nine", flatLogo(3.5f), desc = ""),
        Case("show in progress", "Paper Comet", facts = facts(kind = "Series", length = "24 min left", progress = 0.4f)),
    )

    private fun start() {
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            val (case, frame) = shown ?: return@setContent
            val base = LocalDensity.current
            TMPlayerTheme {
                // Inside the theme, which sets the direction from the app's language.
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, frame.font),
                    LocalLayoutDirection provides if (frame.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    ground = Tone.background.toArgb()
                    Box(Modifier.size(frame.window.first.dp, frame.window.second.dp).background(Tone.background)) {
                        androidx.compose.runtime.key(case, frame) {
                            HeroBoard(case.title, case.logo, case.facts, case.desc, TV_BAR_HEIGHT + tvFeaturedHeight(frame.window.second.dp))
                        }
                    }
                }
            }
        }
    }

    private val px get() = rule.activity.resources.displayMetrics.density

    private fun layoutOf(text: String): Pair<TextLayoutResult, Float>? {
        val nodes = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes()
        val node = nodes.firstOrNull() ?: return null
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.first() to node.boundsInRoot.top
    }

    private fun inkTopBottom(text: String): Pair<Float, Float>? {
        val (layout, top) = layoutOf(text) ?: return null
        val size = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toPx() }
        return (top + layout.firstBaseline - 0.72f * size) to (top + layout.lastBaseline)
    }

    /** The distance from the start edge to the first inked column in the band, in pixels. */
    private fun startInk(bitmap: Bitmap, top: Float, bottom: Float, rtl: Boolean, width: Int): Int {
        for (i in 0 until width) {
            val x = if (rtl) width - 1 - i else i
            for (y in top.toInt().coerceAtLeast(0) until bottom.toInt().coerceAtMost(bitmap.height)) {
                if (differs(bitmap.getPixel(x, y))) return i
            }
        }
        return width
    }

    private fun differs(pixel: Int): Boolean =
        abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(ground)) +
            abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(ground)) +
            abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(ground)) > 40

    private fun check(case: Case, frame: Frame, playBounds: MutableMap<Frame, androidx.compose.ui.geometry.Rect>) {
        shown = case to frame
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val width = (frame.window.first * px).toInt()
        val label = "${case.name} ${frame.window} font ${frame.font} rtl ${frame.rtl}"
        val play = rule.onNodeWithText("Play").fetchSemanticsNode().boundsInRoot
        val details = rule.onNodeWithText("Details").fetchSemanticsNode().boundsInRoot
        assertEquals("$label pill heights", play.height, details.height, 1f)
        playBounds[frame]?.let { assertEquals("$label Play moved", it, play) }
        playBounds[frame] = play
        val playStart = if (frame.rtl) width - play.right else play.left
        assertEquals("$label Play's fill", 48 * px, playStart, 1.5f)

        // The last dot ends on the end safe area, on the pills' middle line.
        val pager = rule.onNodeWithContentDescription("Page 1 of 5").fetchSemanticsNode().boundsInRoot
        assertEquals("$label dots' middle", play.center.y, pager.center.y, 1f)
        val dotsEnd = startInk(bitmap, pager.top, pager.bottom, !frame.rtl, width)
        assertEquals("$label last dot", 48 * px, dotsEnd.toFloat(), 3f)

        // The blocks from the foot up.
        val blocks = mutableListOf<Pair<String, Pair<Float, Float>>>()
        val logo = rule.onAllNodes(hasTestTag(HERO_LOGO_TAG)).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        if (logo != null) blocks += "logo" to (logo.top to logo.bottom) else inkTopBottom(case.title.take(8))?.let { blocks += "name" to it }
        case.facts.year?.let { year -> inkTopBottom(year)?.let { blocks += "facts" to it } }
        if (case.desc.isNotEmpty()) inkTopBottom("Two night")?.let { blocks += "desc" to it }
        for ((a, b) in blocks.zipWithNext()) {
            assertEquals("$label step ${a.first} to ${b.first}", 18 * px, b.second.first - a.second.second, 2.5f)
        }
        blocks.lastOrNull()?.let { assertEquals("$label foot above the buttons", 18 * px, play.top - it.second.second, 2.5f) }
        // Each block's first ink on the start edge.
        for ((what, box) in blocks) {
            val tolerance = if (what == "logo") 2.5f * px else 1f * px + 1
            val at = startInk(bitmap, box.first, box.second, frame.rtl, width)
            assertEquals("$label $what start edge", 48 * px, at.toFloat(), tolerance)
        }
        // Nothing reaches up to the bar.
        blocks.firstOrNull()?.let { assertTrue("$label reaches ${it.second.first / px}", it.second.first >= (TV_BAR_HEIGHT.value + 2) * px - 1) }
    }

    private fun run(frames: List<Frame>) {
        start()
        val play = mutableMapOf<Frame, androidx.compose.ui.geometry.Rect>()
        for (frame in frames) for (case in cases()) check(case, frame, play)
    }

    @Test
    fun `at 1080p, left to right`() = run(listOf(1f, 1.15f, 1.3f).map { Frame(960 to 540, it, false) })

    @Test
    fun `at 720p, left to right`() = run(listOf(1f, 1.3f).map { Frame(853 to 480, it, false) })

    @Test
    fun `right to left`() = run(listOf(Frame(960 to 540, 1f, true), Frame(853 to 480, 1.15f, true)))

    private companion object {
        const val LONG = "Two night clerks at a harbour office notice that the same ferry has been signed in every evening " +
            "for eleven years, and nobody has ever seen it leave."
    }
}
