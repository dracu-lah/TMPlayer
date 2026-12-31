package com.tmplayer.player

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tmplayer.R
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion

/**
 * When the scrub card waits, gives up and starts over. Plain numbers, so they are tested without
 * a view (see `ScrubPreviewRulesTest`).
 */
internal object ScrubPreviewRules {

    /** How long a position may go unanswered before the shimmer stops for the still fallback. */
    const val WAIT_MS = 1_500L

    /** The least jump that drops the picture on screen for the shimmer, whatever the length. */
    const val FAR_MIN_MS = 90_000L

    /**
     * How much of a nearest frame shows through the black over it (TP1): dimmed enough to read as
     * "not this moment" beside a frame of the moment, light enough to say where the video is.
     */
    const val NEAR_ALPHA = 0.5f

    /** The hint over a nearest frame: the moment the picture is of, after an "about" sign. */
    fun nearHint(frameClock: String): String = "\u2248 $frameClock"

    /**
     * Whether the picture for [shownMs] is too far from [wantedMs] to stand in for it while the
     * right one is on its way: a twentieth of the video, and never less than [FAR_MIN_MS]. With
     * no length known, only the fixed distance counts.
     */
    fun farJump(shownMs: Long, wantedMs: Long, durationMs: Long): Boolean {
        if (shownMs < 0) return true
        val limit = if (durationMs > 0) maxOf(FAR_MIN_MS, durationMs / 20) else FAR_MIN_MS
        return kotlin.math.abs(wantedMs - shownMs) > limit
    }

    /**
     * Where along the bar, 0 to 1 from its start, [positionMs] sits. A length not known yet (or
     * zero) puts the card over the middle of the bar rather than at its start, where a scrub of
     * a video that cannot say how long it is would otherwise pin it.
     */
    fun fraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0) 0.5f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    /**
     * The card's left edge for a scrub point at [centre], kept [edge] inside both sides of a
     * window [parentWidth] wide plus the safe area's [insetStart] and [insetEnd] (the cutout and
     * the system bars). A window narrower than the card puts it at the left inset.
     */
    fun left(centre: Float, width: Int, parentWidth: Int, edge: Float, insetStart: Int, insetEnd: Int): Float {
        val min = edge + insetStart
        val max = (parentWidth - width - edge - insetEnd).coerceAtLeast(min)
        return (centre - width / 2f).coerceIn(min, max)
    }
}

/**
 * The card over the scrub bar (HX3, CP80, TP1): a fixed 16:9 box, about 176 by 99 dp on a phone
 * and 256 by 144 on a television, with the scrub time in a chip at its foot.
 *
 * Its faces, in the order a scrub meets them:
 * - a skeleton, the app's placeholder block, while the sources look for a picture (its sweep runs
 *   on a phone only, and stands still under Reduce motion and on a television, as
 *   `rememberShimmer` does);
 * - the frame of the moment, fitted inside the box with black round it when its shape is not
 *   16:9, faded in; moving on keeps it until the next one is in, unless the scrub jumped far
 *   ([ScrubPreviewRules.farJump]);
 * - the nearest real frame where none is of the moment: dimmed ([ScrubPreviewRules.NEAR_ALPHA])
 *   with a small hint at its top saying the moment it is of;
 * - after [ScrubPreviewRules.WAIT_MS] with nothing, or the sources having no real frame at all:
 *   the time large on a plain cover. Never Telegram's poster or any other still standing in for
 *   the moment (the bug of 2026-10-28), and never a shimmer that goes on forever.
 *
 * Nothing here is focusable, so a remote's focus stays on the bar, and nothing runs while the card
 * is down: the sweep and the wait are stopped with it.
 */
internal class ScrubPreviewCard(
    parent: ViewGroup,
    private val isTv: Boolean,
    /** The time a moment is written as, for the hint over a nearest frame. */
    private val clock: (Long) -> String,
    /** True below Full: the shimmer stands still. A fresh frame still fades in, except at Off. */
    private val lessMotion: () -> Boolean,
) {
    private enum class Face { Skeleton, Frame, Nearest, TimeOnly }

    private val density = parent.resources.displayMetrics.density
    private fun px(dp: Float) = (dp * density).toInt()

    private val boxWidthPx = px(if (isTv) TV_WIDTH_DP else PHONE_WIDTH_DP)
    private val boxHeightPx = boxWidthPx * 9 / 16

    /**
     * True while the card is only a small time bubble over the handle, with no picture: whenever
     * there is no source (seek pictures are off on Android, a scan on a television shows none).
     */
    private var bubble = false

    val widthPx: Int get() = if (bubble) chip.measuredWidth else boxWidthPx
    val heightPx: Int get() = if (bubble) chip.measuredHeight else boxHeightPx
    private val corner = (if (isTv) 12f else 10f) * density

    private val shimmer = ShimmerDrawable(corner)

    /** The plain cover under the time alone: no picture at all rather than one of another moment. */
    private val cover = View(parent.context).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(blend(ContextCompat.getColor(parent.context, R.color.accent), 0.35f), Color.rgb(0x12, 0x12, 0x16)),
        )
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
    }

    private val fallbackTime = TextView(parent.context).apply {
        setTextColor(Color.WHITE)
        textSize = if (isTv) 30f else 22f
        fontFeatureSettings = "tnum"
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        maxLines = 1
        gravity = Gravity.CENTER
        bareShadow()
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
    }

    private val skeleton = View(parent.context).apply {
        background = shimmer
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val frame = ImageView(parent.context).apply {
        // Fitted, not cropped: an upright or square frame shows whole, with black round it.
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(Color.BLACK)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
    }

    /** The hint over a nearest frame: "about" and the moment the picture is of. */
    private val hint = TextView(parent.context).apply {
        background = ContextCompat.getDrawable(context, R.drawable.bg_player_chip)
        setPadding(px(7f), px(1f), px(7f), px(1f))
        setTextColor(Color.argb(0xE6, 0xFF, 0xFF, 0xFF))
        textSize = if (isTv) 14f else 11f
        fontFeatureSettings = "tnum"
        maxLines = 1
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
    }

    private val chip = TextView(parent.context).apply {
        background = ContextCompat.getDrawable(context, R.drawable.bg_player_chip)
        setPadding(px(10f), px(3f), px(10f), px(3f))
        setTextColor(Color.WHITE)
        textSize = if (isTv) 16f else 13f
        fontFeatureSettings = "tnum"
        maxLines = 1
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** The hairline over everything, so a frame's own edge never covers it. */
    private val outline = View(parent.context).apply {
        background = GradientDrawable().apply {
            cornerRadius = corner
            setColor(Color.TRANSPARENT)
            setStroke(maxOf(1, px(1f)), Color.argb(0x8C, 0xFF, 0xFF, 0xFF))
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    val view: FrameLayout = FrameLayout(parent.context).apply {
        visibility = View.GONE
        isFocusable = false
        isClickable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        background = GradientDrawable().apply {
            cornerRadius = corner
            setColor(Color.BLACK)
        }
        clipToOutline = true
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        val fill = { FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        addView(cover, fill())
        addView(fallbackTime, fill())
        addView(skeleton, fill())
        addView(frame, fill())
        addView(
            hint,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.START
                topMargin = px(6f)
                marginStart = px(6f)
            },
        )
        addView(
            chip,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = px(6f)
            },
        )
        addView(outline, fill())
        parent.addView(this, FrameLayout.LayoutParams(boxWidthPx, boxHeightPx))
    }

    init {
        // The player closed mid-scrub: the sweep's animator and the wait go with the window.
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = hide()
        })
    }

    private var face: Face? = null

    /** The position the frame on screen is of, or -1 with none. */
    private var shownAt = -1L

    /** The newest position asked for: a late answer for an older one is dropped. */
    private var wanted = -1L

    private val giveUp = Runnable { if (face == Face.Skeleton) toTimeOnly() }

    val isShown: Boolean get() = view.visibility == View.VISIBLE

    /** True while only the time bubble is up. */
    val isBubble: Boolean get() = bubble

    /**
     * Shows the card for [positionMs] and asks [source] for its picture; [live] says whether the
     * scrub is still on when an answer lands. A null [source] (no storyboard, no frames on this
     * device, pictures off) goes straight to the time alone: there is nothing to wait for.
     */
    fun show(positionMs: Long, durationMs: Long, label: String, source: ScrubThumbnails?, live: () -> Boolean) {
        wanted = positionMs
        chip.text = label
        fallbackTime.text = label
        setBubble(source == null)
        view.visibility = View.VISIBLE
        val showing = face == Face.Frame || face == Face.Nearest
        when {
            source == null -> toTimeOnly()
            face == null -> toSkeleton()
            showing && ScrubPreviewRules.farJump(shownAt, positionMs, durationMs) -> toSkeleton()
        }
        source ?: return
        source.request(positionMs) { picture ->
            if (wanted != positionMs || !live() || !isShown) return@request
            // No real frame anywhere: the time alone, never a picture of another moment as this one.
            if (picture == null) toTimeOnly() else toFrame(picture)
        }
    }

    /** What the card shows now, for the tests. */
    internal val faceShown: com.tmplayer.data.PreviewFace?
        get() = when (face) {
            Face.Frame -> com.tmplayer.data.PreviewFace.Exact
            Face.Nearest -> com.tmplayer.data.PreviewFace.Nearest
            Face.TimeOnly -> com.tmplayer.data.PreviewFace.TimeOnly
            Face.Skeleton, null -> null
        }

    /** The hint's text over a nearest frame, for the tests; null while it is not up. */
    internal val hintShown: String? get() = hint.text?.toString()?.takeIf { hint.visibility == View.VISIBLE }

    /** Takes the card down and lets go of its picture; the next scrub starts from the skeleton. */
    fun hide() {
        view.removeCallbacks(giveUp)
        shimmer.stop()
        view.visibility = View.GONE
        frame.animate().cancel()
        frame.setImageDrawable(null)
        frame.visibility = View.GONE
        hint.visibility = View.GONE
        face = null
        shownAt = -1L
        wanted = -1L
    }

    private fun toSkeleton() {
        face = Face.Skeleton
        shownAt = -1L
        frame.animate().cancel()
        frame.setImageDrawable(null)
        frame.visibility = View.GONE
        hint.visibility = View.GONE
        cover.visibility = View.GONE
        fallbackTime.visibility = View.GONE
        skeleton.visibility = View.VISIBLE
        chip.visibility = View.VISIBLE
        if (isTv || lessMotion()) shimmer.still() else shimmer.start()
        view.removeCallbacks(giveUp)
        view.postDelayed(giveUp, ScrubPreviewRules.WAIT_MS)
    }

    /**
     * The bubble: the card's box, cover and hairline give way to the time chip alone, dark enough
     * to read over any frame, sized to its text. A picture or the large time brings the box back.
     */
    private fun setBubble(on: Boolean) {
        if (on == bubble && (!on || chip.measuredWidth > 0)) {
            if (on) measureChip()
            return
        }
        bubble = on
        view.background = if (on) null else GradientDrawable().apply {
            cornerRadius = corner
            setColor(Color.BLACK)
        }
        view.clipToOutline = !on
        outline.visibility = if (on) View.GONE else View.VISIBLE
        (chip.layoutParams as FrameLayout.LayoutParams).bottomMargin = if (on) 0 else px(6f)
        if (on) measureChip()
        val lp = view.layoutParams
        lp.width = if (on) chip.measuredWidth else boxWidthPx
        lp.height = if (on) chip.measuredHeight else boxHeightPx
        view.layoutParams = lp
    }

    /** The chip's size for the time it shows now, so the view and its placement follow the text. */
    private fun measureChip() {
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        chip.measure(unspecified, unspecified)
        val lp = view.layoutParams
        if (lp.width != chip.measuredWidth || lp.height != chip.measuredHeight) {
            lp.width = chip.measuredWidth
            lp.height = chip.measuredHeight
            view.layoutParams = lp
        }
    }

    private fun toTimeOnly() {
        view.removeCallbacks(giveUp)
        shimmer.stop()
        face = Face.TimeOnly
        shownAt = -1L
        frame.animate().cancel()
        frame.setImageDrawable(null)
        frame.visibility = View.GONE
        hint.visibility = View.GONE
        skeleton.visibility = View.GONE
        cover.visibility = if (bubble) View.GONE else View.VISIBLE
        fallbackTime.visibility = if (bubble) View.GONE else View.VISIBLE
        // The time is already large in the middle, unless the card is only the bubble.
        chip.visibility = if (bubble) View.VISIBLE else View.GONE
    }

    /**
     * A real frame: of the moment at full strength, or the nearest one dimmed over black with the
     * hint saying the moment it is of.
     */
    private fun toFrame(picture: ScrubFrame) {
        view.removeCallbacks(giveUp)
        val fresh = face != Face.Frame && face != Face.Nearest
        face = if (picture.exact) Face.Frame else Face.Nearest
        shownAt = picture.atMs
        val target = if (picture.exact) 1f else ScrubPreviewRules.NEAR_ALPHA
        frame.setImageBitmap(picture.picture)
        frame.visibility = View.VISIBLE
        chip.visibility = View.VISIBLE
        fallbackTime.visibility = View.GONE
        cover.visibility = View.GONE
        if (picture.exact) {
            hint.visibility = View.GONE
        } else {
            hint.text = ScrubPreviewRules.nearHint(clock(picture.atMs))
            hint.visibility = View.VISIBLE
        }
        frame.animate().cancel()
        if (fresh && view.shownMotion() != Effects.Off) {
            frame.alpha = 0f
            frame.moveTo(Motion.Role.Small, entering = true).alpha(target).withEndAction { afterFrameIn() }.start()
        } else {
            frame.alpha = target
            afterFrameIn()
        }
    }

    /** Once the frame covers the box, what is under it stops drawing (the box's black shows through a dimmed one). */
    private fun afterFrameIn() {
        if (face != Face.Frame && face != Face.Nearest) return
        shimmer.stop()
        skeleton.visibility = View.GONE
    }

    private companion object {
        const val PHONE_WIDTH_DP = 176f
        const val TV_WIDTH_DP = 256f

        fun blend(color: Int, amount: Float): Int = Color.rgb(
            (Color.red(color) * amount).toInt(),
            (Color.green(color) * amount).toInt(),
            (Color.blue(color) * amount).toInt(),
        )
    }
}

/**
 * The app's placeholder block for a view: the same greys, and the same slow band crossing it in
 * [SWEEP_MS] as `rememberShimmer` (ui), which is Compose and cannot be drawn in the player's views.
 * [still] draws the flat block alone, for a television and Reduce motion. The animator runs only
 * between [start] and [stop].
 */
internal class ShimmerDrawable(private val corner: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private var progress = 0f
    private var animator: ValueAnimator? = null

    fun start() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).linear().apply {
            duration = SWEEP_MS
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    fun still() {
        stop()
        progress = -1f
        invalidateSelf()
    }

    fun stop() {
        animator?.cancel()
        animator = null
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        rect.set(b)
        val width = b.width().toFloat()
        if (animator == null || progress < 0f) {
            paint.shader = null
            paint.color = BASE
        } else {
            val x = b.left + (progress * 2f - 1f) * width
            paint.shader = LinearGradient(x, 0f, x + width, 0f, intArrayOf(BASE, BAND, BASE), null, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(rect, corner, corner, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val SWEEP_MS = 1_400L

        /** The dark scheme's surface and its raised tone, the player being dark whatever the theme. */
        val BASE = Color.rgb(0x26, 0x26, 0x2B)
        val BAND = Color.rgb(0x3A, 0x3A, 0x41)
    }
}
