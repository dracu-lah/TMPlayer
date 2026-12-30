package com.tmplayer.player

import com.tmplayer.i18n.Strings

/**
 * What the player says once, the first time a video plays on a phone: the gestures the screen no
 * longer has buttons for. The tour does not teach them up front (CP42); they are told at the moment
 * they are useful, and only while switched on in Settings.
 */
object FirstRunHint {

    /** Two gestures, not five: the double tap, and the hold while it is on. Settings, Player gestures lists all. */
    fun phone(prefs: TouchPrefs, s: Strings): List<String> = buildList {
        add(s.playerDoubleTapHint(prefs.doubleTapMs / 1000))
        // The hold to play fast, off when its speed is zero in Settings.
        if (prefs.holdSpeed > 0f) add(s.playerHoldSpeedHint)
    }

    /** A television's one line: the arrows jump. */
    fun tv(s: Strings): String = s.playerRemoteHint
}
