package com.tmplayer.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The lists [EndScreenRows] chooses from, read from what the app already holds in memory (HX107):
 * the chat's listing in [PageQueries]' cache (read off the disk at start), else Home's cached
 * row for the chat, and Home's cached Recently added. Nothing is asked of Telegram, so it is
 * ready at once and an empty answer simply hides the rows.
 */
object EndScreenData {

    /**
     * @param watchedKeys the Watched list's keys ([ProgressKeys]).
     * @param kidsAllowed the kids lock's chats, null when it is off.
     */
    suspend fun rows(
        current: MediaItem,
        watchedKeys: Set<String>,
        kidsAllowed: Set<Long>?,
        minSize: Long,
        maxSize: Long,
    ): EndScreenRows.Rows = withContext(Dispatchers.Default) {
        runCatchingCancellable {
            val grid = if (current.chatId == 0L) null else PageQueries.cache.data<ChatGrid>(QueryKey.ChatMedia(current.chatId, current.topicId))?.items
            val home = HomeCache.load()
            val chat = (grid ?: home?.loaded?.get(current.chatId)).orEmpty()
            // Home keeps a higher floor for Recently added so trailers and samples stay out of it.
            val floor = SizeFilter.homeMin(minSize)
            val recent = home?.recent.orEmpty().filter { SizeFilter.matches(it.sizeBytes, floor, maxSize) }
            EndScreenRows.select(
                current = current,
                chat = chat,
                recent = recent,
                watched = { ProgressKeys.of(it.chatId, it.messageId) in watchedKeys },
                allowed = { KidsLock.allows(kidsAllowed, it.chatId) && SizeFilter.matches(it.sizeBytes, minSize, maxSize) },
            )
        }.getOrDefault(EndScreenRows.Rows())
    }
}
