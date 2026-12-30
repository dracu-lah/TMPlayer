package com.tmplayer.desktop.os

import java.io.File

/**
 * The app's side of the class archive a package carries (`tmplayer.jsa` beside its jars, made at
 * packaging: desktop/build.gradle.kts, `classArchive`). The JVM maps it and reads no class from the
 * jars that it holds; an archive that does not fit the jars is ignored and the app starts as before.
 *
 * It names each jar as the viewer's computer finds it: on Linux through descriptor 9, which AppRun
 * and bin/tmplayer-start open on the jar folder, on Windows relative to the install folder, on a
 * Mac under /Applications.
 */
object ClassArchive {

    const val FILE_NAME = "tmplayer.jsa"

    /** The time every jar carries when the archive is made: the same number is in the build script. */
    const val JAR_TIME_MS = 1_700_000_000_000L

    /** Set by the build for the one run that records the archive: how long the window stays up. */
    val trainingMs: Long? = System.getProperty("tmplayer.cdsTraining")?.toLongOrNull()?.coerceIn(1_000, 120_000)

    val training: Boolean get() = trainingMs != null

    /**
     * What starts this copy again: the tarball's and the AUR package's start script where it lies
     * beside [launcher], so that the new start has the archive too, else [launcher] itself.
     */
    fun starter(launcher: String): String =
        File(File(launcher).parentFile, START_SCRIPT).takeIf { it.isFile && it.canExecute() }?.path ?: launcher

    /** Written by desktop/packaging/linux/package.sh. */
    private const val START_SCRIPT = "tmplayer-start"

    /**
     * For the self-test: whether the archive beside the jars is in use, from the process's memory
     * map. Null where there is no archive, or no map to read (Windows and macOS).
     */
    fun report(classPath: String = System.getProperty("java.class.path").orEmpty(), maps: String? = memoryMap()): String? {
        val shipped = classPath.split(File.pathSeparatorChar).any { File(File(it).parentFile, FILE_NAME).isFile }
        if (!shipped || maps == null) return null
        return if (maps.lineSequence().any { it.endsWith("/$FILE_NAME") }) {
            "class archive: in use"
        } else {
            "class archive: refused by the JVM, so classes are read from the jars (started past its launcher script)"
        }
    }

    private fun memoryMap(): String? = runCatching { File("/proc/self/maps").readText() }.getOrNull()

    /**
     * The JVM refuses an archive whose jars carry another time than it was made with, and the
     * Windows installer does not keep it. The install folder is the user's own, so the time is put
     * back once; the next start has the archive.
     */
    fun fixJarTimes(classPath: String = System.getProperty("java.class.path").orEmpty()) {
        classPath.split(File.pathSeparatorChar).map(::File)
            .filter { it.name.endsWith(".jar") && File(it.parentFile, FILE_NAME).isFile && it.lastModified() != JAR_TIME_MS }
            .forEach { jar -> val _ = runCatching { jar.setLastModified(JAR_TIME_MS) } }
    }
}
