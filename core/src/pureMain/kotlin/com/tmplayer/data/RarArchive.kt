package com.tmplayer.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
/**
 * Reads the block headers of a RAR (version 4 or 5) to find where a stored (method 0, not
 * encrypted) video's bytes sit, so a video kept in a RAR plays straight out of it exactly as one
 * kept in a ZIP does ([ZipArchive]), with seeking. Nothing here unpacks: a compressed or locked
 * entry is named as such and left alone, and a video split over several volumes is named too.
 *
 * Written from the published format description (RARLAB's "RAR 5.0 archive format" technical note
 * and the long documented RAR 1.5 to 4.x block layout), for READING headers only. No code of
 * UnRAR or of any other RAR library is used or copied, so nothing of the UnRAR licence (which bars
 * building a RAR compressor from its source) applies. The decompressor is never needed: only a
 * stored entry plays.
 *
 * Raw byte pieces (`Name.rar.001`, `.002`) are joined into one stream before they get here, as for
 * a ZIP. A real multi-volume set (`Name.part1.rar`, `.part2.rar`) keeps a part of the video behind
 * each volume's own headers: [inspectVolumes] walks every volume and answers where each part is, so
 * a stored video plays through them as one ([ArchiveSlice]).
 *
 * Reads outside data, so nothing here throws and nothing trusts a size: a bad archive answers
 * null or [ZipVerdict.Kind.Unreadable]. The walk reads one header at a time and at most
 * [MAX_BLOCKS] of them, so a stream read from Telegram is touched only where headers are.
 */
object RarArchive {

    /** More blocks than this (every file, comment and recovery record counts) is named, not opened. */
    const val MAX_BLOCKS = 200

    /** The largest header read: RAR 5.0 allows 2 MB, RAR 4 64 KB. A bigger claim is not a header. */
    const val MAX_HEADER = 1L * 1024 * 1024

    /** Records in one RAR 5 extra area that are looked at; a real header holds a handful. */
    private const val MAX_EXTRA_RECORDS = 256

    private val SIG4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    private val SIG5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

    /** Which RAR the first bytes of a stream are: 4 (also 1.5 to 3.x), 5, or 0 for not a RAR. */
    fun versionOf(head: ByteArray): Int = when {
        head.size >= SIG5.size && startsWith(head, SIG5) -> 5
        head.size >= SIG4.size && startsWith(head, SIG4) -> 4
        else -> 0
    }

    fun looksLikeRar(head: ByteArray): Boolean = versionOf(head) != 0

    /** What the player says about the RAR in [source]: the video it can stream, or why it cannot. */
    /**
     * Which volume of its set a file's first bytes ([head]) say it is, counted from 1; null where
     * they say none. RAR5 states it in its first header. RAR 4 states only which is the first
     * there (its number is at the file's end), so no later volume of one proves anything.
     */
    fun volumeNumber(head: ByteArray): Int? = when (versionOf(head)) {
        4 -> {
            val flags = if (head.size >= SIG4.size + HEAD4_BASE && head[SIG4.size + 2].toInt() == T4_MAIN) u16(head, SIG4.size + 3) else 0
            1.takeIf { flags and F4_MAIN_FIRST_VOLUME != 0 }
        }
        5 -> volumeNumber5(head)
        else -> null
    }

    private fun volumeNumber5(head: ByteArray): Int? {
        // The checksum, the header's size, then its type, flags, the optional sizes and the archive's flags.
        val cursor = Vint(head, SIG5.size + 4)
        cursor.next() ?: return null
        if (cursor.next() != T5_MAIN.toLong()) return null
        val flags = cursor.next() ?: return null
        if (flags and H5_EXTRA != 0L) cursor.next() ?: return null
        if (flags and H5_DATA != 0L) cursor.next() ?: return null
        val archive = cursor.next() ?: return null
        if (archive and MAIN5_VOLUME == 0L) return null
        if (archive and MAIN5_VOLUME_NUMBER == 0L) return 1
        val number = cursor.next() ?: return null
        return if (number in 1L until MAX_VOLUMES) number.toInt() + 1 else null
    }

    suspend fun inspect(source: ZipSource): ZipVerdict {
        val walked = try {
            walk(source)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return ZipVerdict(ZipVerdict.Kind.Unreadable, rar = true)
        }
        if (walked.huge) return ZipVerdict(ZipVerdict.Kind.TooLarge, rar = true)
        if (walked.headersLocked) return ZipVerdict(ZipVerdict.Kind.Encrypted, rar = true)
        val entries = walked.entries ?: return ZipVerdict(ZipVerdict.Kind.Unreadable, rar = true)
        // The video goes on into a next volume: one of a set handed over alone (the others not in
        // the chat, or named `.r00`, which is not followed). Its own part plays up to the next.
        splitVideo(entries)?.let { video -> return followVolumes(video, listOf(entries), listOf(0L), listOf(source.size)) }
        ZipArchive.bestVideo(entries)?.let {
            return ZipVerdict(ZipVerdict.Kind.Playable, it, rar = true, videos = ZipArchive.videoCount(entries))
        }
        return blockedVerdict(entries)
    }

    /**
     * What the player says about a RAR cut into volumes ([sizes], in order from the first, joined
     * end to end in [source], as a cut video's pieces are): the stored video it streams across
     * them, its [ZipVerdict.slices] one a volume, or why it cannot. Volumes after the last handed
     * over that the video goes on into are named ([ZipVerdict.missingPart]) and it plays up to them,
     * as it does up to a volume whose size is not known (0 or less): the set ends there. A set handed
     * over from a later volume has no start to play ([ZipVerdict.Kind.Volumes]).
     *
     * Each volume's headers are walked by themselves (a few small reads at its start), never more
     * than [MAX_VOLUMES] of them, and every part must sit inside its volume and add up to the video.
     */
    suspend fun inspectVolumes(source: ZipSource, sizes: List<Long>): ZipVerdict {
        val known = sizes.takeWhile { it > 0 }
        if (known.isEmpty() || known.size > MAX_VOLUMES) return ZipVerdict(ZipVerdict.Kind.Unreadable, rar = true)
        val starts = ArrayList<Long>(known.size)
        var at = 0L
        for (size in known) {
            starts += at
            if (size > source.size - at) return ZipVerdict(ZipVerdict.Kind.Unreadable, rar = true)
            at += size
        }
        val walks = ArrayList<List<ZipEntry>>()
        return try {
            val first = walk(Volume(source, starts[0], known[0]), splitName = "")
            if (first.huge) return ZipVerdict(ZipVerdict.Kind.TooLarge, rar = true)
            if (first.headersLocked) return ZipVerdict(ZipVerdict.Kind.Encrypted, rar = true)
            val entries = first.entries ?: return ZipVerdict(ZipVerdict.Kind.Unreadable, rar = true)
            walks += entries
            val video = splitVideo(entries)
            if (video == null) {
                // The whole video in the first volume (or none at all): played as one archive is.
                val whole = ZipArchive.bestVideo(entries) ?: return blockedVerdict(entries)
                return ZipVerdict(ZipVerdict.Kind.Playable, whole, rar = true, videos = ZipArchive.videoCount(entries))
            }
            // A few volumes at a time: each is a far place in the archive, and one after another
            // took 47 s for a set of 26 (TMP-9VCK).
            for (group in (1 until known.size).chunked(PARALLEL)) {
                val walked = coroutineScope {
                    group.map { index -> async { walk(Volume(source, starts[index], known[index]), video.name) } }.awaitAll()
                }
                for ((index, next) in group.zip(walked)) {
                    if (next.headersLocked) return ZipVerdict(ZipVerdict.Kind.Encrypted, video, rar = true)
                    // The set was put together by order in the chat: a volume that says another number is out of place.
                    if (next.volume != null && next.volume != index.toLong()) return ZipVerdict(ZipVerdict.Kind.Unreadable, video, rar = true)
                    walks += next.entries ?: return ZipVerdict(ZipVerdict.Kind.Unreadable, video, rar = true)
                }
            }
            followVolumes(video, walks, starts, known)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            ZipVerdict(ZipVerdict.Kind.Unreadable, rar = true)
        }
    }

    /** How many volumes' headers are read side by side. */
    private const val PARALLEL = 4

    /** More volumes than this in one set is not one to walk. */
    const val MAX_VOLUMES = 999

    /**
     * The video of [entries] when it is cut over volumes, or null: the largest video of all, stored,
     * compressed or split, so a small split sample never wins over a whole video beside it.
     */
    private fun splitVideo(entries: List<ZipEntry>): ZipEntry? =
        entries.filter { !it.isDirectory && ZipArchive.isVideoName(it.name) }.maxByOrNull { it.uncompressedSize }?.takeIf { it.split }

    /**
     * The verdict for [video], found split in the first of [walks] (each volume's entries, the
     * volume starting at [starts] in the joined stream and [sizes] long): followed volume to volume
     * by its name, its part in each one slice.
     */
    private fun followVolumes(video: ZipEntry, walks: List<List<ZipEntry>>, starts: List<Long>, sizes: List<Long>): ZipVerdict {
        if (video.splitBefore) return ZipVerdict(ZipVerdict.Kind.Volumes, video, rar = true)
        val slices = ArrayList<ArchiveSlice>()
        var have = 0L
        var part: ZipEntry = video
        for (index in walks.indices) {
            if (index > 0) part = walks[index].firstOrNull { it.splitBefore && it.name == video.name } ?: return ZipVerdict(ZipVerdict.Kind.Unreadable, video, rar = true)
            when (part.blocker) {
                ZipBlocker.Encrypted -> return ZipVerdict(ZipVerdict.Kind.Encrypted, video, rar = true)
                ZipBlocker.Compressed -> return ZipVerdict(ZipVerdict.Kind.Compressed, video, rar = true)
                null -> Unit
            }
            // Every part states the whole video's size: another size is a part of another cut of it.
            if (part.uncompressedSize != video.uncompressedSize) return ZipVerdict(ZipVerdict.Kind.Unreadable, video, rar = true)
            // The headers' sizes are outside data: a part must lie inside its volume, and all of them inside the video.
            val length = part.compressedSize
            if (length < 0 || part.dataStart < 0 || length > sizes[index] - part.dataStart || length > video.uncompressedSize - have) {
                return ZipVerdict(ZipVerdict.Kind.Unreadable, video, rar = true)
            }
            if (length > 0) slices += ArchiveSlice(starts[index] + part.dataStart, length)
            have += length
            if (!part.splitAfter) break
        }
        if (video.uncompressedSize < 0) return ZipVerdict(ZipVerdict.Kind.Unreadable, video, rar = true)
        val missing = if (part.splitAfter) walks.size + 1 else 0
        // Every part in hand and still short of the video, or nothing to play at all: not a stored video to trust.
        if ((missing == 0 && have != video.uncompressedSize) || have == 0L) return ZipVerdict(ZipVerdict.Kind.Unreadable, video, rar = true)
        return ZipVerdict(ZipVerdict.Kind.Playable, video, rar = true, slices = slices, missingPart = missing, videos = ZipArchive.videoCount(walks[0]))
    }

    private fun blockedVerdict(entries: List<ZipEntry>): ZipVerdict {
        val blocked = ZipArchive.blockedVideo(entries)
        return when (blocked?.blocker) {
            ZipBlocker.Encrypted -> ZipVerdict(ZipVerdict.Kind.Encrypted, blocked, rar = true)
            ZipBlocker.Compressed -> ZipVerdict(ZipVerdict.Kind.Compressed, blocked, rar = true)
            null -> ZipVerdict(ZipVerdict.Kind.NoVideo, rar = true)
        }
    }

    /** One volume of a set joined end to end: [length] bytes from [start] of [joined], read as a file of its own. */
    private class Volume(private val joined: ZipSource, private val start: Long, length: Long) : ZipSource {
        override val size: Long = length

        override suspend fun read(offset: Long, length: Int): ByteArray? {
            if (offset < 0 || offset > size) return null
            return joined.read(start + offset, minOf(length.toLong(), size - offset).toInt())
        }
    }

    /** The entries of the archive in [source], or null when it is not a RAR, is cut short or its headers are locked. */
    suspend fun entries(source: ZipSource): List<ZipEntry>? = try {
        walk(source).entries
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        null
    }

    private class Walked(val entries: List<ZipEntry>?, val huge: Boolean = false, val headersLocked: Boolean = false, val volume: Long? = null)

    /**
     * [splitName], for a volume of a set, ends the walk at the split video's part: the entry of that
     * name coming from the volume before, or any entry going on into the next, after which a volume
     * holds no other file. That spares a second far read of each part.
     */
    private suspend fun walk(source: ZipSource, splitName: String? = null): Walked {
        val total = source.size
        val head = source.read(0, SIG5.size) ?: return Walked(null)
        return when (versionOf(head)) {
            5 -> walk5(source, total, SIG5.size.toLong(), splitName)
            4 -> walk4(source, total, SIG4.size.toLong(), splitName)
            else -> Walked(null)
        }
    }

    private fun ZipEntry.endsWalk(splitName: String?): Boolean =
        splitName != null && (splitAfter || (splitBefore && name == splitName))

    // ---- RAR 1.5 to 4.x ---------------------------------------------------------------------

    private const val HEAD4_BASE = 7
    private const val T4_MAIN = 0x73
    private const val T4_FILE = 0x74
    private const val T4_END = 0x7B
    private const val F4_LONG = 0x8000
    private const val F4_MAIN_PASSWORD = 0x0080
    private const val F4_MAIN_FIRST_VOLUME = 0x0100
    private const val F4_SPLIT_BEFORE = 0x01
    private const val F4_SPLIT_AFTER = 0x02
    private const val F4_PASSWORD = 0x04
    private const val F4_DIRECTORY = 0xE0
    private const val F4_LARGE = 0x100
    private const val F4_UNICODE = 0x200
    private const val M4_STORE = 0x30

    private suspend fun walk4(source: ZipSource, total: Long, start: Long, splitName: String?): Walked {
        var pos = start
        val found = ArrayList<ZipEntry>()
        var blocks = 0
        while (pos + HEAD4_BASE <= total) {
            if (blocks++ >= MAX_BLOCKS) return Walked(null, huge = true)
            val base = source.read(pos, HEAD4_BASE) ?: return Walked(null)
            if (base.size < HEAD4_BASE) return Walked(null)
            val type = base[2].toInt() and 0xFF
            val flags = u16(base, 3)
            val size = u16(base, 5)
            if (size < HEAD4_BASE) return Walked(null)
            if (pos + size > total) return Walked(null)
            when (type) {
                T4_MAIN -> if (flags and F4_MAIN_PASSWORD != 0) return Walked(null, headersLocked = true)
                T4_END -> return Walked(found)
                T4_FILE -> {
                    val header = source.read(pos, size) ?: return Walked(null)
                    if (header.size < size || size < 32) return Walked(null)
                    var packed = u32(header, 7)
                    var unpacked = u32(header, 11)
                    val method = header[25].toInt() and 0xFF
                    val nameLength = u16(header, 26)
                    var at = 32
                    if (flags and F4_LARGE != 0) {
                        if (size < 40) return Walked(null)
                        packed += u32(header, 32) shl 32
                        unpacked += u32(header, 36) shl 32
                        at = 40
                    }
                    if (packed < 0 || unpacked < 0 || at + nameLength > size) return Walked(null)
                    var nameBytes = header.copyOfRange(at, at + nameLength)
                    // A unicode name is the plain one, a zero, then an encoding of the rest: the plain one names the file.
                    if (flags and F4_UNICODE != 0) nameBytes.indexOf(0).takeIf { it >= 0 }?.let { nameBytes = nameBytes.copyOfRange(0, it) }
                    val name = nameBytes.decodeToString().replace('\\', '/')
                    val dataStart = pos + size
                    // Compared as room left, never as a sum: a header claiming 2^63 bytes must not wrap round.
                    val beyond = packed > total - dataStart
                    if (beyond && flags and F4_SPLIT_AFTER == 0) return Walked(null)
                    val directory = flags and F4_DIRECTORY == F4_DIRECTORY
                    found += ZipEntry(
                        name = if (directory && !name.endsWith('/')) "$name/" else name,
                        method = if (method == M4_STORE) 0 else (method - M4_STORE + 1).coerceAtLeast(1),
                        compressedSize = packed,
                        uncompressedSize = unpacked,
                        headerOffset = pos,
                        encrypted = flags and F4_PASSWORD != 0,
                        dataStart = dataStart,
                        splitBefore = flags and F4_SPLIT_BEFORE != 0,
                        splitAfter = flags and F4_SPLIT_AFTER != 0,
                    )
                    if (found.last().endsWalk(splitName)) return Walked(found)
                    pos = if (beyond) total else dataStart + packed
                    continue
                }
            }
            // Any other block with its data after it (a comment, a recovery record) carries its size too.
            var add = 0L
            if (flags and F4_LONG != 0) {
                val full = source.read(pos, 11) ?: return Walked(null)
                if (full.size < 11) return Walked(null)
                add = u32(full, 7)
            }
            // Forward by at least the header's own size (7 or more), and never past the end.
            pos = if (add > total - pos - size) total else pos + size + add
        }
        return Walked(found)
    }

    // ---- RAR 5.0 ----------------------------------------------------------------------------

    private const val MAIN5_VOLUME = 0x1L
    private const val MAIN5_VOLUME_NUMBER = 0x2L
    private const val T5_MAIN = 1
    private const val T5_FILE = 2
    private const val T5_ENCRYPTION = 4
    private const val T5_END = 5
    private const val H5_EXTRA = 0x1L
    private const val H5_DATA = 0x2L
    private const val H5_SPLIT_BEFORE = 0x8L
    private const val H5_SPLIT_AFTER = 0x10L
    private const val FILE5_DIRECTORY = 0x1L
    private const val FILE5_TIME = 0x2L
    private const val FILE5_CRC = 0x4L
    private const val FILE5_UNKNOWN_SIZE = 0x8L
    private const val EXTRA5_ENCRYPTION = 1L

    private suspend fun walk5(source: ZipSource, total: Long, start: Long, splitName: String?): Walked {
        var pos = start
        val found = ArrayList<ZipEntry>()
        var blocks = 0
        var volume: Long? = null
        while (pos + 6 <= total) {
            if (blocks++ >= MAX_BLOCKS) return Walked(null, huge = true)
            // The checksum, then the size of the rest of the header as a variable length number.
            val lead = source.read(pos, 4 + 5) ?: return Walked(null)
            if (lead.size < 6) return Walked(null)
            val sizeAt = Vint(lead, 4).read() ?: return Walked(null)
            val headerSize = sizeAt.value
            if (headerSize <= 0 || headerSize > MAX_HEADER) return Walked(null)
            val bodyStart = pos + 4 + sizeAt.length
            if (bodyStart + headerSize > total) return Walked(null)
            val body = source.read(bodyStart, headerSize.toInt()) ?: return Walked(null)
            if (body.size < headerSize) return Walked(null)

            val cursor = Vint(body, 0)
            val typeValue = cursor.next() ?: return Walked(null)
            // A type that does not fit a byte is no type: it must not wrap into a known one.
            val type = if (typeValue in 0L..255L) typeValue.toInt() else -1
            val flags = cursor.next() ?: return Walked(null)
            val extraSize = if (flags and H5_EXTRA != 0L) cursor.next() ?: return Walked(null) else 0L
            val dataSize = if (flags and H5_DATA != 0L) cursor.next() ?: return Walked(null) else 0L
            if (extraSize < 0 || extraSize > headerSize || dataSize < 0) return Walked(null)
            val dataStart = bodyStart + headerSize

            when (type) {
                T5_ENCRYPTION -> return Walked(null, headersLocked = true)
                T5_END -> return Walked(found, volume = volume)
                T5_FILE -> {
                    val fileFlags = cursor.next() ?: return Walked(null)
                    val unpacked = cursor.next() ?: return Walked(null)
                    cursor.next() ?: return Walked(null) // attributes
                    if (fileFlags and FILE5_TIME != 0L) cursor.skip(4) ?: return Walked(null)
                    if (fileFlags and FILE5_CRC != 0L) cursor.skip(4) ?: return Walked(null)
                    val compression = cursor.next() ?: return Walked(null)
                    cursor.next() ?: return Walked(null) // host OS
                    val nameLength = cursor.next() ?: return Walked(null)
                    val nameAt = cursor.position
                    if (nameLength < 0 || nameLength > headerSize - extraSize - nameAt) return Walked(null)
                    val name = body.decodeToString(nameAt, (nameAt + nameLength).toInt())
                    val method = ((compression shr 7) and 7).toInt()
                    // The extra area closes the header: a file encryption record in it locks the data.
                    val locked = hasEncryptionRecord(body, (headerSize - extraSize).toInt(), headerSize.toInt())
                    val directory = fileFlags and FILE5_DIRECTORY != 0L
                    if (dataSize > total - dataStart && flags and H5_SPLIT_AFTER == 0L) return Walked(null)
                    found += ZipEntry(
                        name = if (directory && !name.endsWith('/')) "$name/" else name,
                        method = method,
                        compressedSize = dataSize,
                        // An entry whose size is not known up front cannot be sliced.
                        uncompressedSize = if (fileFlags and FILE5_UNKNOWN_SIZE != 0L) -1 else unpacked,
                        headerOffset = pos,
                        encrypted = locked,
                        dataStart = dataStart,
                        splitBefore = flags and H5_SPLIT_BEFORE != 0L,
                        splitAfter = flags and H5_SPLIT_AFTER != 0L,
                    )
                    if (found.last().endsWalk(splitName)) return Walked(found, volume = volume)
                }
                // The archive's flags, then its volume number where it says one (from the second volume on).
                T5_MAIN -> if (((cursor.next() ?: 0L) and MAIN5_VOLUME_NUMBER) != 0L) volume = cursor.next()
            }
            // Past this header by its data, never past the end and never back: dataStart is beyond pos.
            pos = if (dataSize > total - dataStart) total else dataStart + dataSize
        }
        return Walked(found, volume = volume)
    }

    /**
     * Whether the extra area (body bytes [from] until [to]) holds a file encryption record. Every
     * record's length is checked against the room left before it is used, each step must move
     * forward, and only [MAX_EXTRA_RECORDS] are looked at, so a crafted area ends the walk.
     */
    private fun hasEncryptionRecord(body: ByteArray, from: Int, to: Int): Boolean {
        if (from < 0 || to > body.size) return false
        var at = from
        var records = 0
        while (at in 0 until to) {
            if (records++ >= MAX_EXTRA_RECORDS) return false
            val cursor = Vint(body, at)
            val length = cursor.next() ?: return false
            val room = to - cursor.position
            if (length <= 0 || length > room) return false
            val end = cursor.position + length.toInt()
            val kind = cursor.next() ?: return false
            if (kind == EXTRA5_ENCRYPTION) return true
            if (end <= at) return false
            at = end
        }
        return false
    }

    /** A cursor over RAR 5's variable length numbers: seven bits a byte, low group first, the top bit says more follow. */
    private class Vint(private val bytes: ByteArray, start: Int) {
        var position: Int = start
            private set

        class Read(val value: Long, val length: Int)

        /** The number at the start, with how many bytes it took, without moving. */
        fun read(): Read? {
            var value = 0L
            var shift = 0
            var at = position
            while (at < bytes.size && shift <= 56) {
                val b = bytes[at].toInt() and 0xFF
                value = value or ((b and 0x7F).toLong() shl shift)
                at++
                if (b and 0x80 == 0) return Read(value, at - position)
                shift += 7
            }
            return null
        }

        fun next(): Long? = read()?.also { position += it.length }?.value

        /** Steps over [count] bytes, or null when they run past the end. */
        fun skip(count: Int): Boolean? {
            if (position + count > bytes.size) return null
            position += count
            return true
        }
    }

    private fun startsWith(head: ByteArray, signature: ByteArray): Boolean {
        for (i in signature.indices) if (head[i] != signature[i]) return false
        return true
    }

    private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, at: Int): Long = u16(b, at).toLong() or (u16(b, at + 2).toLong() shl 16)
}
