package com.tmplayer.desktop.os

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.platform.win32.Wtsapi32
import com.tmplayer.platform.Logger

/**
 * `WM_POWERBROADCAST` and the session's lock messages, heard by a window of its own that is never
 * shown, on a thread of its own that runs its messages. Top level rather than message only, since a
 * message only window hears no broadcast. Not run on Windows from the machine it was written on.
 */
internal class WindowsSleepWatch(private val onEvent: (PowerEvent) -> Unit) : AutoCloseable {

    private val user32 = User32.INSTANCE

    @Volatile
    private var window: WinDef.HWND? = null

    @Volatile
    private var closed = false

    // Windows calls this for the life of the window, so it is held here.
    private val procedure = WinUser.WindowProc { hwnd, message, wParam, lParam ->
        event(message, wParam.toLong())?.let { val _ = runCatching { onEvent(it) } }
        when (message) {
            WinUser.WM_CLOSE -> {
                val _ = Wtsapi32.INSTANCE.WTSUnRegisterSessionNotification(hwnd)
                val _ = user32.DestroyWindow(hwnd)
                WinDef.LRESULT(0)
            }
            WinUser.WM_DESTROY -> {
                user32.PostQuitMessage(0)
                WinDef.LRESULT(0)
            }
            else -> user32.DefWindowProc(hwnd, message, wParam, lParam)
        }
    }

    init {
        Thread(::run, "tmplayer-sleep-watch").apply { isDaemon = true }.start()
    }

    private fun run() {
        runCatching {
            val module = Kernel32.INSTANCE.GetModuleHandle(null)
            val definition = WinUser.WNDCLASSEX().apply {
                lpfnWndProc = procedure
                hInstance = module
                lpszClassName = CLASS
            }
            // Zero when an earlier player registered it: the window below then fails or is made.
            val _ = user32.RegisterClassEx(definition)
            val hwnd = user32.CreateWindowEx(0, CLASS, CLASS, 0, 0, 0, 0, 0, null, null, module, null)
                ?: error("no window")
            window = hwnd
            if (closed) user32.PostMessage(hwnd, WinUser.WM_CLOSE, WinDef.WPARAM(0), WinDef.LPARAM(0))
            val _ = Wtsapi32.INSTANCE.WTSRegisterSessionNotification(hwnd, Wtsapi32.NOTIFY_FOR_THIS_SESSION)
            val message = WinUser.MSG()
            while (user32.GetMessage(message, null, 0, 0) > 0) {
                val _ = user32.TranslateMessage(message)
                val _ = user32.DispatchMessage(message)
            }
            val _ = user32.UnregisterClass(CLASS, module)
        }.onFailure { Logger.w("SleepWatch", "not watching for sleep: ${it.message}") }
    }

    override fun close() {
        closed = true
        window?.let { user32.PostMessage(it, WinUser.WM_CLOSE, WinDef.WPARAM(0), WinDef.LPARAM(0)) }
    }

    companion object {
        private const val CLASS = "TMPlayerSleepWatch"
        private const val WM_POWERBROADCAST = 0x0218
        private const val WM_WTSSESSION_CHANGE = 0x02B1
        private const val PBT_APMSUSPEND = 0x4L
        private const val PBT_APMRESUMEAUTOMATIC = 0x12L
        private const val WTS_SESSION_LOCK = 0x7L
        private const val WTS_SESSION_UNLOCK = 0x8L

        /** What a window message says, or null for any other. */
        fun event(message: Int, wParam: Long): PowerEvent? = when (message) {
            WM_POWERBROADCAST -> when (wParam) {
                PBT_APMSUSPEND -> PowerEvent.Sleep
                PBT_APMRESUMEAUTOMATIC -> PowerEvent.Wake
                else -> null
            }
            WM_WTSSESSION_CHANGE -> when (wParam) {
                WTS_SESSION_LOCK -> PowerEvent.Lock
                WTS_SESSION_UNLOCK -> PowerEvent.Unlock
                else -> null
            }
            else -> null
        }
    }
}
