package com.tmplayer.data

/**
 * Which download rows' messages were asked about again, and in which client, for both download
 * queues. A file id means something only in the client that issued it, so a new client is a new
 * question; a number Telegram refuses is asked about at most [MOST_FORCED] times per message and
 * client, so numbers that keep moving cannot loop for ever.
 */
class ReAsks {
    private val asked = HashMap<Int, Long>()
    private val forced = HashMap<Pair<Long, Long>, Pair<Long, Int>>()

    /**
     * Whether the message behind [fileId] is to be asked now, in the client of [generation].
     * [force]: Telegram just refused the number, so it is asked whatever was asked before.
     */
    fun claim(fileId: Int, chatId: Long, messageId: Long, generation: Long, force: Boolean): Boolean = synchronized(this) {
        if (force) {
            val last = forced[chatId to messageId]
            val times = if (last?.first == generation) last.second + 1 else 1
            if (times > MOST_FORCED) return@synchronized false
            forced[chatId to messageId] = generation to times
        } else if (asked[fileId] == generation) {
            return@synchronized false
        }
        asked[fileId] = generation
        true
    }

    /** No answer is no verdict: the next fetch asks once more. */
    fun unanswered(fileId: Int): Unit = synchronized(this) { asked -= fileId }

    /** [fileId] came out of the message just asked, in the client of [generation]. */
    fun answered(fileId: Int, generation: Long): Unit = synchronized(this) { asked[fileId] = generation }

    /** The row failed: a Try again starts its count afresh. */
    fun failed(chatId: Long, messageId: Long): Unit = synchronized(this) { forced -= chatId to messageId }

    fun clear(): Unit = synchronized(this) {
        asked.clear()
        forced.clear()
    }

    private companion object {
        const val MOST_FORCED = 2
    }
}
