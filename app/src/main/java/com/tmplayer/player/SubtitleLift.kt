package com.tmplayer.player

import android.view.View
import android.view.ViewGroup

/**
 * Where subtitles stand while the transport row is up: how far they climb, and whether they give
 * way. All in pixels, measured in the player's root with the subtitles at rest.
 *
 * On a phone they climb just far enough that their lowest line clears the seek bar, and come back
 * when it goes (user, 2026-12-24: the row covered them). Only the bar and what is under it count:
 * the times above it stand at the two ends, and clearing them too put the lines up under Pause and
 * the 10 s buttons on a phone held sideways. Lines already clear of the bar
 * (a high position, a letterboxed picture held upright) do not move. A phone's never fade.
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
 */
internal object SubtitleLift {

    data class Place(val lift: Int, val hidden: Boolean)

    /**
     * [textBottom] is where the lowest line draws at rest, [rowTop] the row's top line (null
     * when none of it is showing), [room] the climb the centre buttons allow (null when they are
     * not showing), [gap] the space kept between the lines and the row. Both climb only as far as
     * clearing the row takes; [room] counts on a television alone.
     */
    fun place(
        controlsUp: Boolean,
        pickerOpen: Boolean,
        textBottom: Int,
        rowTop: Int?,
        room: Int?,
        gap: Int,
        tv: Boolean,
    ): Place {
        if (!controlsUp) return Place(0, hidden = false)
        val needed = rowTop?.let { (textBottom + gap - it).coerceAtLeast(0) } ?: 0
        if (!tv || room == null) return Place(needed, hidden = false)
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
