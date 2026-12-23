package com.tmplayer.promo

import com.tmplayer.data.ChatKind
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchPoint
import kotlin.random.Random

/**
 * A large made-up library for speed and stress runs (`--es size M|L` in the promo build), beside
 * [PromoCatalog], which the store shots and the demo keep as it is. The same seed gives the same
 * library. Every title is invented; nothing names a real video.
 *
 * The first chat holds one show of [EPISODES] episodes among its videos, so it is the one to open.
 */
object LargeLibrary {

    enum class Size(val chats: Int, val videos: Int) {
        M(100, 1_000),
        L(500, 10_000),
        ;

        companion object {
            /** Null for "S", the demo library as it is, and for anything unknown. */
            fun of(name: String?): Size? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
    }

    const val EPISODES = 500
    const val DOWNLOADS = 200
    const val CONTINUE = 200
    const val LATER = 100

    /** Distinct pictures asked of [PromoCatalog.Pictures]: wide as [WIDE]n, upright as [TALL]n. */
    const val WIDE = "large_wide_"
    const val TALL = "large_tall_"
    const val WIDE_COUNT = 64
    const val TALL_COUNT = 32

    const val SERIES_TITLE = "Orchard Diary"

    private val places = listOf("Harbour", "Garden", "Hill road", "Riverside", "Old market", "Workshop", "Lake", "Forest path", "Rooftop", "Village green")
    private val doings = listOf("walk", "picnic", "repair notes", "practice", "timelapse", "morning", "tour", "talk", "cooking", "bike ride")
    private val groups = listOf("Club", "Circle", "Family", "Study group", "Neighbours", "Crew", "Society", "Friends")
    private val rightToLeft = listOf("رحلة إلى الشاطئ", "دروس الطبخ في المساء", "טיול בגן הקטן", "سفر خانوادگی به کوهستان", "שיעור אפייה ביתי")

    class Built(
        val size: Size,
        val chats: List<PromoCatalog.Chat>,
        /** Each chat's videos, newest first. */
        val byChat: Map<Long, List<MediaItem>>,
        val favourites: Set<Long>,
        val downloads: List<MediaItem>,
        val continueWatching: List<ResumeRecord>,
        val watchLater: List<WatchLaterRecord>,
        val art: Map<String, MediaItem>,
        private val stopped: Map<String, WatchPoint>,
    ) {
        val all: List<MediaItem> by lazy { byChat.values.flatten().sortedByDescending { it.date } }

        /** The first chat, with the long show in it. */
        val opened: List<MediaItem> get() = byChat.getValue(PromoCatalog.CINEMA)

        private val titles = chats.associate { it.id to it.title }

        fun chatTitle(id: Long): String = titles[id].orEmpty()

        fun point(item: MediaItem): WatchPoint? = stopped[item.id]
    }

    fun build(size: Size, pictures: PromoCatalog.Pictures, seed: Int = 1): Built {
        val random = Random(seed)
        val chats = List(size.chats) { i ->
            val id = if (i == 0) PromoCatalog.CINEMA else 10_000L + i
            val title = when {
                i == 0 -> "Orchard Club"
                i % 17 == 0 -> "${rightToLeft[i / 17 % rightToLeft.size]} $i"
                i % 13 == 0 -> "${places[i % places.size]} ${groups[i % groups.size].lowercase()} for everyone who keeps the weekend recordings together $i"
                else -> "${places[random.nextInt(places.size)]} ${groups[i % groups.size]} $i"
            }
            // Every fifth chat has no photo, and draws its initials.
            PromoCatalog.Chat(id, title, if (i % 5 == 4) null else "$WIDE${i % WIDE_COUNT}", if (i % 3 == 0) ChatKind.Channel else ChatKind.Group)
        }

        val byChat = LinkedHashMap<Long, MutableList<MediaItem>>()
        chats.forEach { byChat[it.id] = ArrayList() }
        var date = 2_000_000
        for (n in 0 until size.videos) {
            val episode = EPISODES - n
            val series = n < EPISODES
            // The show is all in the first chat; the other videos go round every chat.
            val chat = if (series) chats[0] else chats[n % chats.size]
            val name = when {
                series -> "$SERIES_TITLE S01E${episode.toString().padStart(3, '0')}.mp4"
                n % 19 == 0 -> "${rightToLeft[n % rightToLeft.size]} $n.mp4"
                n % 11 == 0 -> "${places[n % places.size]} ${doings[n % doings.size]} with everyone who came along, the whole afternoon from the first minute to the last, part kept for the family album $n.mp4"
                else -> "${places[random.nextInt(places.size)]} ${doings[random.nextInt(doings.size)]} $n.mp4"
            }
            val upright = !series && n % 6 == 0
            val picture = when {
                // No picture: the app draws its own cover.
                n % 7 == 3 -> null
                upright -> "$TALL${n % TALL_COUNT}"
                else -> "$WIDE${n % WIDE_COUNT}"
            }
            byChat.getValue(chat.id) += MediaItem(
                chatId = chat.id,
                messageId = 1_000_000L + n,
                fileId = 1_000_000 + n,
                title = name,
                sizeBytes = (20 + random.nextInt(900)) * 1024L * 1024,
                durationSec = 30 + random.nextInt(5_400),
                mimeType = "video/mp4",
                thumbnailFileId = 0,
                miniThumbnail = picture?.let(pictures::bytes),
                date = date--,
                fileName = name,
                width = if (upright) 720 else 1280,
                height = if (upright) 1280 else 720,
            )
        }

        val items = byChat.values.flatten()
        fun spread(count: Int, from: Int) = List(minOf(count, items.size)) { items[(from + it * (items.size / count).coerceAtLeast(1)) % items.size] }

        val watched = spread(CONTINUE, from = 1)
        val stopped = watched.associate { it.id to WatchPoint(it.durationSec * 1000L * (10 + random.nextInt(80)) / 100, it.durationSec * 1000L) }
        val continueWatching = watched.mapIndexed { i, item ->
            val at = stopped.getValue(item.id)
            ResumeRecord(
                chatId = item.chatId, messageId = item.messageId, fileId = item.fileId, title = item.title,
                chatTitle = chats.first { it.id == item.chatId }.title, sizeBytes = item.sizeBytes, durationSec = item.durationSec,
                positionMs = at.positionMs, durationMs = at.durationMs, updatedAt = 1_000_000L - i,
            )
        }
        val later = spread(LATER, from = 2)
        val watchLater = later.mapIndexed { i, item ->
            WatchLaterRecord(
                chatId = item.chatId, messageId = item.messageId, fileId = item.fileId, title = item.title,
                fileName = item.fileName, chatTitle = chats.first { it.id == item.chatId }.title, sizeBytes = item.sizeBytes,
                durationSec = item.durationSec, mimeType = item.mimeType, addedAt = 500_000L - i,
            )
        }

        return Built(
            size = size,
            chats = chats,
            byChat = byChat,
            favourites = chats.take(4).map { it.id }.toSet(),
            downloads = spread(DOWNLOADS, from = 3),
            continueWatching = continueWatching,
            watchLater = watchLater,
            art = (watched + later).associateBy { SettingsStore.progressKey(it.chatId, it.messageId) },
            stopped = stopped,
        )
    }
}
