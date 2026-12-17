package com.tmplayer.data

/**
 * What a file's first bytes say it is, whatever its name: a chat's archive is often named like a
 * video, or a video like an archive. Pure and total: any bytes, empty or random, answer null or a kind.
 */
object ArchiveSniff {
    enum class Kind { Zip, Rar4, Rar5 }

    private val ZIP = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val RAR4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    private val RAR5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

    /** The archive [head] (a file's first bytes) opens as, or null when it is neither a ZIP nor a RAR. */
    fun kind(head: ByteArray): Kind? = when {
        startsWith(head, RAR5) -> Kind.Rar5
        startsWith(head, RAR4) -> Kind.Rar4
        startsWith(head, ZIP) -> Kind.Zip
        else -> null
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
