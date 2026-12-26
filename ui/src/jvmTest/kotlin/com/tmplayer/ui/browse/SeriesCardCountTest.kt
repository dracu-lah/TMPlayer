package com.tmplayer.ui.browse

import com.tmplayer.data.FeedMerge
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A card in a chat's grid says a floor until the chat was read to its start, or the show read whole. */
class SeriesCardCountTest {

    @Before
    fun english() = Translator.use(Languages.ENGLISH)

    private fun file(chat: Long, n: Int): MediaItem {
        val name = "Harbour Notes S%02dE%02d.mkv".format((n - 1) / 22 + 1, (n - 1) % 22 + 1)
        return MediaItem(
            chatId = chat, messageId = 1000L + n, fileId = n, title = name, sizeBytes = 200L * 1024 * 1024,
            durationSec = 1300, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000 + n,
            fileName = name,
        )
    }

    private fun show(items: List<MediaItem>): Series =
        (SeriesShelf.arrange(items.sortedWith(FeedMerge.newestFirst)).single() as ShelfEntry.Show).series

    private fun answer(items: List<MediaItem>, end: Boolean): suspend (Long, String, MediaCursors, Int) -> MediaPage? {
        var calls = 0
        return { _, _, _, _ ->
            if (calls++ > 0) {
                null
            } else {
                MediaPage(items, MediaCursors(videoDone = end, documentDone = end, animationDone = end), endReached = end)
            }
        }
    }

    private fun counts(series: Series, allRead: Boolean) = seriesCardCounts(Translator.messages, series, allRead)

    @Test
    fun `a chat not read to its start counts a floor, on the same card the exact count once read whole`() = runBlocking {
        WholeSeries.floor = 0
        val all = (1..86).map { file(501, it) }
        val card = show(all.takeLast(37))
        assertEquals(SeriesCardCounts("37+ episodes", "37+ episodes"), counts(card, allRead = false))
        assertEquals("37 episodes", counts(card, allRead = true).pill)
        assertEquals("2 seasons \u00b7 37 eps", counts(card, allRead = true).line)

        val before = WholeSeries.readWhole
        WholeSeries.read(card, answer(all, end = true))
        assertEquals(before + 1, WholeSeries.readWhole)
        assertEquals("86 episodes", counts(card, allRead = false).pill)
        assertEquals("4 seasons \u00b7 86 eps", counts(card, allRead = false).line)
        // Every other screen counts what it holds.
        assertEquals("37 episodes", counts(card, allRead = true).pill)
    }

    @Test
    fun `a read that stopped keeps the floor`() = runBlocking {
        WholeSeries.floor = 0
        val all = (1..86).map { file(502, it) }
        val card = show(all.takeLast(37))
        WholeSeries.read(card, answer(all.take(50), end = false))
        assertEquals("37+ episodes", counts(card, allRead = false).pill)
    }

    @Test
    fun `one loaded episode and grouped digits`() {
        // A lone file is no show on a shelf: two, cut to one.
        val two = show((1..2).map { file(503, it) })
        val one = two.copy(seasons = two.seasons.map { it.copy(episodes = it.episodes.take(1)) })
        assertEquals("1+ episode", counts(one, allRead = false).pill)
        val many = show((1..1204).map { file(504, it) })
        assertEquals("1,204+ episodes", counts(many, allRead = false).pill)
    }
}
