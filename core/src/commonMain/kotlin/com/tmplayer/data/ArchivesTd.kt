package com.tmplayer.data

import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageDocument

/**
 * The archive in [message] worth a row under the chat's videos ([Archives.worthListing]: named
 * like a video, or large enough to be one), or null when it holds anything else. Only documents:
 * a video Telegram sent as a video is never an archive, whatever it is called. The rest of
 * [Archives] is pure and shared with the browser build.
 */
internal fun archiveOf(message: Message): ArchiveFile? {
    val content = message.content as? MessageDocument ?: return null
    val document = content.document
    val name = MediaText.archiveName(document.fileName.orEmpty(), content.caption?.text)
    val mime = document.mimeType.orEmpty()
    val kind = Archives.kindOf(name, mime) ?: return null
    val size = document.document.size.takeIf { it > 0 } ?: document.document.expectedSize
    val volume = Archives.isVolume(name)
    val worthy = Archives.worthListing(name, size, mime)
    // A small volume with a plain name is kept as a candidate: its set is judged together (Archives.listed),
    // so the last part of a split archive is not lost to the size one part is held to.
    val partOfVideoZip = (kind == ArchiveKind.Zip || kind == ArchiveKind.Rar) && MediaText.looksLikeVideoArchive(name, size)
    val videoPiece = partOfVideoZip && MediaText.isUnnamedPiece(name, size)
    if (!worthy && !videoPiece && !(volume && !partOfVideoZip)) return null
    return ArchiveFile(
        chatId = message.chatId,
        messageId = message.id,
        fileId = document.document.id,
        fileName = name,
        sizeBytes = size,
        date = message.date,
        kind = kind,
        volume = volume,
        locked = Archives.looksLocked(name, content.caption.text),
        candidate = if (videoPiece) size < Archives.UNNAMED_VIDEO_BYTES else !worthy,
        videoPiece = videoPiece,
    )
}
