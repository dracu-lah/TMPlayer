package com.tmplayer.player

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.Window
import com.tmplayer.data.FormFactor

/**
 * Holds a phone's screen at its fastest refresh rate while the player is on it (2026-12-15).
 *
 * Turning the phone made the picture flash brighter and back. Logcat on a POCO F5 (Android 17,
 * 60/90/120 Hz OLED) showed why: the brightness itself never moved, but SurfaceFlinger ran the
 * screen at 120 Hz for the turn and dropped back to 60 Hz for the video 1.6 to 3.7 s later
 * (`initiateModeChange ... fps=120.00 Hz` at the turn, `fps=60.00 Hz` after it). An OLED panel
 * at low brightness is visibly brighter at one rate than the other. Asking for 60 Hz did not help
 * (the turn still went to 120 Hz); asking for the fastest mode kept the screen at 120 Hz through
 * every turn, with no switch at all. A 24 fps video also gets an even 5:5 cadence at 120 Hz in
 * place of the 3:2 judder at 60.
 *
 * Phones and tablets only. A television's rate follows the video ([FrameRateMatch]) and a switch
 * there blanks the picture. The corner window lets go ([release]), so a small window never holds
 * the whole screen fast. The viewer's own cap (a 60 Hz "smooth display" setting) still wins: the
 * system weighs this request below it.
 */
internal object SteadyRefreshRate {

    /** One display mode, as far as the choice needs it. */
    data class Mode(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

    /**
     * The mode to ask for: the fastest of [supported] at [current]'s resolution, or 0 (no
     * preference) when there is nothing to choose or nothing sensible to read. A mode with a rate
     * that is not a positive number is skipped, and a resolution change is never asked for.
     */
    fun pick(current: Mode?, supported: List<Mode>): Int {
        if (current == null || current.width <= 0 || current.height <= 0) return 0
        val fastest = supported
            .filter { it.id > 0 && it.width == current.width && it.height == current.height }
            .filter { it.refreshRate.isFinite() && it.refreshRate > 0f }
            .maxByOrNull { it.refreshRate }
            ?: return 0
        return fastest.id
    }

    /** Asks for [pick] on [activity]'s window; written only when it changes. */
    fun hold(activity: Activity) {
        if (FormFactor.isTv(activity)) return
        val display = displayOf(activity) ?: return
        val id = runCatching { pick(display.mode.toMode(), display.supportedModes.map { it.toMode() }) }.getOrDefault(0)
        write(activity.window, id)
    }

    /** No preference: the system picks the rate again. */
    fun release(window: Window) = write(window, 0)

    private fun write(window: Window, id: Int) {
        val attributes = window.attributes
        if (attributes.preferredDisplayModeId == id) return
        attributes.preferredDisplayModeId = id
        window.attributes = attributes
    }

    private fun displayOf(activity: Activity): Display? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { activity.display }.getOrNull()?.let { return it }
        @Suppress("DEPRECATION")
        return runCatching { activity.windowManager.defaultDisplay }.getOrNull()
    }

    private fun Display.Mode.toMode() = Mode(modeId, physicalWidth, physicalHeight, refreshRate)
}
