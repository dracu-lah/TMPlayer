package com.tmplayer.desktop.os

import com.tmplayer.desktop.SelfUpdate
import java.io.File

/**
 * The one rule for the environment a program started from the app gets: nothing that only means
 * something to this running copy.
 *
 * The jpackage launcher leaves `_JPACKAGE_LAUNCHER` behind, and a second launcher that reads it takes
 * itself for its own child and starts Java without the app, so "Restart now" closed the app for good.
 * An AppImage's variables and its own libraries on the loader's path make another program crash on
 * the mismatch.
 */
object ChildEnvironment {

    private val OWN = listOf("_JPACKAGE_LAUNCHER", "APPDIR", "APPIMAGE", "ARGV0", "OWD")
    private val PATHS = listOf("LD_LIBRARY_PATH", "LD_PRELOAD", "PATH", "XDG_DATA_DIRS")

    /** Cleans [env] in place. [separator] is `;` on Windows, whose paths also ignore case. */
    fun clean(
        env: MutableMap<String, String>,
        launcher: File? = SelfUpdate.appLauncher(),
        separator: Char = File.pathSeparatorChar,
    ) {
        val own = listOfNotNull(env["APPDIR"], launcher?.let(::imageFolder)?.path)
            .map { it.trimEnd('/', '\\') }
            .filter { it.length > 1 }
        val windows = separator == ';'
        fun ours(entry: String) = own.any {
            entry.equals(it, ignoreCase = windows) || entry.startsWith(it + if (windows) "\\" else "/", ignoreCase = windows)
        }
        for (key in PATHS) {
            val value = env[key] ?: continue
            val entries = value.split(separator)
            // An empty entry on the loader's path means "the current folder".
            val kept = entries.filterNot { ours(it) || (key == "LD_LIBRARY_PATH" && it.isEmpty()) }
            if (kept.size == entries.size) continue
            val joined = kept.joinToString(separator.toString())
            if (joined.isEmpty()) env.remove(key) else env[key] = joined
        }
        OWN.forEach(env::remove)
    }

    /**
     * The folder the app's own files are under: the one holding the launcher, or on Linux the one
     * above its `bin`. Null for a `bin` with no app beside it, so a system folder is never taken for
     * ours.
     */
    private fun imageFolder(launcher: File): File? {
        val folder = launcher.absoluteFile.parentFile ?: return null
        if (folder.name != "bin") return folder
        return folder.parentFile?.takeIf { File(it, "lib/app").isDirectory }
    }
}
