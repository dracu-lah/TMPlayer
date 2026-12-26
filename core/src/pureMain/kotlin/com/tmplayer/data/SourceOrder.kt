package com.tmplayer.data

import kotlin.concurrent.Volatile

/**
 * The order of the list a video was opened from (GitHub 72): a grid sorted largest first, search
 * results, Recently added. Where the player would step through the chat by message
 * ([ChatOrder]), it steps through this list instead. Episodes keep the episode order. Held in
 * memory only: a player rebuilt after its process died goes back to the chat's order.
 */
object SourceOrder {

    private class Armed(val chatId: Long, val messageId: Long, val videos: List<MediaItem>)

    @Volatile
    private var armed: Armed? = null

    /** A press on [pressed] in [videos], as shown. A list that does not hold it arms nothing. */
    fun arm(pressed: MediaItem, videos: List<MediaItem>) {
        armed = if (videos.any { it.id == pressed.id }) Armed(pressed.chatId, pressed.messageId, videos.toList()) else null
    }

    /**
     * A press on a search result, the copy pressed standing for its group. A show is not a video
     * here. A press outside [groups] (the idle search's own rows arm themselves) changes nothing.
     */
    fun armResults(pressed: MediaItem, groups: List<ResultGroup>) {
        val videos = groups.filterNot { it.isShow }.map { group -> group.copies.firstOrNull { it.id == pressed.id } ?: group.lead }
        if (videos.any { it.id == pressed.id }) arm(pressed, videos)
    }

    /** The list for the player opening this video, once; empty when it was opened any other way. */
    fun take(chatId: Long, messageId: Long): List<MediaItem> {
        val press = armed ?: return emptyList()
        if (press.chatId != chatId || press.messageId != messageId) return emptyList()
        armed = null
        return press.videos
    }

    /** The videos either side of [current] in [order], or null when [order] does not hold it. */
    fun steps(order: List<MediaItem>, current: MediaItem, fitsNext: (MediaItem) -> Boolean = { true }): EpisodeSteps? {
        val usable = order.filter { it.splitPiece == null }
        val at = usable.indexOfFirst { it.id == current.id }
        if (at < 0) return null
        return EpisodeSteps(previous = usable.getOrNull(at - 1), next = usable.drop(at + 1).firstOrNull(fitsNext))
    }

    /**
     * Whether a chat grid's order is its own: by date with nothing searched or filtered it is the
     * chat's timeline, which [ChatOrder] follows past the pages loaded.
     */
    fun ownOrder(sort: VideoSort, query: String, filtered: Boolean): Boolean =
        (sort != VideoSort.Newest && sort != VideoSort.Oldest) || query.isNotBlank() || filtered
}
