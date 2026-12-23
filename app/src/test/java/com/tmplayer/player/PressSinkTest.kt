package com.tmplayer.player

import android.view.KeyEvent
import android.view.View
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class PressSinkTest {

    @After
    fun reset() {
        Motion.reduced = false
    }

    private fun button(): View {
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val view = View(activity).apply { pressSinks() }
        activity.setContentView(view)
        idle(0)
        return view
    }

    private fun View.ok(action: Int) = dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_DPAD_CENTER))

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun aShortPressSinksAllTheWayAndComesBack() {
        val v = button()
        // Robolectric runs a View's animation to its end in one step, so the depth is noted as it goes.
        var deepest = 1f
        v.animate().setUpdateListener { deepest = minOf(deepest, v.scaleX) }
        v.ok(KeyEvent.ACTION_DOWN)
        v.ok(KeyEvent.ACTION_UP)
        idle(1_000)
        assertTrue("sank: $deepest", deepest < 0.95f)
        assertEquals(1f, v.scaleX, 0.001f)
    }

    @Test
    fun nothingMovesWithMotionOff() {
        Motion.reduced = true
        val v = button()
        v.ok(KeyEvent.ACTION_DOWN)
        idle(100)
        assertEquals(1f, v.scaleX, 0f)
    }

    @Test
    fun nothingMovesAtSubtle() {
        Motion.level = Effects.Subtle
        val v = button()
        v.ok(KeyEvent.ACTION_DOWN)
        idle(100)
        assertEquals(1f, v.scaleX, 0f)
    }
}
