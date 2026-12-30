package com.tmplayer.player

import android.app.Activity
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.tmplayer.i18n.L
import com.tmplayer.online.SkipKind
import com.tmplayer.online.SkipSegment
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's Skip pill and Next up card under a finger: not at once, and Cancel is its own target. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-port-night-xhdpi")
class SkipPillTouchTest {

    private var skipped = 0
    private var cancelled = 0
    private var played = 0

    private lateinit var root: FrameLayout

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun stage(rtl: Boolean, fontScale: Float): Pair<SkipPill, NextUpCard> {
        RuntimeEnvironment.setFontScale(fontScale)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        root = FrameLayout(activity)
        if (rtl) root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val below = View(activity)
        root.addView(below)
        activity.setContentView(root)
        val pill = SkipPill(root, below, tv = false, onSkip = { skipped++ }, onCancel = { cancelled++ })
        val card = NextUpCard(root, below, tv = false, onHide = {}, onPlay = { played++ })
        idle()
        return pill to card
    }

    private fun lay() {
        val metrics = root.resources.displayMetrics
        root.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun rect(view: View): Rect {
        val at = IntArray(2)
        view.getLocationInWindow(at)
        return Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }

    /** A finger on the middle of [view], sent through the window as a real one is. */
    private fun tap(view: View) {
        val box = rect(view)
        val at = SystemClock.uptimeMillis()
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(at, at, action, box.exactCenterX(), box.exactCenterY(), 0)
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        idle()
    }

    private val intro = SkipSegment(SkipKind.Intro, 90_000L, 180_000L)

    @Test
    fun `a finger waits half a second, a screen reader does not`() {
        val (pill, _) = stage(rtl = false, fontScale = 1f)
        pill.show(intro)
        lay()
        idle(100)
        tap(pill.view)
        assertEquals(0, skipped)
        pill.view.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null)
        idle()
        assertEquals(1, skipped)
        idle(500)
        tap(pill.view)
        assertEquals(2, skipped)
    }

    @Test
    fun `play now on the card waits for a finger too`() {
        val (_, card) = stage(rtl = false, fontScale = 1f)
        card.show("S01E05", 12)
        lay()
        idle(100)
        tap(card.play)
        assertEquals(0, played)
        idle(500)
        tap(card.play)
        assertEquals(1, played)
    }

    private fun cancelStandsBeside(rtl: Boolean, fontScale: Float) {
        val (pill, _) = stage(rtl, fontScale)
        pill.show(intro, secondsLeft = 3)
        lay()
        val views = (0 until pill.view.childCount).map { pill.view.getChildAt(it) as TextView }
        val words = views.first { it.text.toString() == L.playerSkipIn(3) }
        val cancel = views.first { it.text.toString() == L.commonCancel }
        val box = rect(cancel)
        val least = (48 * root.resources.displayMetrics.density).toInt()
        assertTrue("Cancel is $box", box.width() >= least && box.height() >= least)
        assertTrue("on screen: ${rect(pill.view)}", Rect(0, 0, root.width, root.height).contains(rect(pill.view)))
        assertTrue("beside the words", if (rtl) box.right <= rect(words).left else box.left >= rect(words).right)
        assertEquals("the words are whole", 0, words.layout.getEllipsisCount(words.lineCount - 1))
        // Cancel counts at once, and is not a skip.
        tap(cancel)
        assertEquals(1, cancelled)
        assertEquals(0, skipped)
    }

    @Test
    fun `cancel beside the countdown at large text`() = cancelStandsBeside(rtl = false, fontScale = 1.3f)

    @Test
    fun `cancel beside the countdown at the largest text`() = cancelStandsBeside(rtl = false, fontScale = 2f)

    @Test
    fun `cancel beside the countdown right to left`() = cancelStandsBeside(rtl = true, fontScale = 2f)

    @Test
    @Config(sdk = [35], qualifiers = "w780dp-h360dp-land-night-xhdpi")
    fun `cancel beside the countdown sideways`() = cancelStandsBeside(rtl = false, fontScale = 2f)
}
