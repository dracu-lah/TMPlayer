package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesFill
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.Td
import com.tmplayer.platform.LruMap
import kotlinx.coroutines.CancellationException

/**
 * A show's page with every episode its chat holds, not only those the screen it was opened from
 * had read ([SeriesFill]): [series] on the first frame, then the show made whole once its chat has
 * been searched for it, a page at a time up to [SeriesFill.MAX_PAGES]. Kept per show for the run,
 * so opening it again draws it whole at once and asks again only behind it.
 */
@Composable
fun rememberWholeSeries(series: Series, topicId: Int = 0): Series = rememberWhole(series, topicId).series

/** [rememberWholeSeries] with whether the show is known to be whole, for pages that count what is missing. */
@Composable
fun rememberWhole(series: Series, topicId: Int = 0, attempt: Int = 0): WholeSeries.Whole {
    val whole by produceState(WholeSeries.starting(series), series, topicId, attempt) {
        // Try again: the failed answer makes way for the search.
        if (value.failed) value = value.copy(reading = true, failed = false)
        val read = try {
            WholeSeries.read(series, topicId = topicId) { partial -> if (partial != value) value = partial }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            println("WholeSeries: read failed: ${failure.message}")
            value.copy(reading = false, failed = true)
        }
        if (read != value) value = read
    }
    return whole
}

/** The searches behind [rememberWholeSeries], and what they found, by show. */
object WholeSeries {
    /**
     * A show as far as it was read, and whether its whole chat was (false: still [reading], [failed]
     * because the chat could not be searched, stopped at the page budget, or no name to search by).
     */
    data class Whole(val series: Series, val complete: Boolean, val reading: Boolean = false, val failed: Boolean = false)

    private val kept = LruMap<String, Whole>(KEPT)

    /** Goes up each time a show is read whole, so a card drawn before says its exact count. */
    var readWhole by mutableIntStateOf(0)
        private set

    /**
     * The viewer's "Smallest video shown", told by Home each time it reads its limits (the default
     * 50 MB until then). An episode under it is still listed ([SeriesFill.mergeSmall]): it is in
     * the chat, so it is not missing. A smaller file beside a larger one of the same episode is not.
     */
    @Volatile
    var floor: Long = SizeFilter.DEFAULT_MIN

    /** Where [read] searches: Telegram, a test's own answer otherwise. */
    @Volatile
    var search: suspend (chatId: Long, query: String, cursors: MediaCursors, topicId: Int) -> MediaPage? = ::telegram

    /** [series] as made whole before, when that still holds every episode it has now. */
    fun peek(series: Series): Whole? =
        kept[keyOf(series)]?.takeIf { it.series.key == series.key && numbers(it.series).containsAll(numbers(series)) }

    private fun numbers(series: Series) = series.episodes.mapTo(HashSet()) { it.season to it.episode }

    /** What a page shows before the search answers: the whole show kept, else what is held, being read. */
    fun starting(series: Series): Whole {
        val kept = peek(series) ?: return Whole(series, false, reading = true)
        return if (kept.complete) kept else kept.copy(reading = true, failed = false)
    }

    /**
     * Searches [series]' chat for it ([fetch], [search] by default) and folds in what belongs to it, a file under [floor] only as an episode held no other way.
     * [topicId] 0 searches the whole chat (a show's seasons can sit in other topics than its newest episode); a caller passes a topic only when its grid showed one.
     * [onFold] hears the show every [SeriesFill.FOLD_EVERY] pages. The result is complete only
     * when the search reached the end of the chat; a failed or empty fetch, or the page budget, leaves it partial.
     */
    suspend fun read(
        series: Series,
        fetch: suspend (chatId: Long, query: String, cursors: MediaCursors, topicId: Int) -> MediaPage? = search,
        topicId: Int = 0,
        onFold: (Whole) -> Unit = {},
    ): Whole {
        val before = peek(series)
        if (before?.complete == true) return before
        val query = SeriesFill.queryOf(series) ?: return Whole(series, false)
        val chatId = series.cover.chatId
        val topic = topicId
        val found = ArrayList<MediaItem>()
        var cursors = MediaCursors()
        var complete = false
        var failed = false
        try {
            for (page in 1..SeriesFill.MAX_PAGES) {
                val read = fetch(chatId, query, cursors, topic)
                if (read == null) {
                    failed = true
                    break
                }
                found += read.items
                if (read.endReached || read.cursors.allDone) {
                    complete = true
                    break
                }
                cursors = read.cursors
                if (page % SeriesFill.FOLD_EVERY == 0) onFold(Whole(SeriesFill.mergeSmall(before?.series ?: series, found, floor), false, reading = true))
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            println("WholeSeries: search stopped: ${failure.message}")
            failed = true
        }
        val whole = Whole(SeriesFill.mergeSmall(before?.series ?: series, found, floor), complete, failed = failed)
        kept[keyOf(series)] = whole
        if (complete) readWhole++
        return whole
    }

    private suspend fun telegram(chatId: Long, query: String, cursors: MediaCursors, topicId: Int): MediaPage? {
        val session = Td.awaitConnectedSessionOrNull() ?: return null
        return ChatRepository(session.client).mediaPage(chatId, cursors, query = query, pageSize = SeriesFill.PAGE, topicId = topicId)
    }

    private fun keyOf(series: Series) = "${series.cover.chatId}|${series.key}"

    /** Shows kept made whole: a run's worth of pages opened. */
    private const val KEPT = 48
}
