package com.tmplayer.data

import kotlin.math.abs

/** A download row's move from the number it was stored under to the one its message holds now. */
class Renumber(val old: DownloadRequest, val new: DownloadRequest)

/** Whether two rows are of one video: its message, or with no message the number itself. */
fun DownloadRequest.sameVideo(other: DownloadRequest): Boolean =
    chatId == other.chatId && messageId == other.messageId && (messageId != 0L || fileId == other.fileId)

/**
 * The row under a number of its own, for one whose number another video needs now and whose own
 * cannot be had yet. Negative, so Telegram is never asked for it: the row asks its message for its
 * number before anything else. [taken] says whether a row has a number already.
 */
fun DownloadRequest.aside(taken: (Int) -> Boolean): DownloadRequest {
    var id = -abs(fileId)
    while (taken(id)) id--
    return copy(fileId = id)
}

/**
 * A move into Downloads by the video it moves, never by its file number: a new client numbers its
 * files afresh, so another video can hold the number of one still being moved.
 */
data class MoveKey(val folder: String?, val database: Int, val chatId: Long, val messageId: Long, val bare: Int) {
    companion object {
        fun of(folder: String?, request: DownloadRequest): MoveKey = MoveKey(
            folder, OfflineDownloads.databaseOf(folder), request.chatId, request.messageId,
            if (request.messageId == 0L) request.fileId else 0,
        )
    }
}

/**
 * Rows are kept by file number, so a row moved onto a number another row still holds would
 * overwrite it. That row is moved to its own number first, and so on until a number is free.
 */
object Renumbers {
    /**
     * [first] with every row that has to move with it, to be applied in one step, or null when one
     * of them cannot move and everything has to stay as it is. [rowAt] is the row under a number;
     * [fresh] is that row on the number its message holds now, null when it cannot be had or the
     * row is at work. Each row is asked about once, so this ends.
     */
    suspend fun plan(
        first: Renumber,
        rowAt: (Int) -> DownloadRequest?,
        fresh: suspend (DownloadRequest) -> DownloadRequest?,
    ): List<Renumber>? {
        val plan = mutableListOf(first)
        while (plan.size <= MOST_ROWS) {
            val to = plan.last().new
            val holder = rowAt(to.fileId) ?: return plan
            // Already leaving (two numbers swapped), or the same video listed twice.
            if (holder.sameVideo(to) || plan.any { it.old.sameVideo(holder) }) return plan
            val next = fresh(holder) ?: return null
            // Two videos of one file share a number: neither can be listed beside the other.
            if (plan.any { it.new.fileId == next.fileId }) return null
            plan += Renumber(holder, next)
        }
        return null
    }

    private const val MOST_ROWS = 16
}
