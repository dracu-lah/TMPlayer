package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The search page's pure rules (SRCH, 2026-12-06): suggestions, the kind chip, filters kept per device. */
class SearchPageRulesTest {

    private fun video(id: Long, name: String) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 5_400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    private val film = ResultGroup("video:1", listOf(video(1, "Night.Harbour.2021.1080p.mkv")))
    private val show = ResultGroup("show:harbour lights", listOf(video(2, "Harbour.Lights.S01E01.mkv"), video(3, "Harbour.Lights.S01E02.mkv")), show = "Harbour Lights")

    // ---- suggestions ----

    @Test
    fun `suggestions start with what was typed, recent searches first on a tie, five at most`() {
        val titles = listOf("Harbour Lights", "Night Harbour", "Harbour at Dawn", "Harbour Notes", "Harbour Two", "Harbour Three", "Other")
        val got = SearchSuggestions.suggest("harb", titles, history = listOf("harbour lights s02"))
        assertEquals(5, got.size)
        assertEquals("harbour lights s02", got.first())
        assertTrue(got.indexOf("Harbour Lights") < got.indexOf("Night Harbour").let { if (it < 0) Int.MAX_VALUE else it })
        assertTrue("Other" !in got)
    }

    @Test
    fun `a typo, an accent or dots still suggest, and the typed words are never suggested back`() {
        assertEquals(listOf("Pokémon Journeys"), SearchSuggestions.suggest("pokemon", listOf("Pokémon Journeys"), emptyList()))
        assertEquals(listOf("Severance"), SearchSuggestions.suggest("sevrance", listOf("Severance"), emptyList()))
        assertEquals(listOf("Night.Train"), SearchSuggestions.suggest("night tr", listOf("Night.Train"), emptyList()))
        assertEquals(emptyList<String>(), SearchSuggestions.suggest("harbour", listOf("Harbour", "HARBOUR"), emptyList()))
    }

    @Test
    fun `one name in two spellings is suggested once`() {
        assertEquals(listOf("Harbour Lights"), SearchSuggestions.suggest("harb", listOf("Harbour Lights", "harbour.lights", "HARBOUR LIGHTS"), emptyList()))
    }

    @Test
    fun `nothing for an empty or one letter query, one CJK character is a word`() {
        assertTrue(SearchSuggestions.suggest("", listOf("Harbour"), emptyList()).isEmpty())
        assertTrue(SearchSuggestions.suggest("h", listOf("Harbour"), emptyList()).isEmpty())
        assertEquals(listOf("東京物語"), SearchSuggestions.suggest("東", listOf("東京物語"), emptyList()))
    }

    @Test
    fun `a huge list costs a bounded look and never throws`() {
        val titles = List(200_000) { "Harbour $it" }
        val start = System.nanoTime()
        val got = SearchSuggestions.suggest("harbour", titles + "x".repeat(100_000), emptyList())
        assertEquals(5, got.size)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3_000)
        assertTrue(SearchSuggestions.suggest("x".repeat(100_000), titles.take(10), emptyList()).isEmpty())
    }

    // ---- the kind chip ----

    @Test
    fun `Videos keeps the cards that are not a show's, Shows the show's, Films feature videos, All both`() {
        val groups = listOf(film, show)
        assertEquals(groups, GlobalSearch.filter(groups, SearchFilters()))
        assertEquals(listOf(film), GlobalSearch.filter(groups, SearchFilters(kind = SearchKind.Videos)))
        assertEquals(listOf(film), GlobalSearch.filter(groups, SearchFilters(kind = SearchKind.Films)))
        assertEquals(listOf(show), GlobalSearch.filter(groups, SearchFilters(kind = SearchKind.Shows)))
        assertEquals(emptyList<ResultGroup>(), GlobalSearch.filter(groups, SearchFilters(kind = SearchKind.Chats)))
    }

    @Test
    fun `other kinds hint and too-short check work cleanly`() {
        val query = GlobalSearch.parse("harbour")
        assertTrue(GlobalSearch.hasOtherKindResults(listOf(film), SearchFilters(kind = SearchKind.Shows), query))
        assertTrue(GlobalSearch.hasOtherKindResults(listOf(film), SearchFilters(kind = SearchKind.Chats), query, chatMatchCount = 0))
        assertTrue(!GlobalSearch.hasOtherKindResults(listOf(film), SearchFilters(kind = SearchKind.All), query))
        assertTrue(GlobalSearch.isTooShort("a"))
        assertTrue(!GlobalSearch.isTooShort("ab"))
        assertTrue(!GlobalSearch.isTooShort("東"))
        assertEquals(2, SearchFilters(quality = SearchQuality.FullHd, hideSmall = true).sheetCount(SearchSort.BestMatch))
        assertEquals(3, SearchFilters(quality = SearchQuality.FullHd, hideSmall = true).sheetCount(SearchSort.Newest))
    }

    @Test
    fun `rotating placeholder examples deduplicate and cap at three`() {
        val got = SearchSuggestions.rotatingExamples(listOf("Harbour Lights", "harbour.lights", "Night Train", "Solaris", "Fourth"))
        assertEquals(listOf("Harbour Lights", "Night Train", "Solaris"), got)
    }

    @Test
    fun `browse rows build non-empty sections from known items respecting allowed chats`() {
        val items = listOf(
            video(1, "Night.Harbour.2021.1080p.mkv"),
            video(2, "Harbour.Lights.S01E01.mkv"),
            video(3, "Harbour.Lights.S01E02.mkv"),
        )
        val rows = SearchSuggestions.browseRows(items, allowedChats = setOf(1L))
        assertEquals(3, rows.recentlyAdded.size)
        assertEquals(1, rows.shows.size)
        assertEquals(1, rows.films.size)
        val locked = SearchSuggestions.browseRows(items, allowedChats = setOf(99L))
        assertTrue(locked.recentlyAdded.isEmpty() && locked.shows.isEmpty() && locked.films.isEmpty())
    }

    @Test
    fun `browse rows are none for nothing known, and list the newest first, once each, up to the limit`() {
        val none = SearchSuggestions.browseRows(emptyList())
        assertTrue(none.recentlyAdded.isEmpty() && none.shows.isEmpty() && none.films.isEmpty())
        val many = (1L..30L).map { video(it, "Clip.$it.mkv") }
        val rows = SearchSuggestions.browseRows(many + many.take(5), limit = 4)
        assertEquals(listOf(30L, 29L, 28L, 27L).map { video(it, "Clip.$it.mkv").id }, rows.recentlyAdded.map { it.id })
        assertTrue(rows.shows.size <= 4 && rows.films.size <= 4)
        assertTrue(SearchSuggestions.browseRows(many, limit = 0).recentlyAdded.isEmpty())
    }

    @Test
    fun `a video posted twice is one recent card that keeps both copies, two videos stay two`() {
        val film = listOf(video(1, "Night.Harbour.2021.1080p.mkv"), video(2, "Night.Harbour.2021.720p.mkv"))
        val episodes = listOf(video(3, "Harbour.Lights.S01E01.1080p.mkv"), video(4, "Harbour.Lights.S01E01.720p.mkv"), video(5, "Harbour.Lights.S01E02.mkv"))
        val recent = SearchSuggestions.browseRows(film + episodes).recentlyAdded
        // Cards stand by their newest post; the older, better copy leads each and plays.
        assertEquals(listOf(5L, 3L, 1L), recent.map { it.messageId })
        assertEquals(listOf(emptyList(), listOf(3L, 4L), listOf(1L, 2L)), recent.map { item -> item.versions.map { it.messageId } })
        // The limit counts cards, not posts.
        assertEquals(listOf(5L, 3L), SearchSuggestions.browseRows(film + episodes, limit = 2).recentlyAdded.map { it.messageId })
    }

    @Test
    fun `a split video is one recent card that plays its parts through, ahead of none of its copies`() {
        val parts = listOf(video(1, "Night.Harbour.2021.Part.1.mkv"), video(2, "Night.Harbour.2021.Part.2.mkv"))
        val alone = SearchSuggestions.browseRows(parts).recentlyAdded.single()
        assertEquals(listOf(1L, 2L), alone.parts.map { it.messageId })
        assertTrue(alone.versions.isEmpty())

        val whole = video(3, "Night.Harbour.2021.1080p.mkv").copy(sizeBytes = 1_800_000_000, durationSec = 10_800)
        val both = SearchSuggestions.browseRows(parts + whole).recentlyAdded.single()
        assertEquals(2, both.versions.size)
        assertEquals(listOf(1L, 2L), both.versions.single { it.parts.isNotEmpty() }.parts.map { it.messageId })
    }

    @Test
    fun `a kind chip that hides everything is named for the empty state`() {
        val query = GlobalSearch.parse("harbour")
        assertEquals(listOf(HidingFilter.Kind), GlobalSearch.hiddenBy(listOf(film), SearchFilters(kind = SearchKind.Shows), query))
    }

    // ---- filters kept per device ----

    @Test
    fun `filters survive the round trip`() {
        val all = SearchFilters(SearchChatType.Channels, SearchQuality.FullHd, hideSmall = true, includeArchived = false, kind = SearchKind.Shows)
        assertEquals(all, SearchFilters.decode(all.encode()))
        assertEquals(SearchFilters(), SearchFilters.decode(SearchFilters().encode()))
    }

    @Test
    fun `a stored line from another build or garbage keeps the defaults part by part`() {
        assertEquals(SearchFilters(), SearchFilters.decode(null))
        assertEquals(SearchFilters(), SearchFilters.decode(""))
        assertEquals(SearchFilters(), SearchFilters.decode("x".repeat(10_000)))
        assertEquals(SearchFilters(kind = SearchKind.Videos), SearchFilters.decode("Videos"))
        assertEquals(SearchFilters(kind = SearchKind.Videos, hideSmall = true), SearchFilters.decode("Videos,Nope,Huge,true,maybe,extra,parts"))
        assertEquals(SearchFilters(), SearchFilters.decode(",,,,,"))
    }
}
