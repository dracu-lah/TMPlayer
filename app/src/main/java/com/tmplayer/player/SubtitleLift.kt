package com.tmplayer.player

import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.text.Cue
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion

/**
 * Where subtitles stand while the transport row is up: how far they climb, and whether they give
 * way. All in pixels, measured in the player's root with the subtitles at rest.
 *
 * On a phone they climb just far enough that their lowest line clears the seek bar, and come back
 * once it has gone ([comeDownDelay]; user, 2026-12-24: the row covered them). Only the bar and what
 * is under it count: the times above it stand at the two ends, and clearing them too put the lines up under Pause and
 * the 10 s buttons on a phone held sideways. Lines already clear of the bar
 * (a high position, a letterboxed picture held upright) do not move. A phone's never fade. Where the
 * lines as drawn then reach the centre buttons, the buttons move up by what is missing, a little at
 * most; lines that still reach them are drawn over them.
 *
 * On a television they climb just far enough that their lowest line clears the row's top line.
 * They never climb into the centre buttons: [room] is how far they can go before the lines kept
 * free under those buttons would reach them. Only when even the least climb that clears the row
 * does not fit under the buttons do the subtitles fade while the row is up, never while a track
 * picker is open (the subtitles behind it are what its look lines preview).
 *
 * A television used to fade them whenever the climb could not reach the row's full height, and
 * its row is up for the first seconds of every video and the whole of a pause, so the first lines
 * and a paused frame showed none (2026-10-22). It now climbs only as far as clearing the row
 * takes, which its picture has room for.
 *
 * The row can move after it has come up (the system bars it brings back pad it upwards), so the
 * climb is measured again each time it does ([followRow]). And the climb moves the whole view, so
 * cues placed away from the bottom are moved back down by as much ([holdTop]).
 */
internal object SubtitleLift {

    data class Place(val lift: Int, val hidden: Boolean, val centreLift: Int = 0)

    /**
     * How long a phone's lines wait before they come down from [from] to [to] (translations, up is
     * negative): the whole of the row's fade out, else they slide over the seek bar while it is
     * still there. 0 going up, on a television, and where nothing fades ([shown]).
     */
    fun comeDownDelay(tv: Boolean, from: Float, to: Float, shown: Effects): Long =
        if (tv || to <= from) 0L else Motion.length(Motion.Role.Part, shown, entering = false, tv = false).toLong()

    /**
     * The one wait of a fall, kept while the row is away: lines laid out or refitted part way
     * through the fade wait out what is left of it, not a whole fade again.
     */
    class Fall {
        private var target = 0f
        private var due: Long? = null

        /** [comeDownDelay] less what has passed at [now] since this fall to [to] was first asked. */
        fun delay(now: Long, controlsUp: Boolean, tv: Boolean, from: Float, to: Float, shown: Effects): Long {
            val whole = if (controlsUp) 0L else comeDownDelay(tv, from, to, shown)
            if (whole == 0L) {
                due = null
                return 0L
            }
            val at = due?.takeIf { target == to } ?: (now + whole)
            target = to
            due = at
            return (at - now).coerceAtLeast(0L)
        }
    }

    /**
     * [textBottom] is where the lowest line draws at rest, [rowTop] the row's top line (null
     * when none of it is showing), [room] the climb the centre buttons allow (null when they are
     * not showing), [gap] the space kept between the lines and the row. Both climb only as far as
     * clearing the row takes; [room] counts on a television alone. [linesHeight] (the lines on
     * screen, 0 with none) and [centreFoot] (the foot of the centre buttons) say how far a phone's
     * buttons move up, never past [maxCentreLift].
     */
    fun place(
        controlsUp: Boolean,
        pickerOpen: Boolean,
        textBottom: Int,
        rowTop: Int?,
        room: Int?,
        gap: Int,
        tv: Boolean,
        linesHeight: Int = 0,
        centreFoot: Int? = null,
        maxCentreLift: Int = 0,
    ): Place {
        if (!controlsUp) return Place(0, hidden = false)
        val needed = rowTop?.let { (textBottom + gap - it).coerceAtLeast(0) } ?: 0
        if (!tv) {
            val missing = if (centreFoot == null || linesHeight <= 0) 0 else centreFoot + gap - (textBottom - needed - linesHeight)
            return Place(needed, hidden = false, centreLift = missing.coerceIn(0, maxCentreLift))
        }
        if (room == null) return Place(needed, hidden = false)
        // The lift is what clearing the row takes; the room only decides whether that is too much to show.
        return Place(needed, hidden = !pickerOpen && room < needed)
    }

    /**
     * The top line of the raised row in [root], in pixels: the highest of the [cluster]'s showing
     * children, less any slide they are part way through. Null when none is showing.
     */
    fun rowTop(root: View, cluster: View): Int? {
        val group = cluster as? ViewGroup ?: return null
        if (cluster.visibility != View.VISIBLE) return null
        val origin = IntArray(2)
        val at = IntArray(2)
        root.getLocationInWindow(origin)
        var top: Int? = null
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE || child.height == 0) continue
            child.getLocationInWindow(at)
            val y = at[1] - origin[1] - child.translationY.toInt() - cluster.translationY.toInt()
            top = minOf(top ?: y, y)
        }
        return top
    }

    /**
     * The top of the seek bar as drawn, in [root]: its touch box is far taller than the bar, so
     * this is the middle less the thumb's [reach]. Null when the bar is not showing.
     */
    fun barTop(root: View, bar: View, cluster: View, reach: Int): Int? {
        if (cluster.visibility != View.VISIBLE || bar.visibility != View.VISIBLE || bar.height == 0) return null
        val origin = IntArray(2)
        val at = IntArray(2)
        root.getLocationInWindow(origin)
        bar.getLocationInWindow(at)
        return at[1] - origin[1] - bar.translationY.toInt() - cluster.translationY.toInt() + bar.height / 2 - reach
    }

    /**
     * How tall the tallest of the [cues] is as a [SubtitleView][androidx.media3.ui.SubtitleView]
     * [width] wide writes it at the bottom, with text [textSize] pixels high: wrapped lines counted.
     * Picture cues and lines placed higher up count nothing.
     */
    fun linesHeight(cues: List<Cue>, width: Int, textSize: Float, face: Typeface?): Int {
        // SubtitlePainter's own side padding, an eighth of the text size.
        val padding = (textSize * 0.125f + 0.5f).toInt()
        val paint = TextPaint().apply {
            this.textSize = textSize
            typeface = face
        }
        return cues.maxOfOrNull { cue ->
            val text = cue.text
            if (text.isNullOrEmpty() || !atBottom(cue)) return@maxOfOrNull 0
            val share = if (cue.size == Cue.DIMEN_UNSET) 1f else cue.size
            val room = ((width - padding * 2) * share).toInt().coerceAtLeast(1)
            StaticLayout.Builder.obtain(text, 0, text.length, paint, room).build().height
        } ?: 0
    }

    /**
     * Calls [moved] each time the [cluster] is laid out somewhere new. It grows upward from the
     * screen's foot, so whatever raises its bar changes its top: the insets of the system bars,
     * which arrive after the row is already up, above all.
     */
    fun followRow(cluster: View, moved: () -> Unit) {
        cluster.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (top != oldTop || bottom != oldBottom) moved()
        }
    }

    /**
     * [cues] for a view [height] pixels high that has climbed [lift] pixels: those not at the bottom
     * moved down by the climb, so they stay where they were. Without it a line at the top of the
     * picture went off the screen, or was cut in half, while the row was up. A cue placed by line
     * number is turned into the share of the height that [textShare] makes of it. The same list
     * when there is nothing to move.
     */
    fun holdTop(cues: List<Cue>, lift: Float, height: Int, textShare: Float): List<Cue> {
        if (lift <= 0f || height <= 0 || cues.all(::atBottom)) return cues
        return cues.map { cue ->
            if (atBottom(cue) || cue.verticalType != Cue.TYPE_UNSET) return@map cue
            val line = if (cue.lineType == Cue.LINE_TYPE_NUMBER) cue.line * textShare * LINE_SPACING else cue.line
            cue.buildUpon().setLine(line + lift / height, Cue.LINE_TYPE_FRACTION).build()
        }
    }

    /** A line's height over its text size. */
    private const val LINE_SPACING = 1.17f

    private fun atBottom(cue: Cue): Boolean = cue.line == Cue.DIMEN_UNSET ||
        if (cue.lineType == Cue.LINE_TYPE_NUMBER) cue.line < 0 else cue.line > 0.5f

    /** The foot of the showing [discs] in [root], at rest: less the [centre]'s own climb. Null when none shows. */
    fun centreFoot(root: View, centre: View, discs: List<View>): Int? {
        if (centre.visibility != View.VISIBLE) return null
        val origin = IntArray(2)
        val at = IntArray(2)
        root.getLocationInWindow(origin)
        return discs.filter { it.visibility == View.VISIBLE && it.height > 0 }.maxOfOrNull { disc ->
            disc.getLocationInWindow(at)
            at[1] - origin[1] - centre.translationY.toInt() + disc.height
        }
    }

    /** The most a phone's centre buttons move up for the lines, in dp. */
    const val CENTRE_LIFT_DP = 28

    /** The thumb's half height on a phone's seek bar, and the space kept above it, in dp. */
    const val BAR_REACH_DP = 10
    const val BAR_GAP_DP = 4

    /**
     * Where [subtitles]' lowest line draws at rest, in [root]: the view's top, less its climb, plus
     * its height less the bottom padding, [bottomFraction] of that height.
     */
    fun textBottom(root: View, subtitles: View, bottomFraction: Float): Int {
        val origin = IntArray(2)
        val at = IntArray(2)
        root.getLocationInWindow(origin)
        subtitles.getLocationInWindow(at)
        val height = subtitles.height.takeIf { it > 0 } ?: subtitles.layoutParams?.height?.coerceAtLeast(0) ?: 0
        val viewTop = at[1] - origin[1] - subtitles.translationY.toInt()
        return (viewTop + height * (1f - bottomFraction)).toInt()
    }
}
