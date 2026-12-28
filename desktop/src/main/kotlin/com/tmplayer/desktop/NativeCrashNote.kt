package com.tmplayer.desktop

import com.tmplayer.platform.Logger
import java.io.File

/**
 * Says in the log that an earlier run died in native code, which no handler of ours sees: the JVM
 * only leaves `hs_err_pid*.log` in the working folder, or in the temporary folder when that one
 * cannot be written. That file holds the user's name, paths, environment and memory, so only the
 * exception code and the problematic frame's module and offset are copied, and only into the log
 * that leaves the computer when the viewer sends it.
 */
internal object NativeCrashNote {

    /** Adds one line for each crash file of ours not seen before, then renames it. */
    fun report(
        dirs: List<File> = listOf(File(System.getProperty("user.dir", ".")), File(System.getProperty("java.io.tmpdir", "."))),
        log: (String) -> Unit = { Logger.w(TAG, it) },
    ) {
        val _ = runCatching {
            dirs.flatMap { dir -> dir.listFiles { file -> FILE.matches(file.name) && file.isFile }.orEmpty().toList() }
                .sortedByDescending { it.lastModified() }
                .asSequence()
                // The temporary folder holds other programs' crashes too: ours first, then the limit.
                .mapNotNull { file -> runCatching { line(read(file)) }.getOrNull()?.let { file to it } }
                .take(MOST_FILES)
                .forEach { (file, line) ->
                    log(line)
                    // Said once. A folder that cannot be written says it again, which does no harm.
                    val _ = file.renameTo(File(file.path + SEEN))
                }
        }
    }

    private fun read(file: File): String =
        file.inputStream().use { String(it.readNBytes(MOST_BYTES), Charsets.ISO_8859_1) }

    /**
     * The log line for an hs_err [report], or null when it is not one of TMPlayer's (the temporary
     * folder is shared with every Java program) or says nothing that is known here.
     */
    fun line(report: String): String? {
        val lines = report.lineSequence()
        if (lines.none { line -> OURS.any(line::startsWith) && "com.tmplayer." in line }) return null
        val code = lines.firstNotNullOfOrNull { CODE.find(it) }?.let { "${it.groupValues[1]} (${it.groupValues[2]})" }
        val after = lines.dropWhile { !it.startsWith("# Problematic frame:") }.drop(1).firstOrNull()
        val frame = after?.let { NATIVE_FRAME.find(it) }?.let { "${it.groupValues[1]} [${it.groupValues[2]}+${it.groupValues[3]}]" }
        if (code == null && frame == null) return null
        return "An earlier run ended in a native crash: ${code ?: "no exception code"}, ${frame ?: "no native frame"}"
    }

    private const val TAG = "Crash"
    private const val SEEN = ".seen"
    private const val MOST_FILES = 5
    private const val MOST_BYTES = 4 * 1024 * 1024

    private val FILE = Regex("""hs_err_pid\d{1,10}\.log""")
    private val OURS = listOf("Command Line:", "java_command:")
    private val CODE = Regex("""^#\s{1,4}(EXCEPTION_[A-Z_]{1,40}|SIG[A-Z]{1,10})\s\((0x[0-9a-fA-F]{1,16})\)""")

    // A module's file name only: a slash or a backslash would be a path, and does not match.
    private val NATIVE_FRAME = Regex("""^#\s{1,4}([CV])\s{1,4}\[([A-Za-z0-9_.\-]{1,80})\+(0x[0-9a-fA-F]{1,16})]""")
}
