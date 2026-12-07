package com.tmplayer.player

/**
 * Where subtitles stand while the transport row is up: how far they climb, and whether they give
 * way. All in pixels, measured in the player's root with the subtitles at rest.
 *
 * On a phone they do not move at all (HX103): the subtitles stay at the bottom of the picture
 * when the row comes up, and the row covers them for the moment, instead of jumping up and back.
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
     * not showing), [gap] the space kept between the lines and the row. A television climbs only as
     * far as clearing the row takes ([tv]); a phone does not climb.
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
        if (!controlsUp || !tv) return Place(0, hidden = false)
        val needed = rowTop?.let { (textBottom + gap - it).coerceAtLeast(0) } ?: 0
        if (room == null) return Place(needed, hidden = false)
        // The lift is what clearing the row takes; the room only decides whether that is too much to show.
        return Place(needed, hidden = !pickerOpen && room < needed)
    }
}
