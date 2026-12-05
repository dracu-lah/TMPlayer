package com.tmplayer.desktop.os

import java.io.File
import java.util.Properties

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
 * [apply] runs first in `main`: when any named class cannot be loaded, the property is set to the
 * ones that can (often none, an empty value, which AWT reads as "nothing to load" without looking
 * at the files). A bridge that is present keeps working.
 */
object AssistiveTechnologyGuard {
    const val PROPERTY = "javax.accessibility.assistive_technologies"
    private const val KEY_IN_FILES = "assistive_technologies"

    /** The bridges that were named but are missing and dropped, empty when nothing needed doing. */
    fun apply(
        properties: MutableMap<Any, Any> = System.getProperties(),
        files: List<File> = defaultFiles(),
        loadable: (String) -> Boolean = ::canLoad,
    ): List<String> = runCatching {
        val named = (properties[PROPERTY] as? String) ?: fromFiles(files) ?: return@runCatching emptyList()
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
        Class.forName(name, false, ClassLoader.getSystemClassLoader())
        true
    } catch (_: Throwable) {
        false
    }
}
