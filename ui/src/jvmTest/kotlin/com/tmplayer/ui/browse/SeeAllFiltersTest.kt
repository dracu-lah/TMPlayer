package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoFacets
import com.tmplayer.data.VideoFilter
import com.tmplayer.data.VideoSort
import com.tmplayer.data.VideoSorting.Progress
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recently added's filters: what stays listed, the chips that take each one off, and the menu behind the button. */
class SeeAllFiltersTest {

    private fun video(chatId: Long, messageId: Long, name: String, seconds: Int = 600) = MediaItem(
        chatId = chatId, messageId = messageId, fileId = messageId.toInt(), title = name,
        sizeBytes = 600L * 1024 * 1024, durationSec = seconds, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_000, fileName = name,
    )

    private val short = video(1, 1, "Harbour walk.mp4", seconds = 300)
    private val long = video(2, 2, "Harbour talk.mp4", seconds = 5_000)
    private val unknown = video(1, 3, "Harbour notes.mp4", seconds = 0)
    private val episodes = listOf(video(1, 4, "Tide Tables S01E01.mp4"), video(1, 5, "Tide Tables S01E02.mp4"))
    private val entries: List<ShelfEntry> =
        listOf(ShelfEntry.File(unknown), ShelfEntry.File(short), ShelfEntry.File(long)) + SeriesShelf.arrange(episodes)

    private fun screen(picks: SeeAllPicks, chats: List<Long> = listOf(1, 2)) =
        SeeAllFilters.screen(entries, picks, chats, { if (it == short) Progress.Watched else Progress.Untouched }, nowSec = 2_000)

    private fun names(shown: List<ShelfEntry>) = shown.map { if (it is ShelfEntry.File) it.item.title else "show" }

    @Test
    fun `nothing picked leaves the page as it is`() {
        assertEquals(entries, screen(SeeAllPicks()))
    }

    @Test
    fun `each filter and two together`() {
        assertEquals(listOf("Harbour notes.mp4", "Harbour talk.mp4", "show"), names(screen(SeeAllPicks(unwatched = true))))
        assertEquals(listOf("show"), names(screen(SeeAllPicks(type = SeeAllType.Shows))))
        assertEquals(3, screen(SeeAllPicks(type = SeeAllType.Singles)).size)
        assertEquals(listOf("Harbour talk.mp4"), names(screen(SeeAllPicks(chatId = 2))))
        assertEquals(listOf("Harbour talk.mp4"), names(screen(SeeAllPicks(unwatched = true, chatId = 2))))
    }

    @Test
    fun `a video of unknown length is kept, after the matches`() {
        val shown = names(screen(SeeAllPicks(type = SeeAllType.Singles, facets = VideoFacets(length = VideoFacets.Length.Short))))
        assertEquals(listOf("Harbour walk.mp4", "Harbour notes.mp4"), shown)
    }

    @Test
    fun `a chosen chat that left the row lists nothing, and its videos leave under any filter`() {
        assertTrue(screen(SeeAllPicks(chatId = 2), chats = listOf(1)).isEmpty())
        assertTrue("Harbour talk.mp4" !in names(screen(SeeAllPicks(unwatched = true), chats = listOf(1))))
    }

    @Test
    fun `each pick behind the button has a chip that takes only it off`() {
        val picks = SeeAllPicks(unwatched = true, chatId = 2, facets = VideoFacets(hdr = true, year = 2019))
        val chips = SeeAllFilters.chips(picks, Translator.messages) { "Harbour" }
        assertEquals(listOf("Harbour", L.gridFilterHdr, "2019"), chips.map { it.label })
        assertEquals(picks.copy(facets = VideoFacets(year = 2019)), chips[1].without)
        assertEquals(picks, SeeAllPicks.decode(picks.encode()))
        assertEquals(SeeAllPicks(), SeeAllPicks.decode("junk"))
    }

    @Test
    fun `the button lists type, chat and the filters, and no orders`() {
        val state = VideoMenuState(
            sort = VideoSort.Newest, filter = VideoFilter.All, onSort = {}, onFilter = {},
            orders = emptyList(), groups = SeeAllFilters.GROUPS, onType = {},
            chats = listOf(1L to "Harbour", 2L to "Weekend"), onChat = {},
        )
        assertEquals(
            listOf(
                L.homeSeeAllType, L.homeSeeAllChat, L.gridFilterAddedLabel, L.gridFilterPictureLabel,
                L.gridFilterLengthLabel, L.gridFilterWithLabel,
            ),
            videoMenuGroups(state, Translator.messages).map { it.title },
        )
        val chat = VideoMenuState(sort = VideoSort.Newest, filter = VideoFilter.All, onSort = {}, onFilter = {})
        assertEquals(
            listOf(L.gridSortLabel, L.gridFilterLabel, L.gridFilterLengthLabel, L.gridFilterPictureLabel, L.gridFilterWithLabel, L.gridFilterAddedLabel),
            videoMenuGroups(chat, Translator.messages).map { it.title },
        )
    }
}
