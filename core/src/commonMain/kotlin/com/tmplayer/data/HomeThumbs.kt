package com.tmplayer.data

import java.io.File
import kotlinx.coroutines.launch

/**
 * Home's thumbnails kept on the disk under Telegram's stable id of each picture
 * ([MediaItem.thumbnailKey], `file.remote.uniqueId`), so a cold start draws its tiles sharp on the
 * first frame, before Telegram has answered (SP1, 2026-12-08, as the web app keeps its pictures).
 *
 * TDLib's own file ids change every process ([FileIdScope]), so a picture TDLib already has on the
 * disk could not be named until each row's read came back, and Home showed blurred previews for
 * seconds. The stable id names the same picture in any process; a copy is kept here, in the
 * platform's cache folder, one folder per profile ([Accounts.scopedFile], HX88): another profile's
 * pictures are never looked up, and a profile's folder goes with its sign out ([HomeCache.clear])
 * and its removal. Capped at [capBytes] (30 MB, 15 MB on a television), the least recently used
 * going first; Free up space's Pictures and the system's cache clear empty it.
 *
 * Nothing is trusted: a key that could not be a file name is never used ([validKey]), and a file
 * that does not decode is dropped by the caller ([forget]).
 */
object HomeThumbs {

    /** Where the profiles' folders live; null (a test, iOS, a build that never set it) keeps nothing. */
    @Volatile
    var dir: File? = null

    /** The most the folders together may hold. */
    @Volatile
    var capBytes: Long = CAP_BYTES

    const val CAP_BYTES = 30L * 1024 * 1024
    const val CAP_BYTES_TV = 15L * 1024 * 1024

    /** A picture larger than this is not a thumbnail, and is not kept. */
    const val MAX_FILE_BYTES = 1L * 1024 * 1024

    /** Trimmed to this share of [capBytes], so the next few writes do not each trim again. */
    private const val TRIM_TO_PERCENT = 80

    /** Telegram's unique ids are base64url, a couple of dozen characters. */
    private val KEY = Regex("[A-Za-z0-9_-]{4,100}")

    private const val STEM = "home-thumbs"
    private const val TEMP = ".tmp"

    init {
        // A removed profile's pictures go with its folders (HX88): "" is the adopted profile's own name.
        Accounts.onPurge { folder -> clear(folder.ifEmpty { null }) }
    }

    /** Whether [key] can name a kept picture: Telegram's alphabet and length, nothing a path could be made of. */
    fun validKey(key: String?): Boolean = key != null && KEY.matches(key)

    /**
     * The file name for [key]: its characters in hexadecimal, since a case-insensitive disk (Windows,
     * macOS) would take two ids differing only in case for one file, and draw the wrong picture.
     */
    internal fun fileName(key: String): String = buildString(key.length * 2) {
        for (c in key) {
            val code = c.code
            append(HEX[code shr 4 and 0xF])
            append(HEX[code and 0xF])
        }
    }

    private const val HEX = "0123456789abcdef"

    /** [folder]'s own folder: the adopted profile's is `home-thumbs`, another's `home-thumbs-<folder>`. */
    private fun folderOf(base: File, folder: String?): File = Accounts.scopedFile(File(base, STEM), folder)

    /**
     * The kept copy of [key] for the profile of [stamp], or null. Touched, so the pictures in use are
     * the last to go. Call off the main thread.
     */
    fun find(key: String, stamp: AccountStamp = Accounts.stamp): File? {
        val base = dir ?: return null
        if (!validKey(key)) return null
        val file = File(folderOf(base, stamp.folder), fileName(key))
        if (!file.isFile) return null
        val _ = runCatching { file.setLastModified(System.currentTimeMillis()) }
        return file
    }

    /**
     * Keeps a copy of [source], the picture [key] names, for the profile of [stamp]. Skipped for a
     * bad key, a missing or oversized file, one already kept, or a profile no longer open. Written
     * through a temporary file, so a write cut short leaves nothing half there. Call off the main thread.
     */
    fun keep(key: String, source: File, stamp: AccountStamp = Accounts.stamp) {
        val base = dir ?: return
        if (!validKey(key) || !stamp.isCurrent) return
        val size = runCatching { source.length() }.getOrDefault(0L)
        if (size <= 0L || size > MAX_FILE_BYTES || size > capBytes) return
        val folder = folderOf(base, stamp.folder)
        val target = File(folder, fileName(key))
        if (target.isFile) return
        val written = runCatching {
            folder.mkdirs()
            val temp = File(folder, target.name + "." + System.nanoTime().toString(36) + TEMP)
            source.copyTo(temp, overwrite = true)
            temp.renameTo(target) || run {
                val _ = temp.delete()
                false
            }
        }.getOrDefault(false)
        if (!written) return
        val over = synchronized(this) {
            if (total < 0) total = measure(base) else total += size
            total > capBytes
        }
        if (over) trim(base)
    }

    /** Drops the kept copy of [key], for a file that did not decode. */
    fun forget(key: String, stamp: AccountStamp = Accounts.stamp) {
        val base = dir ?: return
        if (!validKey(key)) return
        val file = File(folderOf(base, stamp.folder), fileName(key))
        val size = runCatching { file.length() }.getOrDefault(0L)
        if (runCatching { file.delete() }.getOrDefault(false)) synchronized(this) { if (total >= 0) total -= size }
    }

    /** What every profile's kept pictures take on the disk, for Storage's Pictures. */
    fun bytes(): Long {
        val base = dir ?: return 0L
        return measure(base)
    }

    /** Every profile's kept pictures gone: Free up space's Pictures. Call off the main thread. */
    fun clearAll() {
        val base = dir ?: return
        folders(base).forEach { if (it.name.startsWith("$STEM.gone.")) remove(it) else empty(it) }
        synchronized(this) { total = -1 }
    }

    /**
     * The kept pictures of the profile in [folder] gone (null: the adopted profile): its sign out or
     * removal. Cheap on any thread: the folder is renamed away at once, so nothing in it is found
     * again, and emptied in the background ([Background]); one left by a process that ended first
     * is counted and trimmed with the rest, and emptied by [clearAll].
     */
    fun clear(folder: String?) {
        val base = dir ?: return
        val own = folderOf(base, folder)
        synchronized(this) { total = -1 }
        if (!own.isDirectory) return
        val gone = File(base, "$STEM.gone.${System.nanoTime().toString(36)}")
        if (runCatching { own.renameTo(gone) }.getOrDefault(false)) {
            com.tmplayer.platform.Background.scope.launch { remove(gone) }
        } else {
            empty(own)
        }
    }

    /** What the folders hold, as last counted and written since; -1 before the first count. */
    private var total = -1L

    /** Every profile's folder, and any being emptied after a [clear]. */
    private fun folders(base: File): List<File> =
        base.listFiles()?.filter { it.isDirectory && it.name.startsWith(STEM) }.orEmpty()

    private fun pictures(base: File): List<File> = folders(base).flatMap { folder -> folder.listFiles()?.filter { it.isFile }.orEmpty() }

    private fun measure(base: File): Long = runCatching { pictures(base).sumOf { it.length() } }.getOrDefault(0L)

    private fun empty(folder: File) {
        val _ = runCatching { folder.listFiles()?.forEach { val _ = it.delete() } }
    }

    private fun remove(folder: File) {
        empty(folder)
        val _ = runCatching { folder.delete() }
    }

    /** The least recently used pictures, across the profiles, deleted until the folders are under [TRIM_TO_PERCENT] of [capBytes]. */
    private fun trim(base: File) {
        val all = runCatching { pictures(base) }.getOrDefault(emptyList())
        // Read once: a file touched while this sorts would break the sort's contract.
        val dated = all.map { it to runCatching { it.lastModified() }.getOrDefault(0L) }
            .sortedBy { it.second }
        var left = dated.sumOf { (file, _) -> runCatching { file.length() }.getOrDefault(0L) }
        val goal = capBytes * TRIM_TO_PERCENT / 100
        for ((file, _) in dated) {
            if (left <= goal) break
            // A temporary file left by a write cut short goes too.
            val size = runCatching { file.length() }.getOrDefault(0L)
            if (runCatching { file.delete() }.getOrDefault(false)) left -= size
        }
        synchronized(this) { total = left }
    }

    /** Forgets the running count, for tests that change [dir]. */
    fun resetForTest() {
        synchronized(this) { total = -1 }
    }
}
