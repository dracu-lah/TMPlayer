package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * The volume above 100 per cent on the phone, the tablet and the television: the gauge's colour
 * (white at 100, yellow from 101, crossfaded, at once under reduce motion), the one warning line
 * next to it (once per crossing, the 10 s gap, the setting off, Dolby and DTS, the television's
 * switch, the first time 4 s), and where it sits (not on the gauge, the zoom chip or the subtitles,
 * at 1.3 text, mirrored). Pictures go to `build/device-test/review/volume-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xhdpi")
class VolumeBoostWarningTest {

    private val yellow = VolumeWarning.YELLOW_ARGB.toInt()
    private var now = 1_000L

    @After
    fun tearDown() {
        Motion.reduced = false
        FormFactor.override(false)
    }

    private class Stage(val activity: FragmentActivity, val root: FrameLayout, val feedback: PlayerFeedback)

    private fun stage(tv: Boolean = false, width: Int = 0, height: Int = 0, rtl: Boolean = false): Stage {
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity)
        if (rtl) root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        activity.setContentView(root)
        val feedback = PlayerFeedback(root, null)
        feedback.clock = { now }
        val metrics = activity.resources.displayMetrics
        val w = if (width > 0) (width * metrics.density).toInt() else metrics.widthPixels
        val h = if (height > 0) (height * metrics.density).toInt() else metrics.heightPixels
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        return Stage(activity, root, feedback)
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun relayout(s: Stage) {
        s.root.measure(
            View.MeasureSpec.makeMeasureSpec(s.root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(s.root.height, View.MeasureSpec.EXACTLY),
        )
        s.root.layout(0, 0, s.root.width, s.root.height)
    }

    private fun views(root: View): List<View> =
        listOf(root) + ((root as? FrameLayout)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())

    private fun warning(s: Stage): TextView? =
        views(s.root).filterIsInstance<TextView>().firstOrNull { it.visibility == View.VISIBLE && it.text.toString() == "Above 100%: loud sound can distort and hurt your ears" }

    private fun gauge(s: Stage): View = views(s.root).first { it.javaClass.simpleName == "LevelPill" }

    private fun drawGauge(s: Stage, out: String? = null): Bitmap {
        relayout(s)
        val bitmap = Bitmap.createBitmap(s.root.width, s.root.height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(0x20, 0x30, 0x40))
        s.root.draw(Canvas(bitmap))
        if (out != null) {
            val file = File("../build/device-test/review/$out").absoluteFile
            file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return bitmap
    }

    /** The share of the figure's strip (the top 30 dp of the gauge) drawn in yellow, and in white. */
    private fun figure(s: Stage, bitmap: Bitmap): Pair<Int, Int> {
        val g = gauge(s)
        val d = s.activity.resources.displayMetrics.density
        val rect = Rect(g.left, g.top, g.right, g.top + (28 * d).toInt())
        var y = 0
        var w = 0
        for (px in rect.left until rect.right) for (py in rect.top until rect.bottom) {
            val c = bitmap.getPixel(px, py)
            if (Color.red(c) > 200 && Color.green(c) > 170 && Color.blue(c) < 80) y++
            if (Color.red(c) > 235 && Color.green(c) > 235 && Color.blue(c) > 235) w++
        }
        return y to w
    }

    private fun showVolume(s: Stage, level: Float) {
        s.feedback.level(false, level, false)
        idle(400)
    }

    // ---- the colour ---------------------------------------------------------------------------

    @Test
    fun `the figure is white at 90 and 100 and yellow from 101, on a phone 393 wide`() {
        for ((level, expectYellow) in listOf(0.9f to false, 1.0f to false, 1.01f to true, 1.5f to true, 2.0f to true)) {
            val s = stage()
            s.feedback.volumeLevelStart(0.5f)
            showVolume(s, level)
            val (y, w) = figure(s, drawGauge(s, "volume-gauge-393-${(level * 100).toInt()}.png"))
            if (expectYellow) assertTrue("level $level: yellow pixels $y", y > 12) else assertEquals("level $level", 0, y)
            if (!expectYellow) assertTrue("level $level: white pixels $w", w > 12)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun `the same at 360 wide, and the bar's upper part is yellow too`() {
        val s = stage()
        s.feedback.volumeLevelStart(0.5f)
        showVolume(s, 1.5f)
        val bitmap = drawGauge(s, "volume-gauge-360-150.png")
        val g = gauge(s)
        val d = s.activity.resources.displayMetrics.density
        // The bar is 6 dp wide in the middle. At 150 per cent the lift rises from the foot to half way, in yellow,
        // inside the full white bar of the first 100 per cent.
        val x = g.left + g.width / 2
        val topY = g.top + (30 * d).toInt() + 4
        val bottomY = g.top + g.height - (34 * d).toInt() - 4
        val lift = bitmap.getPixel(x, bottomY - (bottomY - topY) / 4)
        assertTrue("the lift ${Integer.toHexString(lift)}", Color.red(lift) > 200 && Color.green(lift) > 170 && Color.blue(lift) < 80)
        val base = bitmap.getPixel(x, topY + (bottomY - topY) / 8)
        assertTrue("the base ${Integer.toHexString(base)}", Color.red(base) > 235 && Color.green(base) > 235 && Color.blue(base) > 235)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
    fun `on a television at 1080p the figure turns yellow above 100 as well`() {
        for ((level, expectYellow) in listOf(0.9f to false, 1.0f to false, 1.01f to true, 1.5f to true, 2.0f to true)) {
            val s = stage(tv = true)
            s.feedback.volumeLevelStart(0.5f)
            showVolume(s, level)
            val (y, _) = figure(s, drawGauge(s, "volume-gauge-tv-${(level * 100).toInt()}.png"))
            if (expectYellow) assertTrue("level $level", y > 12) else assertEquals("level $level", 0, y)
        }
    }

    @Test
    fun `the crossfade passes through a mix, and under reduce motion the colour is at once`() {
        val s = stage()
        s.feedback.volumeLevelStart(0.5f)
        showVolume(s, 0.9f)
        s.feedback.level(false, 1.2f, false)
        idle(60)
        val (midYellow, _) = figure(s, drawGauge(s))
        idle(300)
        val (endYellow, _) = figure(s, drawGauge(s))
        // Settled in the yellow; on the way it is a mix (never yellow before it, never beyond it).
        assertTrue("mid $midYellow end $endYellow", endYellow > 12 && midYellow <= endYellow)

        Motion.reduced = true
        val still = stage()
        still.feedback.volumeLevelStart(0.5f)
        showVolume(still, 0.9f)
        still.feedback.level(false, 1.2f, false)
        val (now0, _) = figure(still, drawGauge(still))
        assertTrue("under reduce motion the colour is at once: $now0", now0 > 12)
    }

    // ---- the warning line -----------------------------------------------------------------------

    @Test
    fun `crossing 100 by a drag shows the line once, staying above does not repeat it, 2 and a half seconds`() {
        val s = stage()
        s.feedback.volumeLevelStart(0.9f)
        s.feedback.level(false, 0.95f, false)
        assertEquals(null, warning(s))
        s.feedback.level(false, 1.1f, false)
        assertTrue(warning(s) != null)
        idle(2_600)
        assertEquals(null, warning(s))
        // Higher still: it is not shown again while above.
        s.feedback.level(false, 1.4f, false)
        s.feedback.level(false, 1.9f, false)
        assertEquals(null, warning(s))
    }

    @Test
    fun `down to 100 and up again shows after the 10 second gap and not before`() {
        val s = stage()
        s.feedback.volumeLevelStart(0.9f)
        s.feedback.level(false, 1.3f, false)
        assertTrue(warning(s) != null)
        idle(3_000)
        now += 3_000
        s.feedback.level(false, 1.0f, false)
        now += 2_000
        s.feedback.level(false, 1.4f, false)
        assertEquals("inside the gap", null, warning(s))
        s.feedback.level(false, 1.0f, false)
        now += 9_000
        s.feedback.level(false, 1.4f, false)
        assertTrue("after the gap", warning(s) != null)
    }

    @Test
    fun `a drag that starts above 100 does not warn`() {
        val s = stage()
        s.feedback.volumeLevelStart(1.6f)
        s.feedback.level(false, 1.5f, false)
        s.feedback.level(false, 1.7f, false)
        assertEquals(null, warning(s))
    }

    @Test
    fun `garbage levels clamp and never crash`() {
        val s = stage()
        s.feedback.volumeLevelStart(Float.NaN)
        s.feedback.volumeLevelChanged(Float.NaN)
        s.feedback.volumeLevelChanged(-3f)
        s.feedback.volumeLevelChanged(5f)
        assertTrue(warning(s) != null)
    }

    @Test
    fun `with the setting off there is no line but the colour stays`() {
        val s = stage()
        s.feedback.volumeWarningEnabled = false
        s.feedback.volumeLevelStart(0.9f)
        showVolume(s, 1.5f)
        assertEquals(null, warning(s))
        val (y, _) = figure(s, drawGauge(s))
        assertTrue(y > 12)
    }

    @Test
    fun `Dolby and DTS keep the existing note and show no warning`() {
        val s = stage()
        s.feedback.volumeBoostApplied = { false }
        s.feedback.volumeLevelStart(1.0f)
        s.feedback.volumeLevelChanged(2.0f)
        assertEquals(null, warning(s))
    }

    @Test
    fun `the first time on an install keeps the line 4 seconds and is then spent`() {
        val s = stage()
        var first = true
        var spent = 0
        s.feedback.volumeWarningFirstTime = { first }
        s.feedback.onVolumeWarningShown = { first = false; spent++ }
        s.feedback.volumeLevelStart(1.0f)
        s.feedback.volumeLevelChanged(1.5f)
        idle(3_900)
        assertTrue("still up at 3.9 s", warning(s) != null)
        idle(300)
        assertEquals(null, warning(s))
        assertEquals(1, spent)
        now += 11_000
        s.feedback.volumeLevelChanged(1.0f)
        s.feedback.volumeLevelChanged(1.5f)
        idle(2_600)
        assertEquals("later ones are 2.5 s", null, warning(s))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
    fun `the television's boost switch is a jump from 100 to 200 and warns at the edge, never a dialog`() {
        val s = stage(tv = true)
        s.feedback.volumeLevelStart(1.0f)
        s.feedback.volumeLevelChanged(2.0f)
        val line = warning(s)
        assertTrue(line != null)
        assertFalse("never takes a touch or a key", line!!.isClickable || line.isFocusable)
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, line.accessibilityLiveRegion)
        drawGauge(s, "volume-warning-tv.png")
        // On a television there is no gauge: the line sits at the edge's margin (40 dp), the right.
        val p = line.layoutParams as FrameLayout.LayoutParams
        assertEquals((40 * s.activity.resources.displayMetrics.density).toInt(), p.marginEnd)
    }

    // ---- where it sits --------------------------------------------------------------------------

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun `beside the gauge, clear of the zoom chip and the subtitles, at 360 wide and text 1_3 times`() {
        RuntimeEnvironment.setFontScale(1.3f)
        val s = stage()
        s.feedback.zoom("Zoom 135%", live = true) {}
        s.feedback.volumeLevelStart(0.9f)
        showVolume(s, 1.5f)
        s.feedback.level(false, 1.5f, false)
        relayout(s)
        val line = warning(s)!!
        val g = gauge(s)
        val d = s.activity.resources.displayMetrics.density
        val chip = views(s.root).filterIsInstance<TextView>().first { it.text.toString() == "Zoom 135%" }
        val lineRect = Rect(line.left, line.top, line.right, line.bottom)
        assertFalse("not on the gauge", Rect.intersects(lineRect, Rect(g.left, g.top, g.right, g.bottom)))
        assertFalse("not on the zoom chip", Rect.intersects(lineRect, Rect(chip.left, chip.top, chip.right, chip.bottom)))
        // The subtitles stand in the lowest quarter; the line is at the middle of the height.
        assertTrue("above the subtitle band: ${line.bottom} of ${s.root.height}", line.bottom < s.root.height * 3 / 4)
        assertTrue("inside the window: $lineRect", lineRect.left >= 0 && lineRect.right <= s.root.width)
        // 1.3 text wraps to more lines, never ellipsised, never cut.
        val layout = line.layout
        assertTrue("lines ${layout.lineCount}", layout.lineCount in 1..4)
        assertEquals(0, layout.getEllipsisCount(layout.lineCount - 1))
        assertTrue(line.height >= layout.height)
        drawGauge(s, "volume-warning-360-font13.png")
        assertTrue(d > 0)
    }

    @Test
    fun `in a right to left layout the line mirrors with the gauge and stays clear of it`() {
        val s = stage(rtl = true)
        s.feedback.volumeLevelStart(0.9f)
        s.feedback.level(false, 1.5f, false)
        relayout(s)
        val line = warning(s)!!
        val g = gauge(s)
        // END is the left edge in RTL: the gauge and the line are both there, the line inboard of it.
        assertTrue("gauge at the left: ${g.left}", g.left < s.root.width / 2)
        assertTrue("line inboard of the gauge: ${line.left} vs ${g.right}", line.left >= g.right)
        assertFalse(Rect.intersects(Rect(line.left, line.top, line.right, line.bottom), Rect(g.left, g.top, g.right, g.bottom)))
    }

    // ---- the menu's Volume boost switch (Mi TV, 2026-12-07: no line, no yellow) ----------------

    private fun chip(s: Stage, text: String): TextView? =
        views(s.root).filterIsInstance<TextView>().firstOrNull { it.visibility == View.VISIBLE && it.text.toString() == text }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `the boost switched on from a television's menu says so in yellow, with the warning at the start edge clear of the menu`() {
        val s = stage(tv = true)
        s.feedback.volumeLevelStart(1.0f)
        s.feedback.boostSwitched("Volume boost on", 2.0f)
        idle(50)
        relayout(s)
        val line = warning(s)
        assertTrue("the warning line shows", line != null)
        assertTrue("at the start edge, where the menu at the end does not cover it: ${line!!.left}..${line.right}", line.right < s.root.width / 2)
        assertEquals("the chip is yellow while the sound is over 100", yellow, chip(s, "Volume boost on")?.currentTextColor)
        // Off again: plain words, the line re-armed for the next crossing.
        idle(VolumeWarning.FIRST_SHOW_MS + 500)
        now += VolumeWarning.GAP_MS + 1
        s.feedback.volumeLevelStart(2.0f)
        s.feedback.boostSwitched("Volume boost off", 1.0f)
        idle(50)
        assertFalse(chip(s, "Volume boost off")?.currentTextColor == yellow)
        assertEquals(null, warning(s))
        s.feedback.boostSwitched("Volume boost on", 2.0f)
        idle(50)
        assertTrue("on again after the gap: the line again", warning(s) != null)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `where the boost does nothing, a Dolby or DTS bitstream, the chip says Not applied, plain, and no warning comes`() {
        val s = stage(tv = true)
        s.feedback.volumeBoostApplied = { false }
        s.feedback.volumeLevelStart(1.0f)
        val notApplied = "Not applied: Dolby and DTS sound goes to your speakers untouched"
        // The player's level does not move where the boost does nothing.
        s.feedback.boostSwitched(notApplied, 1.0f)
        idle(50)
        val said = chip(s, notApplied)
        assertTrue("the note is a visible line, not silence", said != null)
        assertFalse("plain, not yellow", said!!.currentTextColor == yellow)
        assertEquals(null, warning(s))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `right to left, the warning from the menu's switch stands at the start edge, the right`() {
        val s = stage(tv = true, rtl = true)
        s.feedback.volumeLevelStart(1.0f)
        s.feedback.boostSwitched("Volume boost on", 2.0f)
        idle(50)
        relayout(s)
        val line = warning(s)
        assertTrue(line != null)
        assertTrue("${line!!.left}", line.left > s.root.width / 2)
    }
}
