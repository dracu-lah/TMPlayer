package com.tmplayer.desktop.os

import com.sun.jna.NativeLibrary
import com.tmplayer.platform.Logger

/**
 * Holds Windows' timer at 1 ms while a video plays, and gives it back after.
 *
 * mediamp waits for the graphics card with `Sleep(1)`, which lasts up to 15.6 ms unless the process
 * holds the timer at 1 ms, so pictures arrived late at random. Since Windows 10 2004 the request
 * counts for this process only. `-Dtmplayer.timer=off` turns it off.
 *
 * Every [begin] is matched by one [end]. Both calls are quick and may come from any thread.
 */
class WindowsTimer internal constructor(
    private val begin: () -> Boolean,
    private val end: () -> Unit,
) : AutoCloseable {

    private var held = false

    @Synchronized
    fun hold(wanted: Boolean) {
        if (wanted == held) return
        runCatching {
            if (wanted) {
                held = begin()
            } else {
                held = false
                end()
            }
        }.onFailure { Logger.w(TAG, "The timer could not be changed", it) }
    }

    override fun close() = hold(false)

    companion object {
        private const val TAG = "WindowsTimer"
        private const val PERIOD_MS = 1

        /** Does nothing on other systems, or with `-Dtmplayer.timer=off`. */
        fun create(): WindowsTimer {
            if (!OsInfo.isWindows || System.getProperty("tmplayer.timer") == "off") {
                return WindowsTimer(begin = { false }, end = {})
            }
            val winmm = lazy { NativeLibrary.getInstance("winmm") }
            fun call(name: String) = winmm.value.getFunction(name).invokeInt(arrayOf<Any>(PERIOD_MS))
            return WindowsTimer(begin = { call("timeBeginPeriod") == 0 }, end = { call("timeEndPeriod") })
        }
    }
}
