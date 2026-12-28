package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.ChatGate
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SearchFilters
import com.tmplayer.i18n.L
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.PosterChoice
import com.tmplayer.online.PosterChoices
import com.tmplayer.online.WhereToWatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A title without videos says only what the search has found out ([TitleCheck]). */
@OptIn(ExperimentalCoroutinesApi::class)
class TitleSearchHonestTest {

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

    private val harbour = PosterChoice(1, false, "Night Harbour", 2001, "en", "", null)
    private val train = PosterChoice(2, false, "Night Train", 2019, "en", "", null)

    private val done = AllChatsCursor(videoDone = true, documentDone = true)

    private fun video(name: String) = MediaItem(
        chatId = 1, messageId = 1, fileId = 1, title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = name,
    )

    private fun model(source: VideoSearchSource) = GlobalSearchViewModel(
        source, known = { emptyList() }, work = dispatcher, settleMs = 0, cache = null,
        titleSource = object : TitleSource {
            override suspend fun titles(query: MetaQuery) = PosterChoices.Found(listOf(harbour, train))
            override suspend fun whereToWatch(title: PosterChoice) = WhereToWatch.NoneHere("GB")
        },
    ).also { opened += it }.also { it.setOnlyMyChats(false) }

    private fun GlobalSearchViewModel.statuses() = state.value.let { s -> s.titleHits.map { titleHitStatus(it, s.checkOf(it)) } }

    private fun GlobalSearchViewModel.anyMissing() = state.value.let { s -> s.titleHits.any { titleMissing(it, s.titleCheck) } }

    @Test
    fun `while the chats are read a title is being looked for, and only then not in them`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val search = model { _, _, _ -> gate.await(); AllChatsPage(emptyList(), done) }
        search.type("night")
        advanceUntilIdle()
        assertEquals(listOf(L.searchLookingInChats, L.searchLookingInChats), search.statuses())
        assertFalse(search.anyMissing())
        assertFalse(search.state.value.notInChats)
        assertTrue(search.state.value.lookingFor(train))
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(L.searchNotInChats, L.searchNotInChats), search.statuses())
        assertTrue(search.anyMissing())
        assertTrue(search.state.value.notInChats)
        assertFalse(search.state.value.lookingFor(train))
    }

    @Test
    fun `videos found late change the card where it stands`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val search = model { _, _, _ -> gate.await(); AllChatsPage(listOf(video("Night.Train.2019.mkv")), done) }
        search.type("night")
        advanceUntilIdle()
        assertEquals(listOf(1, 2), search.state.value.titleHits.map { it.title.tmdbId })
        gate.complete(Unit)
        advanceUntilIdle()
        val hits = search.state.value.titleHits
        assertEquals(listOf(1, 2), hits.map { it.title.tmdbId })
        assertTrue(hits[1].inChats)
    }

    @Test
    fun `asking the other spellings still counts as looking`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val search = model { query, _, _ ->
            if (query != "night train") gate.await()
            AllChatsPage(if (query == "night train") listOf(video("Night.Train.2019.mkv")) else emptyList(), done)
        }
        search.type("night train")
        advanceUntilIdle()
        assertEquals(TitleCheck.Looking, search.state.value.titleCheck)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(TitleCheck.AllChats, search.state.value.titleCheck)
    }

    @Test
    fun `more pages left unread is not found yet, not not in your chats`() = runTest(dispatcher) {
        val many = (1L..60L).map { video("Night.Ride.$it.mkv").copy(messageId = it, fileId = it.toInt()) }
        val search = model { _, _, _ -> AllChatsPage(many, AllChatsCursor()) }
        search.type("night")
        advanceUntilIdle()
        assertEquals(TitleCheck.Unfinished, search.state.value.titleCheck)
        assertEquals(listOf(L.searchNotFoundYet, L.searchNotFoundYet), search.statuses())
        assertFalse(search.anyMissing())
    }

    @Test
    fun `a flood wait is still looking and offline is not found yet`() = runTest(dispatcher) {
        var offline = false
        val search = model { _, _, _ ->
            if (offline) throw VideoSearchSource.Offline()
            throw IllegalStateException("FLOOD_WAIT_30")
        }
        search.type("night")
        runCurrent()
        advanceTimeBy(2_000)
        assertTrue(search.state.value.floodWait > 0)
        assertEquals(TitleCheck.Looking, search.state.value.titleCheck)
        assertFalse(search.anyMissing())
        offline = true
        advanceUntilIdle()
        assertTrue(search.state.value.offline)
        assertEquals(TitleCheck.Unfinished, search.state.value.titleCheck)
        assertFalse(search.anyMissing())
    }

    @Test
    fun `a cancelled search leaves nothing behind`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val search = model { query, _, _ ->
            calls++
            if (query == "night train") gate.await()
            AllChatsPage(emptyList(), done)
        }
        search.type("night train")
        advanceUntilIdle()
        search.type("")
        advanceUntilIdle()
        val cleared = search.state.value
        assertNull(cleared.titleOrder)
        assertFalse(cleared.askingSpellings)
        assertTrue(cleared.titleHits.isEmpty())
        val before = calls
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(before, calls)
        assertTrue(search.state.value.titleHits.isEmpty())
    }

    @Test
    fun `opening a title not found yet searches for it once and changes its card`() = runTest(dispatcher) {
        val asked = mutableListOf<String>()
        val search = model { query, _, _ ->
            asked += query
            if (query.equals("night train", ignoreCase = true)) {
                AllChatsPage(listOf(video("Night.Train.2019.mkv").copy(messageId = 99, fileId = 99)), done)
            } else {
                AllChatsPage((1L..60L).map { video("Night.Ride.$it.mkv").copy(messageId = it, fileId = it.toInt()) }, AllChatsCursor())
            }
        }
        search.type("night")
        advanceUntilIdle()
        val listed = search.state.value.groups.size
        val before = asked.size
        search.openWhereToWatch(train)
        assertTrue(search.state.value.lookingFor(train))
        assertEquals(listOf(L.searchNotFoundYet, L.searchLookingInChats), search.statuses())
        advanceUntilIdle()
        assertTrue(search.state.value.titleHits[1].inChats)
        assertEquals(listed, search.state.value.groups.size)
        search.closeWhereToWatch()
        search.openWhereToWatch(train)
        advanceUntilIdle()
        assertEquals(before + 1, asked.size)
    }

    @Test
    fun `closing the card stops the search for its title`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val search = model { query, _, _ ->
            if (query.equals("night train", ignoreCase = true)) {
                gate.await()
                AllChatsPage(listOf(video("Night.Train.2019.mkv").copy(messageId = 99, fileId = 99)), done)
            } else {
                AllChatsPage((1L..60L).map { video("Night.Ride.$it.mkv").copy(messageId = it, fileId = it.toInt()) }, AllChatsCursor())
            }
        }
        search.type("night")
        advanceUntilIdle()
        search.openWhereToWatch(train)
        advanceUntilIdle()
        search.closeWhereToWatch()
        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(search.state.value.titleChecking)
        assertFalse(search.state.value.titleHits.any { it.inChats })
    }
}
