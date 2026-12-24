package com.tmplayer.data

/**
 * What a chat has posted since the notices last looked, for [NewVideoAlerts] and [EpisodeAlerts]:
 * one page is not enough for a busy chat, whose mark would jump past what was never read.
 */
object NewestSince {

    /** The most pages one chat is read back: bounded on purpose, what lies past it is not announced. */
    const val MAX_PAGES = 5

    /**
     * [chatId]'s newest videos back to [mark] (the newest one seen last time), or to the end of the
     * chat or [MAX_PAGES]. No mark yet: one page. A page that fails throws, so the caller keeps the
     * old mark and the next check has all of it.
     */
    suspend fun read(repository: ChatRepository, chatId: Long, mark: Long?, pageSize: Int): List<MediaItem> =
        read(mark) { repository.mediaPage(chatId, it, pageSize = pageSize) }

    internal suspend fun read(mark: Long?, page: suspend (MediaCursors) -> MediaPage): List<MediaItem> {
        val found = mutableListOf<MediaItem>()
        var cursors = MediaCursors()
        for (number in 1..MAX_PAGES) {
            val next = page(cursors)
            found += next.items
            cursors = next.cursors
            if (mark == null || next.endReached || next.items.any { it.messageId <= mark }) break
        }
        return found
    }
}
