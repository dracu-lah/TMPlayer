package com.tmplayer.data

import java.io.File

/**
 * Our own storyboard's frames on the disk (TP1, 2026-12-08): the small JPEGs the player made from
 * the downloaded part of a video while it played, one about every ten seconds
 * ([PreviewFrames.OWN_STEP_MS]), so the seek bar has real pictures of a video watched before even
 * once TDLib has let go of its bytes.
 *
 * One folder per profile ([Accounts.scopedFile], HX88) in the platform's cache folder, each frame
 * named by its video ([videoKey]) and its slot. Capped at [capBytes] (20 MB, every profile
 * together), the least recently used going first. Emptied with the watch cache (its Clear), by
 * Free up space's Pictures and the system's cache clear (it lives in the cache folder), and a
 * profile's own with its sign out and removal.
 *
 * Nothing on the disk is trusted: a name that is not one of ours is skipped, and a frame that does
 * not decode is dropped by the caller ([forget]).
 */
object PreviewStore {

    /** Where the profiles' folders live; null (a test, iOS, a build that never set it) keeps nothing. */
    @Volatile
    var dir: File? = null

    /** The most the folders together may hold. */
    @Volatile
    var capBytes: Long = PreviewFrames.DISK_CAP_BYTES

    /** A frame larger than this is not one of ours, and is not kept. */
    const val MAX_FILE_BYTES = 256L * 1024

    /** Trimmed to this share of [capBytes], so the next few writes do not each trim again. */
    private const val TRIM_TO_PERCENT = 80

    private const val STEM = "preview-frames"
    private const val EXT = ".jpg"
    private val KEY = Regex("[0-9n]{1,20}_[0-9]{1,12}_[0-9]{1,15}")
    private val NAME = Regex("([0-9n]{1,20}_[0-9]{1,12}_[0-9]{1,15})_([0-9]{1,12})\\.jpg")

    init {
        // A removed profile's frames go with its folders (HX88): "" is the adopted profile's own name.
        Accounts.onPurge { folder -> clear(folder.ifEmpty { null }) }
    }

    /**
     * The name of one video's frames within a profile: its chat, its message and its size, so an
     * edited message holding another file is not shown the old one's frames. Null for a video
     * with no message (a file opened from the disk): those get frames in memory only.
     */
    fun videoKey(chatId: Long, messageId: Long, sizeBytes: Long): String? {
        if (messageId <= 0 || sizeBytes <= 0 || chatId == 0L) return null
        val chat = if (chatId < 0) "n${-chatId}" else chatId.toString()
        return "${chat}_${messageId}_$sizeBytes".takeIf { KEY.matches(it) }
    }

    private fun folderOf(base: File, folder: String?): File = Accounts.scopedFile(File(base, STEM), folder)

    private fun fileOf(base: File, key: String, slotMs: Long, stamp: AccountStamp): File =
        File(folderOf(base, stamp.folder), "${key}_$slotMs$EXT")

    /** The slots of [key] kept for the profile of [stamp]. Call off the main thread. */
    fun slots(key: String, stamp: AccountStamp = Accounts.stamp): Set<Long> {
        val base = dir ?: return emptySet()
        if (!KEY.matches(key)) return emptySet()
        val names = runCatching { folderOf(base, stamp.folder).list() }.getOrNull() ?: return emptySet()
        val out = HashSet<Long>()
        for (name in names) {
            val match = NAME.matchEntire(name) ?: continue
            if (match.groupValues[1] != key) continue
            match.groupValues[2].toLongOrNull()?.let(out::add)
        }
        return out
    }

    /** The kept frame of [key] at [slotMs], touched so the frames in use are the last to go; null for none. */
    fun read(key: String, slotMs: Long, stamp: AccountStamp = Accounts.stamp): ByteArray? {
        val base = dir ?: return null
        if (!KEY.matches(key) || slotMs < 0) return null
        val file = fileOf(base, key, slotMs, stamp)
        val size = runCatching { file.length() }.getOrDefault(0L)
        if (size <= 0L || size > MAX_FILE_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val _ = runCatching { file.setLastModified(System.currentTimeMillis()) }
        return bytes
    }

    /**
     * Keeps [bytes], the frame of [key] at [slotMs], for the profile of [stamp]. Skipped for a bad
     * key, an empty or oversized frame, or a profile no longer open. Written through a temporary
     * file, so a write cut short leaves nothing half there. Call off the main thread.
     */
    fun keep(key: String, slotMs: Long, bytes: ByteArray, stamp: AccountStamp = Accounts.stamp) {
        val base = dir ?: return
        if (!KEY.matches(key) || slotMs < 0 || !stamp.isCurrent) return
        val size = bytes.size.toLong()
        if (size <= 0L || size > MAX_FILE_BYTES || size > capBytes) return
        val target = fileOf(base, key, slotMs, stamp)
        val folder = target.parentFile ?: return
        val written = runCatching {
            folder.mkdirs()
            val temp = File(folder, target.name + "." + System.nanoTime().toString(36) + ".tmp")
            temp.writeBytes(bytes)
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

    /**
     * The video's frames for this profile when it may be kept on the disk
     * ([PreviewFrames.mayKeepOnDisk]): the key, else null and its frames stay in memory. A video
     * joined from pieces has no key of its own.
     */
    fun keyIfSavable(savable: Boolean?, joined: Boolean, chatId: Long, messageId: Long, sizeBytes: Long): String? =
        if (joined || !PreviewFrames.mayKeepOnDisk(savable)) null else videoKey(chatId, messageId, sizeBytes)

    /**
     * Every kept frame of these messages gone, for the profile of [stamp]: deleted from the chat,
     * or found to be protected (content protection) after its frames were kept. Call off the main thread.
     */
    fun forgetMessages(chatId: Long, messageIds: Collection<Long>, stamp: AccountStamp = Accounts.stamp) {
        val base = dir ?: return
        if (messageIds.isEmpty()) return
        val prefixes = messageIds.mapNotNull { id -> videoKey(chatId, id, 1)?.removeSuffix("_1")?.plus("_") }.toSet()
        if (prefixes.isEmpty()) return
        val folder = folderOf(base, stamp.folder)
        val names = runCatching { folder.list() }.getOrNull() ?: return
        var freed = 0L
        for (name in names) {
            if (prefixes.none { name.startsWith(it) }) continue
            val file = File(folder, name)
            val size = file.length()
            if (file.delete()) freed += size
        }
        if (freed > 0) synchronized(this) { if (total >= 0) total -= freed }
    }

    /** Drops a kept frame that did not decode. */
    fun forget(key: String, slotMs: Long, stamp: AccountStamp = Accounts.stamp) {
        val base = dir ?: return
        if (!KEY.matches(key)) return
        val file = fileOf(base, key, slotMs, stamp)
        val size = file.length()
        if (file.delete()) synchronized(this) { if (total >= 0) total -= size }
    }

    /** What every profile's frames take on the disk, for Storage's pictures. */
    fun bytes(): Long {
        val base = dir ?: return 0L
        return measure(base)
    }

    /** Every profile's frames gone: Free up space's Pictures. Call off the main thread. */
    fun clearAll() {
        val base = dir ?: return
        folders(base).forEach(::remove)
        synchronized(this) { total = -1 }
    }

    /** The frames of the profile in [folder] gone (null: the adopted profile): its watch cache clear, sign out or removal. */
    fun clear(folder: String?) {
        val base = dir ?: return
        remove(folderOf(base, folder))
        synchronized(this) { total = -1 }
    }

    /** What the folders hold, as last counted and written since; -1 before the first count. */
    private var total = -1L

    private fun folders(base: File): List<File> =
        base.listFiles()?.filter { it.isDirectory && it.name.startsWith(STEM) }.orEmpty()

    private fun frames(base: File): List<File> = folders(base).flatMap { folder -> folder.listFiles()?.filter { it.isFile }.orEmpty() }

    private fun measure(base: File): Long = runCatching { frames(base).sumOf { it.length() } }.getOrDefault(0L)

    private fun remove(folder: File) {
        val _ = runCatching {
            folder.listFiles()?.forEach { val _ = it.delete() }
            folder.delete()
        }
    }

    /** The least recently used frames, across the profiles, deleted until the folders are under [TRIM_TO_PERCENT] of [capBytes]. */
    private fun trim(base: File) {
        val all = runCatching { frames(base) }.getOrDefault(emptyList())
        // Read once: a file touched while this sorts would break the sort's contract.
        val dated = all.map { it to it.lastModified() }.sortedBy { it.second }
        var left = dated.sumOf { (file, _) -> file.length() }
        val goal = capBytes * TRIM_TO_PERCENT / 100
        for ((file, _) in dated) {
            if (left <= goal) break
            val size = file.length()
            if (file.delete()) left -= size
        }
        synchronized(this) { total = left }
    }

    /** Forgets the running count, for tests that change [dir]. */
    fun resetForTest() {
        synchronized(this) { total = -1 }
    }
}
