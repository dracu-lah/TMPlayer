package com.tmplayer.player

import kotlin.concurrent.Volatile

/**
 * The picture shape a viewer picked, held for the series folder they are watching (HX102).
 *
 * Every video opens on Original ([VideoScale.Fit]). A shape picked (Fill, Stretch or a fixed
 * ratio) holds for each episode of that series until the viewer opens something else, then it is
 * dropped. It lives in memory only, for the life of the process: nothing is stored, so a new
 * launch always starts on Original, and the old saved Fill or Stretch is no longer read.
 *
 * One slot: a viewer watches one series at a time, and opening another one leaves the first.
 * Each call replaces the whole pair, so a reader on another thread never sees half of one.
 */
class SeriesShape {
    private class Held(val key: String, val scale: VideoScale)

    @Volatile
    private var held: Held? = null

    /**
     * The shape a video of [seriesKey] opens on. The held shape when the series is the one it was
     * picked in, otherwise Original, and the other series' shape is forgotten on the way.
     */
    fun opening(seriesKey: String?): VideoScale {
        val key = normalise(seriesKey)
        val now = held
        if (key == null || now == null || now.key != key) {
            held = null
            return VideoScale.Fit
        }
        return now.scale
    }

    /** The viewer picked [scale] while watching [seriesKey]. Original is the default, so it clears the hold. */
    fun picked(seriesKey: String?, scale: VideoScale) {
        val key = normalise(seriesKey)
        held = if (key == null || scale == VideoScale.Fit) null else Held(key, scale)
    }

    /** Leaving the series for good (a profile switch, sign out): the next video opens on Original. */
    fun leave() {
        held = null
    }

    private fun normalise(key: String?): String? = key?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    companion object {
        /** The one for this process, shared by the phone and TV player and the desktop's. */
        val process = SeriesShape()
    }
}
