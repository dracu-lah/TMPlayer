package com.tmplayer.player

import android.os.Bundle
import android.view.Window

/**
 * Carries the player window's own brightness (the left edge drag, the Brightness page) across a
 * rebuilt activity: a change the player does not handle itself, or the process coming back.
 *
 * Without it the new window opened at the system's brightness and "Remember brightness" put the
 * saved level back only after its disk read, a flash up and back down; with the setting off the
 * viewer's level was simply lost. Read back before the first frame, so there is no flash.
 */
internal object BrightnessCarry {

    private const val KEY = "player_window_brightness"

    /** The window's level, when it has one of its own; nothing while it follows the system's. */
    fun save(window: Window, out: Bundle) {
        val level = window.attributes.screenBrightness
        if (valid(level)) out.putFloat(KEY, level) else out.remove(KEY)
    }

    /** The saved level on [window]; nothing for a fresh start or a value that is not a level. */
    fun restore(window: Window, saved: Bundle?) {
        val level = saved?.getFloat(KEY, Float.NaN) ?: return
        if (!valid(level)) return
        val attributes = window.attributes
        attributes.screenBrightness = level
        window.attributes = attributes
    }

    private fun valid(level: Float) = level.isFinite() && level > 0f && level <= 1f
}
