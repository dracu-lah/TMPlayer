package com.tmplayer.desktop.os

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.tmplayer.platform.Logger

/**
 * Windows 11 with a "Dynamic" refresh rate shows each program a fraction of the rate until it opts
 * out (`DXGIDisableVBlankVirtualization`) and asks for the high rate
 * (`DCompositionBoostCompositorClock`). Neither changes a display setting, and both do nothing on a
 * fixed rate display. Windows 10 has neither function. On battery or with battery saver on, no
 * boost: the viewer chose the dynamic rate to save power.
 *
 * OFF unless `-Dtmplayer.refreshBoost=on`: not yet seen working on a Windows computer.
 */
internal object WindowsRefresh {

    private const val TAG = "WindowsRefresh"
    private const val SWITCH = "tmplayer.refreshBoost"
    private const val POWER_EVERY_MS = 30_000

    /** `SYSTEM_POWER_STATUS`: the AC line at byte 0, battery saver at byte 3. */
    fun onMains(acLine: Int, saver: Int): Boolean = acLine == 1 && saver != 1

    /**
     * Whether the boost is asked for, so that every `true` sent to Windows, which counts them, has
     * exactly one `false`. [boost] answers whether Windows took the call.
     */
    class Boost(private val boost: (Boolean) -> Boolean, private val mains: () -> Boolean) {
        private var on = false

        fun update(focused: Boolean, minimised: Boolean, closed: Boolean) {
            val wanted = focused && !minimised && !closed && runCatching { mains() }.getOrDefault(false)
            if (wanted == on) return
            if (runCatching { boost(wanted) }.getOrDefault(false)) on = wanted
        }
    }

    fun enabled(windows: Boolean = OsInfo.isWindows, switch: String? = System.getProperty(SWITCH)): Boolean =
        windows && switch == "on"

    /** Null when the function is not in this Windows. */
    private fun function(library: String, name: String): Function? = runCatching {
        NativeLibrary.getInstance(library).getFunction(name, Function.ALT_CONVENTION)
    }.getOrElse {
        Logger.i(TAG, "$name is not in this Windows")
        null
    }

    /** Before the first window: the process sees the display's real rate. */
    fun optOut() {
        if (!enabled()) return
        val call = function("dxgi", "DXGIDisableVBlankVirtualization") ?: return
        runCatching { Logger.i(TAG, "DXGIDisableVBlankVirtualization: ${call.invokeInt(emptyArray())}") }
            .onFailure { Logger.w(TAG, "Vblank virtualisation left on: ${it.javaClass.simpleName}") }
    }

    private fun mainsNow(): Boolean {
        val call = function("kernel32", "GetSystemPowerStatus") ?: return false
        val status = Memory(12).apply { clear() }
        if (call.invokeInt(arrayOf<Any>(status)) == 0) return false
        return onMains(status.getByte(0).toInt() and 0xff, status.getByte(3).toInt() and 0xff)
    }

    /**
     * Asks for the high rate while the window is focused and on screen, on mains power. Call on the
     * event thread; answers what ends it.
     */
    fun follow(window: java.awt.Frame): () -> Unit {
        if (!enabled()) return {}
        val call = function("dcomp", "DCompositionBoostCompositorClock") ?: return {}
        var mains = false
        val state = Boost(
            boost = { on ->
                val result = call.invokeInt(arrayOf<Any>(if (on) 1 else 0))
                Logger.i(TAG, "Compositor clock boost ${if (on) "on" else "off"}: $result")
                result >= 0
            },
            mains = { mains },
        )
        var closed = false
        fun update() = state.update(window.isFocused, window.extendedState and java.awt.Frame.ICONIFIED != 0, closed)
        fun readPower() {
            mains = runCatching { mainsNow() }.getOrDefault(false)
            update()
        }
        val timer = javax.swing.Timer(POWER_EVERY_MS) { readPower() }
        val listener = object : java.awt.event.WindowAdapter() {
            override fun windowGainedFocus(e: java.awt.event.WindowEvent) = update()
            override fun windowLostFocus(e: java.awt.event.WindowEvent) = update()
            override fun windowIconified(e: java.awt.event.WindowEvent) = update()
            override fun windowDeiconified(e: java.awt.event.WindowEvent) = update()
            override fun windowStateChanged(e: java.awt.event.WindowEvent) = update()
            override fun windowClosing(e: java.awt.event.WindowEvent) = update()
        }
        window.addWindowListener(listener)
        window.addWindowFocusListener(listener)
        window.addWindowStateListener(listener)
        readPower()
        timer.start()
        return {
            timer.stop()
            window.removeWindowListener(listener)
            window.removeWindowFocusListener(listener)
            window.removeWindowStateListener(listener)
            closed = true
            update()
        }
    }
}
