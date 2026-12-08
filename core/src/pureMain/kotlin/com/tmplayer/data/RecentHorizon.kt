package com.tmplayer.data

/**
 * The newest videos of the whole account are two Telegram searches (videos, documents), each
 * answering its newest limit messages. Their answers reach back very
 * unevenly: forty videos of a busy account are the last hour, forty documents can be last week.
 * Listed together, a chat's old documents stood among its neighbours' newest videos and its own
 * newer videos were missing (issue 44, Recently added over two chosen chats).
 *
 * The rule is [PageHorizon]'s and [FeedMerge]'s, over dates since the chats are mixed: a message
 * is listed once every search that still has more has been read back past it. What lies beyond the
 * horizon is dropped; a search that ran out (fewer than it was asked for) holds nothing back.
 *
 * Pure: ChatRepository.recentMedia gives it the two answers.
 */
object RecentHorizon {

    /** One search's answer: the date of each message it found, and whether Telegram has more beyond them. */
    class Answer(val dates: List<Int>, val more: Boolean)

    /**
     * The date a message must be newer than to be listed: the newest of the full searches' oldest
     * dates. Null when no search has more (everything is final). A message on the horizon itself
     * waits: the search that holds it may have left another of that second out.
     */
    fun horizon(answers: List<Answer>): Int? =
        answers.filter { it.more && it.dates.isNotEmpty() }.maxOfOrNull { answer -> answer.dates.min() }

    /** Whether a message dated [date] is in its final place given [horizon]. */
    fun settled(date: Int, horizon: Int?): Boolean = horizon == null || date > horizon
}
