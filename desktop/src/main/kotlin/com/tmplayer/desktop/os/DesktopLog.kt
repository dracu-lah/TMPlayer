package com.tmplayer.desktop.os

import com.tmplayer.data.TdlibWarnings
import com.tmplayer.platform.KeptLog
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.PrintStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Keeps standard error in a file as well, `<data>/logs/tmplayer.log`, with the run before it as
 * `tmplayer.1.log`.
 *
 * The Windows launcher is a GUI program with no console, so whatever the app printed (every
 * [com.tmplayer.platform.Logger] line, and the stack trace of a crash) used to go nowhere: a launch
 * that died before its window showed left no trace at all. Uncaught exceptions on any thread are
 * written here too, with their thread's name.
 */
object DesktopLog {

    private const val NAME = "tmplayer.log"
    private const val PREVIOUS = "tmplayer.1.log"
    private const val TDLIB = "tdlib.log"
    private const val FORGET = "tdlib.forget"
    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

    /** Bigger than this and the file starts again, so a long session cannot fill the disk. */
    private const val MAX_BYTES = 8L * 1024 * 1024

    @Volatile
    var file: File? = null
        private set

    fun install(dir: File) {
        val log = runCatching {
            dir.mkdirs()
            val current = File(dir, NAME)
            if (current.exists()) {
                val previous = File(dir, PREVIOUS)
                previous.delete()
                current.renameTo(previous)
            }
            current
        }.getOrNull() ?: return
        val out = runCatching { CappedStream(log, MAX_BYTES) }.getOrNull() ?: return
        file = log
        // TDLib writes to standard error below Java, so it gets a file of its own here.
        KeptLog.tdlibLogPath = File(dir, TDLIB).absolutePath
        if (File(dir, FORGET).exists()) forgetTdlib(dir)
        KeptLog.onSignOut = { forgetTdlib(dir) }
        val console = System.err
        System.setErr(PrintStream(Tee(console, out), true, Charsets.UTF_8))
        System.err.println("TMPlayer ${System.getProperty("jpackage.app-version") ?: "dev"} started ${LocalDateTime.now()}")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            System.err.println("E/Crash: uncaught on ${thread.name}")
            error.printStackTrace()
            System.err.flush()
            previous?.uncaughtException(thread, error)
        }
    }

    /**
     * The last [max] lines written, for "Save logs" (CP59): the run before this one first, since a
     * report often follows a crash and a restart, then this run's, then what TDLib said about its
     * connection ([TdlibWarnings]). Empty when there is no log.
     */
    fun recentLines(max: Int): List<String> {
        val current = file ?: return emptyList()
        val _ = runCatching { System.err.flush() }
        val previous = File(current.parentFile, PREVIOUS)
        val lines = buildList {
            if (previous.isFile) { val _ = runCatching { addAll(previous.readLines(Charsets.UTF_8)) } }
            if (current.isFile) { val _ = runCatching { addAll(current.readLines(Charsets.UTF_8)) } }
        }
        // TDLib moves a full file to ".old" and starts another.
        val tdlib = TdlibWarnings.inFile(
            listOf("$TDLIB.old", TDLIB).flatMap { name ->
                runCatching { File(current.parentFile, name).readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            },
        ) { CLOCK.format(Instant.ofEpochSecond(it)) }
        return lines.takeLast((max - tdlib.size).coerceAtLeast(0)) + tdlib
    }

    /**
     * Deletes TDLib's raw log in [dir], on a sign out. Its lines cannot be told apart by account, so
     * any sign out takes them all. TDLib may hold a file open (Windows then refuses the delete): it
     * is emptied instead, and if that fails too a marker has the next start try again.
     */
    internal fun forgetTdlib(dir: File, delete: (File) -> Boolean = File::delete, empty: (File) -> Unit = ::truncate) {
        val left = listOf(TDLIB, "$TDLIB.old").map { File(dir, it) }.filterNot { file ->
            runCatching { !file.exists() || delete(file) }.getOrDefault(false) ||
                runCatching { empty(file) }.isSuccess
        }
        val marker = File(dir, FORGET)
        val _ = runCatching { if (left.isEmpty()) marker.delete() else marker.createNewFile() }
    }

    private fun truncate(file: File) = FileOutputStream(file).close()

    private class Tee(private val a: OutputStream, private val b: OutputStream) : OutputStream() {
        override fun write(b0: Int) {
            val _ = runCatching { a.write(b0) }
            val _ = runCatching { b.write(b0) }
        }

        override fun write(bytes: ByteArray, off: Int, len: Int) {
            val _ = runCatching { a.write(bytes, off, len) }
            val _ = runCatching { b.write(bytes, off, len) }
        }

        override fun flush() {
            val _ = runCatching { a.flush() }
            val _ = runCatching { b.flush() }
        }
    }

    /** Appends until [max] bytes, then empties the file and carries on. */
    private class CappedStream(private val target: File, private val max: Long) : OutputStream() {
        private var stream = FileOutputStream(target, true)
        private var written = target.length()

        @Synchronized
        override fun write(b: Int) {
            roll(1)
            stream.write(b)
            written++
        }

        @Synchronized
        override fun write(bytes: ByteArray, off: Int, len: Int) {
            roll(len)
            stream.write(bytes, off, len)
            written += len
        }

        @Synchronized
        override fun flush() = stream.flush()

        private fun roll(next: Int) {
            if (written + next <= max) return
            stream.close()
            stream = FileOutputStream(target, false)
            written = 0
        }
    }
}
