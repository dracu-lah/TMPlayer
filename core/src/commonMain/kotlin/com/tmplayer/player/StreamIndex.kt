package com.tmplayer.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.isCurrent
import com.tmplayer.platform.Background
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer

/**
 * Where a video file keeps the index its demuxer jumps to before the first frame, found from the
 * file's first bytes, so [StreamWarmup] can have it on the disk and in [HotSliceCache] before the
 * player asks, plus a compact per-account disk cache of `(indexRange, cueOffsets)` keyed by
 * `remote.uniqueId` for 0-RTT container index resumes.
 *
 * - Matroska and WebM: the SeekHead near the start points at the Cues, usually near the end. The
 *   demuxer reads the head, then at the first Cluster jumps to the Cues and back.
 * - MP4 written without "fast start": the media data (mdat) comes first and the moov, which the
 *   demuxer needs before it can play anything, after it, at the end of the file.
 */
object StreamIndex {

    /** Default initial Cues fetch when SeekHead has no following element to bound it: 512 KiB. */
    const val CUES_BYTES = 512L * 1024

    /** Upper bound on an exact EBML Cues fetch when SeekHead or the Cues header names a larger span. */
    const val MAX_CUES_BYTES = 1024L * 1024

    /** How much of an MP4's trailing moov to fetch initially: 1 MiB. */
    const val MOOV_BYTES = 1024L * 1024

    /** Upper bound on a fast-start MP4 moov fetched whole during resume mapping. */
    const val MAX_FASTSTART_MOOV_BYTES = 4L * 1024 * 1024

    /** Maximum persisted container index files per profile folder (LRU). */
    const val MAX_CACHED_FILES = 500

    /** Maximum keyframe entries stored per persisted container index. */
    const val MAX_CUES = 4_096

    private const val MAGIC = 0x544D4958 // "TMIX"
    private const val FORMAT_VERSION: Byte = 1
    private const val FLAG_COMPLETE = 1
    private const val FLAG_HAS_RANGE = 2
    private const val HEADER_BYTES = 34
    private const val CUE_RECORD_BYTES = 12
    private const val MAX_ENTRY_BYTES = HEADER_BYTES + MAX_CUES * CUE_RECORD_BYTES
    private const val STEM = "stream-index"
    private const val EXT = ".idx"
    private const val TEMP = ".tmp"
    private const val MEMORY_LRU_CAP = 32

    /** Base cache directory; when null, falls back to [HomeThumbs.dir]. */
    @Volatile
    var cacheDir: File? = null

    private data class MemoryKey(val stamp: AccountStamp, val uniqueId: String)

    private val cacheLock = Any()
    private val memoryEntries = LinkedHashMap<MemoryKey, Entry>()

    init {
        Accounts.onSwitch { clearMemoryCache() }
        Accounts.onPurge { folder -> clearCached(folder.ifEmpty { null }) }
    }

    /** A byte range `[start, end)` of the file. */
    data class Range(val start: Long, val end: Long) {
        val length: Long get() = end - start
    }

    /**
     * Compact parsed container index and keyframe cue table for a file of [fileSize] bytes.
     * [cueTimesMs] is sorted in non-decreasing order and paired 1:1 with [cueOffsets].
     */
    class Entry(
        val fileSize: Long,
        val indexRange: Range?,
        val complete: Boolean,
        val cueTimesMs: LongArray,
        val cueOffsets: LongArray,
    ) {
        /**
         * Byte offset of the keyframe at or before [startMs], or null when [startMs] <= 0, no cue
         * precedes it, or the index was truncated before passing [startMs].
         */
        fun offsetAt(startMs: Long): Long? {
            if (startMs <= 0L || cueTimesMs.isEmpty() || cueTimesMs.size != cueOffsets.size) return null
            var lo = 0
            var hi = cueTimesMs.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (cueTimesMs[mid] <= startMs) lo = mid + 1 else hi = mid
            }
            val idx = lo - 1
            if (idx < 0) return null
            val passed = lo < cueTimesMs.size
            if (!passed && !complete) return null
            return cueOffsets[idx].takeIf { it in 0 until fileSize }
        }
    }

    /**
     * The index range beyond [head] (the file's first bytes) for a file of [size] bytes, or null
     * when the index is already inside the head, the file is not one of these, or the head does
     * not say.
     */
    fun locate(head: ByteArray, size: Long): Range? {
        if (head.size < 8 || size <= head.size) return null
        val found = when {
            isEbml(head) -> matroskaCues(head)
            isMp4(head) -> mp4TrailingMoov(head, size)
            else -> null
        } ?: return null
        val start = found.start
        if (start < head.size || start >= size || found.end <= start) return null
        return Range(start, minOf(size, found.end))
    }

    /**
     * Exact byte length of an EBML `Cues` element starting at [from] in [b] (header + payload),
     * or null when [b] does not begin with a known-length `Cues` element.
     */
    fun cuesElementLength(b: ByteArray, from: Int = 0): Long? {
        if (from < 0 || from + 5 > b.size) return null
        val id = vint(b, from, true) ?: return null
        if (id.value != CUES) return null
        val len = vint(b, from + id.length, false) ?: return null
        if (len.unknown || len.value < 0L) return null
        val total = id.length.toLong() + len.length.toLong() + len.value
        return total.takeIf { it > id.length + len.length }
    }

    /**
     * Exact byte length of an MP4 box of [expectedType] starting at offset 0 of [b], or null when
     * [b] does not start with a valid sized box of that type.
     */
    fun mp4BoxLength(b: ByteArray, expectedType: String = "moov"): Long? {
        if (b.size < 8) return null
        val type = String(b, 4, 4, Charsets.ISO_8859_1)
        if (type != expectedType) return null
        var boxSize = u32(b, 0)
        if (boxSize == 1L) {
            if (b.size < 16) return null
            boxSize = u64(b, 8)
            return boxSize.takeIf { it >= 16L }
        }
        return boxSize.takeIf { it >= 8L }
    }

    /** Exact byte length of an EBML `Cues` or MP4 `moov` element starting at offset 0 of [b]. */
    fun exactIndexLength(b: ByteArray): Long? = cuesElementLength(b) ?: mp4BoxLength(b, "moov")

    private fun isEbml(b: ByteArray) =
        b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte()

    private fun isMp4(b: ByteArray) = String(b, 4, 4, Charsets.ISO_8859_1) == "ftyp"

    // ---- Matroska ----------------------------------------------------------------------------

    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val CUES = 0x1C53BB6BL
    private const val CLUSTER = 0x1F43B675L

    /** An EBML variable length number at [at]: its value and its length in bytes. */
    private class VInt(val value: Long, val length: Int, val unknown: Boolean)

    private fun vint(b: ByteArray, at: Int, keepMarker: Boolean): VInt? {
        if (at < 0 || at >= b.size) return null
        val first = b[at].toInt() and 0xFF
        if (first == 0) return null
        val length = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (length > 8 || at + length > b.size) return null
        var value = if (keepMarker) first.toLong() else (first and (0xFF shr length)).toLong()
        var allOnes = (first and (0xFF shr length)) == (0xFF shr length)
        for (i in 1 until length) {
            val next = b[at + i].toInt() and 0xFF
            if (next != 0xFF) allOnes = false
            value = (value shl 8) or next.toLong()
        }
        return VInt(value, length, unknown = !keepMarker && allOnes)
    }

    private fun matroskaCues(b: ByteArray): Range? {
        // The EBML header, skipped whole.
        val headerId = vint(b, 0, true) ?: return null
        val headerSize = vint(b, headerId.length, false) ?: return null
        if (headerSize.unknown || headerSize.value < 0 || headerSize.value > b.size) return null
        var at = headerId.length + headerSize.length + headerSize.value.toInt()
        val segmentId = vint(b, at, true) ?: return null
        if (segmentId.value != SEGMENT) return null
        val segmentSize = vint(b, at + segmentId.length, false) ?: return null
        val segmentStart = at + segmentId.length + segmentSize.length
        at = segmentStart
        // The Segment's top level children, up to the first Cluster or the end of the head.
        while (at < b.size) {
            val id = vint(b, at, true) ?: return null
            val len = vint(b, at + id.length, false) ?: return null
            val body = at + id.length + len.length
            if (id.value == CLUSTER) return null
            if (id.value == SEEK_HEAD) {
                val end = minOf(b.size.toLong(), body + len.value).toInt()
                return seekHeadCuesRange(b, body, end, segmentStart.toLong())
            }
            if (len.unknown || len.value < 0 || body + len.value > b.size) return null
            at = body + len.value.toInt()
        }
        return null
    }

    /**
     * Finds the Cues range inside the Segment from a SeekHead's entries. When another top-level
     * Segment element (such as Tags or Chapters) sits after Cues in SeekHead, its offset bounds
     * the Cues length directly without guessing; otherwise [CUES_BYTES] (512 KiB) is used.
     */
    private fun seekHeadCuesRange(b: ByteArray, from: Int, to: Int, segmentStart: Long): Range? {
        val positions = ArrayList<Long>(8)
        var cuesPos: Long? = null
        var at = from
        while (at < to) {
            val id = vint(b, at, true) ?: break
            val len = vint(b, at + id.length, false) ?: break
            if (len.unknown || len.value < 0) break
            val body = at + id.length + len.length
            val endLong = body.toLong() + len.value
            if (endLong > b.size) break
            val end = endLong.toInt()
            if (id.value == SEEK) {
                var seekId = -1L
                var position = -1L
                var inner = body
                while (inner < end) {
                    val childId = vint(b, inner, true) ?: break
                    val childLen = vint(b, inner + childId.length, false) ?: break
                    if (childLen.unknown || childLen.value < 0 || childLen.value > 8) break
                    val childBody = inner + childId.length + childLen.length
                    val n = childLen.value.toInt()
                    if (childBody + n > end) break
                    var v = 0L
                    for (i in 0 until n) v = (v shl 8) or (b[childBody + i].toLong() and 0xFF)
                    when (childId.value) {
                        SEEK_ID -> seekId = v
                        SEEK_POSITION -> position = v
                    }
                    inner = childBody + n
                }
                if (position >= 0) {
                    positions.add(position)
                    if (seekId == CUES && cuesPos == null) cuesPos = position
                }
            }
            at = end
        }
        val cues = cuesPos ?: return null
        var nextAfter: Long? = null
        for (pos in positions) {
            if (pos > cues && (nextAfter == null || pos < nextAfter)) {
                nextAfter = pos
            }
        }
        val span = if (nextAfter != null && nextAfter - cues >= 16L) {
            minOf(nextAfter - cues, MAX_CUES_BYTES)
        } else {
            CUES_BYTES
        }
        val start = segmentStart + cues
        return Range(start, start + span)
    }

    /** The Cues' position inside the Segment, from a SeekHead's entries. */
    private fun seekHeadCues(b: ByteArray, from: Int, to: Int): Long? =
        seekHeadCuesRange(b, from, to, 0L)?.start

    // ---- MP4 ---------------------------------------------------------------------------------

    /** Where the moov starts when it follows the media data, read off the top level boxes. */
    private fun mp4TrailingMoov(b: ByteArray, size: Long): Range? {
        var at = 0L
        while (at + 8 <= b.size) {
            val i = at.toInt()
            var boxSize = u32(b, i)
            val type = String(b, i + 4, 4, Charsets.ISO_8859_1)
            if (boxSize == 1L) {
                if (i + 16 > b.size) return null
                boxSize = u64(b, i + 8)
            } else if (boxSize == 0L) {
                boxSize = size - at
            }
            if (boxSize < 8) return null
            when (type) {
                // The index comes first: fast start, nothing to fetch ahead.
                "moov" -> return null
                "mdat" -> {
                    val next = at + boxSize
                    return if (next < size) Range(next, next + MOOV_BYTES) else null
                }
            }
            at += boxSize
        }
        return null
    }

    // ---- Resume: the byte a seek to a time reads first ------------------------------------------

    /**
     * The byte of the file a demuxer reads first after a seek to [startMs], from the file's own
     * index: an MKV's Cues (the Cluster with the key frame at or before the time), an MP4's sample
     * tables (the earliest chunk any track needs from the picture's key frame at or before the
     * time). [head] is the file's first bytes; [index] the bytes of the file from [indexStart],
     * the Cues or the moov [locate] or [mp4Moov] found, when they were fetched. Null when the
     * index is not to hand, is cut short of the time, or does not say; the caller then guesses
     * from the running time ([ResumeWindow.estimate]).
     */
    fun offsetAt(head: ByteArray, index: ByteArray?, indexStart: Long, startMs: Long): Long? {
        if (head.size < 8 || startMs <= 0) return null
        return runCatching {
            when {
                isEbml(head) -> matroskaOffsetAt(head, index, indexStart, startMs)
                isMp4(head) -> mp4OffsetAt(head, index, startMs)
                else -> null
            }
        }.getOrNull()
    }

    /**
     * An MP4's moov when it comes first (fast start) but runs on past [head]: where it is, so it
     * can be fetched whole for [offsetAt]. Null when the head holds all of it, it comes after the
     * media data ([locate] finds that one), or the file is not an MP4.
     */
    fun mp4Moov(head: ByteArray): Range? {
        if (head.size < 8 || !isMp4(head)) return null
        var at = 0L
        while (at + 8 <= head.size) {
            val i = at.toInt()
            var boxSize = u32(head, i)
            val type = String(head, i + 4, 4, Charsets.ISO_8859_1)
            if (boxSize == 1L) {
                if (i + 16 > head.size) return null
                boxSize = u64(head, i + 8)
            } else if (boxSize == 0L) {
                return null
            }
            if (boxSize < 8) return null
            when (type) {
                "moov" -> return if (at + boxSize > head.size) Range(at, at + boxSize) else null
                "mdat" -> return null
            }
            at += boxSize
        }
        return null
    }

    // ---- Compact keyframe table extraction & per-account 500-file LRU disk store ---------------

    /**
     * Extracts a compact [Entry] from [head] and optional [index] bytes for a file of [size] bytes,
     * or null when neither Matroska Cues nor MP4 sample tables can be read.
     */
    fun extractEntry(head: ByteArray, index: ByteArray?, indexRange: Range?, size: Long): Entry? {
        if (head.size < 8 || size <= 0L) return null
        return runCatching {
            when {
                isEbml(head) -> extractMatroskaEntry(head, index, indexRange, size)
                isMp4(head) -> extractMp4Entry(head, index, indexRange, size)
                else -> null
            }
        }.getOrNull()
    }

    /**
     * Walks every valid `CuePoint` of the `Cues` element at [from] in [b], invoking [visit] with
     * `(cueTime, cueClusterPosition)`. Returns `true` when the `Cues` element's declared size fits
     * wholly inside [b], `false` when [b] ends before the declared end, or `null` if [b] at [from]
     * is not a `Cues` element.
     */
    private inline fun walkCuePoints(b: ByteArray, from: Int, visit: (Long, Long) -> Unit): Boolean? {
        val id = vint(b, from, true) ?: return null
        if (id.value != CUES) return null
        val len = vint(b, from + id.length, false) ?: return null
        val body = from + id.length + len.length
        val whole = !len.unknown && len.value >= 0 && body.toLong() + len.value <= b.size
        val end = if (whole) (body.toLong() + len.value).toInt() else b.size
        var at = body
        while (at < end) {
            val pointId = vint(b, at, true) ?: break
            val pointLen = vint(b, at + pointId.length, false) ?: break
            val pointBody = at + pointId.length + pointLen.length
            val pointEnd = pointBody + pointLen.value
            if (pointLen.unknown || pointLen.value < 0 || pointEnd > end) break
            if (pointId.value == CUE_POINT) {
                var time: Long? = null
                var position: Long? = null
                var inner = pointBody
                while (inner < pointEnd) {
                    val childId = vint(b, inner, true) ?: break
                    val childLen = vint(b, inner + childId.length, false) ?: break
                    val childBody = inner + childId.length + childLen.length
                    val childEnd = childBody + childLen.value
                    if (childLen.unknown || childLen.value < 0 || childEnd > pointEnd) break
                    when (childId.value) {
                        CUE_TIME -> time = uint(b, childBody, childLen.value)
                        CUE_TRACK_POSITIONS -> if (position == null) {
                            var p = childBody
                            while (p < childEnd) {
                                val posId = vint(b, p, true) ?: break
                                val posLen = vint(b, p + posId.length, false) ?: break
                                if (posLen.unknown || posLen.value < 0) break
                                val posBody = p + posId.length + posLen.length
                                if (posId.value == CUE_CLUSTER_POSITION) {
                                    position = uint(b, posBody, posLen.value)
                                    break
                                }
                                if (posBody + posLen.value > childEnd) break
                                p = (posBody + posLen.value).toInt()
                            }
                        }
                    }
                    inner = childEnd.toInt()
                }
                if (time != null && position != null) visit(time, position)
            }
            at = pointEnd.toInt()
        }
        return whole
    }

    private fun extractMatroskaEntry(head: ByteArray, index: ByteArray?, indexRange: Range?, size: Long): Entry? {
        val layout = matroskaLayout(head) ?: return null
        val cuesAt = layout.cuesAt ?: return null
        val (bytes, from) = when {
            index != null && indexRange != null && indexRange.start == cuesAt -> index to 0
            cuesAt < head.size -> head to cuesAt.toInt()
            else -> return null
        }
        val rawTimes = ArrayList<Long>()
        val rawOffsets = ArrayList<Long>()
        val whole = walkCuePoints(bytes, from) { t, pos ->
            val ms = (t.toDouble() * layout.timestampScale / 1_000_000.0).toLong().coerceAtLeast(0L)
            val absOffset = layout.segmentStart + pos
            if (absOffset in 0 until size) {
                rawTimes.add(ms)
                rawOffsets.add(absOffset)
            }
        } ?: return null
        if (rawTimes.isEmpty()) return null
        val exactRange = if (cuesAt >= head.size) {
            val exactLen = if (whole) (cuesElementLength(bytes, from) ?: (indexRange?.length ?: CUES_BYTES)) else (indexRange?.length ?: CUES_BYTES)
            Range(cuesAt, minOf(size, cuesAt + exactLen))
        } else {
            null
        }
        return buildEntry(size, exactRange, whole, rawTimes, rawOffsets)
    }

    private fun extractMp4Entry(head: ByteArray, index: ByteArray?, indexRange: Range?, size: Long): Entry? {
        val moov = index?.let { boxes(it, 0, it.size).firstOrNull { box -> box.type == "moov" }?.let { box -> it to box } }
            ?: boxes(head, 0, head.size).firstOrNull { it.type == "moov" }?.let { head to it }
            ?: return null
        val (b, box) = moov
        val tracks = boxes(b, box.body, box.end).filter { it.type == "trak" }.mapNotNull { mp4Track(b, it) }
        val video = tracks.firstOrNull { it.video } ?: return null
        val syncSamples: LongArray = video.sync ?: run {
            var totalSamples = 0L
            for (i in 0 until video.times.size / 2) totalSamples += video.times[2 * i].coerceAtLeast(0L)
            if (totalSamples <= 0L) return null
            val step = maxOf(1L, totalSamples / MAX_CUES)
            val list = ArrayList<Long>()
            var s = 1L
            while (s <= totalSamples) {
                list.add(s)
                s += step
            }
            if (list.last() != totalSamples) list.add(totalSamples)
            list.toLongArray()
        }
        val rawTimes = ArrayList<Long>(minOf(syncSamples.size, MAX_CUES))
        val rawOffsets = ArrayList<Long>(minOf(syncSamples.size, MAX_CUES))
        val stride = maxOf(1, (syncSamples.size + MAX_CUES - 1) / MAX_CUES)
        var idx = 0
        while (idx < syncSamples.size) {
            val key = (syncSamples[idx] - 1L).coerceAtLeast(0L)
            val keyMs = (timeOf(video, key) * 1000L / video.timescale).coerceAtLeast(0L)
            var minOffset: Long? = null
            for (t in tracks) {
                val sample = if (t === video) key else sampleAt(t, keyMs * t.timescale / 1000L) ?: continue
                val off = chunkOffset(t, sample) ?: continue
                if (off in 0 until size && (minOffset == null || off < minOffset)) minOffset = off
            }
            if (minOffset != null) {
                rawTimes.add(keyMs)
                rawOffsets.add(minOffset)
            }
            if (idx != syncSamples.lastIndex && idx + stride >= syncSamples.size) {
                idx = syncSamples.lastIndex
            } else {
                idx += stride
            }
        }
        if (rawTimes.isEmpty()) return null
        val keptRange = if (index != null && indexRange != null && indexRange.start >= head.size) {
            val boxLen = (box.end - (box.body - if (u32(b, 0) == 1L) 16 else 8)).toLong().coerceAtLeast(8L)
            Range(indexRange.start, minOf(size, indexRange.start + boxLen))
        } else {
            null
        }
        return buildEntry(size, keptRange, complete = true, rawTimes, rawOffsets)
    }

    private fun buildEntry(
        size: Long,
        indexRange: Range?,
        complete: Boolean,
        rawTimes: List<Long>,
        rawOffsets: List<Long>,
    ): Entry? {
        if (rawTimes.isEmpty() || rawTimes.size != rawOffsets.size) return null
        // Guarantee non-decreasing timestamps even if a muxer wrote cues out of order.
        var monotonic = true
        for (i in 1 until rawTimes.size) {
            if (rawTimes[i] < rawTimes[i - 1]) {
                monotonic = false
                break
            }
        }
        val orderedIndices = if (monotonic) {
            IntArray(rawTimes.size) { it }
        } else {
            (0 until rawTimes.size).sortedBy { rawTimes[it] }.toIntArray()
        }
        val total = orderedIndices.size
        val pickedIndices = if (total <= MAX_CUES) {
            orderedIndices
        } else {
            IntArray(MAX_CUES) { i ->
                val mapped = ((i.toLong() * (total - 1)) / (MAX_CUES - 1)).toInt()
                orderedIndices[mapped]
            }
        }
        val times = LongArray(pickedIndices.size) { i -> rawTimes[pickedIndices[i]].coerceIn(0L, Int.MAX_VALUE.toLong()) }
        val offsets = LongArray(pickedIndices.size) { i -> rawOffsets[pickedIndices[i]] }
        return Entry(size, indexRange, complete, times, offsets)
    }

    /** Serializes [entry] into a compact binary blob (34-byte header + 12 bytes per cue). */
    fun encodeEntry(entry: Entry): ByteArray {
        val count = minOf(entry.cueTimesMs.size, entry.cueOffsets.size, MAX_CUES)
        val out = ByteBuffer.allocate(HEADER_BYTES + count * CUE_RECORD_BYTES)
        out.putInt(MAGIC)
        out.put(FORMAT_VERSION)
        var flags = if (entry.complete) FLAG_COMPLETE else 0
        val range = entry.indexRange?.takeIf { it.start >= 0L && it.length > 0L && it.end <= entry.fileSize }
        if (range != null) flags = flags or FLAG_HAS_RANGE
        out.put(flags.toByte())
        out.putLong(entry.fileSize)
        out.putLong(range?.start ?: 0L)
        out.putLong(range?.length ?: 0L)
        out.putInt(count)
        var prevTime = 0
        for (i in 0 until count) {
            val t = entry.cueTimesMs[i].coerceIn(prevTime.toLong(), Int.MAX_VALUE.toLong()).toInt()
            prevTime = t
            out.putInt(t)
            out.putLong(entry.cueOffsets[i])
        }
        return out.array()
    }

    /**
     * Deserializes an [Entry] from untrusted [bytes] on disk; returns null on any truncation,
     * corrupt header, out-of-range offset, non-monotonic timestamp, or unexpected size.
     */
    fun decodeEntry(bytes: ByteArray): Entry? {
        if (bytes.size < HEADER_BYTES || bytes.size > MAX_ENTRY_BYTES) return null
        return runCatching {
            val buf = ByteBuffer.wrap(bytes)
            if (buf.getInt() != MAGIC) return null
            if (buf.get() != FORMAT_VERSION) return null
            val flags = buf.get().toInt() and 0xFF
            if ((flags and (FLAG_COMPLETE or FLAG_HAS_RANGE).inv()) != 0) return null
            val fileSize = buf.getLong()
            if (fileSize <= 0L) return null
            val rangeStart = buf.getLong()
            val rangeLength = buf.getLong()
            val count = buf.getInt()
            if (count !in 0..MAX_CUES) return null
            if (bytes.size != HEADER_BYTES + count * CUE_RECORD_BYTES) return null
            val range = if ((flags and FLAG_HAS_RANGE) != 0) {
                if (rangeStart < 0L || rangeLength <= 0L || rangeStart > fileSize - rangeLength) return null
                Range(rangeStart, rangeStart + rangeLength)
            } else {
                if (rangeStart != 0L || rangeLength != 0L) return null
                null
            }
            val times = LongArray(count)
            val offsets = LongArray(count)
            var prevTime = 0L
            for (i in 0 until count) {
                val t = buf.getInt().toLong()
                val off = buf.getLong()
                if (t < prevTime || off < 0L || off >= fileSize) return null
                prevTime = t
                times[i] = t
                offsets[i] = off
            }
            Entry(
                fileSize = fileSize,
                indexRange = range,
                complete = (flags and FLAG_COMPLETE) != 0,
                cueTimesMs = times,
                cueOffsets = offsets,
            )
        }.getOrNull()
    }

    private fun baseDir(): File? = cacheDir ?: HomeThumbs.dir

    private fun folderOf(base: File, folder: String?): File = Accounts.scopedFile(File(base, STEM), folder)

    private fun indexFileName(uniqueId: String): String = HomeThumbs.fileName(uniqueId) + EXT

    /**
     * Loads a persisted [Entry] for [uniqueId] and [size] from the profile folder of [stamp],
     * touching its modification time for LRU retention. Corrupt or mismatched files are dropped.
     */
    fun loadCached(uniqueId: String?, size: Long, stamp: AccountStamp = Accounts.stamp): Entry? {
        if (!HomeThumbs.validKey(uniqueId) || size <= 0L || !stamp.isCurrent) return null
        val id = uniqueId ?: return null
        val memKey = MemoryKey(stamp, id)
        val fromMem = synchronized(cacheLock) {
            memoryEntries[memKey]?.takeIf { it.fileSize == size }?.also {
                memoryEntries.remove(memKey)
                memoryEntries[memKey] = it
            }
        }
        if (fromMem != null) return fromMem
        val base = baseDir() ?: return null
        val file = File(folderOf(base, stamp.folder), indexFileName(id))
        if (!file.isFile) return null
        val len = runCatching { file.length() }.getOrDefault(0L)
        if (len !in HEADER_BYTES.toLong()..MAX_ENTRY_BYTES.toLong()) {
            val _ = runCatching { file.delete() }
            return null
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val decoded = decodeEntry(bytes)
        if (decoded == null) {
            val _ = runCatching { file.delete() }
            return null
        }
        if (decoded.fileSize != size) return null
        val _ = runCatching { file.setLastModified(System.currentTimeMillis()) }
        putMemory(memKey, decoded)
        return decoded
    }

    /**
     * Persists [entry] under [uniqueId] in the profile folder of [stamp], trimming the folder to
     * at most [MAX_CACHED_FILES] entries by least-recently-used modification time.
     */
    fun saveCached(uniqueId: String?, entry: Entry, stamp: AccountStamp = Accounts.stamp) {
        if (!HomeThumbs.validKey(uniqueId) || entry.fileSize <= 0L || !stamp.isCurrent) return
        val id = uniqueId ?: return
        putMemory(MemoryKey(stamp, id), entry)
        val base = baseDir() ?: return
        val encoded = runCatching { encodeEntry(entry) }.getOrNull() ?: return
        if (encoded.size > MAX_ENTRY_BYTES) return
        val folder = folderOf(base, stamp.folder)
        val target = File(folder, indexFileName(id))
        val written = runCatching {
            if (!stamp.isCurrent) return
            folder.mkdirs()
            val temp = File(folder, target.name + "." + System.nanoTime().toString(36) + TEMP)
            temp.writeBytes(encoded)
            if (!stamp.isCurrent) {
                val _ = temp.delete()
                false
            } else {
                temp.renameTo(target) || run {
                    val _ = temp.delete()
                    false
                }
            }
        }.getOrDefault(false)
        if (!written) return
        trimFolder(folder)
    }

    private fun putMemory(key: MemoryKey, entry: Entry) {
        synchronized(cacheLock) {
            if (key.stamp != Accounts.stamp) return
            memoryEntries.remove(key)
            memoryEntries[key] = entry
            while (memoryEntries.size > MEMORY_LRU_CAP) {
                val eldest = memoryEntries.keys.firstOrNull() ?: break
                memoryEntries.remove(eldest)
            }
        }
    }

    private fun clearMemoryCache() {
        synchronized(cacheLock) { memoryEntries.clear() }
    }

    private fun trimFolder(folder: File) {
        val files = runCatching { folder.listFiles()?.toList() }.getOrNull() ?: return
        val kept = ArrayList<File>(files.size)
        for (f in files) {
            if (!f.isFile) continue
            if (f.name.endsWith(TEMP)) {
                val _ = runCatching { f.delete() }
            } else if (f.name.endsWith(EXT)) {
                kept.add(f)
            }
        }
        if (kept.size <= MAX_CACHED_FILES) return
        val dated = kept.map { it to runCatching { it.lastModified() }.getOrDefault(0L) }
            .sortedWith(compareBy<Pair<File, Long>> { it.second }.thenBy { it.first.name })
        val toDrop = dated.size - MAX_CACHED_FILES
        for (i in 0 until toDrop) {
            val _ = runCatching { dated[i].first.delete() }
        }
    }

    /** Deletes any persisted index for [uniqueId] under [stamp], e.g. when a chat turns content protection on. */
    fun forgetCached(uniqueId: String?, stamp: AccountStamp = Accounts.stamp) {
        if (!HomeThumbs.validKey(uniqueId)) return
        val id = uniqueId ?: return
        synchronized(cacheLock) { memoryEntries.remove(MemoryKey(stamp, id)) }
        val base = baseDir() ?: return
        val file = File(folderOf(base, stamp.folder), indexFileName(id))
        val _ = runCatching { file.delete() }
    }

    /** Purges persisted indices for [folder] (null for the adopted profile). */
    fun clearCached(folder: String?) {
        clearMemoryCache()
        val base = baseDir() ?: return
        val own = folderOf(base, folder)
        if (!own.isDirectory) return
        val gone = File(base, "$STEM.gone.${System.nanoTime().toString(36)}")
        if (runCatching { own.renameTo(gone) }.getOrDefault(false)) {
            Background.scope.launch {
                val _ = runCatching { gone.listFiles()?.forEach { val _ = it.delete() } }
                val _ = runCatching { gone.delete() }
            }
        } else {
            val _ = runCatching { own.listFiles()?.forEach { val _ = it.delete() } }
        }
    }

    /** Clears all profiles' persisted indices; for tests and full cache resets. */
    fun clearAllCached() {
        clearMemoryCache()
        val base = baseDir() ?: return
        val dirs = runCatching {
            base.listFiles()?.filter { it.isDirectory && it.name.startsWith(STEM) }.orEmpty()
        }.getOrDefault(emptyList())
        for (d in dirs) {
            val _ = runCatching { d.listFiles()?.forEach { val _ = it.delete() } }
            val _ = runCatching { d.delete() }
        }
    }

    // ---- Matroska & MP4 offset helpers -------------------------------------------------------

    private const val INFO = 0x1549A966L
    private const val TIMESTAMP_SCALE = 0x2AD7B1L
    private const val CUE_POINT = 0xBBL
    private const val CUE_TIME = 0xB3L
    private const val CUE_TRACK_POSITIONS = 0xB7L
    private const val CUE_CLUSTER_POSITION = 0xF1L

    /** Where an MKV's Segment data starts, where its Cues are (absolute), and its time unit in ns. */
    private class MkvLayout(val segmentStart: Long, val cuesAt: Long?, val timestampScale: Long)

    private fun matroskaLayout(b: ByteArray): MkvLayout? {
        val headerId = vint(b, 0, true) ?: return null
        val headerSize = vint(b, headerId.length, false) ?: return null
        if (headerSize.unknown || headerSize.value < 0 || headerSize.value > b.size) return null
        var at = headerId.length + headerSize.length + headerSize.value.toInt()
        val segmentId = vint(b, at, true) ?: return null
        if (segmentId.value != SEGMENT) return null
        val segmentSize = vint(b, at + segmentId.length, false) ?: return null
        val segmentStart = at + segmentId.length + segmentSize.length
        at = segmentStart
        var cues: Long? = null
        var scale = 1_000_000L
        while (at < b.size) {
            val id = vint(b, at, true) ?: break
            val len = vint(b, at + id.length, false) ?: break
            val body = at + id.length + len.length
            if (id.value == CLUSTER || len.unknown || len.value < 0) break
            val end = body + len.value
            if (id.value == SEEK_HEAD && cues == null) {
                cues = seekHeadCues(b, body, minOf(b.size.toLong(), end).toInt())
            }
            if (id.value == INFO && end <= b.size) {
                var inner = body
                while (inner < end) {
                    val childId = vint(b, inner, true) ?: break
                    val childLen = vint(b, inner + childId.length, false) ?: break
                    if (childLen.unknown || childLen.value < 0) break
                    val childBody = inner + childId.length + childLen.length
                    if (childId.value == TIMESTAMP_SCALE) {
                        uint(b, childBody, childLen.value)?.takeIf { it > 0 }?.let { scale = it }
                    }
                    if (childBody + childLen.value > end) break
                    inner = (childBody + childLen.value).toInt()
                }
            }
            if (end > b.size) break
            at = end.toInt()
        }
        return MkvLayout(segmentStart.toLong(), cues?.let { segmentStart + it }, scale)
    }

    private fun matroskaOffsetAt(head: ByteArray, index: ByteArray?, indexStart: Long, startMs: Long): Long? {
        val layout = matroskaLayout(head) ?: return null
        val cuesAt = layout.cuesAt ?: return null
        val (bytes, from) = when {
            index != null && indexStart == cuesAt -> index to 0
            cuesAt < head.size -> head to cuesAt.toInt()
            else -> return null
        }
        val target = startMs.toDouble() * 1_000_000.0 / layout.timestampScale
        val position = cueBefore(bytes, from, target) ?: return null
        return layout.segmentStart + position
    }

    /**
     * The CueClusterPosition of the last CuePoint at or before [target] (in the file's time
     * unit) in the Cues at [from]; null when there is none, or the bytes end before a CuePoint
     * past the target shows none later could be nearer.
     */
    private fun cueBefore(b: ByteArray, from: Int, target: Double): Long? {
        var bestTime = -1L
        var best: Long? = null
        var passed = false
        val whole = walkCuePoints(b, from) { time, position ->
            if (time <= target) {
                if (time >= bestTime) {
                    bestTime = time
                    best = position
                }
            } else {
                passed = true
            }
        } ?: return null
        return best?.takeIf { passed || whole }
    }

    /** An unsigned big endian number of [length] bytes at [at], or null when it does not fit. */
    private fun uint(b: ByteArray, at: Int, length: Long): Long? {
        if (length !in 1..8 || at < 0 || at + length > b.size) return null
        var v = 0L
        for (i in 0 until length.toInt()) v = (v shl 8) or (b[at + i].toLong() and 0xFF)
        return v
    }

    /** A box: its four letter type and its body `[body, end)`. */
    private class Box(val type: String, val body: Int, val end: Int)

    /** The boxes laid end to end in `[from, to)` of [b]; stops at the first that does not fit. */
    private fun boxes(b: ByteArray, from: Int, to: Int): List<Box> {
        val out = ArrayList<Box>()
        var at = from.toLong()
        while (at + 8 <= to) {
            val i = at.toInt()
            var size = u32(b, i)
            var header = 8
            if (size == 1L) {
                if (i + 16 > to) break
                size = u64(b, i + 8)
                header = 16
            } else if (size == 0L) {
                size = to - at
            }
            if (size < header || at + size > to) break
            out += Box(String(b, i + 4, 4, Charsets.ISO_8859_1), i + header, (at + size).toInt())
            at += size
        }
        return out
    }

    private fun Box.child(b: ByteArray, type: String): Box? = boxes(b, body, end).firstOrNull { it.type == type }

    /** One track's tables, as far as a seek needs them. */
    private class Mp4Track(
        val timescale: Long,
        val video: Boolean,
        /** stts: pairs of sample count and sample duration. */
        val times: LongArray,
        /** stss: the key frames, numbered from 1; null when every sample is one. */
        val sync: LongArray?,
        /** stsc: triples of first chunk (from 1), samples per chunk, description. */
        val chunks: LongArray,
        /** stco or co64. */
        val offsets: LongArray,
    )

    private fun mp4OffsetAt(head: ByteArray, index: ByteArray?, startMs: Long): Long? {
        val moov = index?.let { boxes(it, 0, it.size).firstOrNull { box -> box.type == "moov" }?.let { box -> it to box } }
            ?: boxes(head, 0, head.size).firstOrNull { it.type == "moov" }?.let { head to it }
            ?: return null
        val (b, box) = moov
        val tracks = boxes(b, box.body, box.end).filter { it.type == "trak" }.mapNotNull { mp4Track(b, it) }
        val video = tracks.firstOrNull { it.video } ?: return null
        val key = syncAtOrBefore(video, sampleAt(video, startMs * video.timescale / 1000) ?: return null)
        val keyMs = timeOf(video, key) * 1000 / video.timescale
        return tracks.mapNotNull { t ->
            val sample = if (t === video) key else sampleAt(t, keyMs * t.timescale / 1000) ?: return@mapNotNull null
            chunkOffset(t, sample)
        }.minOrNull()
    }

    private fun mp4Track(b: ByteArray, trak: Box): Mp4Track? {
        val mdia = trak.child(b, "mdia") ?: return null
        val mdhd = mdia.child(b, "mdhd") ?: return null
        val timescale = if (b[mdhd.body].toInt() == 1) u32(b, mdhd.body + 20) else u32(b, mdhd.body + 12)
        if (timescale <= 0) return null
        val handler = mdia.child(b, "hdlr")?.let { String(b, it.body + 8, 4, Charsets.ISO_8859_1) }
        val stbl = mdia.child(b, "minf")?.child(b, "stbl") ?: return null
        val stts = stbl.child(b, "stts")?.let { table(b, it, 2) } ?: return null
        val stsc = stbl.child(b, "stsc")?.let { table(b, it, 3) } ?: return null
        val sync = stbl.child(b, "stss")?.let { table(b, it, 1) }
        val offsets = stbl.child(b, "co64")?.let { table(b, it, 1, wide = true) }
            ?: stbl.child(b, "stco")?.let { table(b, it, 1) }
            ?: return null
        if (stts.isEmpty() || stsc.isEmpty() || offsets.isEmpty()) return null
        return Mp4Track(timescale, handler == "vide", stts, sync, stsc, offsets)
    }

    /** A full box's entry table: the count, then [fields] numbers per entry (64 bit when [wide]). */
    private fun table(b: ByteArray, box: Box, fields: Int, wide: Boolean = false): LongArray? {
        if (box.body + 8 > box.end) return null
        val count = u32(b, box.body + 4)
        val width = if (wide) 8 else 4
        if (count * fields * width > box.end - box.body - 8) return null
        val out = LongArray((count * fields).toInt())
        var at = box.body + 8
        for (i in out.indices) {
            out[i] = if (wide) u64(b, at) else u32(b, at)
            at += width
        }
        return out
    }

    /** The sample (from 0) playing at [time] in the track's timescale; the last one past the end. */
    private fun sampleAt(t: Mp4Track, time: Long): Long? {
        var start = 0L
        var sample = 0L
        for (i in 0 until t.times.size / 2) {
            val count = t.times[2 * i]
            val delta = t.times[2 * i + 1]
            if (delta > 0 && time < start + count * delta) return sample + (time - start) / delta
            start += count * delta
            sample += count
        }
        return (sample - 1).takeIf { it >= 0 }
    }

    private fun timeOf(t: Mp4Track, sample: Long): Long {
        var start = 0L
        var left = sample
        for (i in 0 until t.times.size / 2) {
            val count = t.times[2 * i]
            val delta = t.times[2 * i + 1]
            if (left < count) return start + left * delta
            start += count * delta
            left -= count
        }
        return start
    }

    private fun syncAtOrBefore(t: Mp4Track, sample: Long): Long {
        val sync = t.sync ?: return sample
        var best = sync.firstOrNull()?.minus(1) ?: return sample
        for (s in sync) if (s - 1 <= sample) best = s - 1 else break
        return best.coerceAtLeast(0)
    }

    /** Where the chunk holding [sample] (from 0) starts. */
    private fun chunkOffset(t: Mp4Track, sample: Long): Long? {
        var left = sample
        val entries = t.chunks.size / 3
        for (i in 0 until entries) {
            val first = t.chunks[3 * i]
            val perChunk = t.chunks[3 * i + 1]
            val next = if (i + 1 < entries) t.chunks[3 * (i + 1)] else t.offsets.size + 1L
            if (perChunk <= 0 || next <= first) continue
            val inEntry = (next - first) * perChunk
            if (left < inEntry) {
                val chunk = first - 1 + left / perChunk
                return t.offsets.getOrNull(chunk.toInt())
            }
            left -= inEntry
        }
        return null
    }

    private fun u32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
            ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    private fun u64(b: ByteArray, at: Int): Long = (u32(b, at) shl 32) or u32(b, at + 4)
}
