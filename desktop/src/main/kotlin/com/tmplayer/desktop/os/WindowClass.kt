package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger

/**
 * The window class Linux desktops match a window to its launcher by (`StartupWMClass`).
 *
 * AWT names it after the class at the bottom of the stack of the thread that makes the toolkit, and
 * where that is a background thread the window says `java-lang-Thread`. So the toolkit is made on
 * the main thread ([claim]), before anything else can get there first.
 */
object WindowClass {
    private const val TAG = "Window"

    /** Makes AWT's toolkit here and now. Linux only; never fatal. Call from `main`'s own thread. */
    fun claim() {
        if (!OsInfo.isLinux) return
        // A display that cannot be reached fails again where StartupFailure shows it.
        val _ = runCatching { java.awt.Toolkit.getDefaultToolkit() }
    }

    /** One log line with the name AWT took, so a report shows it. */
    fun log() {
        if (!OsInfo.isLinux) return
        runCatching { taken() }.getOrNull()?.let { Logger.i(TAG, "window class $it") }
    }

    /**
     * XToolkit's private field, read through `Unsafe` (module `jdk.unsupported`): its package is
     * not opened to the app. Null under another toolkit.
     */
    private fun taken(): String? {
        val toolkit = java.awt.Toolkit.getDefaultToolkit().javaClass
        val field = toolkit.declaredFields.firstOrNull { it.name == "awtAppClassName" } ?: return null
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        fun call(name: String, vararg types: Class<*>) = unsafeClass.getMethod(name, *types)
        val base = call("staticFieldBase", java.lang.reflect.Field::class.java).invoke(unsafe, field)
        val offset = call("staticFieldOffset", java.lang.reflect.Field::class.java).invoke(unsafe, field)
        return call("getObject", Any::class.java, Long::class.javaPrimitiveType!!).invoke(unsafe, base, offset) as? String
    }
}
