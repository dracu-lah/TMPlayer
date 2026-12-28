package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.ChatGate
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.PosterChoice
import com.tmplayer.online.PosterChoices
import com.tmplayer.online.WhereToWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * "Search only my chats" (issue 44): with it on, the search shows the videos of the viewer's chats
 * and nothing from TMDB (no titles, no "Not in your chats", no Where to watch); off, or never
 * chosen, it is unchanged; the videos found are identical either way.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchOnlyMyChatsTest {

    private val dispatcher = StandardTestDispatcher()

    /** Closed at the end: an open search goes on listening for the lock into the next class. */
    private val opened = mutableListOf<GlobalSearchViewModel>()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
    }

    @After fun tearDown() {
        opened.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun video(id: Long, name: String) = MediaItem(
        chatId = id % 3 + 1, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    private val done = AllChatsCursor(videoDone = true, documentDone = true)

    private val source = VideoSearchSource { query, _, _ ->
        when (query) {
            "night train" -> AllChatsPage(listOf(video(1, "Night.Train.2019.1080p.mkv"), video(2, "Night.Train.2019.720p.mkv")), done)
            else -> AllChatsPage(emptyList(), done)
        }
    }

    private val nightTrain = PosterChoice(7, false, "Night Train", 2019, "en", "", null)
    private val harbour = PosterChoice(8, false, "Harbour Lights", 2001, "en", "", null)

    private class FakeTitles(var answer: PosterChoices) : TitleSource {
        val asked = mutableListOf<MetaQuery>()
        var watchAsked = 0
        override suspend fun titles(query: MetaQuery): PosterChoices {
            asked += query
            return answer
        }

        override suspend fun whereToWatch(title: PosterChoice): WhereToWatch {
            watchAsked++
            return WhereToWatch.NoneHere("GB")
        }
    }

    private fun model(titles: TitleSource?) =
        GlobalSearchViewModel(source, known = { emptyList() }, work = dispatcher, settleMs = 100, cache = null, titleSource = titles).also { opened += it }

    @Test
    fun `off names titles as before`() = runTest(dispatcher) {
        val titles = FakeTitles(PosterChoices.Found(listOf(nightTrain)))
        val search = model(titles)
        search.setOnlyMyChats(false)
        search.type("night train")
        advanceUntilIdle()
        assertEquals(TitleLookup.Found, search.state.value.titleLookup)
        assertEquals(1, search.state.value.titleHits.size)
        assertEquals(1, titles.asked.size)
    }

    @Test
    fun `on, no title is asked, shown or looked up, and the videos are the same`() = runTest(dispatcher) {
        val off = model(FakeTitles(PosterChoices.Found(listOf(nightTrain))))
        off.setOnlyMyChats(false)
        off.type("night train")
        advanceUntilIdle()

        val titles = FakeTitles(PosterChoices.Found(listOf(nightTrain)))
        val on = model(titles)
        on.setOnlyMyChats(true)
        on.type("night train")
        advanceUntilIdle()
        val state = on.state.value
        assertEquals("nothing was asked of TMDB", emptyList<MetaQuery>(), titles.asked)
        assertEquals(TitleLookup.Idle, state.titleLookup)
        assertTrue(state.titles.isEmpty())
        assertTrue(state.titleHits.isEmpty())
        assertFalse(state.notInChats)
        assertEquals(off.state.value.groups.map { it.copies.map { c -> c.messageId } }, state.groups.map { it.copies.map { c -> c.messageId } })
        assertEquals(1, state.groups.size)
        on.openWhereToWatch(nightTrain)
        advanceUntilIdle()
        assertEquals(0, titles.watchAsked)
        assertNull(on.state.value.watching)
    }

    @Test
    fun `nothing is asked of TMDB until the setting is turned off`() = runTest(dispatcher) {
        val titles = FakeTitles(PosterChoices.Found(listOf(harbour)))
        val search = model(titles)
        search.type("harbour lights")
        advanceUntilIdle()
        assertTrue(titles.asked.isEmpty())
        assertTrue(search.state.value.onlyMyChats)
        assertEquals(L.searchNoneInChats("harbour lights"), search.state.value.nothingFoundTitle(L, otherKinds = false))
    }

    @Test
    fun `what nothing found says follows what was searched`() {
        val own = GlobalSearchState(query = com.tmplayer.data.GlobalSearch.parse("harbour"))
        assertEquals(L.searchNoneInChats("harbour"), own.nothingFoundTitle(L, false))
        assertEquals(L.searchNoneInAdded("harbour"), own.copy(addedOnly = true).nothingFoundTitle(L, false))
        assertEquals(L.searchNoneInChats("harbour"), own.copy(addedOnly = true, everyChat = true).nothingFoundTitle(L, false))
        assertEquals("another kind matched", L.searchNone("harbour"), own.nothingFoundTitle(L, true))
        val online = own.copy(onlyMyChats = false)
        assertEquals(L.searchNone("harbour"), online.nothingFoundTitle(L, false))
        assertEquals("lookups off name no titles either", L.searchNoneInChats("harbour"), online.copy(titleLookup = TitleLookup.Off).nothingFoundTitle(L, false))
    }

    @Test
    fun `a title with no copy is not named as missing when it is on`() = runTest(dispatcher) {
        val search = model(FakeTitles(PosterChoices.Found(listOf(harbour))))
        search.setOnlyMyChats(true)
        search.type("harbour lights")
        advanceUntilIdle()
        assertFalse(search.state.value.notInChats)
        assertTrue(search.state.value.titleHits.isEmpty())
    }

    @Test
    fun `switching it on clears the titles on screen and off asks for them again`() = runTest(dispatcher) {
        val titles = FakeTitles(PosterChoices.Found(listOf(nightTrain)))
        val search = model(titles)
        search.setOnlyMyChats(false)
        search.type("night train")
        advanceUntilIdle()
        search.openWhereToWatch(nightTrain)
        advanceUntilIdle()
        assertEquals(1, search.state.value.titleHits.size)
        assertEquals(1, titles.watchAsked)

        search.setOnlyMyChats(true)
        advanceUntilIdle()
        assertTrue(search.state.value.titleHits.isEmpty())
        assertEquals(TitleLookup.Idle, search.state.value.titleLookup)
        assertNull("a Where to watch sheet open meanwhile closes", search.state.value.watching)
        assertEquals(1, search.state.value.groups.size)

        search.setOnlyMyChats(false)
        advanceUntilIdle()
        assertEquals(TitleLookup.Found, search.state.value.titleLookup)
        assertEquals(1, search.state.value.titleHits.size)
        assertEquals(2, titles.asked.size)
    }

    @Test
    fun `it is on before any word is typed, and with no title source it changes nothing`() = runTest(dispatcher) {
        val bare = model(null)
        bare.setOnlyMyChats(true)
        bare.type("night train")
        advanceUntilIdle()
        assertEquals(TitleLookup.Idle, bare.state.value.titleLookup)
        assertEquals(1, bare.state.value.groups.size)
        bare.setOnlyMyChats(false)
        advanceUntilIdle()
        assertEquals(1, bare.state.value.groups.size)
    }
}
