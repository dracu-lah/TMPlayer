package com.tmplayer.data

import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import java.io.File

/**
 * Reading a file TDLib holds but keeps outside its own folder.
 *
 * TDLib's `readFilePart` refuses such a file with "File is not inside the cache". It is the copy a
 * device itself sent: a message this device posted (the resume sync file, a subtitle the viewer
 * sent to a chat) keeps pointing at the upload copy, which counts as downloaded and is never
 * moved into the cache, so downloading it again changes nothing. The bytes are on the disk, so
 * they are read from where TDLib says they are.
 */
object OutsideCacheRead {

    /**
     * [fileId]'s bytes read from its own local path, or null when TDLib has no path for it, the
     * copy is gone (a sweep took it), it is bigger than [maxBytes] or it cannot be read.
     */
    suspend fun fromDisk(td: TdlClient, fileId: Int, maxBytes: Long): ByteArray? {
        val path = (td.getFile(fileId) as? TdlResult.Success)?.result?.local?.path
        return fromDisk(path, maxBytes)
    }

    /** [path]'s whole content, null for no path, a missing or oversized file, or a read that fails. */
    fun fromDisk(path: String?, maxBytes: Long): ByteArray? {
        if (path.isNullOrBlank()) return null
        return runCatching {
            val file = File(path)
            if (!file.isFile || file.length() > maxBytes) null else file.readBytes()
        }.getOrNull()
    }
}
