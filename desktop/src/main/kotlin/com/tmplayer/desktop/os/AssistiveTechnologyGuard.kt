package com.tmplayer.desktop.os

import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.File
import java.util.Properties
import java.util.ServiceLoader
import javax.accessibility.AccessibilityProvider

/**
 * Keeps a screen reader bridge that this runtime does not have from ending the app at start.
 *
 * AWT loads the classes named by `javax.accessibility.assistive_technologies` when it creates the
 * toolkit, from the system property or else from `.accessibility.properties` in the user's home and
 * `conf/accessibility.properties` of the runtime. Windows' `jabswitch -enable` writes
 * `com.sun.java.accessibility.AccessBridge` into the home one, for every Java on the machine, and
 * the runtime TMPlayer carries is trimmed and has no `jdk.accessibility` module. The toolkit then
 * throws `AWTError: Assistive Technology not found` from its static initialiser, before the first
 * window, and the app never opens (Sentry TMPLAYER-ANDROID-4M, two Windows machines). A Linux
 * desktop with a stray `-Djavax.accessibility.assistive_technologies=...` does the same.
 *
 * [apply] runs first in `main`: when any named bridge cannot be found, the property is set to the
 * ones that can (often none, an empty value, which AWT reads as "nothing to load" without looking
 * at the files). A bridge that is present keeps working.
 *
 * The Windows runtime carries the Java Access Bridge. Where nobody has named a bridge and Windows
 * says a screen reader runs, [apply] names it, so the reader sees the window without `jabswitch`.
 * AWT ends the app on a bridge it cannot start, so it is named only once its DLL has loaded here.
 */
object AssistiveTechnologyGuard {
    const val PROPERTY = "javax.accessibility.assistive_technologies"
    private const val KEY_IN_FILES = "assistive_technologies"
    const val WINDOWS_BRIDGE = "com.sun.java.accessibility.AccessBridge"
    private const val SPI_GETSCREENREADER = 0x0046

    /** The bridges that were named but are missing and dropped, empty when nothing needed doing. */
    fun apply(
        properties: MutableMap<Any, Any> = System.getProperties(),
        files: List<File> = defaultFiles(),
        screenReader: () -> Boolean = ::screenReaderRuns,
        loadable: (String) -> Boolean = ::canLoad,
    ): List<String> = runCatching {
        val named = (properties[PROPERTY] as? String) ?: fromFiles(files)
        if (named == null) {
            if (screenReader() && loadable(WINDOWS_BRIDGE)) properties[PROPERTY] = WINDOWS_BRIDGE
            return@runCatching emptyList()
        }
        val names = named.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        val (present, missing) = names.partition { runCatching { loadable(it) }.getOrDefault(false) }
        if (missing.isNotEmpty()) properties[PROPERTY] = present.joinToString(",")
        missing
    }.getOrElse {
        // Whatever went wrong reading the files, the safe answer is a toolkit with no bridge.
        val _ = runCatching { properties[PROPERTY] = "" }
        emptyList()
    }

    private fun defaultFiles(): List<File> {
        val home = System.getProperty("user.home").orEmpty()
        val java = System.getProperty("java.home").orEmpty()
        return listOfNotNull(
            home.takeIf { it.isNotEmpty() }?.let { File(it, ".accessibility.properties") },
            java.takeIf { it.isNotEmpty() }?.let { File(File(it, "conf"), "accessibility.properties") },
        )
    }

    /** The first file that exists and names bridges, as AWT reads them (the user's before the runtime's). */
    private fun fromFiles(files: List<File>): String? {
        for (file in files) {
            val text = runCatching { if (file.isFile) Properties().apply { file.reader().use(::load) }.getProperty(KEY_IN_FILES) else null }.getOrNull()
            if (text != null) return text
        }
        return null
    }

    private fun canLoad(name: String): Boolean = try {
        find(name)
        if (name == WINDOWS_BRIDGE && OsInfo.isWindows) loadBridgeLibrary()
        true
    } catch (_: Throwable) {
        false
    }

    /**
     * Finds [name] as AWT does, or throws: first among the accessibility providers, then as a class.
     * The Windows bridge is only a provider's name, its class is `internal.AccessBridge`.
     */
    fun find(name: String, loader: ClassLoader = ClassLoader.getSystemClassLoader()) {
        if (ServiceLoader.load(AccessibilityProvider::class.java, loader).none { it.name == name }) {
            Class.forName(name, false, loader)
        }
    }

    /**
     * Loads the bridge's DLL through JNA and throws where it does not load. Not through
     * `System.load`: the JVM would then refuse the bridge's own load of it from its class loader.
     */
    fun loadBridgeLibrary() {
        NativeLibrary.getInstance(File(File(System.getProperty("java.home"), "bin"), "javaaccessbridge.dll").absolutePath)
    }

    /** What Windows' screen reader flag says; false elsewhere, and where it cannot be asked. */
    private fun screenReaderRuns(): Boolean = OsInfo.isWindows && runCatching {
        val on = IntByReference()
        Native.load("user32", User32::class.java).SystemParametersInfoW(SPI_GETSCREENREADER, 0, on, 0) && on.value != 0
    }.getOrDefault(false)

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun SystemParametersInfoW(action: Int, param: Int, value: IntByReference, winIni: Int): Boolean
    }
}
