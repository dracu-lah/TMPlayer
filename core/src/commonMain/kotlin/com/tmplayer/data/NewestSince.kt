package com.tmplayer.data

import com.tmplayer.platform.Logger

/**
 * What a chat has posted since the notices last looked, for [NewVideoAlerts] and [EpisodeAlerts]:
 * one page is not enough for a busy chat, whose mark would jump past what was never read.
 */
object NewestSince {

    /** The most pages one chat is read back: bounded on purpose, what lies past it is not announced. */
    const val MAX_PAGES = 5

    /** What one round read, by chat, and the chats with something new that it had no room for. */
    data class Round(val latest: Map<Long, List<MediaItem>>, val waiting: List<Long>)

    /**
     * Which of [chats] one check reads: not those whose last message ([lastId], null when not
     * known) is at or under their mark, then at most [max] of the rest, the ones left [waiting] last
     * time first and then those [first] puts ahead. A chat not read (left over, or its [read]
     * threw) is missing from [Round.latest], so its mark stays and a later check takes it.
     */
    suspend fun round(
        chats: List<Long>,
        marks: Map<Long, Long>,
        waiting: List<Long>,
        max: Int,
        lastId: suspend (Long) -> Long?,
        first: (Long) -> Boolean = { true },
        read: suspend (chatId: Long, mark: Long?) -> List<MediaItem>,
    ): Round {
        val changed = chats.filter { chatId ->
            val last = runCatchingCancellable { lastId(chatId) }.getOrNull()
            val mark = marks[chatId]
            mark == null || last == null || last > mark
        }
        val place = waiting.withIndex().associate { (index, chatId) -> chatId to index }
        val ordered = changed.sortedWith(compareBy<Long> { place[it] ?: Int.MAX_VALUE }.thenBy { !first(it) })
        val latest = HashMap<Long, List<MediaItem>>()
        // One chat at a time: a small device has the memory for one chat's pages, not two dozen's.
        for (chatId in ordered.take(max)) {
            runCatchingCancellable { latest[chatId] = read(chatId, marks[chatId]) }
                .onFailure { Logger.w(TAG, "chat not checked: ${it.message}") }
        }
        return Round(latest, ordered.drop(max))
    }

    private const val TAG = "NewestSince"

    /**
     * [chatId]'s newest videos back to [mark] (the newest one seen last time), or to the end of the
     * chat or [MAX_PAGES]. No mark yet: one page. A page that fails, in whole or in one of its
     * searches ([MediaPage.partial]), throws, so the caller keeps the old mark and the next check
     * has all of it.
     */
    suspend fun read(repository: ChatRepository, chatId: Long, mark: Long?, pageSize: Int): List<MediaItem> =
        read(mark) { repository.mediaPage(chatId, it, pageSize = pageSize) }

    internal suspend fun read(mark: Long?, page: suspend (MediaCursors) -> MediaPage): List<MediaItem> {
        val found = mutableListOf<MediaItem>()
        var cursors = MediaCursors()
        for (number in 1..MAX_PAGES) {
            val next = page(cursors)
            // One search failed (a flood wait): the others' answers would move the mark past it.
            check(mark == null || !next.partial) { "part of a page could not be read" }
            found += next.items
            cursors = next.cursors
            if (mark == null || next.endReached || next.items.any { it.messageId <= mark }) break
        }
        return found
    }
}
