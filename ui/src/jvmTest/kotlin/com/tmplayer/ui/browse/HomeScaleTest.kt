package com.tmplayer.ui.browse

import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatListLoad
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.ChatSync
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.HomeCache
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.HomeRows
import com.tmplayer.data.KidsLock
import com.tmplayer.data.Profile
import com.tmplayer.data.ShelfEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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
import kotlin.time.Duration.Companion.minutes

/**
 * Home, and the chat list it was drawn with, against [SyntheticAccount]: 3,000 chats, 1,500
 * archived, four folders, 400 chats with 100,000 videos (three with 20,000), 40 starred, sixty
 * channels posting, Telegram's flood waits, TDLib's own waiting and a dropped connection (HX8).
 * Prints what it measured on lines starting "HX8|", and holds Home to its budgets.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeScaleTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        // Read, as in the app once its stores answer: until then nothing is drawn from the cache.
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
    }

    @After fun tearDown() {
        HomeCache.file = null
        // Process wide: the added chats and the gate must not outlive the test that set them (HX27).
        // Reset while Main is still the test's: a view model left by an earlier class collects
        // them on Main, and with no Main set its resume throws a DispatchException here.
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
        Dispatchers.resetMain()
    }

    private fun report(line: String) = println("HX8| $line")

    private fun TestScope.at() = testScheduler.currentTime

    /** The chat list read as [ChatListViewModel.load] reads it: TDLib's local list first, then a sync, then the folders behind. */
    @Test
    fun `the chat list on a cold database answers before the account is read`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        var firstAt = -1L
        var syncedAt = -1L
        var foldersAt = -1L
        var synced: ChatSync? = null
        backgroundScope.launch {
            val first = ChatListLoad.cached(account.listCalls, 300, emptyList(), ChatRepository.ARCHIVE_FIRST).chats
            firstAt = at()
            report("chat list first answer: ${first.size} chats at ${firstAt / 1000.0} s, calls ${account.calls}")
            synced = ChatListLoad.sync(account.listCalls, 300, first, ChatRepository.ARCHIVE_LIMIT)
            syncedAt = at()
            report("chat list synced at ${syncedAt / 1000.0} s, ${synced?.chats?.size} chats, calls ${account.calls}")
            ChatListLoad.membership(account.listCalls, ChatRepository.FOLDER_LIMIT)
            foldersAt = at()
        }
        while (foldersAt < 0 && at() < 6 * 3_600_000L) advanceTimeBy(1_000)
        report("chat list folders read (behind the list) at ${foldersAt / 1000.0} s; calls ${account.calls}; flood waits ${account.floodHits}, ${account.floodWaitedMs / 1000} s waited")
        assertTrue("first answer at $firstAt ms", firstAt in 0..5_000)
        // The whole archive is read behind the list, through TDLib's own waits (HX32): the 1,500
        // archived chats are all in, none dropped, and the sync is not reported partial.
        assertTrue("synced at $syncedAt ms", syncedAt in 0..5 * 60_000L)
        val result = synced
        assertTrue("synced", result != null)
        assertEquals(300 + 1_500, result!!.chats.size)
        assertEquals(1_500, result.chats.count { it.isArchived })
        assertTrue("partial: ${result.archiveFailure} ${result.dropped}", !result.partial)
    }

    /** Desktop Home as [rememberHomeRows] and the desktop's HomePage drive it. */
    private class Drive(
        val account: SyntheticAccount,
        val model: HomeViewModel,
        /** The chat list once it has come; empty while it has not. */
        val list: MutableStateFlow<List<ChatSummary>>,
    ) {
        var picked: List<ChatSummary> = emptyList()
        var firstAt = -1L
        var doneAt = -1L
        var builds = 0
        var buildNs = 0L
    }

    private fun TestScope.drive(account: SyntheticAccount, model: HomeViewModel, list: MutableStateFlow<List<ChatSummary>>): Drive {
        val d = Drive(account, model, list)
        backgroundScope.launch {
            model.requestRecent()
            combine(list, model.recent, model.ownChats) { chats, recent, own -> Triple(chats, recent, own) }.collect { (chats, recent, own) ->
                if (chats.isEmpty()) model.learnChats(account.starred + recent.orEmpty().map { it.chatId }.distinct().take(24))
                val listed = chats.ifEmpty { own }
                val picked = HomeRows.homeChats(listed, account.starred, recent)
                if (picked != d.picked) {
                    d.picked = picked
                    model.fill(picked, whole = chats.isNotEmpty() && recent != null)
                }
            }
        }
        backgroundScope.launch {
            while (true) {
                delay(HomeViewModel.AUTO_REFRESH_MS)
                model.refreshInPlace(background = true)
            }
        }
        backgroundScope.launch {
            combine(model.loaded, model.recent, model.stalled) { loaded, recent, stalled -> Triple(loaded, recent, stalled) }.collect { (loaded, recent, _) ->
                val started = System.nanoTime()
                val rows = HomeRows.build(emptyList(), d.picked, loaded, recent, starred = account.starred, autoFill = true, recentMinStarred = 1)
                d.buildNs += System.nanoTime() - started
                d.builds++
                if (d.firstAt < 0 && rows.any { (it is HomeRow.Chat && it.loaded) || (it is HomeRow.Recent && it.loaded) }) d.firstAt = at()
                // Done: Recently added and the rows Home asks for up front are in.
                if (d.doneAt < 0 && recent != null && d.picked.isNotEmpty() && d.picked.take(HomeViewModel.EAGER_CHATS).all { it.id in loaded }) d.doneAt = at()
            }
        }
        return d
    }

    @Test
    fun `home fills on a large account within its budget`() = runTest(dispatcher, timeout = 5.minutes) { homeFillsOnALargeAccount() }

    /**
     * The same account with "All chats" switched on and forty ticks kept beside it (HX86): the gate
     * reads every chat whatever is kept, so Home pages by recent activity under the same budgets.
     */
    @Test
    fun `home fills on a large account within its budget with all chats on and ticks kept`() = runTest(dispatcher, timeout = 5.minutes) {
        AddedChats.set(AddedChoice(AddedMode.All, (1L..40L).map { AddedChat(it, "Chat $it") }))
        assertNull(AddedChats.ids.value)
        homeFillsOnALargeAccount()
    }

    private suspend fun TestScope.homeFillsOnALargeAccount() {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        val connected = MutableStateFlow(true)
        val model = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, connected = connected, clock = { testScheduler.currentTime })
        account.startPosting { account.followed }
        val d = drive(account, model, MutableStateFlow(account.mainList()))
        // The line drops ten minutes in, for a minute.
        backgroundScope.launch {
            delay(600_000)
            account.offline.value = true
            connected.value = false
            delay(60_000)
            account.offline.value = false
            connected.value = true
        }
        var callsAtDone = emptyMap<String, Int>()
        var floodsAtDone = 0
        var waitedAtDone = 0L
        var stalls = 0
        var wasStalled = false
        while (at() < 3_600_000L) {
            advanceTimeBy(1_000)
            if (model.stalled.value && !wasStalled) stalls++
            wasStalled = model.stalled.value
            if (d.doneAt >= 0 && callsAtDone.isEmpty()) {
                callsAtDone = account.calls.toMap()
                floodsAtDone = account.floodHits
                waitedAtDone = account.floodWaitedMs
            }
        }
        runCurrent()
        val builtForCache = HomeRows.build(emptyList(), d.picked, model.loaded.value, model.recent.value, starred = account.starred, autoFill = true, recentMinStarred = 1)
        val snapshot = HomeCache.Snapshot(model.loaded.value, model.recent.value, model.partial.value, model.art.value, 0, model.ownChats.value, rows = builtForCache)
        val cacheKiB = HomeCache.encodeBinary(java.util.Objects.requireNonNull(com.tmplayer.data.HomeCacheRules.capped(snapshot))).size / 1024
        report("account: ${account.mainChats} chats, ${account.archivedChats} archived, ${account.totalVideos} videos, ${account.starred.size} starred; Home picks ${d.picked.size} chats")
        report("home first row ${d.firstAt / 1000.0} s, done ${d.doneAt / 1000.0} s; calls to done $callsAtDone; flood waits to done $floodsAtDone, ${waitedAtDone / 1000} s")
        report("home after an hour: calls ${account.calls} (${account.total()} in all); flood waits ${account.floodHits}, ${account.floodWaitedMs / 1000} s; 429s ${account.tooManyRequests}; most calls in flight ${account.maxInFlight}; stalls shown $stalls")
        report("home rows held: ${model.loaded.value.size} chats, ${model.loaded.value.values.sumOf { it.size }} videos; cache $cacheKiB KiB; builds ${d.builds}, ${d.buildNs / 1_000_000} ms")
        assertTrue("first row at ${d.firstAt} ms", d.firstAt in 0..3_000)
        assertTrue("done at ${d.doneAt} ms", d.doneAt in 0..30_000)
        val searches = (account.calls["searchChatMessages"] ?: 0) + (account.calls["searchMessages"] ?: 0)
        assertTrue("$searches searches in an hour", searches < 1_500)
        assertTrue("${account.tooManyRequests} 429s in an hour", account.tooManyRequests < 20)
        assertTrue("${account.maxInFlight} calls in flight", account.maxInFlight <= HomeViewModel.PARALLEL * 3 + 2)
        assertTrue("cache $cacheKiB KiB", cacheKiB < 256)
    }

    /** No chat list at all (TDLib still reading a cold database): Home draws from its own chats. */
    @Test
    fun `home does not wait for the chat list`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        val model = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        val d = drive(account, model, MutableStateFlow(emptyList()))
        while (at() < 120_000L) advanceTimeBy(1_000)
        report("home without the chat list: first row ${d.firstAt / 1000.0} s, Home's own chats ${model.ownChats.value.size}, picks ${d.picked.size}, rows held ${model.loaded.value.size}")
        assertTrue("first row at ${d.firstAt} ms", d.firstAt in 0..3_000)
        assertTrue("starred rows", account.starred.take(5).all { it in model.loaded.value })
    }

    /** Runs one Home to settle and saves it with its built rows, as the last session would have. */
    private suspend fun kotlinx.coroutines.test.TestScope.saveBuiltHome(account: SyntheticAccount) {
        HomeCache.file = kotlin.io.path.createTempFile("home", ".json").toFile().also { it.deleteOnExit() }
        HomeCache.clear()
        val first = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, cached = true, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        drive(account, first, MutableStateFlow(account.mainList()))
        while (at() < 60_000L) advanceTimeBy(1_000)
        val prebuilt = HomeRows.build(
            emptyList(),
            HomeRows.homeChats(first.ownChats.value, account.starred, first.recent.value),
            first.loaded.value,
            first.recent.value,
            starred = account.starred,
            autoFill = true,
            recentMinStarred = 1,
        )
        HomeCache.save(HomeCache.Snapshot(first.loaded.value, first.recent.value, first.partial.value, first.art.value, 0, first.ownChats.value, rows = prebuilt))
        HomeCache.clearMemoryForTest()
    }

    private fun chatIdsOn(rows: List<HomeRow>): Set<Long> = buildSet {
        for (row in rows) when (row) {
            is HomeRow.Chat -> add(row.chatId)
            is HomeRow.Recent -> row.entries.forEach { e ->
                when (e) {
                    is ShelfEntry.File -> add(e.item.chatId)
                    is ShelfEntry.Show -> {
                        e.series.seasons.forEach { season ->
                            season.episodes.forEach { ep -> (listOf(ep.item) + ep.copies + ep.alsoIn).forEach { add(it.chatId) } }
                        }
                        e.series.packs.forEach { add(it.item.chatId) }
                    }
                }
            }
            else -> Unit
        }
    }

    /** A second start draws the built rows written to the binary disk cache on frame 1 (0 ms), before any rebuild or Telegram call. */
    @Test
    fun `a second start draws home from the disk at once`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        saveBuiltHome(account)
        val again = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, cached = true, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        assertTrue("frame-1 built rows restored synchronously without running HomeRows.build", again.rowsSettled)
        assertTrue(again.lastRows.count { it is HomeRow.Chat && it.loaded } >= 5)
        report("home from binary disk on frame 1: ${again.lastRows.size} built rows, ${again.ownChats.value.size} chats known, before any call or build")
    }

    /** Kids lock on, cold start: the saved rows stay off screen until the lock is read, then show only its chats. */
    @Test
    fun `cached rows wait for the kids lock on a cold start`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        saveBuiltHome(account)
        val kept = account.starred.first()
        ChatGate.unreadForTest()
        val again = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, cached = true, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        assertTrue("nothing drawn from the cache before the lock is read", again.lastRows.isEmpty())
        ChatGate.set(setOf(kept))
        advanceTimeBy(1)
        val shown = chatIdsOn(again.lastRows)
        assertTrue("the allowed chat's row is drawn", kept in shown)
        assertEquals(setOf(kept), shown)
    }

    /** A switch to another profile before the lock is read: the first profile's saved rows never reach its Home. */
    @Test
    fun `cached rows of one profile are never drawn after a switch to another`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        saveBuiltHome(account)
        ChatGate.unreadForTest()
        val again = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, cached = true, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        assertTrue(again.lastRows.isEmpty())
        val book = Accounts.open(kotlin.io.path.createTempDirectory("accounts").toFile())
        val first = book.list.value.activeId
        try {
            book.update { it.copy(profiles = it.profiles + Profile("w33-other", "w33-other"), activeId = "w33-other") }
            ChatGate.set(null)
            advanceTimeBy(1)
            assertTrue("the other profile's rows stay off this Home", again.lastRows.isEmpty())
        } finally {
            book.update { it.copy(activeId = first) }
        }
    }

    /** A show's "also in" file from a chat the kids lock hides goes too, even when every copy stays. */
    @Test
    fun `cached show entries drop also-in files from hidden chats`() {
        fun video(chat: Long, message: Long) = com.tmplayer.data.MediaItem(
            chatId = chat, messageId = message, fileId = 0, title = "Show S01E0$message", sizeBytes = 900_000_000L,
            durationSec = 1_800, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "Show.mp4",
        )
        val ep = com.tmplayer.data.SeriesEpisode(video(1L, 2L), 1, 2, alsoIn = listOf(video(9L, 1L)))
        val show = ShelfEntry.Show(com.tmplayer.data.Series("show", "Show", listOf(com.tmplayer.data.SeriesSeason(1, listOf(ep)))))
        val rows = listOf(HomeRow.Recent(listOf(show), loaded = true, chatIds = listOf(1L)))
        val kept = HomeLiveMerge.filterCachedRows(rows, allowedChats = setOf(1L), addedChats = null, minBytes = null, maxBytes = null)
        val keptEp = ((kept.single() as HomeRow.Recent).entries.single() as ShelfEntry.Show).series.seasons.single().episodes.single()
        assertEquals(ep.item, keptEp.item)
        assertTrue("the hidden chat's file is gone", keptEp.alsoIn.isEmpty())
    }

    /** A chat removed from TMPlayer since the rows were saved is not drawn from them. */
    @Test
    fun `a chat removed from added chats is not drawn from the cache`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        saveBuiltHome(account)
        val removed = account.starred.first()
        val still = account.mainList().map { it.id }.filter { it != removed }
        AddedChats.set(AddedChoice(AddedMode.Picked, still.map { AddedChat(it, "Chat $it") }))
        val again = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, cached = true, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        assertTrue(again.lastRows.isNotEmpty())
        assertFalse("the removed chat is nowhere on Home", removed in chatIdsOn(again.lastRows))
    }

    /** Stuck at the start (no connection): a few seconds on Home says so and shows what it has, then fills once the line is back. */
    @Test
    fun `a stuck home says so within seconds and fills once the line is back`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        account.offline.value = true
        val connected = MutableStateFlow(false)
        val model = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, connected = connected, clock = { testScheduler.currentTime })
        val d = drive(account, model, MutableStateFlow(account.mainList()))
        var stalledAt = -1L
        while (at() < 30_000L) {
            advanceTimeBy(500)
            if (stalledAt < 0 && model.stalled.value) stalledAt = at()
            if (at() == 20_000L) {
                account.offline.value = false
                connected.value = true
            }
        }
        report("home with no line for 20 s: stalled shown at ${stalledAt / 1000.0} s, first row ${d.firstAt / 1000.0} s, stalled now ${model.stalled.value}")
        assertTrue("stalled at $stalledAt ms", stalledAt in 3_000..6_000)
        assertTrue("first row at ${d.firstAt} ms", d.firstAt in 20_000..25_000)
        assertTrue(!model.stalled.value)
    }

    /**
     * A hard scroll down Home (HX54): rows come on screen and leave again a few tens of
     * milliseconds later, a hundred of them in three seconds, then one stays. Home must not say
     * "Telegram is slow to answer" at any point (it sits just below the carousel), must not spend
     * Telegram's search budget on rows nobody saw, and must draw the row the scroll rests on in time.
     * Set TMPLAYER_HX54_OLD=1 to scroll as Home did before: every row asked the moment it appears.
     */
    @Test
    fun `a hard scroll down home asks for nothing it flew past and never says telegram is slow`() = runTest(dispatcher, timeout = 5.minutes) {
        val old = System.getenv("TMPLAYER_HX54_OLD") == "1"
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        val model = HomeViewModel(account.homeSource, work = dispatcher, disk = dispatcher, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        drive(account, model, MutableStateFlow(account.mainList()))
        while (at() < 60_000L) advanceTimeBy(1_000)
        val before = (account.calls["searchChatMessages"] ?: 0)
        val floodsBefore = account.floodHits
        var stalls = 0
        var wasStalled = false
        fun watch() {
            if (model.stalled.value && !wasStalled) stalls++
            wasStalled = model.stalled.value
        }
        // The rows far down Home: a chat whose row has not been read yet.
        val rows = (41L..300L).filter { it !in model.loaded.value }.take(100)
        assertEquals(100, rows.size)
        val scrollAt = at()
        for (id in rows) {
            if (old) model.request(id) else model.rowShown(id)
            repeat(2) { advanceTimeBy(15); watch() }
            if (!old) model.rowGone(id)
        }
        val flick = (account.calls["searchChatMessages"] ?: 0) - before
        val rest = 300L
        val restAt = at()
        if (old) model.request(rest) else model.rowShown(rest)
        var restLoadedAt = -1L
        while (at() < restAt + 30_000L) {
            advanceTimeBy(100)
            watch()
            if (restLoadedAt < 0 && rest in model.loaded.value) restLoadedAt = at() - restAt
        }
        val searches = (account.calls["searchChatMessages"] ?: 0) - before
        report("hard scroll (${if (old) "old" else "dwell"}): 100 rows in ${(restAt - scrollAt) / 1000.0} s, searches during the flick $flick, in all $searches, flood waits ${account.floodHits - floodsBefore}, stalls shown $stalls, resting row drawn after $restLoadedAt ms")
        assertEquals("Telegram is slow to answer was shown", 0, stalls)
        assertTrue("$flick searches for rows flown past", flick <= 12)
        assertEquals("flood waits", 0, account.floodHits - floodsBefore)
        assertTrue("the row the scroll rests on, drawn after $restLoadedAt ms", restLoadedAt in 0..2_000)
    }

    /** Every chat a row draws a video from, including the folded shows and the videos behind "See all". */
    private fun chatsIn(rows: List<HomeRow>): Set<Long> {
        val out = HashSet<Long>()
        fun entries(list: List<ShelfEntry>) = list.forEach { entry ->
            when (entry) {
                is ShelfEntry.File -> out += entry.item.chatId
                is ShelfEntry.Show -> entry.series.episodes.forEach { episode -> (episode.copies + episode.alsoIn).forEach { out += it.chatId } }
            }
        }
        rows.forEach { row ->
            when (row) {
                is HomeRow.Chat -> {
                    entries(row.entries)
                    row.more.forEach { out += it.chatId }
                }
                is HomeRow.Recent -> entries(row.entries)
                else -> Unit
            }
        }
        return out
    }

    /**
     * Forty chats added of three thousand (HX27): Home reads Recently added from the added chats one
     * by one ([HomeLayout.chosenChats]) rather than from one search across the account, drawn here
     * as rememberHomeRows draws it. The source is gated as the repository gates it, so the search
     * across chats still names videos from chats that were not added and Home must not show them.
     */
    @Test
    fun `home with forty chats added of three thousand fills within its budget and shows nothing from the rest`() = runTest(dispatcher, timeout = 5.minutes) {
        val account = SyntheticAccount(backgroundScope, { testScheduler.currentTime })
        // Every tenth of the video chats from the first: some post while the test runs, some do not.
        val chosenIds = (1L..400L step 10).toList()
        AddedChats.set(AddedChoice(AddedMode.Picked, chosenIds.map { AddedChat(it, "Chat $it") }))
        val added = AddedChats.ids.value ?: error("the choice was not set")
        assertEquals(40, added.size)
        val gated = object : HomeSource by account.homeSource {
            override suspend fun recentMedia() = KidsLock.media(account.homeSource.recentMedia(), AddedChats.gate(ChatGate.allowed.value, AddedChats.ids.value))
        }
        val model = HomeViewModel(gated, work = dispatcher, disk = dispatcher, connected = MutableStateFlow(true), clock = { testScheduler.currentTime })
        account.startPosting { account.followed }
        val list = KidsLock.chats(account.mainList(), AddedChats.gate(ChatGate.allowed.value, added))
        val layout = HomeLayout()
        val chosen = HomeLayout.chosenChats(list, added)
        val picked = (chosen + HomeRows.favouriteChats(list, account.starred)).distinctBy { it.id }
        var firstAt = -1L
        var doneAt = -1L
        val shownFrom = HashSet<Long>()
        var builds = 0
        backgroundScope.launch {
            model.recentWanted = layout.needsRecent
            model.requestRecent()
            model.fill(picked)
        }
        backgroundScope.launch {
            while (true) {
                delay(HomeViewModel.AUTO_REFRESH_MS)
                model.refreshInPlace(background = true)
            }
        }
        backgroundScope.launch {
            combine(model.loaded, model.recent, model.stalled) { loaded, recent, _ -> loaded to recent }.collect { (loaded, recent) ->
                val rows = HomeRows.build(
                    emptyList(), picked, loaded, recent, starred = account.starred, autoFill = true, recentMinStarred = 1,
                    layout = layout, recentFrom = chosen.map { it.id },
                )
                builds++
                shownFrom += chatsIn(rows)
                if (firstAt < 0 && rows.any { (it is HomeRow.Chat && it.loaded && it.entries.isNotEmpty()) || (it is HomeRow.Recent && it.loaded && it.entries.isNotEmpty()) }) firstAt = at()
                if (doneAt < 0 && recent != null && picked.take(HomeViewModel.EAGER_CHATS).all { it.id in loaded }) doneAt = at()
            }
        }
        while (at() < 3_600_000L) advanceTimeBy(1_000)
        runCurrent()
        val searches = (account.calls["searchChatMessages"] ?: 0) + (account.calls["searchMessages"] ?: 0)
        val strangers = shownFrom - added
        report("home with ${added.size} chats added: first row ${firstAt / 1000.0} s, done ${doneAt / 1000.0} s; rows drew videos from ${shownFrom.size} chats (${strangers.size} not added), $builds builds; $searches searches in an hour, 429s ${account.tooManyRequests}, calls ${account.calls}")
        assertTrue("first row at $firstAt ms", firstAt in 0..3_000)
        assertTrue("rows showed nothing", shownFrom.size >= 2)
        assertTrue("videos from chats that were not added: $strangers", strangers.isEmpty())
        assertTrue("rows read chats that were not added: ${model.loaded.value.keys - added}", (model.loaded.value.keys - added).isEmpty())
        assertTrue("$searches searches in an hour", searches < 1_500)
        assertTrue("${account.tooManyRequests} 429s in an hour", account.tooManyRequests < 20)
    }

    @Test
    fun `quiet in-place live merge preserves row order, avoids skeleton teardown, and protects hero slide mid-dwell`() {
        fun film(chatId: Long, msgId: Long, title: String, date: Int) = com.tmplayer.data.MediaItem(
            chatId = chatId,
            messageId = msgId,
            fileId = msgId.toInt(),
            title = title,
            sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_400,
            mimeType = "video/mp4",
            thumbnailFileId = 0,
            miniThumbnail = byteArrayOf(1, 2, 3, 4),
            date = date,
            fileName = "$title.2024.1080p.mp4",
        )

        val heroLead = ShelfEntry.File(film(1L, 10L, "Dune Part Two", 1_000))
        val heroSecond = ShelfEntry.File(film(2L, 20L, "Oppenheimer", 990))
        val chatAEntry = ShelfEntry.File(film(1L, 11L, "Arrival", 900))
        val chatBEntry = ShelfEntry.File(film(2L, 21L, "Interstellar", 890))

        val prevRecent = HomeRow.Recent(entries = listOf(heroLead, heroSecond), loaded = true, starredOnly = true, chatIds = listOf(1L, 2L))
        val prevChatA = HomeRow.Chat(chatId = 1L, title = "Sci-Fi A", entries = listOf(chatAEntry), loaded = true, fetched = 1)
        val prevChatB = HomeRow.Chat(chatId = 2L, title = "Sci-Fi B", entries = listOf(chatBEntry), loaded = true, fetched = 1)
        val previous = listOf<HomeRow>(prevRecent, prevChatA, prevChatB)

        // 1. Partial TDLib update arrives mid-dwell: Recent is still loading (loaded=false),
        //    Chat B bumped ahead of Chat A by unread activity, and Chat A hasn't answered yet.
        val incomingNew = ShelfEntry.File(film(2L, 22L, "Blade Runner 2049", 1_200))
        val partialNext = listOf<HomeRow>(
            HomeRow.Recent(entries = emptyList(), loaded = false, starredOnly = true, chatIds = listOf(2L, 1L)),
            HomeRow.Chat(chatId = 2L, title = "Sci-Fi B", entries = listOf(incomingNew, chatBEntry), loaded = true, fetched = 2),
        )
        val partialMerged = HomeLiveMerge.merge(
            previous = previous,
            next = partialNext,
            preserveOrder = true,
            holdUnansweredChats = true,
            holdHeroDwell = true,
        )
        // Row order stays [recent, chat-1, chat-2] (no vertical scroll jump), and neither Recent nor Chat A tears down to skeleton!
        assertEquals(listOf("recent", "chat-1", "chat-2"), partialMerged.rows.map { it.key })
        assertTrue("Hero Recent row stays identical mid-dwell", partialMerged.rows[0] === prevRecent)
        assertTrue("Unanswered cached Chat A stays identical", partialMerged.rows[1] === prevChatA)
        assertEquals(2, (partialMerged.rows[2] as HomeRow.Chat).entries.size)
        // Existing item in Chat B keeps referential identity (`===`).
        assertTrue((partialMerged.rows[2] as HomeRow.Chat).entries[1] === chatBEntry)

        // 2. Live Recent row finishes with 10 newer films while the viewer is still mid-dwell on the Hero slide.
        val tenNewer = (1..10).map { idx ->
            ShelfEntry.File(film(2L, 100L + idx, "New Release $idx", 2_000 + idx))
        }
        val liveNextDuringDwell = listOf<HomeRow>(
            HomeRow.Recent(entries = tenNewer, loaded = true, starredOnly = true, chatIds = listOf(2L, 1L)),
            partialMerged.rows[2],
            prevChatA,
        )
        val duringDwell = HomeLiveMerge.merge(
            previous = partialMerged.rows,
            next = liveNextDuringDwell,
            preserveOrder = true,
            holdHeroDwell = true,
        )
        assertTrue("Recent update is marked deferred during active Hero dwell", duringDwell.heroDeferred)
        assertTrue("Active Hero slide is NOT yanked mid-dwell", duringDwell.rows[0] === prevRecent)
        assertEquals(listOf("recent", "chat-1", "chat-2"), duringDwell.rows.map { it.key })

        // 3. Once the Hero dwell window completes (`holdHeroDwell = false`), Recent updates smoothly
        //    while retaining displaced hero-eligible picks so `currentKey` remains in the Hero pool!
        val afterDwell = HomeLiveMerge.merge(
            previous = duringDwell.rows,
            next = liveNextDuringDwell,
            preserveOrder = true,
            holdHeroDwell = false,
            retainHeroPicks = true,
        )
        assertEquals(false, afterDwell.heroDeferred)
        val settledRecent = afterDwell.rows[0] as HomeRow.Recent
        assertEquals(HomeRows.LIMIT, settledRecent.entries.size)
        assertTrue("Newest upload leads Recent", settledRecent.entries.first().key == tenNewer.first().key)
        val featuredKeys = com.tmplayer.data.HomeFeatured.pick(
            settledRecent.entries,
            com.tmplayer.data.HomeFeatured.CANDIDATES - com.tmplayer.data.HomeFeatured.LIMIT,
        ).map { it.key }
        assertTrue("Active Hero slide key remains in featured pool across turn", heroLead.key in featuredKeys)

        // 4. Explicit Settings row-order change (`preserveOrder = false`) reorders immediately,
        //    and KidsLock filtering drops disallowed chats immediately even during dwell.
        val customOrdered = HomeLiveMerge.merge(
            previous = afterDwell.rows,
            next = listOf(prevChatB, prevChatA, settledRecent),
            preserveOrder = false,
        )
        assertEquals(listOf("chat-2", "chat-1", "recent"), customOrdered.rows.map { it.key })

        val kidsFiltered = HomeLiveMerge.filterCachedRows(
            rows = previous,
            allowedChats = setOf(2L),
            addedChats = null,
            minBytes = null,
            maxBytes = null,
        )
        assertEquals(listOf("recent", "chat-2"), kidsFiltered.map { it.key })
        assertEquals(listOf(heroSecond), (kidsFiltered[0] as HomeRow.Recent).entries)
    }
}
