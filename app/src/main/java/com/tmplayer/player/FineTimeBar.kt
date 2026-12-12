package com.tmplayer.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Region
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.TimeBar

/**
 * Media3's bar, with YouTube's fine scrubbing under a finger: drag along it as usual, and take the
 * finger up (or down) away from it to travel at a half and then a quarter of the speed
 * ([FineScrub]), so a few seconds can be found on a long video without letting go. [onRate] is told
 * the rate as it changes, and null when the finger lifts, for the hint over the bar.
 *
 * The bar is handed every move at its own height, so Media3's own fine scrub (a third, past 50 dp
 * above it) never stacks on top of this one; and at the position the [FineScrub.Tracker] has
 * reached rather than where the finger is.
 *
 * A remote's Left and Right on the focused bar step it by [PlayerRemoteKeys.TV_JUMP_MS], and a held
 * key ramps the way the bare picture's jump does ([PlayerRemoteKeys.barStepMs]: every fourth repeat,
 * at most one in 150 ms, growing after two and five seconds, held to a share of the length), with
 * stale repeats dropped. Media3 still previews each step and commits one seek about a second after
 * the last key ([onScrubStop][androidx.media3.ui.TimeBar.OnScrubListener.onScrubStop]), so a held
 * key is never a flood of seeks. The fixed increment set from outside ([setKeyTimeIncrement]) stays
 * what TalkBack's scroll actions move by.
 *
 * Media3 draws the track square-ended; here its two ends are cut round ([onDraw]), the pill of the
 * reference's bar (design/player-glass), and the drag dot stays whole wherever it stands. The bar
 * reaches past its parent's side padding (player_timebar_inset) so the track meets the margins, so
 * that parent must not clip to its padding: a dot at either end stands half in it.
 */
@UnstableApi
class FineTimeBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : DefaultTimeBar(context, attrs, defStyleAttr) {

    var onRate: ((Float?) -> Unit)? = null

    private var tracker: FineScrub.Tracker? = null
    private var lastRate: Float? = null

    /** The increment set from outside, for TalkBack's scroll actions; a key's step is set around it. */
    private var accessibilityIncrementMs = 0L
    private var durationMs = 0L
    private var lastKeyStepAt = 0L

    override fun setKeyTimeIncrement(time: Long) {
        accessibilityIncrementMs = time
        super.setKeyTimeIncrement(time)
    }

    override fun setDuration(duration: Long) {
        durationMs = duration
        super.setDuration(duration)
    }

    private var positionMs = 0L

    override fun setPosition(position: Long) {
        positionMs = position
        super.setPosition(position)
    }

    // The track's figures as Media3 reads them from the same attributes, for the round ends.
    private val barHeightPx: Int
    private val scrubberPx: Int
    private val draggedPx: Int
    private val scrubberPaddingPx: Int

    /** Where a drag (or a remote's scrub) holds the dot, null while none is under way. */
    private var scrubAt: Long? = null
    private val ends = Path()
    private val cut = Path()

    init {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()
        val a = context.obtainStyledAttributes(attrs, androidx.media3.ui.R.styleable.DefaultTimeBar, defStyleAttr, 0)
        try {
            barHeightPx = a.getDimensionPixelSize(androidx.media3.ui.R.styleable.DefaultTimeBar_bar_height, dp(MEDIA3_BAR_DP))
            scrubberPx = a.getDimensionPixelSize(androidx.media3.ui.R.styleable.DefaultTimeBar_scrubber_enabled_size, dp(MEDIA3_SCRUBBER_DP))
            draggedPx = a.getDimensionPixelSize(androidx.media3.ui.R.styleable.DefaultTimeBar_scrubber_dragged_size, dp(MEDIA3_DRAGGED_DP))
            val disabled = a.getDimensionPixelSize(androidx.media3.ui.R.styleable.DefaultTimeBar_scrubber_disabled_size, 0)
            // Media3's own inset of the track from each side, so the dot fits at either end.
            scrubberPaddingPx = (maxOf(disabled, scrubberPx, draggedPx) + 1) / 2
        } finally {
            a.recycle()
        }
        addListener(object : TimeBar.OnScrubListener {
            override fun onScrubStart(timeBar: TimeBar, position: Long) {
                scrubAt = position
            }

            override fun onScrubMove(timeBar: TimeBar, position: Long) {
                scrubAt = position
            }

            override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                scrubAt = null
            }
        })
    }

    /**
     * Media3's track with round ends: the four corners outside a half circle at each end are cut
     * away before Media3 draws, all but where the dot stands, so a dot at the very start or end is
     * never nicked. The track stands where Media3 lays it out (centred, inset by the dot's half).
     */
    override fun onDraw(canvas: Canvas) {
        val left = paddingLeft + scrubberPaddingPx.toFloat()
        val right = width - paddingRight - scrubberPaddingPx.toFloat()
        val top = ((height - barHeightPx) / 2).toFloat()
        val bottom = top + barHeightPx
        val r = barHeightPx / 2f
        if (barHeightPx <= 1 || right - left < 2 * r) {
            super.onDraw(canvas)
            return
        }
        val middle = top + r
        ends.reset()
        ends.addRect(left, top, left + r, bottom, Path.Direction.CW)
        ends.addRect(right - r, top, right, bottom, Path.Direction.CW)
        cut.reset()
        cut.addCircle(left + r, middle, r, Path.Direction.CW)
        cut.addCircle(right - r, middle, r, Path.Direction.CW)
        ends.op(cut, Path.Op.DIFFERENCE)
        if (durationMs > 0 && isEnabled) {
            val at = (scrubAt ?: positionMs).coerceIn(0L, durationMs)
            val x = left + (right - left) * (at.toFloat() / durationMs)
            cut.reset()
            cut.addCircle(x, middle, (if (scrubAt != null) draggedPx else scrubberPx) / 2f + 1f, Path.Direction.CW)
            ends.op(cut, Path.Op.DIFFERENCE)
        }
        val save = canvas.save()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            canvas.clipOutPath(ends)
        } else {
            @Suppress("DEPRECATION")
            canvas.clipPath(ends, Region.Op.DIFFERENCE)
        }
        super.onDraw(canvas)
        canvas.restoreToCount(save)
    }

    /**
     * What TalkBack reads (WP-17): the app's own name for the bar and "12:03 of 1:42:10" as its
     * state, in place of Media3's bare position. Worked out when a reader asks, never on a tick, so
     * a playing video sends no stream of state changes. Below Android 11 the state rides in the name.
     */
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val clock = Translator.messages.formatter
        val state = if (durationMs > 0) L.playerPositionOf(clock.clock(positionMs), clock.clock(durationMs)) else clock.clock(positionMs)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            info.contentDescription = L.playerSeekBar
            info.stateDescription = state
        } else {
            info.contentDescription = L.playerSeekBar + ", " + state
        }
    }

    /**
     * TalkBack's scroll forward and back move by the 10 s of the skip buttons ([Skip.BUTTON_MS]), not
     * by the 30 s stride the keys keep. Media3 reads the increment as it handles the action, so it is
     * swapped for that call alone.
     */
    override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
        if (action != ACTION_SCROLL_FORWARD && action != ACTION_SCROLL_BACKWARD) return super.performAccessibilityAction(action, arguments)
        super.setKeyTimeIncrement(Skip.BUTTON_MS)
        return try {
            super.performAccessibilityAction(action, arguments)
        } finally {
            if (accessibilityIncrementMs > 0L) super.setKeyTimeIncrement(accessibilityIncrementMs)
        }
    }

    /**
     * True on a television, where Left and Right step 10 s and ramp ([onKeyDown]). Elsewhere (a
     * phone's or tablet's keyboard) the keys keep Media3's stride by the fixed increment, as before.
     */
    var remoteSteps = false

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!remoteSteps || !isEnabled || (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT)) {
            return super.onKeyDown(keyCode, event)
        }
        val at = SystemClock.uptimeMillis()
        val step = PlayerRemoteKeys.barStepMs(event.repeatCount, PlayerRemoteKeys.TV_JUMP_MS, event.eventTime, at, lastKeyStepAt, durationMs)
        // A repeat between steps is still the bar's: passed on, it would walk the focus off the bar.
        if (step <= 0L) return true
        lastKeyStepAt = at
        super.setKeyTimeIncrement(step)
        return try {
            super.onKeyDown(keyCode, event)
        } finally {
            if (accessibilityIncrementMs > 0L) super.setKeyTimeIncrement(accessibilityIncrementMs)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return super.onTouchEvent(event)
        val density = resources.displayMetrics.density
        val middle = height / 2f
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracker = FineScrub.Tracker(event.x)
                lastRate = null
                return super.onTouchEvent(event)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val t = tracker ?: return super.onTouchEvent(event)
                t.move(event.x, (event.y - middle) / density)
                t.clamp(0f, width.toFloat())
                if (event.actionMasked == MotionEvent.ACTION_MOVE) report(t.rate)
                val handled = passOn(event, t.x, middle)
                if (event.actionMasked == MotionEvent.ACTION_UP) finish()
                return handled
            }
            MotionEvent.ACTION_CANCEL -> {
                val handled = super.onTouchEvent(event)
                finish()
                return handled
            }
        }
        return super.onTouchEvent(event)
    }

    private fun passOn(event: MotionEvent, x: Float, y: Float): Boolean {
        val moved = MotionEvent.obtain(event)
        moved.setLocation(x, y)
        return try {
            super.onTouchEvent(moved)
        } finally {
            moved.recycle()
        }
    }

    private fun report(rate: Float) {
        if (rate == lastRate) return
        lastRate = rate
        onRate?.invoke(rate)
    }

    private fun finish() {
        tracker = null
        if (lastRate != null) onRate?.invoke(null)
        lastRate = null
    }
}

/** Media3's DefaultTimeBar defaults, for a bar whose XML leaves one out. */
private const val MEDIA3_BAR_DP = 4
private const val MEDIA3_SCRUBBER_DP = 12
private const val MEDIA3_DRAGGED_DP = 16

/** Android's accessibility scroll actions (AccessibilityNodeInfo.ACTION_SCROLL_FORWARD and BACKWARD). */
private const val ACTION_SCROLL_FORWARD = 4096
private const val ACTION_SCROLL_BACKWARD = 8192
