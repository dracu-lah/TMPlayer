package com.tmplayer.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Free up space's figures measured on the disk, for the phone, the television and the desktop
 * (Q2, user reports after 1.29.2: "the numbers aren't real").
 *
 * Pictures used to be a remainder: TDLib's quick estimate of its whole cache less the videos the
 * records name. Every byte nothing else claimed was called a picture: a stray video, a desktop
 * download still in TDLib's cache, and the estimate's own drift. Clearing pictures deletes none of
 * those, so the figure did not drop and the line after the run still said it had freed it all.
 * Here pictures are what the picture folders hold, and what a clear freed is measured again
 * after it, not repeated from the figure the row showed.
 */
object StorageLedger {

    /**
     * TDLib's folders for the kinds [Td.clearPicturesAndPreviews] deletes: photos, thumbnails,
     * profile photos, stickers, music and stories. TDLib keeps some under its database folder and
     * some under its files folder, so both are looked in. Video notes are left out: the watch
     * cache's walk lists them as unmatched files ([WatchCacheRules.MEDIA_DIRECTORIES]), and a file
     * is counted in one group only.
     */
    val PICTURE_DIRECTORIES = listOf("photos", "thumbnails", "profile_photos", "stickers", "music", "stories")

    /**
     * The bytes the file system has given a file, or null where that cannot be read. The JVM
     * cannot; Android installs its own (`st_blocks`), see [sizeOf].
     */
    @Volatile
    var allocated: (File) -> Long? = { null }

    /**
     * What a file takes on the disk: its length, or less where the file system gave it less. A
     * stream that skipped ahead leaves a file as long as the video with holes in it, and the holes
     * are not space. Never more than the length, so a small file is not rounded up to a block,
     * and the length where no block is given at all: a file that small is kept inside its entry
     * (ext4, f2fs and btrfs inline data). Zero for a file that went in the meantime.
     */
    fun sizeOf(file: File): Long {
        val length = runCatching { file.length() }.getOrDefault(0L).coerceAtLeast(0L)
        val given = runCatching { allocated(file) }.getOrNull() ?: return length
        return if (given <= 0) length else minOf(length, given)
    }

    /** What TDLib's picture folders under [roots] hold. A folder reached twice is counted once. */
    fun pictureBytes(roots: List<File>): Long =
        roots.flatMap { root -> PICTURE_DIRECTORIES.map { File(root, it) } }
            .filter { it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
            .sumOf { folder -> runCatching { folder.walkTopDown().filter { it.isFile }.sumOf(::sizeOf) }.getOrDefault(0L) }

    /**
     * [entries] with one entry per file on the disk: the first of those [fileId] says are the same
     * file, and none that holds nothing. Two records can name one file (the same video in two
     * chats); counting both would show the file twice and promise to free it twice.
     */
    fun <T> oncePerFile(entries: List<T>, fileId: (T) -> Int, bytes: (T) -> Long): List<T> =
        entries.filter { bytes(it) > 0 }.distinctBy(fileId)

    /** What [clear] gave back: [measure] before less [measure] after, never below zero. */
    suspend fun freedBy(measure: suspend () -> Long, clear: suspend () -> Unit): Long {
        val before = measure()
        clear()
        return (before - measure()).coerceAtLeast(0L)
    }

    /** TDLib's picture folders for the open profile ([pictureBytes] over its two folders). */
    fun tdPictures(): Long = pictureBytes(Td.paths?.let { listOf(it.databaseDir, it.filesDir) }.orEmpty())

    /** The pictures TMPlayer keeps itself: online posters, Home's thumbnails ([HomeThumbs]), preview frames ([PreviewStore]). */
    fun ownPictures(): Long =
        runCatching { com.tmplayer.online.OnlineMetadata.current?.imageBytes() ?: 0L }.getOrDefault(0L) +
            runCatching { HomeThumbs.bytes() }.getOrDefault(0L) +
            runCatching { PreviewStore.bytes() }.getOrDefault(0L)

    /** Every picture Free up space's Pictures clears: [tdPictures] and [ownPictures]. */
    suspend fun pictures(): Long = withContext(Dispatchers.IO) { tdPictures() + ownPictures() }

    /** Free up space's Pictures: all of [pictures] cleared, returning what that really freed. */
    suspend fun clearPictures(): Long = withContext(Dispatchers.IO) {
        freedBy(::pictures) {
            val _ = runCatching { Td.clearPicturesAndPreviews() }
            val _ = runCatching { com.tmplayer.online.OnlineMetadata.current?.purgeImages() }
            val _ = runCatching { HomeThumbs.clearAll() }
            val _ = runCatching { PreviewStore.clearAll() }
        }
    }
}
