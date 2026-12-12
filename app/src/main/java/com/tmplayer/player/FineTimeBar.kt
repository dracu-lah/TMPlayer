package com.tmplayer.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
 * Drawn in the Material 3 Expressive slider shape (Android 16) rather than Media3's thin line and
 * dot: a thick rounded active run in the played colour, a lighter inactive run, a gap either side
 * of a thin vertical handle, a stop dot at the end of the inactive run, the buffered span tinted
 * inside the inactive run and the chapter and repeat marks over both. Media3 still owns the
 * geometry (touch, scrubbing, keys), so the drawing is the only thing replaced ([onDraw]). Nothing
 * animates, so reduce motion needs no branch; the bar is laid out left to right in every language.
 */
@UnstableApi
class FineTimeBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : DefaultTimeBar(context, attrs, defStyleAttr) {

    var onRate: ((Float?) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)
    private var barHeightPx = 16 * density
    private var padPx = 3 * density
    private var playedColor = 0xFF2AABEE.toInt()
    private var unplayedColor = 0x4DFFFFFF
    private var bufferedColor = 0x592AABEE
    private var handleColor = playedColor
    private var adColor = 0xFFFFC107.toInt()
    private var playedAdColor = 0xFF000000.toInt()
    private var bufferedMs = 0L
    private var scrubbing = false
    private var scrubMs = 0L
    private var markTimes = LongArray(0)
    private var markPlayed = BooleanArray(0)

    init {
        val a = context.obtainStyledAttributes(attrs, androidx.media3.ui.R.styleable.DefaultTimeBar, defStyleAttr, 0)
        try {
            barHeightPx = a.getDimension(ATTR_BAR_HEIGHT, barHeightPx)
            val handle = maxOf(
                a.getDimension(ATTR_ENABLED, 0f), a.getDimension(ATTR_DRAGGED, 0f), a.getDimension(ATTR_DISABLED, 0f),
            )
            padPx = (handle + 1f) / 2f
            playedColor = a.getInt(ATTR_PLAYED, playedColor)
            handleColor = a.getInt(ATTR_SCRUBBER, playedColor)
            unplayedColor = a.getInt(ATTR_UNPLAYED, unplayedColor)
            bufferedColor = a.getInt(ATTR_BUFFERED, bufferedColor)
            adColor = a.getInt(ATTR_AD, adColor)
            playedAdColor = a.getInt(ATTR_PLAYEDAd, playedAdColor)
        } finally {
            a.recycle()
        }
        addListener(object : TimeBar.OnScrubListener {
            override fun onScrubStart(timeBar: TimeBar, position: Long) {
                scrubbing = true
                scrubMs = position
                invalidate()
            }

            override fun onScrubMove(timeBar: TimeBar, position: Long) {
                scrubMs = position
                invalidate()
            }

            override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                scrubbing = false
                invalidate()
            }
        })
    }

    override fun setScrubberColor(color: Int) {
        handleColor = color
        super.setScrubberColor(color)
    }

    override fun setPlayedColor(color: Int) {
        playedColor = color
        super.setPlayedColor(color)
    }

    override fun setUnplayedColor(color: Int) {
        unplayedColor = color
        super.setUnplayedColor(color)
    }

    override fun setBufferedColor(color: Int) {
        bufferedColor = color
        super.setBufferedColor(color)
    }

    override fun setAdMarkerColor(color: Int) {
        adColor = color
        super.setAdMarkerColor(color)
    }

    override fun setPlayedAdMarkerColor(color: Int) {
        playedAdColor = color
        super.setPlayedAdMarkerColor(color)
    }

    override fun setBufferedPosition(bufferedPosition: Long) {
        bufferedMs = bufferedPosition
        super.setBufferedPosition(bufferedPosition)
    }

    override fun setAdGroupTimesMs(adGroupTimesMs: LongArray?, playedAdGroups: BooleanArray?, adGroupCount: Int) {
        val n = if (adGroupTimesMs == null || playedAdGroups == null) 0 else minOf(adGroupCount, adGroupTimesMs.size, playedAdGroups.size)
        markTimes = adGroupTimesMs?.copyOf(n) ?: LongArray(0)
        markPlayed = playedAdGroups?.copyOf(n) ?: BooleanArray(0)
        super.setAdGroupTimesMs(adGroupTimesMs, playedAdGroups, adGroupCount)
    }

    override fun onDraw(canvas: Canvas) {
        val left = paddingLeft + padPx
        val right = width - paddingRight - padPx
        if (right <= left) return
        val h = barHeightPx
        val mid = height / 2f
        val top = mid - h / 2f
        val bottom = mid + h / 2f
        val duration = durationMs
        fun fraction(ms: Long) = if (duration > 0) (ms.toFloat() / duration).coerceIn(0f, 1f) else 0f
        val shownMs = if (scrubbing) scrubMs else positionMs
        val x = left + (right - left) * fraction(shownMs)
        val gap = GAP_DP * density
        val handleW = (if (scrubbing) HANDLE_PRESSED_DP else HANDLE_DP) * density
        val handleH = minOf(HANDLE_HEIGHT_DP * density, height.toFloat())
        val outer = h / 2f
        val inner = INNER_DP * density
        val enabled = isEnabled

        // Inactive run, with the buffered span tinted inside it.
        val inactiveLeft = if (enabled) x + handleW / 2f + gap else left
        if (inactiveLeft < right) {
            roundedRun(inactiveLeft, top, right, bottom, if (enabled) inner else outer, outer)
            paint.style = Paint.Style.FILL
            paint.color = unplayedColor
            canvas.drawPath(path, paint)
            val bufferedX = left + (right - left) * fraction(bufferedMs)
            if (enabled && bufferedX > inactiveLeft) {
                canvas.save()
                canvas.clipPath(path)
                paint.color = bufferedColor
                canvas.drawRect(inactiveLeft, top, minOf(bufferedX, right), bottom, paint)
                canvas.restore()
            }
            // The stop dot, a little in from the rounded end.
            val dotX = right - outer
            if (dotX - DOT_DP * density > inactiveLeft + gap) {
                paint.color = playedColor
                canvas.drawCircle(dotX, mid, DOT_DP * density / 2f, paint)
            }
        }

        // Active run.
        val activeRight = if (enabled) x - handleW / 2f - gap else x
        if (activeRight > left) {
            roundedRun(left, top, activeRight, bottom, outer, if (enabled) inner else outer)
            paint.style = Paint.Style.FILL
            paint.color = if (enabled) playedColor else (playedColor and 0x00FFFFFF) or 0x80000000.toInt()
            canvas.drawPath(path, paint)
        }

        // Chapter cuts and repeat marks, over both runs.
        val markW = MARK_DP * density
        for (i in markTimes.indices) {
            val mx = left + (right - left) * fraction(markTimes[i])
            if (kotlin.math.abs(mx - x) < handleW / 2f + gap) continue
            paint.color = if (markPlayed[i]) playedAdColor else adColor
            rect.set(mx - markW / 2f, top, mx + markW / 2f, bottom)
            canvas.drawRoundRect(rect, markW / 2f, markW / 2f, paint)
        }

        // The handle.
        if (enabled) {
            paint.color = handleColor
            rect.set(x - handleW / 2f, mid - handleH / 2f, x + handleW / 2f, mid + handleH / 2f)
            canvas.drawRoundRect(rect, handleW / 2f, handleW / 2f, paint)
        }
    }

    /** A run with [startRadius] on its left corners and [endRadius] on its right ones. */
    private fun roundedRun(l: Float, t: Float, r: Float, b: Float, startRadius: Float, endRadius: Float) {
        val half = (b - t) / 2f
        val s = minOf(startRadius, half, (r - l) / 2f)
        val e = minOf(endRadius, half, (r - l) / 2f)
        radii[0] = s; radii[1] = s; radii[2] = e; radii[3] = e
        radii[4] = e; radii[5] = e; radii[6] = s; radii[7] = s
        path.reset()
        rect.set(l, t, r, b)
        path.addRoundRect(rect, radii, Path.Direction.CW)
    }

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

private const val GAP_DP = 6f
private const val HANDLE_DP = 4f
private const val HANDLE_PRESSED_DP = 2f
private const val HANDLE_HEIGHT_DP = 32f
private const val INNER_DP = 2f
private const val DOT_DP = 4f
private const val MARK_DP = 2f

private val ATTR_BAR_HEIGHT = androidx.media3.ui.R.styleable.DefaultTimeBar_bar_height
private val ATTR_ENABLED = androidx.media3.ui.R.styleable.DefaultTimeBar_scrubber_enabled_size
private val ATTR_DRAGGED = androidx.media3.ui.R.styleable.DefaultTimeBar_scrubber_dragged_size
private val ATTR_DISABLED = androidx.media3.ui.R.styleable.DefaultTimeBar_scrubber_disabled_size
private val ATTR_PLAYED = androidx.media3.ui.R.styleable.DefaultTimeBar_played_color
private val ATTR_SCRUBBER = androidx.media3.ui.R.styleable.DefaultTimeBar_scrubber_color
private val ATTR_UNPLAYED = androidx.media3.ui.R.styleable.DefaultTimeBar_unplayed_color
private val ATTR_BUFFERED = androidx.media3.ui.R.styleable.DefaultTimeBar_buffered_color
private val ATTR_AD = androidx.media3.ui.R.styleable.DefaultTimeBar_ad_marker_color
private val ATTR_PLAYEDAd = androidx.media3.ui.R.styleable.DefaultTimeBar_played_ad_marker_color

/** Android's accessibility scroll actions (AccessibilityNodeInfo.ACTION_SCROLL_FORWARD and BACKWARD). */
private const val ACTION_SCROLL_FORWARD = 4096
private const val ACTION_SCROLL_BACKWARD = 8192
