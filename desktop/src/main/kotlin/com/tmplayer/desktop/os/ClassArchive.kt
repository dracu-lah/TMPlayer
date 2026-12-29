package com.tmplayer.desktop.os

import com.tmplayer.desktop.ClassLinkCheck
import com.tmplayer.platform.Logger
import java.io.File

/**
 * The app's side of the class archive a package carries (`tmplayer.jsa` beside its jars, made at
 * packaging: desktop/build.gradle.kts, `classArchive`). The JVM maps it and reads no class from the
 * jars that it holds; an archive that does not fit the jars is ignored and the app starts as before.
 */
object ClassArchive {

    const val FILE_NAME = "tmplayer.jsa"

    /** The time every jar carries when the archive is made: the same number is in the build script. */
    const val JAR_TIME_MS = 1_700_000_000_000L

    /** Set by the build for the one run that records the archive: how long the window stays up. */
    val trainingMs: Long? = System.getProperty("tmplayer.cdsTraining")?.toLongOrNull()?.coerceIn(1_000, 120_000)

    val training: Boolean get() = trainingMs != null

    /** Loads and links every class of ours, so each one is in the archive, seen on the page or not. */
    fun recordOurClasses() {
        val result = runCatching { ClassLinkCheck.run() }.getOrNull()
        Logger.i("ClassArchive", "training: ${result?.linked ?: 0} classes linked")
    }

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
