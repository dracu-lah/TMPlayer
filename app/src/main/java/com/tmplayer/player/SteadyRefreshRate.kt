package com.tmplayer.player

import android.app.Activity
import android.os.Build
import android.provider.Settings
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
 * there blanks the picture. The player lets go ([release]) whenever it does not fill a screen the
 * viewer is looking at: stopped, the corner window, a split screen, casting. It keeps the hold
 * through a pause, since letting go there brought the same flash back on every play and pause
 * tap; the cost is the screen staying at its top rate while a paused player is open, a few per cent of
 * the panel's power. The viewer's own cap (a 60 Hz "smooth display" setting) is never exceeded.
 */
internal object SteadyRefreshRate {

    /** One display mode, as far as the choice needs it. */
    data class Mode(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

    /**
     * The mode to ask for: the fastest of [supported] at [current]'s resolution and no faster than
     * the viewer's own cap [peak] (Settings, Display, the peak refresh rate; null or not a positive
     * number for none), or 0 (no preference) when there is nothing to choose or nothing sensible to
     * read. A mode with a rate that is not a positive number is skipped, and a resolution change is
     * never asked for.
     */
    fun pick(current: Mode?, supported: List<Mode>, peak: Float? = null): Int {
        if (current == null || current.width <= 0 || current.height <= 0) return 0
        val cap = peak?.takeIf { it.isFinite() && it > 0f }?.plus(CAP_SLACK_HZ) ?: Float.POSITIVE_INFINITY
        val fastest = supported
            .filter { it.id > 0 && it.width == current.width && it.height == current.height }
            .filter { it.refreshRate.isFinite() && it.refreshRate > 0f && it.refreshRate <= cap }
            .maxByOrNull { it.refreshRate }
            ?: return 0
        return fastest.id
    }

    /**
     * Asks for [pick] on [activity]'s window, written only when it changes. Only on the phone's own
     * screen: a second display (a cast screen, a fold's other panel while it is not the main one)
     * is left to the system.
     */
    fun hold(activity: Activity) {
        if (FormFactor.isTv(activity)) return
        val display = displayOf(activity)
        if (display == null || display.displayId != Display.DEFAULT_DISPLAY) {
            release(activity.window)
            return
        }
        val id = runCatching {
            pick(display.mode.toMode(), display.supportedModes.map { it.toMode() }, peakOf(activity))
        }.getOrDefault(0)
        write(activity.window, id)
    }

    /** The viewer's peak refresh rate setting, where the phone has one ("Smooth display" set to 60 Hz). */
    private fun peakOf(activity: Activity): Float? = runCatching {
        Settings.System.getFloat(activity.contentResolver, PEAK_REFRESH_RATE)
    }.getOrNull()

    /** The setting's name; not in the public API, the same on every Android that has it. */
    private const val PEAK_REFRESH_RATE = "peak_refresh_rate"

    /** Rates are reported as 60.000004 and 120.00001: a cap of 60 still takes a 60.000004 mode. */
    private const val CAP_SLACK_HZ = 0.5f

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
