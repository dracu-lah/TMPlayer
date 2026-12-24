package com.tmplayer.data

/**
 * What a file's first bytes say it is, whatever its name: a chat's archive is often named like a
 * video, or a video like an archive. Pure and total: any bytes, empty or random, answer null or a kind.
 */
object ArchiveSniff {
    enum class Kind { Zip, Rar4, Rar5, SevenZip }

    private val EBML = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
    private const val TS_SYNC: Byte = 0x47
    private const val TS_PACKET = 188
    const val HEAD_BYTES = 192

    private val ZIP = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val RAR4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    private val RAR5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

    private val SEVEN_ZIP = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)

    /** The archive [head] (a file's first bytes) opens as, or null when it is no ZIP, RAR or 7z. */
    fun kind(head: ByteArray): Kind? = when {
        startsWith(head, RAR5) -> Kind.Rar5
        startsWith(head, RAR4) -> Kind.Rar4
        startsWith(head, ZIP) -> Kind.Zip
        startsWith(head, SEVEN_ZIP) -> Kind.SevenZip
        else -> null
    }

    /**
     * Whether [head] (a file's first bytes) is a video container itself: Matroska or WebM (EBML),
     * MP4 or MOV (`ftyp` at 4), or MPEG-TS (`0x47`, the sync byte, again at 188 when the head reaches it).
     */
    fun videoHead(head: ByteArray): Boolean = when {
        startsWith(head, EBML) -> true
        head.size >= 8 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() && head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() -> true
        head.size > TS_PACKET -> head[0] == TS_SYNC && head[TS_PACKET] == TS_SYNC
        else -> false
    }

    /**
     * Whether a joined set plays through the archive path: false for a video head even when the name
     * says ZIP (pieces of a video named `.zip.001`), else the name or an archive head says so.
     */
    fun archiveOrRaw(nameIsArchive: Boolean, head: ByteArray): Boolean = when {
        videoHead(head) -> false
        else -> nameIsArchive || kind(head) != null
    }

    /** The first bytes [archiveOrRaw] judges, up to [HEAD_BYTES], or null for a read that fails. */
    suspend fun headOf(source: ZipSource): ByteArray? {
        if (source.size <= 0) return ByteArray(0)
        return runCatching { source.read(0, minOf(HEAD_BYTES.toLong(), source.size).toInt()) }.getOrNull()
    }

    /** The archive the first 8 bytes of [source] say it is; null for a video, random bytes or a read that fails. */
    suspend fun kindOf(source: ZipSource): Kind? {
        if (source.size < 4) return null
        val head = runCatching { source.read(0, minOf(8L, source.size).toInt()) }.getOrNull() ?: return null
        return kind(head)
    }

    /** Whether the joined [source] takes the archive path: its name says so, or its first bytes do whatever the name. */
    suspend fun takesArchivePath(name: String, source: ZipSource): Boolean =
        Archives.opensAsContainer(name) || kindOf(source) != null

    private fun startsWith(head: ByteArray, magic: ByteArray): Boolean =
        head.size >= magic.size && magic.indices.all { head[it] == magic[it] }
}
