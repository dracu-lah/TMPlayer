package com.tmplayer.data

import kotlin.concurrent.Volatile
/**
 * What a browse screen asks of [LibraryIndex]. The kids lock and the added chats are not here: the
 * index reads them itself on every query, so no caller can ask without them.
 */
data class LibraryQuery(
    val kind: Kind = Kind.Everything,
    val length: VideoFacets.Length = VideoFacets.Length.Any,
    /** An ISO 639-1 code, or null for any. */
    val language: String? = null,
    val year: Int? = null,
    /** A genre's bit number (0 to 63) in [LibraryEntry.genres], or null for any. */
    val genre: Int? = null,
    /** Only videos not in [seen]; a show then stands at its first unwatched episode. */
    val unwatched: Boolean = false,
    /** [ProgressKeys.of] of every video started or watched. Read only when [unwatched]. */
    val seen: Set<String> = emptySet(),
    /** 18+ videos too, marked [LibraryEntry.sensitive]. Only for lists that blur them: never a Home row or a pick. */
    val includeSensitive: Boolean = false,
    val limit: Int = Int.MAX_VALUE,
) {
    enum class Kind { Everything, Shows, Singles }
}

/**
 * One video as the index keeps it: its names and facts from them and Telegram, no picture and no
 * caption beyond what a cut file name was made whole from ([MediaText.fullName]) or the title shown.
 */
data class LibraryEntry(
    val chatId: Long,
    val messageId: Long,
    /** The show's key, the same across chats, or empty for a single video. */
    val showKey: String,
    val season: Int,
    val episode: Int,
    /** 0 when nothing says. */
    val lengthSec: Int,
    val date: Int,
    /** 0 when nothing says. */
    val year: Int,
    val languages: List<String>,
    val sensitive: Boolean,
    /** One bit per genre, 0 while none is known. */
    val genres: Long = 0,
    /** When [genres] was learnt, in epoch seconds; 0 for never. */
    val genresAt: Int = 0,
    /** The file name, clipped, for search; empty in an entry kept before names were. */
    val name: String = "",
    /** The title Telegram's answer showed, where it differs from [name]. */
    val title: String = "",
    val sizeBytes: Long = 0,
    /** The day the title or its season came out, as days since 1970; null while unknown. */
    val released: Int? = null,
    /** The day this episode itself first aired; unlike [released] it says nothing of the season's other files. */
    val aired: Int? = null,
    /** When [released] and [aired] were learnt, in epoch seconds; 0 for never. */
    val releasedAt: Int = 0,
) {
    val id: String get() = "$chatId:$messageId"

    /** The names as search reads them ([Fuzzy.fold]), worked out once. */
    @Volatile
    private var foldedRead: String? = null

    internal val folded: String
        get() = foldedRead ?: Fuzzy.fold(if (title.isEmpty()) name else "$name $title").also { foldedRead = it }

    /**
     * A card for a video no page of this run has listed: no picture and no file, so it is looked up
     * ([MediaItem.fileId] 0) before it plays. Saving is refused until Telegram has been asked.
     */
    internal fun asItem(): MediaItem = MediaItem(
        chatId = chatId,
        messageId = messageId,
        fileId = 0,
        title = title.ifEmpty { name },
        sizeBytes = sizeBytes,
        durationSec = lengthSec,
        mimeType = "",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = date,
        fileName = name,
        canBeSaved = false,
        sensitive = sensitive,
    )
}

/** A card of a result: one video, or one show standing on one of its episodes. */
data class LibraryHit(val entry: LibraryEntry, val episodes: Int = 0) {
    val isShow: Boolean get() = entry.showKey.isNotEmpty()
}

/** A query's answer. Every count and choice in it is of videos the viewer may see now. */
data class LibraryResult(
    /** Newest first; where a length filter is on, videos of unknown length come last. */
    val hits: List<LibraryHit>,
    /** Cards before [LibraryQuery.limit]. */
    val cards: Int,
    /** Videos behind those cards: "{count} videos in your chats". */
    val videos: Int,
    /** Videos the viewer may see at all, before the query's filters. */
    val known: Int,
    val unknownLength: Int,
    /** Languages to offer, the most common first. */
    val languages: List<String>,
    /** Years to offer, the newest first. */
    val years: List<Int>,
    /** Genre bit to the number of videos that have it. */
    val genres: Map<Int, Int>,
    /** Videos with any genre. */
    val withGenre: Int,
    /** The index holds only the newest videos ([LibraryIndex.limit]). */
    val truncated: Boolean,
) {
    companion object {
        val NONE = LibraryResult(emptyList(), 0, 0, 0, 0, emptyList(), emptyList(), emptyMap(), 0, false)
    }
}

/** The filtering behind [LibraryIndex.query]. Internal: nothing outside core can give it its own gate. */
internal object LibraryFilter {

    fun run(entries: List<LibraryEntry>, query: LibraryQuery, allowed: Set<Long>?, truncated: Boolean): LibraryResult {
        val visible = entries.filter { KidsLock.allows(allowed, it.chatId) && (query.includeSensitive || !it.sensitive) }
        val languages = HashMap<String, Int>()
        val years = HashSet<Int>()
        val genres = HashMap<Int, Int>()
        var withGenre = 0
        // An episode seen in any of its copies is seen, whichever copies the filters leave.
        val seenEpisodes = HashSet<Triple<String, Int, Int>>()
        for (entry in visible) {
            entry.languages.forEach { languages[it] = (languages[it] ?: 0) + 1 }
            if (entry.year > 0) years.add(entry.year)
            if (entry.genres != 0L) {
                withGenre++
                for (bit in 0 until Long.SIZE_BITS) if (entry.genres and (1L shl bit) != 0L) genres[bit] = (genres[bit] ?: 0) + 1
            }
            if (query.unwatched && entry.showKey.isNotEmpty() && seen(entry, query)) seenEpisodes.add(episodeOf(entry))
        }

        val shows = HashMap<String, MutableList<LibraryEntry>>()
        val singles = ArrayList<LibraryEntry>()
        for (entry in visible) {
            if (!passes(entry, query)) continue
            if (entry.showKey.isEmpty()) {
                if (!query.unwatched || !seen(entry, query)) singles.add(entry)
            } else if (!query.unwatched || episodeOf(entry) !in seenEpisodes) {
                shows.getOrPut(entry.showKey) { ArrayList() }.add(entry)
            }
        }

        val cards = ArrayList<Card>(singles.size + shows.size)
        var videos = 0
        var unknown = 0
        val byLength = query.length != VideoFacets.Length.Any
        for (entry in singles) {
            videos++
            val lost = byLength && entry.lengthSec <= 0
            if (lost) unknown++
            cards.add(Card(LibraryHit(entry), entry.date, lost))
        }
        for (files in shows.values) {
            videos += files.size
            val lost = if (byLength) files.count { it.lengthSec <= 0 } else 0
            unknown += lost
            val newest = files.maxOf { it.date }
            val face = if (query.unwatched) {
                files.minWith(compareBy<LibraryEntry> { it.season }.thenBy { it.episode }.thenByDescending { it.date })
            } else {
                files.maxBy { it.date }
            }
            cards.add(Card(LibraryHit(face, files.mapTo(HashSet()) { episodeOf(it) }.size), newest, lost == files.size))
        }
        cards.sortWith(compareBy<Card> { it.unknownLength }.thenByDescending { it.date }.thenByDescending { it.hit.entry.messageId })

        return LibraryResult(
            hits = cards.take(query.limit.coerceAtLeast(0)).map { it.hit },
            cards = cards.size,
            videos = videos,
            known = visible.size,
            unknownLength = unknown,
            languages = languages.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key },
            years = years.sortedDescending(),
            genres = genres,
            withGenre = withGenre,
            truncated = truncated,
        )
    }

    private class Card(val hit: LibraryHit, val date: Int, val unknownLength: Boolean)

    private fun seen(entry: LibraryEntry, query: LibraryQuery) = ProgressKeys.of(entry.chatId, entry.messageId) in query.seen

    private fun episodeOf(entry: LibraryEntry) = Triple(entry.showKey, entry.season, entry.episode)

    /** An unknown length passes a length filter, as in a chat's own filters ([VideoFaceting]). */
    private fun passes(entry: LibraryEntry, query: LibraryQuery): Boolean {
        when (query.kind) {
            LibraryQuery.Kind.Everything -> Unit
            LibraryQuery.Kind.Shows -> if (entry.showKey.isEmpty()) return false
            LibraryQuery.Kind.Singles -> if (entry.showKey.isNotEmpty()) return false
        }
        if (query.language != null && query.language !in entry.languages) return false
        if (query.year != null && query.year != entry.year) return false
        if (query.genre != null && (query.genre !in 0 until Long.SIZE_BITS || entry.genres and (1L shl query.genre) == 0L)) return false
        if (entry.lengthSec > 0) {
            if (query.length == VideoFacets.Length.Short && entry.lengthSec >= VideoFacets.SHORT_MAX_SEC) return false
            if (query.length == VideoFacets.Length.Long && entry.lengthSec < VideoFacets.LONG_MIN_SEC) return false
        }
        return true
    }
}
