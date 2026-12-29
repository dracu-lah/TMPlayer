package com.tmplayer.data

/**
 * One video the viewer asked to keep, in the only form that survives everything it has to survive.
 *
 * A download outlives the screen that started it, the activity that screen was in, and, once it is
 * queued behind another, the moment it was asked for. It therefore cannot be a [MediaItem] held in
 * a composable: it has to cross an intent to reach the service, and it has to cross a write to disk
 * to reach the next launch after the process is killed. Both encodings are here, next to each other,
 * so a field added to one is a field the other refuses to compile without.
 */
data class DownloadRequest(
    val fileId: Int,
    val title: String,
    val sizeBytes: Long,
    val chatId: Long,
    val messageId: Long,
    val chatTitle: String,
    val durationSec: Int,
    val mimeType: String,
    val fileName: String,
    /**
     * A message just read listed [fileId] as the upload itself, not one of Telegram's copies
     * ([TelegramQualities.isUpload]). False is "not known", as for a row stored before the mark.
     */
    val ofUpload: Boolean = false,
) {
    /** Enough of a [MediaItem] for the Downloads list, which reads five of its fields. */
    fun item(): MediaItem = MediaItem(
        chatId = chatId,
        messageId = messageId,
        fileId = fileId,
        title = title,
        sizeBytes = sizeBytes,
        durationSec = durationSec,
        mimeType = mimeType,
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = fileName,
    )

    /** One line of the stored queue. See [decode] for why it is not JSON. */
    fun encode(): String = listOf(
        fileId.toString(),
        title.clean(),
        sizeBytes.toString(),
        chatId.toString(),
        messageId.toString(),
        chatTitle.clean(),
        // The mark rides inside the length's field: an older build reads such a row, without its
        // length, where one more field would make it drop the row.
        if (ofUpload) durationSec.toString() + UPLOAD_MARK else durationSec.toString(),
        mimeType.clean(),
        fileName.clean(),
    ).joinToString(SEP.toString())

    private fun String.clean(): String = replace(SEP, ' ').replace(ROW, ' ')

    companion object {
        fun from(item: MediaItem, chatTitle: String): DownloadRequest = DownloadRequest(
            fileId = item.fileId,
            title = item.title,
            sizeBytes = item.sizeBytes,
            chatId = item.chatId,
            messageId = item.messageId,
            chatTitle = chatTitle,
            durationSec = item.durationSec,
            mimeType = item.mimeType,
            fileName = item.fileName,
        )

        /**
         * Rebuilds a request from its stored line, or null when the line cannot be trusted.
         *
         * Separator-delimited rather than JSON for the same reason [ResumeRecord] is: the store is
         * already full of lines in this shape, it costs no dependency, and a line written by an
         * older build is dropped here rather than thrown at whatever reads the queue. Titles are
         * release names full of punctuation, so the delimiters are the unprintable ones.
         */
        fun decode(line: String): DownloadRequest? {
            val parts = line.split(SEP)
            if (parts.size != FIELDS) return null
            val fileId = parts[0].toIntOrNull() ?: return null
            // Negative: a row moved aside, which asks its message for its number first.
            if (fileId == 0) return null
            return DownloadRequest(
                fileId = fileId,
                title = parts[1],
                sizeBytes = parts[2].toLongOrNull() ?: 0L,
                chatId = parts[3].toLongOrNull() ?: return null,
                messageId = parts[4].toLongOrNull() ?: return null,
                chatTitle = parts[5],
                durationSec = parts[6].removeSuffix(UPLOAD_MARK).toIntOrNull() ?: 0,
                mimeType = parts[7],
                fileName = parts[8],
                ofUpload = parts[6].endsWith(UPLOAD_MARK),
            )
        }

        /** The whole queue as one preference value, since it is only ever read and written whole. */
        fun encodeAll(requests: List<DownloadRequest>): String =
            requests.joinToString(ROW.toString()) { it.encode() }

        fun decodeAll(stored: String?): List<DownloadRequest> {
            if (stored.isNullOrEmpty()) return emptyList()
            return stored.split(ROW).mapNotNull(::decode).distinctBy { it.fileId }
        }

        /** Unit separator, between the fields of one request. */
        private const val SEP = ''

        /** Record separator, between requests. */
        private const val ROW = ''

        private const val FIELDS = 9

        /** Ends the length's field of a row known to be of the upload. */
        private const val UPLOAD_MARK = "u"

        /**
         * Where a download asks TDLib to begin: the second byte, which is in the same first part, so
         * the whole file comes all the same.
         *
         * From byte 0 TDLib tells Telegram it takes a CDN's copy (`FileDownloader::start_part`). For a
         * file from a CDN it writes down only the parts it has checked in one run from the start
         * (`PartsManager::get_bitmask`), while the size it reports counts them all. What was ahead of
         * the check, or behind a gap, is forgotten when the download is paused, and fetched again:
         * 326 MB came back as 262. From any other byte the file comes from Telegram itself and every
         * part is written down as it lands.
         */
        const val FETCH_FROM = 1L
    }
}
