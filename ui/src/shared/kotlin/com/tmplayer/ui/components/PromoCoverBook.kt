package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tmplayer.data.Accounts
import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaName
import com.tmplayer.data.PromoCovers
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.SharpCovers
import com.tmplayer.data.Thumbnails
import java.io.File

/**
 * The cover pictures found to be an uploader's advert ([PromoCovers]) in any list this run has
 * read, for every tile to ask before it draws a Telegram thumbnail.
 *
 * A list is worked out once, where it lands ([observe], on a background thread, from the chat's
 * view model and from Home's rows), never per tile: a tile only hashes its own ~100 byte preview,
 * and only when anything has been flagged at all. The same picture is the same advert wherever it
 * shows, so what one list found holds for the others; it is kept for the run, at most [MAX_KEYS]
 * pictures (the oldest go first), and a changed set recomposes the tiles that read it.
 */
object PromoCoverBook {
    private var keys by mutableStateOf<Set<Long>>(emptySet())
    private val lock = Any()
    private val held = LinkedHashSet<Long>()

    /** Reads what [items] show about adverts and keeps any new picture found. Safe from any thread. */
    fun observe(items: Collection<MediaItem>) {
        if (items.size < PromoCovers.MIN_FILES) return
        seedFromDisk(items)
        val found = PromoCovers.of(items).flagged
        if (found.isEmpty()) return
        synchronized(lock) {
            if (held.containsAll(found)) return
            for (key in found) {
                // Newest last, so a picture met again outlives one not seen since.
                held.remove(key)
                held.add(key)
            }
            while (held.size > MAX_KEYS) held.remove(held.first())
            keys = held.toSet()
        }
    }

    /** True when a preview with these bytes is a flagged advert. Reads state, so a composition follows it. */
    fun isPromo(bytes: ByteArray?): Boolean {
        val flagged = keys
        if (flagged.isEmpty() || bytes == null || bytes.isEmpty()) return false
        return PromoCovers.keyOf(bytes) in flagged
    }

    private var sharpKeys by mutableStateOf<Set<Long>>(emptySet())
    private var sharp = SharpCovers()
    private val sharpHeld = LinkedHashSet<Long>()

    /**
     * Notes a downloaded thumbnail ([hash] of its file) of [file] under [titleKey]: the same picture
     * on 3 files of 2 or more titles is an advert ([SharpCovers]), whatever the inline previews say.
     */
    fun noteSharp(hash: Long, file: String, titleKey: String) {
        synchronized(lock) {
            if (!sharp.note(hash, file, titleKey)) return
            sharpHeld.add(hash)
            while (sharpHeld.size > MAX_KEYS) sharpHeld.remove(sharpHeld.first())
            sharpKeys = sharpHeld.toSet()
            save()
        }
    }

    /**
     * Hashes the thumbnails already on the disk ([HomeThumbs]) of the items that carry no inline
     * preview, so a logo cover is found with no tile composed and nothing fetched (T37). At most
     * [SEED_PER_CALL] files per call, each key tried once per run.
     */
    private fun seedFromDisk(items: Collection<MediaItem>) {
        val keyed = ArrayList<Pair<String, String>>()
        for (item in items) {
            val mini = item.miniThumbnail
            if (mini != null && mini.isNotEmpty()) continue
            val key = item.thumbnailKey
            if (key.isNotEmpty()) keyed += key to item.title
        }
        seedKeys(keyed)
    }

    /** [seedFromDisk]'s work on (thumbnail key, title) pairs. */
    internal fun seedKeys(keyed: List<Pair<String, String>>) {
        var budget = SEED_PER_CALL
        for ((key, title) in keyed) {
            if (budget <= 0) break
            val fresh = synchronized(lock) {
                if (seeded.size > MAX_KEYS * 8) seeded.clear()
                seeded.add(key)
            }
            if (!fresh) continue
            budget--
            val hash = Thumbnails.hashOnDisk(key)
            if (hash != 0L) noteSharp(hash, key, seriesKey(title))
        }
    }

    private val seeded = HashSet<String>()

    /** True when the sharp thumbnail of [thumbnailFileId] or [thumbnailKey] is a flagged advert. Reads state. */
    fun isSharpPromoOf(thumbnailFileId: Int, thumbnailKey: String): Boolean {
        loadOnce()
        if (sharpKeys.isEmpty()) return false
        return isSharpPromo(Thumbnails.sharpHash(thumbnailFileId, thumbnailKey))
    }

    /** Where the flagged hashes are kept between runs, one text file per profile; null keeps nothing. */
    internal fun storeFile(): File? {
        val base = HomeThumbs.dir ?: return null
        return Accounts.scopedFile(File(base, "promo-covers.txt"))
    }

    @Volatile private var loaded = false

    private fun loadOnce() {
        if (loaded) return
        loaded = true
        val thread = Thread { load() }
        thread.isDaemon = true
        thread.start()
    }

    /** Reads the kept flags in; a missing or garbled file flags nothing. */
    internal fun load() {
        loaded = true
        val text = runCatching { storeFile()?.takeIf { it.isFile && it.length() < MAX_STORE_BYTES }?.readText() }.getOrNull() ?: return
        val hashes = text.split(',', '\n').mapNotNull { it.trim().toLongOrNull() }.filter { it != 0L }
        if (hashes.isEmpty()) return
        synchronized(lock) {
            if (sharpHeld.containsAll(hashes)) return
            sharpHeld.addAll(hashes)
            while (sharpHeld.size > MAX_KEYS) sharpHeld.remove(sharpHeld.first())
            sharpKeys = sharpHeld.toSet()
        }
    }

    private fun save() {
        val file = storeFile() ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(sharpHeld.joinToString(","))
            if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
        }
    }

    /**
     * The key of the show a cover's title belongs to: season and episode marks taken off, so 3
     * episodes of one show are one title, not three, and a real series cover is no advert.
     */
    fun seriesKey(title: String): String {
        val show = MediaName.parse(title).title.ifBlank { title }
        return SeriesShelf.keyOf(show)
    }

    /** True when the sharp thumbnail with this [hash] was found to be an advert. Reads state. */
    fun isSharpPromo(hash: Long): Boolean = hash != 0L && hash in sharpKeys

    /** Forgets everything: for tests, and for the end of a session. */
    fun clear() {
        synchronized(lock) {
            held.clear()
            keys = emptySet()
            sharpHeld.clear()
            sharpKeys = emptySet()
            seeded.clear()
            sharp = SharpCovers()
        }
        loaded = false
    }

    const val MAX_KEYS = 2048
    private const val SEED_PER_CALL = 200
    private const val MAX_STORE_BYTES = 200_000L
}

/**
 * Whether the tile whose inline preview is [mini] wears an advert. False the whole time nothing
 * has been flagged, with no hashing; the answer is kept per preview, and changes (once) when a
 * list that finds the picture to be an advert is read.
 */
@Composable
fun rememberIsPromoCover(mini: ByteArray?): Boolean {
    if (mini == null || mini.isEmpty() || !PromoCoverBook.isPromo(mini)) return false
    return remember(mini) { true }
}

/**
 * [rememberIsPromoCover] for a tile that also knows its sharp thumbnail ([thumbnailFileId],
 * [thumbnailKey]): an advert found by the inline previews or by the sharp pictures (kept across
 * runs) draws the generated cover, and the thumbnail is not fetched.
 */
@Composable
fun rememberIsPromoCover(mini: ByteArray?, thumbnailFileId: Int, thumbnailKey: String): Boolean =
    rememberIsPromoCover(mini) || PromoCoverBook.isSharpPromoOf(thumbnailFileId, thumbnailKey)
