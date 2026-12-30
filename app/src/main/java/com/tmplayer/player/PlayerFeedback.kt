package com.tmplayer.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import com.tmplayer.data.recommendedControlsTimeout
import com.tmplayer.ui.components.haptic
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tmplayer.R
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.systemAnimatorsEnabled
import kotlin.math.roundToInt

/**
 * Everything a touch on the phone's picture puts on screen while it is happening.
 *
 * Each gesture answers where the finger is and for as long as the gesture lasts (play and pause
 * are the row's own, see [PauseControls]): a double tap on a side draws YouTube's half-moon with chevrons
 * and a running total, a held finger keeps a speed pill up until it lifts, a vertical drag fills a
 * level bar on its own side, a sideways drag shows where it would land. The one text pill
 * ([message]) answers everything that is not a gesture too, on a television as well: a remote's
 * jump figure, a new speed, a label. [offer] is the line with a button, for undoing what the
 * player did by itself.
 *
 * Built in code and laid over the controls, under the track pickers. The touch pieces only fire
 * from the phone's gestures; the text pill and the offer serve both devices.
 */
class PlayerFeedback(private val root: FrameLayout, insertBelow: View?) {

    private val context: Context = root.context
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Float) = (value * density).roundToInt()

    // Declared before the views below, whose initialisers read it.
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    /** Set from the viewer's preference; the system's own haptics switch is honoured regardless. */
    var hapticsEnabled = true

    private val ripple = SeekRipple(context)
    private val hold = pill().apply {
        layoutParams = FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin = dp(84f) }
    }
    /** The one text answer: a label for a setting that changed, or a figure for a remote's jump. */
    private val note = pill().apply {
        layoutParams = FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER)
        textSize = 16f
        typeface = Typeface.DEFAULT
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var onZoomReset: (() -> Unit)? = null

    /**
     * The free zoom's figure ("Zoom 135%"), up while a pinch or a drag moves the picture and a
     * moment after. A tap on it puts the picture back at 100 per cent; TalkBack reads the figure
     * as it settles and offers the same reset as the chip's action.
     */
    private val zoomChip = pill().apply {
        layoutParams = FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin = dp(84f) }
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        isClickable = true
        setOnClickListener { onZoomReset?.invoke() }
        androidx.core.view.ViewCompat.replaceAccessibilityAction(
            this,
            androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            L.playerResetZoom,
            null,
        )
    }
    /**
     * "Above 100%: loud sound can distort and hurt your ears": one short line next to the volume gauge
     * (on a television, at the right edge), with a warning icon in the gauge's yellow. Never a
     * dialog, never takes a touch, a polite live region so TalkBack reads it. Shown by
     * [volumeLevelChanged] by the rule in [VolumeWarningRule].
     */
    private val volumeWarning = pill().apply {
        layoutParams = FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER_VERTICAL or Gravity.END)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        maxLines = 4
        compoundDrawablePadding = dp(8f)
        gravity = Gravity.CENTER_VERTICAL
        isClickable = false
        isFocusable = false
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        ContextCompat.getDrawable(context, R.drawable.ic_warning)?.mutate()?.let { icon ->
            icon.setTint(WARNING_YELLOW)
            icon.setBounds(0, 0, dp(18f), dp(18f))
            setCompoundDrawablesRelative(icon, null, null, null)
        }
    }
    private val hideVolumeWarning = Runnable {
        volumeWarning.moveTo(Motion.Role.Small, entering = false).alpha(0f).withEndAction { volumeWarning.visibility = View.GONE }.start()
    }
    private val warningRule = VolumeWarningRule()

    /** From the viewer's Settings ("Warn when volume goes above 100%"): off drops the line and the tick, never the colour. */
    var volumeWarningEnabled = true

    /** Whether this is the first warning on the install, which stays 4 s; read when a line is about to show. */
    var volumeWarningFirstTime: () -> Boolean = { false }

    /** A line was shown: the first time per install is spent. */
    var onVolumeWarningShown: () -> Unit = {}

    /** False where the boost does nothing (a Dolby or DTS bitstream): the existing "Not applied" note speaks instead. */
    var volumeBoostApplied: () -> Boolean = { true }

    /** The clock the gap between two lines is measured on; the tests move it. */
    var clock: () -> Long = { SystemClock.uptimeMillis() }

    private var onShapeReset: (() -> Unit)? = null
    private var shapeChipText: String? = null
    private var shapeFlash = false
    private val endShapeFlash = Runnable {
        shapeFlash = false
        renderShapeChip()
    }

    /**
     * "Stretched. Tap to reset" (T5): up while a shape that bends the picture is in force and the row
     * is up, and for a few seconds after it is chosen. At the top left, under the title: the offer
     * stands in the middle there, the play disc below it, so nothing meets.
     */
    private val shapeChip = pill().apply {
        layoutParams = FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.START)
            .apply { topMargin = dp(SHAPE_CHIP_TOP_DP); marginStart = dp(16f) }
        minHeight = dp(48f)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 2
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        isClickable = true
        setOnClickListener { onShapeReset?.invoke() }
    }
    private val level = LevelPill(context)
    private val scrub = ScrubCard(context)
    private val offer = OfferPill(context)
    /**
     * The play disc's spinner while the row is down: the same glass disc (bg_glass_disc at rest) at
     * the same size and place, with the same ring inside it ([fitSpinner]), so the row going or
     * coming moves nothing.
     */
    private val spinner = ProgressBar(context).apply {
        isIndeterminate = true
        indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(context, R.color.player_glass_fill))
            setStroke(dp(1f), ContextCompat.getColor(context, R.color.player_glass_edge))
        }
    }

    init {
        val at = insertBelow?.let { root.indexOfChild(it) }?.takeIf { it >= 0 } ?: root.childCount
        // Inserted in reverse so they land in this order, bottom to top.
        listOf(spinner, scrub, level, hold, zoomChip, shapeChip, volumeWarning, note, offer, ripple).forEach { view ->
            if (view.layoutParams == null) {
                view.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            view.visibility = View.GONE
            root.addView(view, at)
        }
        level.layoutParams = FrameLayout.LayoutParams(dp(GAUGE_WIDTH_DP), dp(196f), Gravity.CENTER_VERTICAL)
        scrub.layoutParams = FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER)
        spinner.layoutParams = FrameLayout.LayoutParams(0, 0, Gravity.CENTER)
        fitSpinner()
    }

    /**
     * The play disc's figures for the screen as it is now (player_play_size, its ring
     * player_play_spinner, per form factor and turn): read again each time the spinner shows,
     * since a turn keeps these views. The ring is drawn inside the padding, where the disc's own
     * spinner stands centred in the disc.
     */
    private fun fitSpinner() {
        val res = spinner.resources
        val side = res.getDimensionPixelSize(R.dimen.player_play_size)
        val ring = res.getDimensionPixelSize(R.dimen.player_play_spinner).coerceAtMost(side)
        val start = (side - ring) / 2
        val end = side - ring - start
        spinner.setPadding(start, start, end, end)
        val lp = spinner.layoutParams
        if (lp.width != side || lp.height != side) {
            lp.width = side
            lp.height = side
            spinner.layoutParams = lp
        }
    }

    // ---- waiting -----------------------------------------------------------------------------

    private var waiting = false
    private var controlsUp = false
    private val showSpinner = Runnable {
        fitSpinner()
        spinner.visibility = View.VISIBLE
    }
    private val hideSpinner = Runnable { spinner.visibility = View.GONE }

    /** A stall mid-play. Shown a beat late, so the brief wait after each jump does not flicker. */
    fun buffering(on: Boolean) {
        waiting = on
        renderSpinner()
    }

    /**
     * While the row is up its play disc spins instead, in the same spot. The two hand over without
     * a gap: the row going, this one shows at once where the disc was; the row coming, this one
     * stays over the disc until the row has faded in.
     */
    fun controlsShown(up: Boolean) {
        controlsUp = up
        renderSpinner(handOver = true)
        renderShapeChip()
    }

    private fun renderSpinner(handOver: Boolean = false) {
        spinner.removeCallbacks(showSpinner)
        spinner.removeCallbacks(hideSpinner)
        val shown = spinner.visibility == View.VISIBLE
        when {
            !waiting -> spinner.visibility = View.GONE
            controlsUp -> if (handOver && shown) spinner.postDelayed(hideSpinner, Motion.length(Motion.Role.Part, spinner.shownMotion(), entering = true).toLong()) else spinner.visibility = View.GONE
            shown -> Unit
            // The disc was spinning here a moment ago: no beat of nothing between the two.
            handOver -> showSpinner.run()
            else -> spinner.postDelayed(showSpinner, SPINNER_DELAY_MS)
        }
    }

    // ---- text ---------------------------------------------------------------------------------

    private val hideNote = Runnable {
        note.moveTo(Motion.Role.Small, entering = false).alpha(0f).withEndAction { note.visibility = View.GONE }.start()
    }

    /**
     * A short label for something that just changed ("Fit", "1.5x", "Marked as watched"), or on a
     * television the remote's jump figure. [side] is where the finger or key was, so the figure
     * reads as an answer to it: [PlayerGestures.SIDE_LEFT], [PlayerGestures.SIDE_RIGHT] or the middle.
     * It stays [holdMs], which a first-run hint stretches so there is time to read it.
     */
    fun message(text: String, side: Int = PlayerGestures.SIDE_CENTRE, holdMs: Long = NOTE_MS, tint: Int? = null) {
        note.text = text
        // [tint]: the volume boost's yellow while the sound is lifted over 100 per cent; every other note is plain.
        note.setTextColor(tint ?: ContextCompat.getColor(context, R.color.text_primary))
        (note.layoutParams as FrameLayout.LayoutParams).let { params ->
            val gravity = Gravity.CENTER_VERTICAL or when (side) {
                PlayerGestures.SIDE_LEFT -> Gravity.START
                PlayerGestures.SIDE_RIGHT -> Gravity.END
                else -> Gravity.CENTER_HORIZONTAL
            }
            val margin = dp(SIDE_MARGIN_DP)
            if (params.gravity != gravity || params.marginStart != margin) {
                params.gravity = gravity
                params.marginStart = margin
                params.marginEnd = margin
                note.layoutParams = params
            }
        }
        // Standing on the middle it drew over the play disc and its glyph (T5): the answer to a press
        // on the row sits above the transport instead, and a side figure stays beside the finger.
        note.translationY = if (side == PlayerGestures.SIDE_CENTRE) -dp(NoteLift.dp(root.height / density)).toFloat() else 0f
        note.removeCallbacks(hideNote)
        note.animate().cancel()
        note.alpha = 1f
        note.visibility = View.VISIBLE
        note.postDelayed(hideNote, holdMs)
    }

    /** Puts the text pill away now, fading as it would by itself: a long note the viewer is done with. */
    fun dismissMessage() {
        if (note.visibility != View.VISIBLE) return
        note.removeCallbacks(hideNote)
        hideNote.run()
    }

    // ---- an offer -----------------------------------------------------------------------------

    /**
     * A line with one button, low in the picture and gone by itself after a few seconds: the way to
     * undo something the player did on its own, such as resuming where the viewer left off, with
     * "Start over" one tap away instead of a menu line.
     */
    fun offer(text: String, action: String, holdMs: Long = OFFER_MS, tick: Boolean = false, focus: Boolean = false, onAction: () -> Unit) =
        offer.show(text, action, holdMs, tick, focus, onAction)

    /** Whether an offer is on screen now: on a television OK is then its button ([takeOffer]). */
    val offerUp: Boolean get() = offer.visibility == View.VISIBLE && offer.pending != null

    /** [offerUp] for OK: not in the offer's first second, when the press was meant for the video. */
    val offerTakesOk: Boolean get() = offerUp && offer.age() >= OFFER_OK_AFTER_MS

    /** Presses the offer's button, as OK on a remote does while it is up; false when none is. */
    fun takeOffer(): Boolean = offer.press()

    /** Puts the offer away without its action: Back on a remote. */
    fun dismissOffer() = offer.dismiss()

    /** Puts away the offer that says [text], leaving any other that has taken its place. */
    fun dismissOffer(text: String) {
        if (offer.says(text)) offer.dismiss()
    }

    // ---- double tap --------------------------------------------------------------------------

    /**
     * One more step in a run of double taps. [totalSeconds] is the run's whole distance so far, so
     * the label counts up 10, 20, 30 as the taps keep coming.
     */
    fun seekStep(zone: TapZone, totalSeconds: Long, x: Float, y: Float) {
        haptic(confirm = false)
        ripple.step(zone, totalSeconds, x, y)
    }

    /**
     * A key's jump, from a remote or a keyboard: the double tap's half-moon, chevrons and running
     * total on the side the jump went, as if the tap had landed in the middle of that side. A held
     * key's [pace] (how many plain steps this one was, to one decimal) shows after the
     * total as the glyph and figure, so the viewer sees the scan speed up.
     */
    fun jump(zone: TapZone, totalSeconds: Long, pace: Float = 1f) {
        val sideCentre = root.width * TapZone.SIDE_FRACTION / 2f
        val x = if (zone == TapZone.Left) sideCentre else root.width - sideCentre
        ripple.step(zone, totalSeconds, x, root.height / 2f, pace)
    }

    // ---- hold --------------------------------------------------------------------------------

    /**
     * The speed rail at the right of the picture (HX105), fastest at the top: up while a finger is
     * held on the phone's picture, the step it plays at lit and the others dim. Never on a
     * television, whose held key has no finger to slide.
     */
    private val rail = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = ContextCompat.getDrawable(context, R.drawable.bg_player_chip)
        setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        HoldRail.SPEEDS.asReversed().forEach { speed ->
            addView(
                TextView(context).apply {
                    text = TouchPrefs.holdLabel(speed)
                    gravity = Gravity.CENTER
                    minWidth = dp(52f)
                    minHeight = dp(40f)
                    textSize = 15f
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                },
            )
        }
        layoutParams = FrameLayout.LayoutParams(wrap, wrap, Gravity.RIGHT or Gravity.CENTER_VERTICAL)
            .apply { rightMargin = dp(SIDE_MARGIN_DP) }
        visibility = View.GONE
    }

    init {
        root.addView(rail, root.indexOfChild(hold) + 1)
    }

    /** [speed] lit on the rail, the other steps dim. */
    private fun renderRail(speed: Float) {
        HoldRail.SPEEDS.asReversed().forEachIndexed { at, step ->
            val label = rail.getChildAt(at) as TextView
            val lit = step == speed
            label.alpha = if (lit) 1f else RAIL_DIM
            label.typeface = if (lit) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    /** A held finger plays fast at [speed]; [withRail] (the phone's finger) puts up the rail it can slide along. */
    fun holdStarted(speed: Float, withRail: Boolean = false) {
        root.haptic(com.tmplayer.ui.components.Haptic.GestureStart, hapticsEnabled)
        hold.text = "${TouchPrefs.holdLabel(speed)}   ▶▶"
        hold.animate().cancel()
        hold.alpha = 1f
        hold.visibility = View.VISIBLE
        if (withRail) {
            renderRail(speed)
            rail.visibility = View.VISIBLE
        }
    }

    /** The held finger slid to another step of the rail: a light tick, and the new speed lit. */
    fun holdSpeed(speed: Float) {
        root.haptic(com.tmplayer.ui.components.Haptic.Tick, hapticsEnabled)
        hold.text = "${TouchPrefs.holdLabel(speed)}   ▶▶"
        renderRail(speed)
    }

    /** Gone at once, with the speed: a pill fading out after the lift read as the hold lingering. */
    fun holdEnded() {
        rail.visibility = View.GONE
        if (hold.visibility != View.VISIBLE) return
        root.haptic(com.tmplayer.ui.components.Haptic.GestureEnd, hapticsEnabled)
        hold.animate().cancel()
        hold.visibility = View.GONE
    }

    // ---- zoom --------------------------------------------------------------------------------

    private val hideZoom = Runnable {
        zoomChip.moveTo(Motion.Role.Small, entering = false).alpha(0f).withEndAction { zoomChip.visibility = View.GONE }.start()
    }

    /**
     * The zoom's figure, [text]. Held up while [live] (fingers still on the picture), then gone a
     * moment after; [onReset] is what a tap on it does.
     */
    fun zoom(text: String, live: Boolean, onReset: () -> Unit) {
        onZoomReset = onReset
        if (zoomChip.text != text) zoomChip.text = text
        zoomChip.removeCallbacks(hideZoom)
        zoomChip.animate().cancel()
        zoomChip.alpha = 1f
        zoomChip.visibility = View.VISIBLE
        if (!live) zoomChip.postDelayed(hideZoom, ZOOM_MS)
    }

    /** The zoom's figure away at once: picture in picture, the lock, a new shape. */
    fun zoomGone() {
        zoomChip.removeCallbacks(hideZoom)
        zoomChip.animate().cancel()
        zoomChip.visibility = View.GONE
    }

    /** Whether a touch at these window coordinates lands on the zoom's figure, which takes it. */
    fun isOnZoomChip(rawX: Float, rawY: Float): Boolean {
        if (zoomChip.visibility != View.VISIBLE || zoomChip.alpha < 0.5f) return false
        val at = IntArray(2)
        zoomChip.getLocationInWindow(at)
        return rawX >= at[0] && rawX < at[0] + zoomChip.width && rawY >= at[1] && rawY < at[1] + zoomChip.height
    }

    /**
     * The chip for a shape that bends the picture: [text] is what it says (null: the shape is
     * Original or Fill, no chip); [onReset] puts the picture back. Shown for a few seconds as the
     * shape is chosen, then only while the row is up.
     */
    fun shapeDistorted(text: String?, onReset: () -> Unit) {
        onShapeReset = onReset
        val changed = text != shapeChipText
        shapeChipText = text
        shapeChip.removeCallbacks(endShapeFlash)
        shapeFlash = text != null && changed
        if (shapeFlash) shapeChip.postDelayed(endShapeFlash, SHAPE_FLASH_MS)
        renderShapeChip()
    }

    private fun renderShapeChip() {
        val text = shapeChipText
        val show = ShapeChip.visible(text != null, controlsUp, shapeFlash)
        if (text != null && shapeChip.text.toString() != text) shapeChip.text = text
        if (show) {
            shapeChip.animate().cancel()
            shapeChip.alpha = 1f
            shapeChip.visibility = View.VISIBLE
        } else if (shapeChip.visibility == View.VISIBLE) {
            shapeChip.visibility = View.GONE
        }
    }

    /** Whether the shape chip is on screen now. */
    val shapeChipShown: Boolean get() = shapeChip.visibility == View.VISIBLE

    /** Whether a touch at these window coordinates lands on the shape chip, which takes it. */
    fun isOnShapeChip(rawX: Float, rawY: Float): Boolean {
        if (shapeChip.visibility != View.VISIBLE) return false
        val at = IntArray(2)
        shapeChip.getLocationInWindow(at)
        return rawX >= at[0] && rawX < at[0] + shapeChip.width && rawY >= at[1] && rawY < at[1] + shapeChip.height
    }

    // ---- brightness and volume ---------------------------------------------------------------

    /** What a tap on the brightness pill does: back to the system's own level (WP-27). */
    var onBrightnessReset: (() -> Unit)? = null

    /** True while the pill on screen is the brightness one. */
    private var levelIsBrightness = false

    init {
        level.setOnClickListener { if (levelIsBrightness) onBrightnessReset?.invoke() }
    }

    /** Whether a touch at these window coordinates lands on the brightness pill, which takes it. */
    fun isOnBrightnessPill(rawX: Float, rawY: Float): Boolean {
        if (!levelIsBrightness || level.visibility != View.VISIBLE || level.alpha < 0.5f) return false
        val at = IntArray(2)
        level.getLocationInWindow(at)
        return rawX >= at[0] && rawX < at[0] + level.width && rawY >= at[1] && rawY < at[1] + level.height
    }

    /** [fraction] 0 to 1; the pill sits on [left]'s side, the side the finger is dragging. */
    fun level(left: Boolean, fraction: Float, brightness: Boolean) {
        levelIsBrightness = brightness
        (level.layoutParams as FrameLayout.LayoutParams).let { params ->
            val gravity = Gravity.CENTER_VERTICAL or if (left) Gravity.START else Gravity.END
            if (params.gravity != gravity) {
                params.gravity = gravity
                params.marginStart = dp(SIDE_MARGIN_DP)
                params.marginEnd = dp(SIDE_MARGIN_DP)
                level.layoutParams = params
            }
        }
        level.show(fraction, brightness)
        if (!brightness) volumeLevelChanged(fraction)
    }

    /** A volume drag begins at [level] (0 to 2): where it starts is not a crossing of 100. */
    fun volumeLevelStart(level: Float) {
        warningBuzzed = false
        warningRule.sync(VolumeWarning.percentOfLevel(level).toFloat())
    }

    /** The warning line's own tick played during this drag: the boost's entry does not buzz on top of it. */
    private var warningBuzzed = false

    /**
     * A brightness or volume drag reached a stop (MI4): one light tick, the same on a phone and a
     * tablet, nothing on a television, nothing with "Vibrate on tap" off. The boost's entry is the
     * warning line's tick where that played, and its own tick where the warning is off or resting.
     */
    fun levelEdge(edge: LevelEdge) {
        if (edge == LevelEdge.BoostEntry && warningBuzzed) return
        root.haptic(Haptic.Tick, hapticsEnabled)
    }

    /**
     * The volume is at [level] (0 to 2; 1.5 is 150 per cent), by a drag, a key or the Volume boost
     * switch: shows the warning line when it first passes 100 per cent ([VolumeWarningRule]), with
     * a haptic tick on a phone. Garbage clamps; with the setting off nothing shows but the level is followed.
     */
    fun volumeLevelChanged(level: Float, side: Int = PlayerGestures.SIDE_RIGHT) {
        val percent = if (level.isNaN()) 0f else level * 100f
        val decision = warningRule.observe(percent, clock(), volumeWarningEnabled, volumeBoostApplied(), volumeWarningFirstTime())
        if (!decision.show) return
        showVolumeWarning(L.playerVolumeBoostWarning, decision.holdMs, side)
        if (VolumeWarning.hapticAllowed(!com.tmplayer.data.FormFactor.isTv(context), volumeWarningEnabled, hapticsEnabled)) {
            root.haptic(Haptic.Tick, hapticsEnabled)
            warningBuzzed = true
        }
        onVolumeWarningShown()
    }

    /**
     * The menu's Volume boost was switched: [line] says so in the chip, in the boost's yellow while
     * the sound is lifted over 100 per cent ([level], 0 to 2, above 1 where the boost acts:
     * [volumeBoostApplied]), and passing 100 brings the warning line, at the start edge. The menu
     * stays open at the end edge while its switch is pressed, and on a television it stood over the
     * line, so turning the boost on said nothing (Mi TV, 2026-12-07). Where the boost does nothing
     * ([line] is then "Not applied") the chip is plain and no warning comes.
     */
    fun boostSwitched(line: String, level: Float) {
        val lifted = volumeBoostApplied() && VolumeWarning.isAbove(VolumeWarning.percentOfLevel(level))
        message(line, tint = if (lifted) WARNING_YELLOW else null)
        volumeLevelChanged(level, PlayerGestures.SIDE_LEFT)
    }

    private fun showVolumeWarning(text: String, holdMs: Long, side: Int = PlayerGestures.SIDE_RIGHT) {
        volumeWarning.text = text
        (volumeWarning.layoutParams as FrameLayout.LayoutParams).let { params ->
            // Next to the gauge: its margin, its 36 dp and a gap, so the line never covers the bar. Without a gauge
            // up (a television has none, nor does the Volume boost switch) the line stands at the edge's margin.
            val gaugeUp = level.visibility == View.VISIBLE && !levelIsBrightness
            val inboard = dp(SIDE_MARGIN_DP + if (gaugeUp) GAUGE_WIDTH_DP + 8f else 0f)
            val room = (root.width - inboard - dp(16f)).coerceAtLeast(dp(160f))
            volumeWarning.maxWidth = minOf(dp(WARNING_MAX_DP), room)
            if (side == PlayerGestures.SIDE_LEFT) {
                // The start edge, clear of the menu that stands at the end while its switch is pressed.
                params.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                params.marginStart = dp(SIDE_MARGIN_DP)
                params.marginEnd = dp(16f)
            } else {
                params.gravity = Gravity.CENTER_VERTICAL or Gravity.END
                params.marginEnd = inboard
                params.marginStart = dp(16f)
            }
            volumeWarning.layoutParams = params
        }
        volumeWarning.removeCallbacks(hideVolumeWarning)
        volumeWarning.animate().cancel()
        volumeWarning.alpha = 1f
        volumeWarning.visibility = View.VISIBLE
        volumeWarning.postDelayed(hideVolumeWarning, holdMs)
    }

    // ---- sideways scrub ----------------------------------------------------------------------

    /** A sideways swipe is travelling: its first step is felt as the drag taking hold, its end as the finger letting go. */
    private var swipeScrubbing = false

    fun scrub(deltaMs: Long, targetMs: Long, durationMs: Long, rate: Float = 1f) {
        if (!swipeScrubbing) {
            swipeScrubbing = true
            root.haptic(Haptic.GestureStart, hapticsEnabled)
        }
        scrub.show(deltaMs, targetMs, durationMs, rate)
    }

    fun scrubEnded() {
        if (swipeScrubbing) {
            swipeScrubbing = false
            root.haptic(Haptic.GestureEnd, hapticsEnabled)
        }
        scrub.hideSoon()
    }

    /** Drops everything at once, for picture in picture and the lock. */
    fun clear() {
        swipeScrubbing = false
        waiting = false
        spinner.removeCallbacks(showSpinner)
        spinner.removeCallbacks(hideSpinner)
        note.removeCallbacks(hideNote)
        zoomChip.removeCallbacks(hideZoom)
        volumeWarning.removeCallbacks(hideVolumeWarning)
        offer.dismiss()
        listOf(ripple, hold, rail, zoomChip, note, volumeWarning, level, scrub, spinner).forEach {
            it.animate().cancel()
            it.visibility = View.GONE
        }
        ripple.stop()
    }

    /** Through the app's one mapping ([com.tmplayer.ui.components.Haptics]), with its TV and no-vibrator gates. */
    private fun haptic(confirm: Boolean) {
        root.haptic(if (confirm) com.tmplayer.ui.components.Haptic.Confirm else com.tmplayer.ui.components.Haptic.Tick, hapticsEnabled)
    }

    private fun pill(): TextView = TextView(context).apply {
        background = ContextCompat.getDrawable(context, R.drawable.bg_player_chip)
        setPadding(dp(20f), dp(10f), dp(20f), dp(10f))
        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
    }

    // =========================================================================================

    /**
     * YouTube's double tap answer, re-implemented: a pale half-moon over that third of the
     * picture, Hugeicons Forward02 (stroke rounded, mirrored going back) with its two triangles
     * lighting in turn, and the run's total ("10s"). No backing plate and no shadow under the
     * glyph (user, 2026-12-12); the figure keeps a soft text shadow so it reads on a bright frame. The side is the time's direction (left is back), so a
     * right to left layout does not mirror it.
     */
    private inner class SeekRipple(context: Context) : View(context) {
        private val moon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38FFFFFF }

        /** Television glyphs are drawn larger, for the viewing distance. */
        private val scale = if (com.tmplayer.data.FormFactor.isTv(context)) TV_SCALE else 1f
        private val glyphHeight = GLYPH_DP * density * scale
        private val chevron = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = FORWARD_STROKE
        }

        /** Forward02's two triangles in its 24 unit box: the left (first in time) and the right. */
        private val triangles = arrayOf(
            androidx.core.graphics.PathParser.createPathFromPathData(FORWARD_LEFT),
            androidx.core.graphics.PathParser.createPathFromPathData(FORWARD_RIGHT),
        )
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 16f * density * scale
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(SHADOW_DP * density * scale, 0f, SHADOW_DY_DP * density * scale, SHADOW_COLOUR)
        }

        private val oval = RectF()

        private var zone = TapZone.Right
        private var seconds = 0L
        private var pace = 1f
        private var ticker: ValueAnimator? = null
        private val hide = Runnable {
            moveTo(Motion.Role.Small, entering = false).alpha(0f).withEndAction {
                visibility = GONE
                stop()
            }.start()
        }

        fun step(side: TapZone, totalSeconds: Long, x: Float, y: Float, pace: Float = 1f) {
            zone = side
            seconds = totalSeconds
            this.pace = pace
            removeCallbacks(hide)
            animate().cancel()
            alpha = 1f
            visibility = VISIBLE
            contentDescription = L.playerSeekSeconds(totalSeconds)
            if (ticker == null && !Motion.reduced && systemAnimatorsEnabled(context)) {
                ticker = ValueAnimator.ofFloat(0f, 1f).linear().apply {
                    duration = CHEVRON_CYCLE_MS
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { invalidate() }
                    start()
                }
            }
            postDelayed(hide, SeekCounter.WINDOW_MS)
            invalidate()
        }

        fun stop() {
            ticker?.cancel()
            ticker = null
            removeCallbacks(hide)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val left = zone == TapZone.Left
            val side = w * TapZone.SIDE_FRACTION
            val save = canvas.save()
            // The half-moon: an oval much taller than the screen, so only its gentle inner curve
            // shows, the edge of the frame cutting off the rest.
            if (left) {
                oval.set(-side * 0.7f, -h * 0.3f, side, h * 1.3f)
                canvas.clipRect(0f, 0f, side, h)
            } else {
                oval.set(w - side, -h * 0.3f, w + side * 0.7f, h * 1.3f)
                canvas.clipRect(w - side, 0f, w, h)
            }
            canvas.drawOval(oval, moon)
            canvas.clipPath(Path().apply { addOval(oval, Path.Direction.CW) })

            canvas.restoreToCount(save)

            // Forward02, each triangle lit in turn (left to right going forward; mirrored going back).
            val cx = if (left) side * 0.5f else w - side * 0.5f
            val cy = h / 2f - 14f * density * scale
            val moving = !Motion.reduced && systemAnimatorsEnabled(context)
            val phase = if (moving) ticker?.animatedValue as? Float ?: 0f else 0f
            val text = seekLabel(seconds, pace, left)
            // Forward02's triangles fill the middle half of its box's height.
            val baseline = cy + glyphHeight / 4f + 8f * density * scale + label.textSize
            val unit = glyphHeight / FORWARD_VIEWPORT
            val glyph = canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(if (left) -unit else unit, unit)
            canvas.translate(-FORWARD_VIEWPORT / 2f, -FORWARD_VIEWPORT / 2f)
            for (order in 0 until 2) {
                val lit = if (moving) ((phase * 2f) - order).let { if (it in 0f..1f) 1f - it else 0f } else 1f
                chevron.alpha = (0x80 + 0x7F * lit).roundToInt().coerceIn(0, 255)
                canvas.drawPath(triangles[order], chevron)
            }
            canvas.restoreToCount(glyph)
            canvas.drawText(text, cx, baseline, label)
        }
    }

    /** A slim vertical gauge: percentage on top, the fill, the icon at the foot. */
    private inner class LevelPill(context: Context) : View(context) {
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC101014.toInt() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = playerSp(com.tmplayer.data.FormFactor.isTv(context), 12f) * density
            typeface = Typeface.DEFAULT_BOLD
        }
        private val rect = RectF()
        private var fraction = 0f
        private var brightness = true
        private val hide = Runnable {
            moveTo(Motion.Role.Small, entering = false).alpha(0f).withEndAction { visibility = GONE }.start()
        }

        /** The part of the level over 100 per cent: yellow, so a lift above the device's maximum is not read as plain volume. */
        private val boostFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BOOST_COLOUR }

        /** 0 is the plain white figure and icon, 1 the yellow one; moves over [VolumeWarning.CROSSFADE_MS] as the level passes 100. */
        private var yellowMix = 0f
        private var mixAnimator: ValueAnimator? = null

        /** The figure's and the icon's colour now: the white and the yellow, [yellowMix] of the way. */
        val inkColour: Int get() = android.animation.ArgbEvaluator().evaluate(yellowMix, Color.WHITE, BOOST_COLOUR) as Int

        private fun mixTo(target: Float, animate: Boolean) {
            mixAnimator?.cancel()
            if (!animate || !fullMotion() || yellowMix == target) {
                yellowMix = target
                return
            }
            mixAnimator = ValueAnimator.ofFloat(yellowMix, target).on(this, Motion.Role.Fade).apply {
                addUpdateListener { yellowMix = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        fun show(value: Float, isBrightness: Boolean) {
            // Volume goes on to 2 (200 per cent) once the boost is in play; brightness ends at 1.
            fraction = if (value.isNaN()) 0f else value.coerceIn(0f, if (isBrightness) 1f else 2f)
            brightness = isBrightness
            // Yellow exactly above 100 (101 and up), crossfaded; a gauge that was away comes up in its colour.
            mixTo(if (!isBrightness && VolumeWarning.isAbove(VolumeWarning.percentOfLevel(fraction))) 1f else 0f, animate = visibility == VISIBLE && alpha > 0.5f)
            contentDescription = if (isBrightness) null else L.playerVolumePercent(Translator.messages.formatter.scalePercent((fraction * 100).roundToInt()))
            removeCallbacks(hide)
            animate().cancel()
            alpha = 1f
            visibility = VISIBLE
            postDelayed(hide, LINGER_MS)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, w / 2, w / 2, back)
            val top = 30f * density
            val bottom = h - 34f * density
            val barHalf = 3f * density
            rect.set(w / 2 - barHalf, top, w / 2 + barHalf, bottom)
            canvas.drawRoundRect(rect, barHalf, barHalf, track)
            rect.top = bottom - (bottom - top) * fraction.coerceAtMost(1f)
            canvas.drawRoundRect(rect, barHalf, barHalf, fill)
            val boosted = VolumeWarning.isAbove(VolumeWarning.percentOfLevel(fraction)) && fraction > 1f
            if (boosted) {
                // The boost over 100 per cent rises inside the full bar, wide as the bar, in amber.
                rect.top = bottom - (bottom - top) * (fraction - 1f)
                canvas.drawRoundRect(rect, barHalf, barHalf, boostFill)
            }
            text.color = inkColour
            canvas.drawText(Translator.messages.formatter.number((fraction * 100).roundToInt()), w / 2, 20f * density, text)
            val iconRes = when {
                brightness -> R.drawable.ic_brightness
                fraction <= 0f -> R.drawable.ic_volume_off
                else -> R.drawable.ic_volume
            }
            ContextCompat.getDrawable(context, iconRes)?.let { icon ->
                val s = (18f * density).roundToInt()
                val left = ((w - s) / 2).roundToInt()
                val iconTop = (h - 8f * density - s).roundToInt()
                icon.setBounds(left, iconTop, left + s, iconTop + s)
                icon.setTint(inkColour)
                icon.draw(canvas)
            }
        }
    }

    /** Where a sideways drag would land: the jump, then target over total, then a bar. */
    private inner class ScrubCard(context: Context) : LinearLayout(context) {
        private val delta = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        private val target = TextView(context).apply {
            setTextColor(0xE6FFFFFF.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
        }
        private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.accent),
            )
        }
        /** How to scrub finer, or the slower rate the finger is at ([FineScrub]). */
        private val rateLine = TextView(context).apply {
            setTextColor(0xB3FFFFFF.toInt())
            textSize = playerSp(com.tmplayer.data.FormFactor.isTv(context), 12f)
            gravity = Gravity.CENTER
        }
        private var shownRate = 1f
        private val hide = Runnable {
            moveTo(Motion.Role.Small, entering = false).alpha(0f).withEndAction { visibility = GONE }.start()
        }

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_player_chip)
            setPadding(dp(24f), dp(14f), dp(24f), dp(16f))
            addView(delta)
            addView(target)
            addView(bar, LayoutParams(dp(180f), dp(8f)).apply { topMargin = dp(10f) })
            addView(rateLine, LayoutParams(wrap, wrap).apply { topMargin = dp(8f) })
        }

        fun show(deltaMs: Long, targetMs: Long, durationMs: Long, rate: Float) {
            val slowed = FineScrub.hint(rate)
            rateLine.text = slowed ?: L.playerScrubFiner
            rateLine.setTextColor(if (slowed != null) ContextCompat.getColor(context, R.color.accent) else 0xB3FFFFFF.toInt())
            if (rate != shownRate) {
                shownRate = rate
                // A small pop as the rate changes, so the slowing is felt in the eye as well.
                if (rateLine.fullMotion()) {
                    rateLine.scaleX = 1.15f
                    rateLine.scaleY = 1.15f
                    rateLine.moveTo(Motion.Role.Small, entering = true).scaleX(1f).scaleY(1f).start()
                }
                haptic(confirm = false)
            }
            val sign = if (deltaMs >= 0) "+" else "-"
            delta.text = sign + Translator.messages.formatter.clock(kotlin.math.abs(deltaMs))
            target.text = "${Translator.messages.formatter.clock(targetMs)} / ${Translator.messages.formatter.clock(durationMs)}"
            bar.progress = if (durationMs > 0) (targetMs * 1000 / durationMs).toInt() else 0
            removeCallbacks(hide)
            animate().cancel()
            alpha = 1f
            visibility = VISIBLE
        }

        fun hideSoon() {
            shownRate = 1f
            removeCallbacks(hide)
            postDelayed(hide, SCRUB_LINGER_MS)
        }
    }

    /** The text and its one button, in the same chip as the other pills. */
    private inner class OfferPill(context: Context) : LinearLayout(context) {
        /** A tick before the text, for an offer that answers something done ("Frame saved"). */
        private val tickView = android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_tick)
            visibility = GONE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val label = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 15f
        }
        private val button = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.accent))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(48f)
            minWidth = dp(48f)
            setPadding(dp(8f), 0, dp(4f), 0)
            isClickable = true
            isFocusable = true
        }
        private var shownAtMs = 0L

        /** How long the offer up now stays, the reader's own time where one is on. */
        private var waitMs = 0L

        // Not taken away from under a screen reader that stands on the button: looked at again later.
        private val hide: Runnable = object : Runnable {
            override fun run() {
                if (button.isAccessibilityFocused) postDelayed(this, waitMs) else dismiss()
            }
        }

        /** The action of the offer up now, null once it went. */
        var pending: (() -> Unit)? = null
            private set

        /** What held the focus before a focused offer took it, given back when the offer goes. */
        private var focusBefore: View? = null

        fun says(text: String): Boolean = label.text.toString() == text

        fun age(): Long = SystemClock.uptimeMillis() - shownAtMs

        // The focus waits with OK: a focused button would take the press the activity lets through.
        private val takeFocus = Runnable { button.requestFocus() }

        fun press(): Boolean {
            val action = pending ?: return false
            dismiss()
            action()
            return true
        }

        init {
            val early = EarlyTouchGate { shownAtMs }
            button.setOnTouchListener { _, event -> early.swallows(event) }
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_player_chip)
            setPadding(dp(20f), dp(2f), dp(12f), dp(2f))
            addView(tickView, LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(10f) })
            addView(label, LayoutParams(wrap, wrap).apply { marginEnd = dp(8f) })
            addView(button, LayoutParams(wrap, wrap))
            // A phone puts it under the top bar (T5): low in the picture it stood over the transport buttons
            // and the bar while the row was up. A television keeps the foot, where its focused button is.
            layoutParams = if (com.tmplayer.data.FormFactor.isTv(context)) {
                FrameLayout.LayoutParams(wrap, wrap, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                    .apply { bottomMargin = dp(OFFER_BOTTOM_DP) }
            } else {
                FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                    .apply { topMargin = dp(OFFER_TOP_DP) }
            }
            // The pill takes its own touches; the picture's gestures never see them.
            isClickable = true
        }

        fun show(text: String, action: String, holdMs: Long, tick: Boolean, focus: Boolean, onAction: () -> Unit) {
            if (visibility != VISIBLE || pending == null || !says(text)) shownAtMs = SystemClock.uptimeMillis()
            label.text = text
            tickView.visibility = if (tick) VISIBLE else GONE
            tickView.animate().cancel()
            // The tick grows into place; with less motion asked for it is just there.
            val moving = root.fullMotion()
            if (tick && moving) {
                tickView.scaleX = Motion.SmallFrom
                tickView.scaleY = Motion.SmallFrom
                tickView.moveTo(Motion.Role.Small, entering = true).scaleX(1f).scaleY(1f).start()
            } else {
                tickView.scaleX = 1f
                tickView.scaleY = 1f
            }
            // A few lines of hint must wrap beside the button rather than push it off a narrow screen.
            label.maxWidth = (resources.displayMetrics.widthPixels - dp(OFFER_SIDE_ROOM_DP)).coerceAtLeast(dp(160f))
            button.text = action
            pending = onAction
            button.setOnClickListener { press() }
            removeCallbacks(hide)
            removeCallbacks(takeFocus)
            animate().cancel()
            alpha = 1f
            visibility = VISIBLE
            // TalkBack and Switch Access ask for longer than the clock a sighted viewer gets.
            val reader = context.getSystemService(AccessibilityManager::class.java)?.takeIf { it.isEnabled }
            waitMs = reader?.recommendedControlsTimeout(holdMs) ?: holdMs
            postDelayed(hide, waitMs)
            // A remote reaches the button after its first second: it takes the focus, drawn as a ring,
            // and gives it back to whatever had it when the offer goes.
            if (focus) {
                focusBefore = root.findFocus()
                // The television's focused look: the white pill with near-black text, as the time readout has it.
                button.background = ContextCompat.getDrawable(context, R.drawable.bg_tv_focus_pill)
                button.setTextColor(
                    android.content.res.ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                        intArrayOf(
                            // The glyphs' own focused dark, from their colour list.
                            ContextCompat.getColorStateList(context, R.color.player_control_icon)
                                ?.getColorForState(intArrayOf(android.R.attr.state_focused), FOCUSED_TEXT)
                                ?: FOCUSED_TEXT,
                            ContextCompat.getColor(context, R.color.accent),
                        ),
                    ),
                )
                button.setPadding(dp(16f), 0, dp(16f), 0)
                if (age() >= OFFER_OK_AFTER_MS) takeFocus.run() else postDelayed(takeFocus, OFFER_OK_AFTER_MS - age())
            }
        }

        fun dismiss() {
            removeCallbacks(hide)
            removeCallbacks(takeFocus)
            pending = null
            if (button.hasFocus()) {
                val before = focusBefore
                focusBefore = null
                if (before?.isAttachedToWindow == true) before.requestFocus() else button.clearFocus()
            }
            if (visibility != VISIBLE) return
            moveTo(Motion.Role.Small, entering = false).alpha(0f).withEndAction { visibility = GONE }.start()
        }
    }

    private companion object {

        /** Yellow for the volume above 100 per cent ([VolumeWarning.YELLOW_ARGB]): the bar's upper part, the figure and the icon. */
        const val BOOST_COLOUR = VolumeWarning.YELLOW_ARGB.toInt()
        const val WARNING_YELLOW = BOOST_COLOUR

        /** The gauge's width, and the widest the warning line grows before it wraps. */
        const val GAUGE_WIDTH_DP = 36f
        const val WARNING_MAX_DP = 280f
        const val NOTE_MS = 900L

        /** How long the zoom's figure stays after the fingers lift: long enough to reach for it. */
        const val ZOOM_MS = 1_800L
        const val OFFER_MS = 7_000L
        const val FOCUSED_TEXT = 0xFF111111.toInt()
        const val OFFER_BOTTOM_DP = 148f

        /** How long a television offer waits before OK is its button. */
        const val OFFER_OK_AFTER_MS = 1_000L

        /** Under the phone's top bar (its title block ends near 78 dp). */
        const val OFFER_TOP_DP = 88f

        /** The shape chip stands at the same height, to the left, clear of the offer in the middle. */
        const val SHAPE_CHIP_TOP_DP = 88f

        /** How long the chip stays after the shape is chosen with the row down. */
        const val SHAPE_FLASH_MS = 4_000L

        /** What the offer leaves of the screen's width for its text: the button, the padding and a margin. */
        const val OFFER_SIDE_ROOM_DP = 160f
        const val SPINNER_DELAY_MS = 400L
        const val CHEVRON_CYCLE_MS = 750L

        /** The jump glyph (Hugeicons Forward02, @hugeicons/core-free-icons 4.3.5, MIT): its box in dp, viewport, stroke and paths. */
        const val GLYPH_DP = 40f
        const val FORWARD_VIEWPORT = 24f
        const val FORWARD_STROKE = 1.75f
        const val FORWARD_LEFT = "M11.8371 12.9178C11.5547 13.6884 10.7014 14.3047 8.99482 15.5372C6.66769 17.218 5.50413 18.0583 4.5312 17.9969C3.78818 17.9499 3.09758 17.6007 2.62232 17.0315C2 16.2863 2 14.8575 2 12C2 9.14246 2 7.71369 2.62232 6.96846C3.09758 6.39933 3.78818 6.0501 4.5312 6.00315C5.50413 5.94167 6.66769 6.78203 8.99482 8.46275C10.7014 9.6953 11.5547 10.3116 11.8371 11.0822C12.0543 11.675 12.0543 12.325 11.8371 12.9178Z"
        const val FORWARD_RIGHT = "M21.8371 12.9178C21.5547 13.6884 20.7014 14.3047 18.9948 15.5372C16.6677 17.218 15.5041 18.0583 14.5312 17.9969C13.7882 17.9499 13.0976 17.6007 12.6223 17.0315C12 16.2863 12 14.8575 12 12C12 9.14246 12 7.71369 12.6223 6.96846C13.0976 6.39933 13.7882 6.0501 14.5312 6.00315C15.5041 5.94167 16.6677 6.78203 18.9948 8.46275C20.7014 9.6953 21.5547 10.3116 21.8371 11.0822C22.0543 11.675 22.0543 12.325 21.8371 12.9178Z"
        const val TV_SCALE = 1.4f
        const val SHADOW_DP = 3f
        const val SHADOW_DY_DP = 1f
        const val SHADOW_COLOUR = 0x80000000.toInt()
        const val LINGER_MS = 1_000L
        const val SCRUB_LINGER_MS = 400L
        const val SIDE_MARGIN_DP = 40f

        /** The rail's steps the finger is not on. */
        const val RAIL_DIM = 0.45f
    }
}

/**
 * The figure under a jump's chevrons: the run's total, and for a held key past its first stretch
 * the pace after it, the glyph pointing the way the jump goes and the figure as the speed menu
 * writes it ("40 seconds   ▶▶ 3x"). The timeline runs left to right in every language, so back is
 * always the left-pointing glyph.
 */
internal fun seekLabel(seconds: Long, pace: Float, back: Boolean): String {
    val total = L.playerSeekSecondsShort(seconds)
    if (pace <= 1f) return total
    val glyph = if (back) "◀◀" else "▶▶"
    return "$total   $glyph ${TouchPrefs.holdLabel(pace)}"
}

/**
 * How far above the middle of the screen the text pill stands (T5). The play disc is 72 dp (88 on a
 * tablet) and sits on the middle, so half of it, a gap and half of the pill's own height clears it;
 * a short window (a phone held sideways is about 360 dp) takes at most 30 per cent of its height,
 * so the pill never rides up under the top bar.
 */
internal object NoteLift {
    /** Half the largest disc (44), the gap (14) and half the pill (20), in dp. */
    const val CLEAR_DP = 78f

    /** The share of the window's height the lift may take. */
    const val MAX_SHARE = 0.3f

    fun dp(windowHeightDp: Float): Float =
        if (windowHeightDp <= 0f) CLEAR_DP else minOf(CLEAR_DP, windowHeightDp * MAX_SHARE)
}

/** When the "Stretched. Tap to reset" chip shows (T5). */
internal object ShapeChip {
    /** Up while the shape bends the picture and the row is up, or for a moment after the shape was chosen. */
    fun visible(distorted: Boolean, controlsUp: Boolean, justChosen: Boolean): Boolean = distorted && (controlsUp || justChosen)
}
