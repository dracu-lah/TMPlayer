@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.tmplayer.ui.browse

import com.tmplayer.data.FeedLane
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.ShelfEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Invented videos for Recently added's See all, and a feed that reads them a few at a time. */
internal object SeeAllFixture {

    fun video(chatId: Long, n: Int, name: String) = MediaItem(
        chatId = chatId, messageId = (10_000 - n).toLong() * 16, fileId = n, title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_700_000_000 - n, fileName = "$name.mp4",
    )

    /** A plain name with no number in it, so no two videos read as episodes of one show. */
    fun plain(chatId: Long, n: Int): MediaItem {
        fun letter(i: Int) = 'a' + i % 26
        return video(chatId, n, "Holiday " + letter(n / 26) + letter(n) + letter(n * 7))
    }

    fun row(shelf: List<MediaItem>, chatIds: List<Long>) =
        HomeRow.Recent(shelf.map { ShelfEntry.File(it) }, loaded = true, chatIds = chatIds, asRow = true)

    /**
     * A feed over one chat whose videos past [row]'s are [older], [page] at a time.
     * [before] runs in front of every read: it waits or throws.
     */
    fun feed(row: HomeRow.Recent, older: List<MediaItem>, page: Int = 2, before: suspend () -> Unit = {}): RowFeed {
        val seed = row.entries.map { (it as ShelfEntry.File).item }
        val chat = seed.first().chatId
        return RowFeed(
            CoroutineScope(SupervisorJob() + Dispatchers.Main),
            listOf(FeedLane(chat, MediaCursors(video = 0), oldest = seed.minOf { it.date })),
            seed,
            row,
            { _: Long, cursors: MediaCursors ->
                before()
                val from = cursors.video.toInt()
                val items = older.drop(from).take(page)
                MediaPage(items, MediaCursors(video = (from + items.size).toLong()), endReached = from + items.size >= older.size)
            },
            { items: List<MediaItem> -> items },
            Dispatchers.Unconfined,
        )
    }
}
