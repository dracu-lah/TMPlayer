package com.tmplayer.data

import com.tmplayer.platform.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Taking a finished file out of TDLib's cache and putting it in the Downloads folder, under a name
 * a person can read and every file system will accept.
 *
 * TDLib has no "keep this file" flag: anything in its files directory is cache, and its own GC or
 * TMPlayer's sweep may take it. A download is therefore a file moved out of there once it is
 * complete. On one volume that is a rename and costs nothing; across volumes it is a copy, done so
 * that a crash part way never leaves a file in Downloads that looks whole and is not. Which of the
 * two it is, is found by trying the rename: Android refuses to say what volume a file is on.
 *
 * Shared by the Android service, the desktop runner and the desktop's storage relocation, and
 * kept free of TDLib so it can be tested against real directories.
 */
object DownloadFiles {

    /**
     * How much is copied per call when the move has to copy.
     *
     * Small enough that progress moves visibly on a slow USB drive, and a long way under the 2 GiB
     * that one `transferTo` call has historically been unable to cross on some platforms.
     */
    const val CHUNK_BYTES = 64L * 1024 * 1024

    /**
     * The longest name written, in bytes of UTF-8.
     *
     * NTFS, exFAT and ext4 all stop at 255; the margin is room for a " (2)" and a ".part".
     */
    const val MAX_NAME_BYTES = 200

    /** What a copy in progress is called, beside where the finished file will be. */
    const val PART_SUFFIX = ".part"

    /** The name used when neither the title nor the file name has anything usable left in it. */
    const val FALLBACK_NAME = "video"

    /**
     * Moves [src] into [downloadsDir] as [name], or as "[name] (2)" and so on when that is taken.
     *
     * The file is first renamed into place, atomically, and [onProgress] hears once, with the
     * whole size. A rename counts only when the target is there at full size and [src] is gone,
     * since Android 6 and 7 report a failed rename as a success. Otherwise it is copied to
     * `<name>.part` in chunks of
     * [CHUNK_BYTES], with [onProgress] told after each, flushed to the device, checked for size,
     * renamed to its final name and only then is [src] deleted. A failure or a cancellation part
     * way removes the part file and leaves [src] where it was, so the move can simply be asked for
     * again.
     *
     * @param name a name from [safeName]; it is not cleaned again here.
     * @param placed runs once the file is in place under its final name, before a copied [src] is
     *   deleted and even if the move is cancelled by then: where the caller writes its record. When
     *   it throws, the move is undone and the failure goes on: a copy is removed, a renamed file is
     *   renamed back, and one that will not go back stays where it is.
     * @param onProgress bytes in place so far, and the total.
     * @param freeBytes room on the drive of [downloadsDir], asked only before a copy; null when
     *   it is not to be checked or cannot be.
     * @return the file as it now is, in [downloadsDir].
     * @throws IOException when [src] is missing or the move fails; [src] is untouched then.
     */
    suspend fun moveIntoDownloads(
        src: File,
        downloadsDir: File,
        name: String,
        transfer: Transfer = Transfer.Native,
        rename: Rename = Rename.Native,
        sameStore: (File, File) -> Boolean = ::sameStore,
        freeBytes: (File) -> Long? = { null },
        placed: suspend (File) -> Unit = {},
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        if (!src.isFile) throw FileNotFoundException("Nothing to move at ${src.absolutePath}")
        if (!downloadsDir.isDirectory && !downloadsDir.mkdirs() && !downloadsDir.isDirectory) {
            throw IOException("Could not create ${downloadsDir.absolutePath}")
        }
        val total = src.length()
        renamedInto(src, downloadsDir, name, total, rename, sameStore)?.let {
            onProgress(total, total)
            withContext(NonCancellable) {
                try {
                    placed(it)
                } catch (failure: Throwable) {
                    takeBack(it, src, total, rename)
                    throw failure
                }
            }
            return@withContext it
        }

        // Said before the card is half filled; the wording is the one a full drive gives.
        val free = freeBytes(downloadsDir)
        if (free != null && free < total) throw IOException("No space left: ${total - free} bytes short")

        // Claimed under [naming], so two moves at once never settle on one name.
        val (target, part) = synchronized(naming) {
            val target = freeName(downloadsDir, name)
            val part = File(downloadsDir, target.name + PART_SUFFIX)
            part.createNewFile()
            target to part
        }
        val moved: File
        try {
            copyInChunks(src, part, total, transfer, onProgress)
            if (part.length() != total) {
                throw IOException("Copied ${part.length()} of $total bytes of ${src.name}")
            }
            moved = putInPlace(part, target, rename)
        } catch (failure: Throwable) {
            val _ = runCatching { Files.deleteIfExists(part.toPath()) }
            throw failure
        }
        withContext(NonCancellable) {
            try {
                placed(moved)
            } catch (failure: Throwable) {
                // Only while the source is whole: otherwise the copy is the one file left.
                if (src.isFile && src.length() == total) {
                    if (runCatching { Files.deleteIfExists(moved.toPath()) }.isFailure) Logger.w(TAG, "The unrecorded copy ${moved.name} could not be removed")
                }
                throw failure
            }
        }
        // The download is whole and in place by now, so a source that will not go is logged rather
        // than thrown: failing here would report a finished download as a failed one. TDLib's own
        // delete, which the caller makes next, takes it anyway.
        if (!runCatching { Files.deleteIfExists(src.toPath()) }.getOrDefault(false) && src.exists()) {
            Logger.w(TAG, "Moved ${src.name} into Downloads but could not delete the original")
        }
        moved
    }

    /** Held from choosing a name in a folder to taking it: a rename replaces what has the name. */
    private val naming = Any()

    /**
     * Renames [src] to the free name in [dir] and returns it, or null when it has to be copied,
     * with [src] still whole.
     *
     * @throws IOException when the rename failed on one volume (where a copy would not go better),
     *   or left neither file whole.
     */
    private fun renamedInto(
        src: File,
        dir: File,
        name: String,
        total: Long,
        rename: Rename,
        sameStore: (File, File) -> Boolean,
    ): File? = synchronized(naming) {
        val target = freeName(dir, name)
        var failure: Exception? = null
        try {
            rename.move(src, target)
        } catch (e: Exception) {
            failure = e
        }
        if (arrived(src, target, total)) return target
        if (!src.isFile || src.length() != total) {
            throw IOException("Could not move ${src.name} to ${target.name}", failure)
        }
        // Where the store is known (desktop), only a rename across volumes is answered by a copy.
        // Android never says, so any refusal there is.
        val refused = failure
        if (refused != null && refused !is AtomicMoveNotSupportedException && sameStore(src, dir)) throw refused
        null
    }

    /** Renames [moved] back to [src]. It is the only copy, so whatever happens it is never deleted. */
    private fun takeBack(moved: File, src: File, size: Long, rename: Rename) = synchronized(naming) {
        val failure = if (src.exists()) null else runCatching { rename.move(moved, src) }.exceptionOrNull()
        if (!arrived(moved, src, size)) Logger.w(TAG, "${moved.name} could not go back and stays in Downloads", failure)
    }

    /**
     * The file a move of [name] into [dir] may have left unrecorded: the first of "name",
     * "name (2)" and so on, as [freeName] takes them, that is [size] bytes long and not in
     * [recorded]. Null for an unknown [size].
     */
    fun unrecorded(dir: File, name: String, size: Long, recorded: Collection<String>): File? {
        if (size <= 0) return null
        val taken = recorded.mapTo(HashSet()) { File(it).absolutePath }
        return generateSequence(1) { it + 1 }
            .map { numbered(dir, name, it) }
            .takeWhile { it.exists() || File(dir, it.name + PART_SUFFIX).exists() }
            .firstOrNull { it.isFile && it.length() == size && it.absolutePath !in taken }
    }

    private fun arrived(from: File, to: File, size: Long): Boolean = to.isFile && to.length() == size && !from.exists()

    /**
     * Gives the whole [part] file its final name, [target], or the next free one if that has been
     * taken since, and returns where it is.
     *
     * @throws IOException when the file is not there under the new name; a rename reporting success
     *   is not enough (Android 6 and 7).
     */
    fun putInPlace(part: File, target: File, rename: Rename = Rename.Native): File = synchronized(naming) {
        val size = part.length()
        val to = if (target.exists()) freeName(target.absoluteFile.parentFile ?: target, target.name) else target
        try {
            rename.move(part, to)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(part.toPath(), to.toPath())
        }
        if (!arrived(part, to, size)) throw IOException("Could not rename ${part.name} to ${to.name}")
        to
    }

    /** One rename. [Native] is an atomic move; a seam so a test can make it fail as Android does. */
    fun interface Rename {
        fun move(from: File, to: File)

        companion object {
            val Native = Rename { from, to -> Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE) }
        }
    }

    /**
     * How one chunk goes from the source to the part file. [Native] is `transferTo`, which on a
     * phone with little address space left can fail to map the file ("Map failed", or an
     * [OutOfMemoryError] straight out of it); the copy then carries on from where it stopped with
     * a small heap buffer, which is slower and cannot fail that way. A seam so a test can force it.
     */
    fun interface Transfer {
        fun send(input: FileChannel, position: Long, count: Long, output: FileChannel): Long

        companion object {
            val Native = Transfer { input, position, count, output -> input.transferTo(position, count, output) }
        }
    }

    /** The heap buffer of the fallback copy: small enough for any heap a phone gives an app. */
    private const val FALLBACK_BUFFER_BYTES = 256 * 1024

    private fun isMapFailure(failure: Throwable): Boolean =
        failure is OutOfMemoryError ||
            (failure is IOException && generateSequence<Throwable>(failure) { it.cause }
                .any { it is OutOfMemoryError || it.message?.contains("Map failed", ignoreCase = true) == true })

    private suspend fun copyInChunks(
        src: File,
        part: File,
        total: Long,
        transfer: Transfer,
        onProgress: (Long, Long) -> Unit,
    ) {
        FileChannel.open(src.toPath(), StandardOpenOption.READ).use { input ->
            FileChannel.open(
                part.toPath(),
                StandardOpenOption.WRITE,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
            ).use { output ->
                var position = 0L
                var stalls = 0
                var buffered = false
                while (position < total) {
                    currentCoroutineContext().ensureActive()
                    val sent = if (buffered) {
                        copyBuffered(input, output, position, minOf(CHUNK_BYTES, total - position))
                    } else {
                        try {
                            transfer.send(input, position, minOf(CHUNK_BYTES, total - position), output)
                        } catch (failure: Throwable) {
                            if (!isMapFailure(failure)) throw failure
                            Logger.w(TAG, "transferTo could not map ${src.name}, copying through a buffer", failure)
                            buffered = true
                            // Whatever the failed call wrote before it stopped is in place: carry on from there.
                            position = output.position()
                            continue
                        }
                    }
                    if (sent <= 0) {
                        // transferTo may legitimately return nothing once; a file that keeps
                        // returning nothing has shrunk under the copy, and looping on it would hang.
                        if (++stalls > MAX_STALLS) throw IOException("${src.name} stopped at $position of $total bytes")
                        continue
                    }
                    stalls = 0
                    position += sent
                    onProgress(position, total)
                }
                output.force(true)
            }
        }
    }

    /** Copies up to [count] bytes from [position] through a small heap buffer; the bytes copied. */
    private suspend fun copyBuffered(input: FileChannel, output: FileChannel, position: Long, count: Long): Long {
        val buffer = java.nio.ByteBuffer.allocate(FALLBACK_BUFFER_BYTES)
        var done = 0L
        while (done < count) {
            currentCoroutineContext().ensureActive()
            buffer.clear()
            buffer.limit(minOf(buffer.capacity().toLong(), count - done).toInt())
            val read = input.read(buffer, position + done)
            if (read <= 0) break
            buffer.flip()
            while (buffer.hasRemaining()) output.write(buffer)
            done += read
        }
        return done
    }

    /**
     * Whether [a] and [b] are on the same file store, so that a move between them is a rename.
     * Always false on Android, which refuses the question.
     *
     * Either may not exist yet; its nearest existing parent is asked instead. False whenever the
     * answer cannot be had, since assuming a copy is merely slower and assuming a rename can fail.
     */
    fun sameStore(a: File, b: File): Boolean = runCatching {
        val storeA = Files.getFileStore(existingAncestor(a).toPath())
        val storeB = Files.getFileStore(existingAncestor(b).toPath())
        storeA == storeB
    }.getOrDefault(false)

    private fun existingAncestor(file: File): File {
        var current: File? = file.absoluteFile
        while (current != null && !current.exists()) current = current.parentFile
        return current ?: file.absoluteFile
    }

    /**
     * A file name for a download, built from what the video is called.
     *
     * [title] is preferred, being what the viewer saw on the tile; [originalName], the name the
     * file had on Telegram, supplies the extension and stands in when the title is blank. Every
     * character Windows, macOS or Linux refuses in a name is replaced with a space, whitespace is
     * collapsed, leading and trailing dots and spaces go (Windows silently drops the trailing ones,
     * which would make two names the same), a reserved device name such as `CON` or `com1` gets an
     * underscore, and the whole is cut to [MAX_NAME_BYTES] of UTF-8 without splitting a character.
     */
    fun safeName(title: String, originalName: String = ""): String {
        // A title's last dot is as likely to be "S01E02.1080p" as an extension, so one is taken from
        // the title only when it is a container a video actually comes in.
        val extension = extensionOf(originalName)
            ?: extensionOf(title)?.takeIf { it.lowercase() in VIDEO_EXTENSIONS }
        val suffix = extension?.let { ".$it" }.orEmpty()
        val stemSource = title.ifBlank { originalName }
            .let { if (suffix.isNotEmpty() && it.endsWith(suffix, ignoreCase = true)) it.dropLast(suffix.length) else it }
        var stem = clean(stemSource)
        if (stem.isEmpty()) stem = clean(originalName.substringBeforeLast('.', originalName))
        if (stem.isEmpty()) stem = FALLBACK_NAME
        if (stem.substringBefore('.').trimEnd().uppercase() in RESERVED) stem += "_"
        stem = truncateUtf8(stem, MAX_NAME_BYTES - suffix.toByteArray(Charsets.UTF_8).size)
            .trimEnd(' ', '.')
            .ifEmpty { FALLBACK_NAME }
        // Never a name that reads as a copy in progress, which [sweepParts] would take.
        val result = stem + suffix
        return if (result.endsWith(PART_SUFFIX, ignoreCase = true)) result.dropLast(PART_SUFFIX.length) + " part" else result
    }

    /**
     * Deletes the part files a killed copy left in [dir], which must be a folder only TMPlayer
     * writes: "name.mkv.part", last written before [olderThanMs] and not listed in [keep]. Call
     * only while no move runs.
     *
     * @return how many went.
     */
    fun sweepParts(dir: File, olderThanMs: Long, keep: Set<String> = emptySet()): Int =
        dir.listFiles().orEmpty().count { file ->
            val name = file.name
            name.endsWith(PART_SUFFIX) &&
                extensionOf(name.removeSuffix(PART_SUFFIX))?.lowercase() in VIDEO_EXTENSIONS &&
                file.isFile && file.lastModified() in 1 until olderThanMs &&
                file.absolutePath !in keep && file.delete()
        }

    /**
     * [name] in [dir] if nothing is there by that name, else the first free "name (2).ext",
     * "name (3).ext" and so on. A part file left by an interrupted copy counts as taken too, so a
     * new download never writes over one a resumed move is about to finish.
     */
    fun freeName(dir: File, name: String): File =
        generateSequence(1) { it + 1 }
            .map { numbered(dir, name, it) }
            .first { !it.exists() && !File(dir, it.name + PART_SUFFIX).exists() }

    /** [name] in [dir] as the [n]th of its name: itself, then "name (2).ext" and so on. */
    private fun numbered(dir: File, name: String, n: Int): File {
        if (n == 1) return File(dir, name)
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        return File(dir, "${name.substring(0, dot)} ($n)${name.substring(dot)}")
    }

    /** The extension, if the name has a plausible one: letters and digits, one to eight of them. */
    private fun extensionOf(name: String): String? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        val extension = name.substring(dot + 1)
        return extension.takeIf { it.length <= 8 && it.all { c -> c.isLetterOrDigit() && c.code < 128 } }
    }

    private fun clean(raw: String): String = buildString {
        for (c in raw) append(if (c in FORBIDDEN || c.code < 0x20 || c.code == 0x7F) ' ' else c)
    }.replace(WHITESPACE, " ").trim(' ', '.')

    /** Cut to at most [maxBytes] of UTF-8, never through the middle of a character. */
    private fun truncateUtf8(text: String, maxBytes: Int): String {
        if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return text
        val out = StringBuilder()
        var used = 0
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            val chars = Character.charCount(codePoint)
            val bytes = text.substring(i, i + chars).toByteArray(Charsets.UTF_8).size
            if (used + bytes > maxBytes) break
            out.append(text, i, i + chars)
            used += bytes
            i += chars
        }
        return out.toString()
    }

    private val VIDEO_EXTENSIONS = setOf(
        "mkv", "mp4", "m4v", "mov", "avi", "webm", "ts", "m2ts", "wmv", "flv", "mpg", "mpeg", "3gp", "ogv",
    )

    private const val TAG = "DownloadFiles"
    private const val MAX_STALLS = 3
    private const val FORBIDDEN = "<>:\"/\\|?*"
    private val WHITESPACE = Regex("\\s+")

    /** Names Windows keeps for devices, with or without an extension after them. */
    private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") +
        (1..9).map { "COM$it" } + (1..9).map { "LPT$it" }
}
