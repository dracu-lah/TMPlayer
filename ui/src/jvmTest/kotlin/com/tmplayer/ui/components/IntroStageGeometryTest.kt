package com.tmplayer.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.browse.StretchDots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

/** The intro stage's numbers (UR-10, plan "Intro stage spec"), the dots' layout and the mark on page 1. */
class IntroStageGeometryTest {

    @get:Rule
    val compose = createComposeRule()

    private val g = IntroStageGeometry

    private fun basePose(page: Int, rtl: Boolean = false) = g.pose(page, g.base(page, IdleParams()), rtl, StagePose())

    private fun assertSamePose(message: String, a: StagePose, b: StagePose, eps: Float = 1e-4f) {
        for (i in a.body.indices) assertEquals("$message body[$i]", a.body[i], b.body[i], eps)
        for (i in 0..2) assertEquals("$message body colour", a.bodyCol[i], b.bodyCol[i], eps)
        for ((name, ra, rb) in listOf(
            Triple("panel", a.panel, b.panel), Triple("track", a.track, b.track), Triple("buf", a.buf, b.buf),
            Triple("fill", a.fill, b.fill), Triple("chip", a.chip, b.chip),
        )) {
            assertEquals("$message $name x", ra.x, rb.x, eps)
            assertEquals("$message $name w", ra.w, rb.w, eps)
            assertEquals("$message $name alpha", ra.a, rb.a, eps)
        }
        assertEquals("$message knob", a.knob.cx, b.knob.cx, eps)
        assertEquals("$message tilt", a.tilt, b.tilt, eps)
    }

    @Test
    fun `whole positions draw each page's base pose, untilted`() {
        val frame = IntroStageGeometry.Frame()
        for (page in 0 until g.PAGES) {
            val pose = frame.build(page.toFloat(), settled = page, idleMs = -1, sign = 1f, rtl = false)
            assertSamePose("page $page", basePose(page), pose)
        }
    }

    @Test
    fun `NaN, negative and past the end positions hold to the first and last page`() {
        val frame = IntroStageGeometry.Frame()
        val first = basePose(0)
        val last = basePose(3)
        for (p in listOf(Float.NaN, -0.5f, -3f, Float.NEGATIVE_INFINITY)) {
            assertSamePose("position $p", first, frame.build(p, 0, -1, 1f, false))
        }
        for (p in listOf(3.2f, 7f, Float.POSITIVE_INFINITY)) {
            assertSamePose("position $p", last, frame.build(p, 3, -1, 1f, false))
        }
        assertEquals(0f, g.clampPosition(Float.NaN))
        assertEquals(3f, g.clampPosition(99f))
    }

    @Test
    fun `each part's window starts and ends where row 4 says`() {
        for (page in 0 until g.PAGES - 1) {
            val a = basePose(page)
            val b = basePose(page + 1)
            val out = StagePose()
            // The body: still its own before 0.10, the next page's from 0.75.
            g.mix(a, b, g.BODY_FROM, 1f, out)
            for (i in out.body.indices) assertEquals(a.body[i], out.body[i], 1e-4f)
            assertEquals(0f, out.tilt, 1e-4f)
            g.mix(a, b, g.BODY_TO, 1f, out)
            for (i in out.body.indices) assertEquals(b.body[i], out.body[i], 1e-4f)
            assertEquals(0f, out.tilt, 1e-3f)
            // At the body's half way the tilt peaks at 7 degrees, signed by the direction.
            val forward = (0..1000).maxOf { g.mix(a, b, it / 1000f, 1f, out).tilt }
            val back = (0..1000).minOf { g.mix(a, b, it / 1000f, -1f, out).tilt }
            assertEquals(g.TILT_DEG, forward, 0.05f)
            assertEquals(-g.TILT_DEG, back, 0.05f)
            // The panel 0.18 to 0.85, the small parts 0.28 to 0.95.
            assertEquals(a.panel.x, g.mix(a, b, g.PANEL_FROM, 1f, out).panel.x, 1e-4f)
            assertEquals(b.panel.x, g.mix(a, b, g.PANEL_TO, 1f, out).panel.x, 1e-4f)
            assertEquals(a.track.w, g.mix(a, b, g.PART_FROM, 1f, out).track.w, 1e-4f)
            assertEquals(b.track.w, g.mix(a, b, g.PART_TO, 1f, out).track.w, 1e-4f)
        }
        // A part that leaves is gone by 0.45; one that arrives starts at 0.50 and is whole at 1.
        assertEquals(1f, g.fade(1f, 0f, 0f), 1e-4f)
        assertEquals(0f, g.fade(1f, 0f, g.OUT_TO), 1e-4f)
        assertEquals(0f, g.fade(0f, 1f, g.IN_FROM), 1e-4f)
        assertEquals(1f, g.fade(0f, 1f, g.IN_TO), 1e-4f)
        // ... and grows from 0.6 with its opacity.
        assertEquals(0.6f, g.pop(0f, 1f, 0f), 1e-4f)
        assertEquals(1f, g.pop(0f, 1f, 1f), 1e-4f)
    }

    @Test
    fun `every idle loop ends on its base pose`() {
        for (page in 0 until g.PAGES) {
            val base = basePose(page)
            val period = g.PERIOD_MS[page]
            val start = g.PHASE0_MS[page]
            val end = g.pose(page, g.idle(page, start + period, IdleParams()), false, StagePose())
            assertSamePose("page $page after one cycle", base, end)
            // A millisecond before the end it is already back, within a hair: no jump at the seam.
            val seam = g.pose(page, g.idle(page, start + period - 1, IdleParams()), false, StagePose())
            assertSamePose("page $page at the seam", base, seam, eps = 0.2f)
        }
    }

    @Test
    fun `the idle starts 300 ms after a settle and rests at the end of a cycle 20 s after the last touch`() {
        val page = 0
        val period = g.PERIOD_MS[page]
        assertEquals(-1L, g.idleClock(page, now = 300, settledAt = 0, lastTouch = 0))
        assertEquals(g.PHASE0_MS[page] + 1, g.idleClock(page, now = 301, settledAt = 0, lastTouch = 0))
        // 20 s after the touch falls in the fourth cycle: it plays to that cycle's end, then rests.
        val cycles = kotlin.math.ceil((g.IDLE_FOR_MS - g.IDLE_DELAY_MS).toDouble() / period).toLong()
        val restsAt = g.IDLE_DELAY_MS + cycles * period
        assertTrue(g.idleClock(page, restsAt - 1, 0, 0) >= 0)
        assertEquals(-1L, g.idleClock(page, restsAt, 0, 0))
        assertEquals(-1L, g.idleClock(page, restsAt + 60_000, 0, 0))
        // A later touch keeps it going.
        assertTrue(g.idleClock(page, restsAt + 10, settledAt = 0, lastTouch = restsAt) >= 0)
    }

    @Test
    fun `reduced motion runs no loop, no gloss and no entrance`() {
        val still = IntroMotion(allowed = false, entrance = true, start = 1)
        repeat(50) { still.step(100) }
        assertEquals(-1L, still.idleMs())
        assertTrue(still.gloss().isNaN())
        assertEquals(1f, still.entering())
        assertFalse(still.step(16))
    }

    @Test
    fun `the motion clock stops 20 s after the last touch and a touch starts it again`() {
        val motion = IntroMotion(allowed = true, entrance = true, start = 0)
        motion.settle(0)
        var moving = true
        var ms = 0L
        while (moving && ms < 60_000) {
            moving = motion.step(16)
            ms += 16
        }
        assertFalse("still moving after a minute", moving)
        assertTrue("stopped before 20 s: $ms", ms >= g.IDLE_FOR_MS)
        assertEquals(-1L, motion.idleMs())
        assertTrue(motion.gloss().isNaN())
        motion.touch()
        assertTrue(motion.step(16))
    }

    @Test
    fun `the gloss passes every 5600 ms from 1600 ms and starts none after the stop`() {
        assertTrue(g.glossAt(1599, Long.MAX_VALUE).isNaN())
        assertEquals(-1f, g.glossAt(1600, Long.MAX_VALUE), 1e-4f)
        assertEquals(2.22f, g.glossAt(1600 + g.GLOSS_PASS_MS - 1, Long.MAX_VALUE), 0.01f)
        assertTrue(g.glossAt(1600 + g.GLOSS_PASS_MS, Long.MAX_VALUE).isNaN())
        assertEquals(-1f, g.glossAt(1600 + g.GLOSS_PERIOD_MS, Long.MAX_VALUE), 1e-4f)
        assertTrue(g.glossAt(1600 + g.GLOSS_PERIOD_MS, stopAt = 1600 + g.GLOSS_PERIOD_MS - 1).isNaN())
        // A pass under way when the stop comes plays out.
        assertFalse(g.glossAt(1700, stopAt = 1650).isNaN())
    }

    @Test
    fun `stage colours never pass through pink and never lose chroma below the duller end`() {
        val colours = g.stageColours
        for (from in colours) for (to in colours) {
            val a = g.lab(from)
            val b = g.lab(to)
            val low = minOf(g.chromaOf(a), g.chromaOf(b))
            val out = FloatArray(3)
            for (step in 0..40) {
                val t = step / 40f
                g.lerpLab(a, b, t, out)
                val c = g.chromaOf(out)
                assertTrue("chroma $c under $low from $from to $to at $t", c >= low - 1e-4f)
                if (c >= 0.02f) {
                    assertFalse("pink hue ${g.hueOf(out)} from $from to $to at $t", g.inPink(g.hueOf(out)))
                }
            }
        }
        // The ends are the colours themselves.
        for (c in colours) {
            val back = g.lerpTileColor(c, colours.last(), 0f)
            assertEquals(c.red, back.red, 0.004f)
            assertEquals(c.green, back.green, 0.004f)
            assertEquals(c.blue, back.blue, 0.004f)
        }
    }

    @Test
    fun `the dots have 8 dp between every pair of neighbours at rest on every page`() {
        val count = 4
        assertEquals(66f, StretchDots.width(count), 1e-4f)
        val out = FloatArray(count + 2)
        for (page in 0 until count) {
            StretchDots.layout(count, page.toFloat(), out)
            val marks = (0 until count).map { k ->
                if (k == page) out[count] to out[count + 1] else out[k] to out[k] + StretchDots.DOT
            }.sortedBy { it.first }
            assertEquals("page $page starts at 0", 0f, marks.first().first, 1e-4f)
            assertEquals("page $page pill", StretchDots.PILL, out[count + 1] - out[count], 1e-4f)
            for (i in 1 until marks.size) {
                assertEquals("page $page gap $i", StretchDots.GAP, marks[i].first - marks[i - 1].second, 1e-4f)
            }
        }
        // Half way the pill spans both slots; NaN and past the end hold.
        StretchDots.layout(count, 0.5f, out)
        assertEquals(StretchDots.PILL + StretchDots.DOT + StretchDots.GAP, out[count + 1] - out[count], 1e-4f)
        val first = FloatArray(count + 2).also { StretchDots.layout(count, 0f, it) }
        StretchDots.layout(count, Float.NaN, out)
        assertTrue(first.contentEquals(out))
        val last = FloatArray(count + 2).also { StretchDots.layout(count, 3f, it) }
        StretchDots.layout(count, 9f, out)
        assertTrue(last.contentEquals(out))
    }

    @Test
    fun `page 1 at rest is the app's own mark`() {
        compose.setContent {
            // Two 500 px pictures side by side fit the test window's 1024 px.
            CompositionLocalProvider(LocalDensity provides Density(2.5f)) {
                Row {
                    Box(Modifier.size(200.dp).background(Color.Black).testTag("stage")) {
                        StageCanvas(position = { 0f }, settled = { 0 }, idleMs = { -1L }, rtl = false, modifier = Modifier.size(200.dp))
                    }
                    Box(Modifier.size(200.dp).background(Color.Black).testTag("mark")) {
                        Image(
                            AppLogo.Mark,
                            contentDescription = null,
                            modifier = Modifier.offset(24.dp, 24.dp).size(152.dp).clip(RoundedCornerShape(152.dp * TILE_CORNER)),
                        )
                    }
                }
            }
        }
        val stage = compose.onNodeWithTag("stage").captureToImage().toAwtImage()
        val mark = compose.onNodeWithTag("mark").captureToImage().toAwtImage()
        assertEquals(mark.width, stage.width)
        var off = 0
        for (y in 0 until mark.height) for (x in 0 until mark.width) {
            val p = stage.getRGB(x, y)
            val q = mark.getRGB(x, y)
            var worst = 0
            for (shift in intArrayOf(0, 8, 16)) worst = max(worst, abs(((p shr shift) and 0xFF) - ((q shr shift) and 0xFF)))
            if (worst > 32) off++
        }
        val share = off.toFloat() / (mark.width * mark.height)
        assertTrue("page 1 differs from AppLogo.Mark in ${"%.2f".format(share * 100)} % of pixels", share < 0.01f)
    }
}
