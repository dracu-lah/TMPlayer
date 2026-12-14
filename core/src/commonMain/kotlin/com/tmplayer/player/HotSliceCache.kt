package com.tmplayer.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts

/**
 * Keeps warmed head and container-index (`Cues` / `moov` / archive tail) byte slices in memory so
 * the player's demuxer reads them in 0 ms without waiting for a disk `FileChannel` open or for
 * TDLib's single download cursor to return from another offset.
 *
 * Bounded by device memory class: [CAP_LOW_END_BYTES] (2 MiB) on 1 GB low-end televisions, and
 * [CAP_DEFAULT_BYTES] (8 MiB) on phones, tablets and desktops.
 *
 * Strictly scoped to the active account profile: every entry is keyed by `([AccountStamp], fileId)`,
 * writes from a stale [AccountStamp] are dropped on arrival, reads for any non-current stamp miss,
 * and every slice is dropped at once on [Accounts.onSwitch] and [Accounts.onPurge].
 */
object HotSliceCache {

    const val CAP_LOW_END_BYTES = 2 * 1024 * 1024
    const val CAP_DEFAULT_BYTES = 8 * 1024 * 1024

    /** Set by the platform at start: true on 1 GB low-end devices so the 2 MiB ceiling applies. */
    @Volatile
    var lowEnd: () -> Boolean = { false }

    /** Explicit byte cap for tests; 0 uses [CAP_LOW_END_BYTES] or [CAP_DEFAULT_BYTES] via [lowEnd]. */
    @Volatile
    var capOverrideBytes: Int = 0

    private data class FileKey(val stamp: AccountStamp, val fileId: Int)

    private class Slice(val start: Long, val bytes: ByteArray) {
        val end: Long get() = start + bytes.size
    }

    private val lock = Any()
    private val entries = LinkedHashMap<FileKey, ArrayList<Slice>>()
    private var heldBytes = 0

    init {
        Accounts.onSwitch { clear() }
        Accounts.onPurge { clear() }
    }

    /** Current byte ceiling in force. */
    fun maxBytes(): Int {
        val override = capOverrideBytes
        if (override > 0) return override
        val tight = runCatching { lowEnd() }.getOrDefault(false)
        return if (tight) CAP_LOW_END_BYTES else CAP_DEFAULT_BYTES
    }

    /** Total bytes currently held across all slices. */
    val sizeBytes: Int
        get() = synchronized(lock) { heldBytes }

    /**
     * Stores [bytes] for `[offset, offset + bytes.size)` of [fileId] under [stamp].
     * Dropped if [stamp] is no longer the open profile, or if [bytes] exceeds [maxBytes].
     */
    fun put(stamp: AccountStamp, fileId: Int, offset: Long, bytes: ByteArray, copy: Boolean = false) {
        if (fileId <= 0 || offset < 0L || bytes.isEmpty()) return
        val cap = maxBytes()
        if (bytes.size > cap) return
        val stored = if (copy) bytes.copyOf() else bytes
        val end = offset + stored.size
        synchronized(lock) {
            if (stamp != Accounts.stamp) return
            val key = FileKey(stamp, fileId)
            val existingList = entries[key]
            if (existingList != null && existingList.any { it.start <= offset && it.end >= end }) {
                entries.remove(key)
                entries[key] = existingList
                return
            }
            val list = entries.remove(key) ?: ArrayList(2)
            val iterator = list.iterator()
            while (iterator.hasNext()) {
                val existing = iterator.next()
                // Drop any older slice wholly covered by the new range.
                if (existing.start >= offset && existing.end <= end) {
                    heldBytes -= existing.bytes.size
                    iterator.remove()
                }
            }
            list.add(Slice(offset, stored))
            list.sortBy { it.start }
            entries[key] = list
            heldBytes += stored.size
            evictTo(cap)
        }
    }

    /**
     * Contiguous bytes available in memory from [position] of [fileId] under [stamp], or 0 when
     * [position] is not covered or [stamp] is no longer the open profile.
     */
    fun availableAt(stamp: AccountStamp, fileId: Int, position: Long): Long {
        if (fileId <= 0 || position < 0L) return 0L
        return synchronized(lock) {
            if (stamp != Accounts.stamp) return@synchronized 0L
            val key = FileKey(stamp, fileId)
            val list = entries[key] ?: return@synchronized 0L
            var cursor = position
            for (i in list.indices) {
                val s = list[i]
                if (cursor >= s.start && cursor < s.end) {
                    cursor = s.end
                } else if (s.start > cursor) {
                    break
                }
            }
            val found = cursor - position
            if (found > 0L) {
                entries.remove(key)
                entries[key] = list
            }
            found
        }
    }

    /**
     * Copies up to [length] bytes at [position] of [fileId] under [stamp] into [buffer] at
     * [offset]. Returns the number of bytes copied, or 0 on a cache miss or stale [stamp].
     */
    fun read(
        stamp: AccountStamp,
        fileId: Int,
        position: Long,
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (fileId <= 0 || position < 0L || length <= 0) return 0
        return synchronized(lock) {
            if (stamp != Accounts.stamp) return@synchronized 0
            val key = FileKey(stamp, fileId)
            val list = entries[key] ?: return@synchronized 0
            var hit: Slice? = null
            for (i in list.indices) {
                val s = list[i]
                if (position >= s.start && position < s.end) {
                    hit = s
                    break
                }
            }
            val slice = hit ?: return@synchronized 0
            entries.remove(key)
            entries[key] = list
            val from = (position - slice.start).toInt()
            val count = minOf(length, slice.bytes.size - from)
            slice.bytes.copyInto(buffer, offset, from, from + count)
            count
        }
    }

    /** Drops any cached slices of [fileId] under [stamp], e.g. when Low storage mode deletes it. */
    fun invalidate(stamp: AccountStamp, fileId: Int) {
        if (fileId <= 0) return
        synchronized(lock) {
            val removed = entries.remove(FileKey(stamp, fileId)) ?: return
            for (slice in removed) heldBytes -= slice.bytes.size
            if (heldBytes < 0) heldBytes = 0
        }
    }

    /** Enforces the current [maxBytes] ceiling, evicting least-recently-used entries first. */
    fun trimToCap() {
        val cap = maxBytes()
        synchronized(lock) { evictTo(cap) }
    }

    /** Empties every cached slice immediately. */
    fun clear() {
        synchronized(lock) {
            entries.clear()
            heldBytes = 0
        }
    }

    private fun evictTo(cap: Int) {
        while (heldBytes > cap && entries.isNotEmpty()) {
            val eldestKey = entries.keys.firstOrNull() ?: break
            val list = entries[eldestKey]
            if (list.isNullOrEmpty()) {
                entries.remove(eldestKey)
                continue
            }
            val dropped = list.removeAt(0)
            heldBytes -= dropped.bytes.size
            if (list.isEmpty()) entries.remove(eldestKey)
        }
        if (entries.isEmpty()) heldBytes = 0
    }
}
