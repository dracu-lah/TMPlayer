package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ChildEnvironmentTest {

    /** As read from a child of the running AppImage. */
    private val mount = "/tmp/.mount_TMPlaybebMEH"

    @Test
    fun `takes out what only means something to the running appimage`() {
        val env = mutableMapOf(
            "_JPACKAGE_LAUNCHER" to "0",
            "APPDIR" to mount,
            "APPIMAGE" to "/home/a/TMPlayer.AppImage",
            "ARGV0" to "./TMPlayer.AppImage",
            "OWD" to "/home/a",
            "LD_LIBRARY_PATH" to "$mount/usr/lib/tmplayer/lib/app:",
            "LD_PRELOAD" to "$mount/usr/lib/a.so:/usr/lib/b.so",
            "PATH" to "$mount/usr/bin:/usr/local/bin:/usr/bin",
            "XDG_DATA_DIRS" to "$mount/usr/share:/usr/share",
            "HOME" to "/home/a",
            "DISPLAY" to ":0",
        )
        ChildEnvironment.clean(env, launcher = null, separator = ':')
        assertEquals(
            mapOf(
                "LD_PRELOAD" to "/usr/lib/b.so",
                "PATH" to "/usr/local/bin:/usr/bin",
                "XDG_DATA_DIRS" to "/usr/share",
                "HOME" to "/home/a",
                "DISPLAY" to ":0",
            ),
            env,
        )
    }

    @Test
    fun `without APPDIR the launcher's own folder is taken out`() {
        val image = Files.createTempDirectory("tm-image").toFile()
        try {
            File(image, "lib/app").mkdirs()
            // Real folders, so in this computer's own separators: Windows runs the rule as Windows does.
            val lib = File(image, "lib/app").path
            val other = File("${image.path}-other", "bin").path
            val mine = File("/opt/mine").path
            val sep = File.pathSeparator
            val env = mutableMapOf(
                "_JPACKAGE_LAUNCHER" to "0",
                "LD_LIBRARY_PATH" to "$lib$sep$sep$mine",
                // A folder that only starts with the same letters is another one.
                "PATH" to "$other$sep$mine",
            )
            ChildEnvironment.clean(env, launcher = File(image, "bin/TMPlayer"), separator = File.pathSeparatorChar)
            assertEquals(mapOf("LD_LIBRARY_PATH" to mine, "PATH" to "$other$sep$mine"), env)
        } finally {
            image.deleteRecursively()
        }
    }

    @Test
    fun `a bin folder with no app beside it is left on the path`() {
        val env = mutableMapOf("PATH" to "/usr/bin:/bin")
        ChildEnvironment.clean(env, launcher = File("/nowhere-at-all/bin/TMPlayer"), separator = ':')
        ChildEnvironment.clean(env, launcher = File("/usr/bin/TMPlayer"), separator = ':')
        assertEquals("/usr/bin:/bin", env["PATH"])
    }

    @Test
    fun `a windows environment stays as it is`() {
        val before = mapOf(
            "PATH" to "C:\\Windows\\system32;C:\\Windows;",
            "APPDATA" to "C:\\Users\\a\\AppData\\Roaming",
            "LOCALAPPDATA" to "C:\\Users\\a\\AppData\\Local",
        )
        val env = before.toMutableMap()
        ChildEnvironment.clean(env, launcher = null, separator = ';')
        assertEquals(before, env)
    }
}
