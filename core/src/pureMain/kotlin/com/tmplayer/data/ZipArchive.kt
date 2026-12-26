package com.tmplayer.data

/**
 * Bytes of an archive that can be read by range: a whole file, or the pieces of a split one
 * ([SplitPieces]) read as one stream. [read] answers fewer bytes only at the end, and null when
 * the bytes cannot be had (a piece missing, the network gone).
 */
interface ZipSource {
    val size: Long
    suspend fun read(offset: Long, length: Int): ByteArray?
}

/** One file inside a ZIP, with every offset already mapped into the joined stream. */
data class ZipEntry(
    val name: String,
    /** 0 is STORE (the bytes as they are); 8 is deflate, and so on: anything else cannot stream. */
    val method: Int,
    val compressedSize: Long,
    val uncompressedSize: Long,
    /** Where the entry's local header starts in the joined stream. */
    val headerOffset: Long,
    val encrypted: Boolean,
    /**
     * Where the entry's bytes begin in the joined stream, when the format says so itself (a RAR's
     * block headers, [RarArchive]); -1 for a ZIP, whose local header has to be read for it.
     */
    val dataStart: Long = -1,
    /** The name's length in bytes as a ZIP's directory has it, to check a header found by a moved offset; -1 if unknown. */
    val nameLength: Int = -1,
    /** A RAR entry whose first bytes are in the volume before this one. */
    val splitBefore: Boolean = false,
    /** A RAR entry that carries on in the next volume: its bytes here are only a part. */
    val splitAfter: Boolean = false,
) {
    val isDirectory: Boolean get() = name.endsWith('/')

    /** A RAR entry cut over volumes, either way. */
    val split: Boolean get() = splitBefore || splitAfter

    /** Plays as a slice of the archive: stored as it is, not locked. */
    val streamable: Boolean get() = method == 0 && !encrypted && !isDirectory && compressedSize == uncompressedSize

    /** The words for why a video inside cannot play, or null when it can. */
    val blocker: ZipBlocker?
        get() = when {
            isDirectory -> null
            encrypted -> ZipBlocker.Encrypted
            method != 0 -> ZipBlocker.Compressed
            else -> null
        }
}

enum class ZipBlocker { Compressed, Encrypted }

/**
 * One run of a video's bytes: [length] bytes from [start]. For a video stored over a RAR's volumes
 * ([RarArchive.inspectVolumes]) there is one a volume, [start] counted in the volumes joined end to end.
 */
data class ArchiveSlice(val start: Long, val length: Long)

/**
 * The answer [ZipArchive.inspect] gives: [entry] is the video to play for [Kind.Playable], and the
 * entry that would have been (the reason) for a compressed or locked archive.
 *
 * A RAR's video says where its bytes are itself: [slices], in order, one a volume. [missingPart] is
 * the first volume (counted from 1) that the video goes on into and is not in hand: the video then
 * plays up to it, and [notice] says so.
 */
data class ZipVerdict(
    val kind: Kind,
    val entry: ZipEntry? = null,
    val rar: Boolean = false,
    val slices: List<ArchiveSlice> = emptyList(),
    val missingPart: Int = 0,
    /** For [Kind.EndMissing]: how many pieces of the set are in hand. */
    val pieces: Int = 0,
    /** For [Kind.Playable]: how many videos the archive names, [entry] included. */
    val videos: Int = 1,
    /** What was read of a ZIP's directory, for the log: counts and offsets, never a name. */
    val facts: String = "",
) {
    enum class Kind {
        /** A stored video: it plays straight out of the archive. */
        Playable,

        /** The video is deflated or otherwise packed: it needs unpacking first. */
        Compressed,

        /** A password protects it. */
        Encrypted,

        /** A directory of more files, or a larger one, than is worth reading: named, never opened. */
        TooLarge,

        /** A ZIP with no video in it. */
        NoVideo,

        /** Not a ZIP, cut short, a piece missing or the bytes unreachable. */
        Unreadable,

        /** A later volume of a RAR set without the first: the video's start is in a volume not in hand. */
        Volumes,

        /** A ZIP set cut into raw pieces whose last piece (the one with the directory) is not in hand. */
        EndMissing,
    }

    /** The sentence the player shows for this verdict, or null for [Kind.Playable]. */
    val reason: String?
        get() = with(com.tmplayer.i18n.L) {
            when (kind) {
                Kind.Playable -> null
                Kind.Compressed -> if (rar) playerRarCompressed else playerZipCompressed
                Kind.Encrypted -> if (rar) playerRarEncrypted else playerZipEncrypted
                Kind.TooLarge -> if (rar) playerRarTooLarge else playerZipTooLarge
                Kind.NoVideo -> if (rar) playerRarNoVideo else playerZipNoVideo
                Kind.Unreadable -> if (rar) playerRarUnreadable else playerZipUnreadable
                Kind.Volumes -> playerRarFirstMissing
                Kind.EndMissing -> playerZipLastMissing(pieces)
            }
        }

    /** What the player says over a video that plays: a volume not in hand, or other videos beside it. Or null. */
    val notice: String?
        get() = when {
            kind != Kind.Playable -> null
            missingPart > 1 -> com.tmplayer.i18n.L.playerRarPartMissing(missingPart)
            videos > 1 -> com.tmplayer.i18n.L.playerArchiveVideos(videos)
            else -> null
        }

    /** Whether trying again could change the answer: only a directory that could not be read. */
    val retryable: Boolean get() = kind == Kind.Unreadable || kind == Kind.EndMissing
}

/**
 * Reads a ZIP's directory from its tail and finds where a stored (uncompressed) video's bytes
 * sit, so the video can play straight out of the archive, split or not, with seeking. Nothing
 * here unpacks: a compressed entry is named as such and left alone.
 *
 * Handles ZIP64 (archives over 4 GB, which is the reason a video is zipped at all for Telegram's
 * limit), a comment after the directory, and the two ways an archive is split: raw byte pieces
 * (`.zip.001`, `.zip.002`, joined into one stream, headers say disk 0) and real multi-disk
 * volumes (`.z01`, `.z02`, `.zip`, whose headers count a disk and an offset in it: pass the start
 * of each disk in the joined stream as [diskStarts]).
 *
 * Reads outside data, so nothing here throws and nothing trusts a size: a bad archive answers
 * null or an empty list. The tail read is bounded by the largest comment ZIP allows, the
 * directory by [MAX_DIRECTORY] and [MAX_ENTRIES].
 */
object ZipArchive {

    const val MAX_ENTRIES = 20_000
    const val MAX_DIRECTORY = 16L * 1024 * 1024

    private const val SIG_EOCD = 0x06054b50L
    private const val SIG_EOCD64 = 0x06064b50L
    private const val SIG_LOCATOR64 = 0x07064b50L
    private const val SIG_CENTRAL = 0x02014b50L
    private const val SIG_LOCAL = 0x04034b50L
    private const val EOCD_MIN = 22
    private const val MAX_COMMENT = 65_535
    private const val LOCATOR64 = 20
    private const val EOCD64_MIN = 56
    private const val CENTRAL_MIN = 46
    private const val LOCAL_MIN = 30
    private const val FOUR_GB = 1L shl 32
    private val ARCHIVE_NAME = Regex("""\.(zip|rar|7z|r\d\d|z\d\d|\d{3})$""", RegexOption.IGNORE_CASE)

    /** Whether the first bytes of a stream are a ZIP's: a local header, or an empty archive's end record. */
    fun looksLikeZip(head: ByteArray): Boolean {
        if (head.size < 4) return false
        val sig = u32(head, 0)
        return sig == SIG_LOCAL || sig == SIG_EOCD
    }

    /**
     * Every entry of the archive in [source], or null when it is not a ZIP, is cut short or its
     * directory is unreadable. [diskStarts] maps a multi-disk archive's disk numbers into the
     * joined stream; leave it empty for a single file or raw byte pieces.
     */
    suspend fun entries(source: ZipSource, diskStarts: List<Long> = emptyList()): List<ZipEntry>? =
        load(source, diskStarts).entries

    /**
     * What the player says about [source]: the one video it can stream, or the reason it cannot,
     * in a word each ([ZipVerdict]). Reads only the directory (a bounded tail and the directory
     * itself), never the archive's contents: a password protected archive, a compressed one, one
     * listing more files than [MAX_ENTRIES] or a directory larger than [MAX_DIRECTORY] are named
     * and left unopened.
     */
    suspend fun inspect(source: ZipSource, diskStarts: List<Long> = emptyList(), pieces: Int = 0): ZipVerdict {
        val loaded = try {
            load(source, diskStarts)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return ZipVerdict(ZipVerdict.Kind.Unreadable)
        }
        val facts = loaded.facts
        if (loaded.huge) return ZipVerdict(ZipVerdict.Kind.TooLarge, facts = facts)
        // Not a ZIP: a stored video in a RAR plays the same way ([RarArchive]), found by its signature.
        val entries = loaded.entries ?: return if (loaded.noEnd && pieces > 1 && startsLikeZip(source)) {
            // A set of raw pieces with no end record in its tail: the last pieces are not in hand yet.
            ZipVerdict(ZipVerdict.Kind.EndMissing, pieces = pieces, facts = facts)
        } else {
            rarOrUnreadable(source).let { if (it.rar) it else it.copy(facts = facts) }
        }
        val best = bestVideo(entries)
        val blocked = if (best == null) blockedVideo(entries) else null
        val video = best ?: if (blocked == null && entries.none { isVideoName(it.name) }) unnamedVideo(source, entries) else null
        if (video != null) {
            // An offset found by moving the directory is a deduction: the header must agree before anything plays.
            if (loaded.moved && !headerAgrees(source, video)) {
                return ZipVerdict(ZipVerdict.Kind.Unreadable, facts = "$facts, header check failed")
            }
            return ZipVerdict(ZipVerdict.Kind.Playable, video, videos = videoCount(entries).coerceAtLeast(1), facts = facts)
        }
        return when (blocked?.blocker) {
            ZipBlocker.Encrypted -> ZipVerdict(ZipVerdict.Kind.Encrypted, blocked, facts = facts)
            ZipBlocker.Compressed -> ZipVerdict(ZipVerdict.Kind.Compressed, blocked, facts = facts)
            // A directory read short says nothing of what it did not list.
            null -> ZipVerdict(if (loaded.broken) ZipVerdict.Kind.Unreadable else ZipVerdict.Kind.NoVideo, facts = facts)
        }
    }

    /** The largest entry that could be a video whatever it is called, told by its first bytes; or null. */
    private suspend fun unnamedVideo(source: ZipSource, entries: List<ZipEntry>): ZipEntry? {
        val largest = entries.filter { it.streamable && it.uncompressedSize >= MediaText.MIN_BARE_VIDEO_BYTES }
            .maxByOrNull { it.uncompressedSize } ?: return null
        return try {
            val start = dataOffset(source, largest) ?: return null
            val head = source.read(start, ArchiveSniff.HEAD_BYTES) ?: return null
            largest.takeIf { ArchiveSniff.videoHead(head) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            null
        }
    }

    private suspend fun headerAgrees(source: ZipSource, entry: ZipEntry): Boolean {
        val header = try {
            source.read(entry.headerOffset, LOCAL_MIN)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            null
        } ?: return false
        if (header.size < LOCAL_MIN || u32(header, 0) != SIG_LOCAL || u16(header, 26) != entry.nameLength) return false
        val start = entry.headerOffset + LOCAL_MIN + u16(header, 26) + u16(header, 28)
        return entry.uncompressedSize <= source.size - start
    }

    private suspend fun startsLikeZip(source: ZipSource): Boolean {
        val head = try {
            source.read(0, 4)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            null
        }
        return head != null && looksLikeZip(head)
    }

    private suspend fun rarOrUnreadable(source: ZipSource): ZipVerdict {
        val head = try {
            source.read(0, 8)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            null
        }
        return if (head != null && RarArchive.looksLikeRar(head)) RarArchive.inspect(source) else ZipVerdict(ZipVerdict.Kind.Unreadable)
    }

    /**
     * The directory read, or why it was not: [huge] is an archive named and left alone, not a broken
     * one. [broken] is a directory read short of what it says it holds; [moved] is one found away
     * from where it says it is, its offsets corrected.
     */
    private class Loaded(
        val entries: List<ZipEntry>?,
        val facts: String,
        val huge: Boolean = false,
        val noEnd: Boolean = false,
        val broken: Boolean = false,
        val moved: Boolean = false,
    )

    private suspend fun load(source: ZipSource, diskStarts: List<Long>): Loaded {
        val total = source.size
        fun failed(why: String) = Loaded(null, "$why, size $total")
        if (total < EOCD_MIN) return failed("too short")
        val tailLength = minOf(total, (EOCD_MIN + MAX_COMMENT).toLong()).toInt()
        val tailStart = total - tailLength
        val tail = source.read(tailStart, tailLength) ?: return failed("tail not read")
        if (tail.size < EOCD_MIN) return failed("tail not read")

        val at = findEocd(tail) ?: return Loaded(null, "no end record, size $total", noEnd = true)
        var entryCount = u16(tail, at + 10).toLong()
        var directorySize = u32(tail, at + 12)
        var directoryOffset = u32(tail, at + 16)
        var directoryDisk = u16(tail, at + 6)
        // Where the record that ends the directory really is: the directory lies right before it.
        var directoryEnd = tailStart + at

        val needsZip64 = entryCount == 0xFFFFL || directorySize == 0xFFFFFFFFL || directoryOffset == 0xFFFFFFFFL || directoryDisk == 0xFFFF
        if (needsZip64) {
            // The ZIP64 locator sits right before the end record, and points at the ZIP64 end record.
            val locator = tailStart + at - LOCATOR64
            if (locator < 0) return failed("no zip64 locator")
            val loc = source.read(locator, LOCATOR64) ?: return failed("no zip64 locator")
            if (loc.size < LOCATOR64 || u32(loc, 0) != SIG_LOCATOR64) return failed("no zip64 locator")
            val recordDisk = u32(loc, 4).toInt()
            var recordAt = joined(recordDisk, u64(loc, 8), diskStarts, total)
            var record = recordAt?.let { source.read(it, EOCD64_MIN) }
            if (!isRecord64(record) && diskStarts.isEmpty() && locator >= EOCD64_MIN) {
                // Moved with everything else: it ends where the locator starts.
                recordAt = locator - EOCD64_MIN
                record = source.read(recordAt, EOCD64_MIN)
            }
            if (record == null || recordAt == null || !isRecord64(record)) return failed("no zip64 end record")
            directoryDisk = u32(record, 20).toInt()
            entryCount = u64(record, 32)
            directorySize = u64(record, 40)
            directoryOffset = u64(record, 48)
            directoryEnd = recordAt
        }
        if (entryCount < 0 || directorySize < 0 || directoryOffset < 0) return failed("bad directory numbers")
        val zip64 = if (needsZip64) "yes" else "no"
        if (entryCount > MAX_ENTRIES || directorySize > MAX_DIRECTORY) {
            return Loaded(null, "too large: entries $entryCount, directory $directorySize bytes, size $total", huge = true)
        }
        if (entryCount == 0L) return Loaded(emptyList(), "entries 0 of 0, size $total, zip64 $zip64")

        suspend fun directoryFrom(start: Long?): ByteArray? {
            if (start == null || start + directorySize > total) return null
            return source.read(start, directorySize.toInt())?.takeIf { it.size >= directorySize }
        }
        fun startsAsDirectory(bytes: ByteArray?) = bytes != null && bytes.size >= CENTRAL_MIN && u32(bytes, 0) == SIG_CENTRAL
        var directory = directoryFrom(joined(directoryDisk, directoryOffset, diskStarts, total))
        var delta = 0L
        if (!startsAsDirectory(directory) && diskStarts.isEmpty()) {
            val real = directoryEnd - directorySize
            if (real >= 0 && real != directoryOffset) {
                val there = directoryFrom(real)
                if (startsAsDirectory(there)) {
                    directory = there
                    delta = real - directoryOffset
                }
            }
        }
        if (directory == null) return failed("directory not where stated, zip64 $zip64")
        val wrapped = !needsZip64 && delta > 0 && delta % FOUR_GB == 0L

        val found = ArrayList<ZipEntry>()
        var cursor = 0
        var previous = 0L
        var wraps = 0L
        while (cursor + CENTRAL_MIN <= directory.size && found.size < entryCount) {
            if (u32(directory, cursor) != SIG_CENTRAL) break
            val flags = u16(directory, cursor + 8)
            val method = u16(directory, cursor + 10)
            var compressed = u32(directory, cursor + 20)
            var uncompressed = u32(directory, cursor + 24)
            val nameLength = u16(directory, cursor + 28)
            val extraLength = u16(directory, cursor + 30)
            val commentLength = u16(directory, cursor + 32)
            var disk = u16(directory, cursor + 34)
            var offset = u32(directory, cursor + 42)
            val next = cursor + CENTRAL_MIN + nameLength + extraLength + commentLength
            if (next > directory.size) break
            val nameStart = cursor + CENTRAL_MIN
            val name = directory.decodeToString(nameStart, nameStart + nameLength)

            // The ZIP64 extra holds, in this order, only the fields the base record set to all ones.
            var extra = nameStart + nameLength
            val extraEnd = extra + extraLength
            while (extra + 4 <= extraEnd) {
                val id = u16(directory, extra)
                val length = u16(directory, extra + 2)
                val body = extra + 4
                if (body + length > extraEnd) break
                if (id == 0x0001) {
                    var p = body
                    fun next64(): Long? = if (p + 8 <= body + length) u64(directory, p).also { p += 8 } else null
                    if (uncompressed == 0xFFFFFFFFL) uncompressed = next64() ?: -1
                    if (compressed == 0xFFFFFFFFL) compressed = next64() ?: -1
                    if (offset == 0xFFFFFFFFL) offset = next64() ?: -1
                    if (disk == 0xFFFF && p + 4 <= body + length) disk = u32(directory, p).toInt()
                }
                extra = body + length
            }

            var at = offset
            if (wrapped && at >= 0) {
                // Offsets cut to 32 bits: they run upwards, so each step back is one more 4 GB.
                if (at < previous) wraps += FOUR_GB
                previous = at
                at += wraps
            } else if (at >= 0) {
                at += delta
            }
            val header = if (compressed < 0 || uncompressed < 0 || offset < 0) null else joined(disk, at, diskStarts, total)
            if (header != null) {
                found += ZipEntry(
                    name = name,
                    method = method,
                    compressedSize = compressed,
                    uncompressedSize = uncompressed,
                    headerOffset = header,
                    encrypted = flags and 1 != 0,
                    nameLength = nameLength,
                )
            }
            cursor = next
        }
        val broken = found.size < entryCount
        val moved = delta != 0L
        val files = found.filterNot { it.isDirectory }
        val facts = "entries ${found.size} of $entryCount, stored ${files.count { it.method == 0 }}, " +
            "packed ${files.count { it.method != 0 }}, locked ${files.count { it.encrypted }}, " +
            "video names ${files.count { isVideoName(it.name) }}, archives inside ${files.count { ARCHIVE_NAME.containsMatchIn(it.name) }}, " +
            (if (!moved) "directory in place" else "directory moved by $delta${if (wrapped) " (offsets wrapped)" else ""}") +
            ", zip64 $zip64, size $total"
        return Loaded(found, facts, broken = broken, moved = moved)
    }

    private fun isRecord64(record: ByteArray?): Boolean = record != null && record.size >= EOCD64_MIN && u32(record, 0) == SIG_EOCD64

    /**
     * Where the bytes of [entry] begin in the joined stream, read from its local header (whose
     * name and extra field lengths can differ from the directory's), or null when the header is
     * missing, wrong or would put the bytes outside the archive.
     */
    suspend fun dataOffset(source: ZipSource, entry: ZipEntry): Long? {
        if (!entry.streamable) return null
        // A RAR's headers say where the bytes are: only that they lie inside the archive is checked.
        if (entry.dataStart >= 0) return entry.dataStart.takeIf { entry.uncompressedSize <= source.size - it }
        val header = source.read(entry.headerOffset, LOCAL_MIN) ?: return null
        if (header.size < LOCAL_MIN || u32(header, 0) != SIG_LOCAL) return null
        val start = entry.headerOffset + LOCAL_MIN + u16(header, 26) + u16(header, 28)
        if (start < 0 || entry.uncompressedSize > source.size - start) return null
        return start
    }

    /**
     * The one video to play out of an archive: the largest stored entry that is a video. A stored
     * one far smaller than a compressed video beside it ([SAMPLE_SHARE]) is a sample or a trailer,
     * not what was posted, so there is none: the archive is named for the compressed one.
     */
    fun bestVideo(entries: List<ZipEntry>): ZipEntry? {
        val stored = entries.filter { it.streamable && isVideoName(it.name) }.maxByOrNull { it.uncompressedSize } ?: return null
        val blocked = blockedVideo(entries) ?: return stored
        return stored.takeIf { blocked.uncompressedSize / SAMPLE_SHARE <= stored.uncompressedSize }
    }

    /** The videos an archive names; samples and a Mac's "._" shadow files are none. */
    fun videoCount(entries: List<ZipEntry>): Int = entries.count {
        val leaf = it.name.substringAfterLast('/')
        isVideoName(it.name) && !it.name.startsWith("__MACOSX/") && !leaf.startsWith("._") &&
            !SAMPLE_NAME.containsMatchIn(leaf.substringBeforeLast('.'))
    }

    private val SAMPLE_NAME = Regex("""(^|[^a-z])sample([^a-z]|$)""", RegexOption.IGNORE_CASE)

    /** A stored video under this share of a compressed one beside it is that one's sample. */
    const val SAMPLE_SHARE = 4L

    /** The largest entry that would be a video but cannot stream, to say why. */
    fun blockedVideo(entries: List<ZipEntry>): ZipEntry? =
        entries.filter { it.blocker != null && isVideoName(it.name) }
            .maxByOrNull { it.uncompressedSize }

    fun isVideoName(name: String): Boolean =
        name.substringAfterLast('/').substringAfterLast('.', "").lowercase() in MediaText.VIDEO_EXTENSIONS

    /** A disk's number and offset in it, as a position in the joined stream; null when it points nowhere. */
    private fun joined(disk: Int, offset: Long, diskStarts: List<Long>, total: Long): Long? {
        if (offset < 0) return null
        val base = when {
            disk == 0 -> diskStarts.firstOrNull() ?: 0L
            disk in diskStarts.indices -> diskStarts[disk]
            else -> return null
        }
        val at = base + offset
        return at.takeIf { it in 0 until total }
    }

    private fun findEocd(tail: ByteArray): Int? {
        var at = tail.size - EOCD_MIN
        while (at >= 0) {
            if (tail[at] == 0x50.toByte() && u32(tail, at) == SIG_EOCD) {
                val comment = u16(tail, at + 20)
                // The comment must end exactly at the end of the file, or this is bytes that only look like one.
                if (at + EOCD_MIN + comment == tail.size) return at
            }
            at--
        }
        return null
    }

    private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, at: Int): Long =
        (u16(b, at).toLong()) or (u16(b, at + 2).toLong() shl 16)

    /** A 64-bit field, or -1 when it does not fit a Long (an archive that large is not one to trust). */
    private fun u64(b: ByteArray, at: Int): Long {
        val high = u32(b, at + 4)
        if (high > 0x7FFFFFFFL) return -1
        return u32(b, at) or (high shl 32)
    }
}
