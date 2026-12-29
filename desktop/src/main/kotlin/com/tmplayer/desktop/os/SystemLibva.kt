package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import java.io.File
import java.io.RandomAccessFile

/**
 * Loads the system's libva before libmpv, so hardware decoding works on Linux.
 *
 * The libva that mediamp bundles (2.20) looks for VA drivers in Debian's folder only and cannot
 * load a driver built for a newer libva: Fedora, Arch, NixOS, Debian 13 and newer Ubuntu always
 * decoded in software. A newer loader takes older drivers, so the system's is the one to use. Once
 * it is loaded, glibc hands it to mpv and FFmpeg by its SONAME in place of the bundled copy.
 *
 * All three libraries come from one folder, or none: without them, with an older libva, or when
 * anything fails, the bundled copy stays. Loading runs no driver code; that happens only when mpv
 * is asked for hardware decoding. `-Dtmplayer.systemLibva=off` turns it off.
 */
object SystemLibva {

    private const val TAG = "SystemLibva"

    /** In load order: the other two need the first. */
    private val NAMES = listOf("libva.so.2", "libva-drm.so.2", "libva-x11.so.2")

    /** The bundled libva 2.20, as the number in its file name (`libva.so.2.2000.0`). */
    private const val BUNDLED = 2000

    private val VERSIONED = Regex("""libva\.so\.2\.(\d{1,6})\.\d{1,6}""")

    private val SYSTEM_DIRS = listOf("/usr/lib64", "/usr/lib/x86_64-linux-gnu", "/usr/lib", "/run/opengl-driver/lib")

    data class Found(val files: List<File>, val version: Int)

    /** Called before mediamp's `prepareLibraries`. Never throws. */
    fun load() {
        if (!OsInfo.isLinux || OsInfo.archTag != "x64") return
        if (System.getProperty("tmplayer.systemLibva") == "off") return
        try {
            val found = pick(searchDirs(System.getenv("LD_LIBRARY_PATH")))
            if (found == null) {
                Logger.i(TAG, "No system libva as new as the bundled one, keeping ours")
                return
            }
            found.files.forEach { System.load(it.absolutePath) }
            Logger.i(TAG, "Using the system's libva from ${found.files[0].parent}, 2.${found.version / 100}")
        } catch (e: Throwable) {
            // An UnsatisfiedLinkError is an Error: playback goes on with whatever did load.
            Logger.w(TAG, "The system's libva could not be loaded", e)
        }
    }

    /** `LD_LIBRARY_PATH` first (NixOS has no system folder for programs), then the usual folders. */
    internal fun searchDirs(ldLibraryPath: String?): List<File> =
        (ldLibraryPath.orEmpty().split(':').filter { it.startsWith("/") } + SYSTEM_DIRS).distinct().map(::File)

    /** The first folder holding all of [NAMES] as 64 bit x86 libraries, at least as new as ours. */
    internal fun pick(dirs: List<File>): Found? = dirs.firstNotNullOfOrNull { dir ->
        runCatching {
            val files = NAMES.map { File(dir, it) }
            if (!files.all { it.isFile && isX64(it) }) return@runCatching null
            // The version is only in the name of the file the link points to.
            val version = VERSIONED.matchEntire(files[0].canonicalFile.name)?.groupValues?.get(1)?.toInt()
            if (version == null || version < BUNDLED) null else Found(files, version)
        }.getOrNull()
    }

    private fun isX64(file: File): Boolean = RandomAccessFile(file, "r").use {
        val head = ByteArray(20)
        it.readFully(head)
        head[0] == 0x7f.toByte() && head[1] == 'E'.code.toByte() && head[2] == 'L'.code.toByte() &&
            head[3] == 'F'.code.toByte() && head[4] == 2.toByte() && head[18] == 62.toByte() && head[19] == 0.toByte()
    }
}
