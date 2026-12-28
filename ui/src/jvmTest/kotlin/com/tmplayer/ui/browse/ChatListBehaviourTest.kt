package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.Account
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatListCalls
import com.tmplayer.data.ChatListLoad
import com.tmplayer.data.ChatListRef
import com.tmplayer.data.ChatLoad
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.ChatSnapshot
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ChatSync
import com.tmplayer.data.FolderMembership
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.arrangeChats
import com.tmplayer.ui.components.UiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * What the chat list shows, driven through [ChatListViewModel] with a scripted account: written on
 * the loading that read every chat (before W2), and held to by the loading that reads only what is
 * shown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatListBehaviourTest {

    private val dir: File = Files.createTempDirectory("chatlist-behaviour").toFile()
    private val store by lazy { SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))) }

    /** One thread for the model, as the app's main dispatcher is. */
    private val main = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private fun <T> onMain(block: () -> T): T = runBlocking(main) { block() }

    @Before fun setUp() {
        Dispatchers.setMain(main)
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
    }

    private val models = mutableListOf<ChatListViewModel>()

    @After fun tearDown() {
        // A model left collecting would be resumed with no main dispatcher, which kills the gate's
        // shared flow for every test after this one. Joined: work of its off the main thread ends
        // after the cancel and comes back to Main, which the next test's setMain must not meet.
        runBlocking { models.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
        Dispatchers.resetMain()
        main.close()
        dir.deleteRecursively()
    }

    private fun picked(vararg ids: Long) {
        AddedChats.set(AddedChoice(AddedMode.Picked, ids.map { AddedChat(it, "Chat $it") }))
        // The gate is combined on another thread: a list published before it has caught up is not the pick's.
        runBlocking { withTimeout(10_000) { ChatGate.browsing.first { it == ids.toSet() } } }
    }

    /** TDLib as far as the chat list asks: [main] and [archive] in Telegram's order. */
    internal class FakeAccount(count: Int = 0, var folders: List<Int> = emptyList()) : ChatListSession, ChatListSource {
        val rows = HashMap<Long, ChatSummary>()
        val main = ArrayList<Long>()
        val archive = ArrayList<Long>()
        val folderChats = HashMap<Int, List<Long>>()
        var saved = 0L
        /** The signed in account's id, as the session tells it; [onMyId] runs at each question. */
        var owner = 0L
        var onMyId: () -> Unit = {}
        var summaries = 0
        /** How many times the order was read back: a round trip for every chat each time. */
        @Volatile var orderReads = 0
        var online = true

        /** When set, loading a page of the list fails with this. */
        var loadFails: String? = null

        /** When set, the connected sync waits for it. */
        var syncGate: CompletableDeferred<Unit>? = null

        /** When set, asking for a connection waits for it. */
        var connectGate: CompletableDeferred<Unit>? = null

        /** Chats whose next read is refused with a flood wait. */
        val flooded = HashSet<Long>()

        /** When set, the signed in client never comes. */
        var signedOut = false

        init {
            (1L..count).forEach { add(it) }
        }

        fun add(id: Long, title: String = "Chat $id", archived: Boolean = false, pinned: Boolean = false, kind: ChatKind = ChatKind.Channel) {
            rows[id] = ChatSummary(id, title, null, 0, kind, isPinned = pinned, isArchived = archived)
            if (archived) archive += id else main += id
        }

        fun change(id: Long, change: (ChatSummary) -> ChatSummary) {
            rows[id] = change(rows.getValue(id))
        }

        fun leave(id: Long) {
            main -= id
            archive -= id
        }

        private val calls = object : ChatListCalls {
            override suspend fun loadChats(list: ChatListRef, limit: Int): ChatLoad = loadFails?.let { ChatLoad.Failed(it) } ?: ChatLoad.AllLoaded
            override suspend fun chatIds(list: ChatListRef, limit: Int): List<Long> = when (list) {
                ChatListRef.Main -> main.take(limit)
                ChatListRef.Archive -> archive.take(limit)
                is ChatListRef.Folder -> folderChats[list.id].orEmpty().take(limit)
            }

            override suspend fun summary(chatId: Long, myId: Long): ChatSummary? {
                summaries++
                return rows[chatId]
            }

            override suspend fun myId(): Long = saved
            override fun folders(): List<Int> = folders
        }

        override val generation = 1L
        override suspend fun myId(): Long = owner.also { onMyId() }
        override fun folderSummaries(): List<ChatFolderSummary> = live.listed.value.orEmpty()
        override fun isCurrent() = !signedOut
        /** The folder list as Telegram sends it; null before the first. */
        val listed = MutableStateFlow<List<ChatFolderSummary>?>(null)
        override val folderLists get() = listed.filterNotNull()
        override suspend fun me() = Account(name = "Ada", username = "ada", miniThumbnail = null, photoFileId = 0)
        override suspend fun cached(limit: Int, known: List<ChatSummary>, archiveLimit: Int, only: Set<Long>?): ChatSync =
            ChatListLoad.cached(calls, limit, known, archiveLimit, only = only)

        override suspend fun sync(limit: Int, known: List<ChatSummary>, only: Set<Long>?): ChatSync {
            syncGate?.await()
            return ChatListLoad.sync(calls, limit, known, ChatRepository.ARCHIVE_LIMIT, only)
        }

        override suspend fun order(limit: Int): List<Long> {
            orderReads++
            return main.take(limit) + archive
        }
        override suspend fun membership(): FolderMembership = ChatListLoad.membership(calls, ChatRepository.FOLDER_LIMIT)
        override suspend fun summary(chatId: Long): ChatSummary? {
            if (flooded.remove(chatId)) throw RuntimeException("FLOOD_WAIT_1")
            return calls.summary(chatId, saved)
        }

        override val titles = MutableSharedFlow<Pair<Long, String>>(extraBufferCapacity = 64)
        override val photos = MutableSharedFlow<Triple<Long, ByteArray?, Int>>(extraBufferCapacity = 64)
        override val positions = MutableSharedFlow<ChatPositionChange>(extraBufferCapacity = 64)
        override val unreadCounts = MutableSharedFlow<Pair<Long, Int>>(extraBufferCapacity = 64)
        override val mutes = MutableSharedFlow<Pair<Long, Boolean>>(extraBufferCapacity = 64)

        override val folderChanges = MutableSharedFlow<Int>(extraBufferCapacity = 64)

        /** The source the model reads from; a test swaps it for an account switch. */
        var live: FakeAccount = this
        override suspend fun authorized(): ChatListSession = if (live.signedOut) awaitCancellation() else live
        override suspend fun connected(): ChatListSession? {
            connectGate?.await()
            return if (live.online) live else null
        }
        override suspend fun awaitSignedOut() = awaitCancellation()
        override fun folderIds(): List<Int> = live.folders
    }

    private fun model(account: FakeAccount, settings: SettingsStore? = null) =
        onMain { ChatListViewModel(settings, source = account).also(models::add) }

    private fun ChatListViewModel.await(what: (BrowseData) -> Boolean): BrowseData = runBlocking {
        (withTimeout(10_000) { state.first { it is UiState.Content && what(it.value) } } as UiState.Content).value
    }

    private fun ChatListViewModel.settled() = runBlocking { withTimeout(10_000) { refreshing.first { !it } } }

    private fun BrowseData.ids() = chats.map { it.id }

    private fun BrowseData.titles() = chats.map { it.title }

    private fun eventually(what: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!what()) delay(10) }
    }

    @Test
    fun `a deleted folder is not followed any more, the last one too, and the picks stay`() {
        val account = FakeAccount(3)
        fun named(name: String) = ChatFolderSummary(5, name, "Custom", -1)
        runBlocking {
            store.setAddedChoice(
                AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "Chat 1")), listOf(com.tmplayer.data.AddedFolder(5, "Woodwork", account = 7))),
            )
        }
        model(account, store)
        fun stored() = runBlocking { store.addedChats.first() }
        account.listed.value = listOf(named("Woodwork"))
        eventually { com.tmplayer.data.FolderBooks.book.value.folder(5)?.info?.title == "Woodwork" }
        account.listed.value = listOf(named("Carving"))
        eventually { stored().folders.singleOrNull()?.name == "Carving" }
        account.listed.value = emptyList()
        eventually { stored().folders.isEmpty() }
        assertEquals(listOf(1L), stored().chats.map { it.id })
    }

    private fun folder(name: String) = ChatFolderSummary(5, name, "Custom", -1)

    /** An account with folder 5 followed as "Woodwork", the book holding [stored] from an earlier run. */
    private fun followingFolder(listedAs: String?, stored: List<Long>, now: List<Long>): FakeAccount {
        com.tmplayer.data.FolderBooks.clear()
        com.tmplayer.data.FolderBooks.update(com.tmplayer.data.Accounts.stamp) {
            com.tmplayer.data.FolderBook(listOf(com.tmplayer.data.BookFolder(folder("Woodwork"), stored)), 7)
        }
        runBlocking {
            store.setAddedChoice(
                AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "Chat 1")), listOf(com.tmplayer.data.AddedFolder(5, "Woodwork", account = 7))),
            )
        }
        return FakeAccount(10, folders = listOf(5)).also {
            it.owner = 7
            it.folderChats[5] = now
            if (listedAs != null) it.listed.value = listOf(folder(listedAs))
        }
    }

    private fun choice() = runBlocking { store.addedChats.first() }

    private fun members() = com.tmplayer.data.FolderBooks.book.value.members(5)

    private fun gate(): Set<Long>? {
        AddedChats.set(choice(), com.tmplayer.data.FolderBooks.book.value)
        return AddedChats.ids.value
    }

    @Test
    fun `a folder renamed while the app was closed stays followed while a chat is shared`() {
        val model = model(followingFolder("Carving", stored = listOf(2, 3), now = listOf(3, 4)), store)
        eventually { choice().folders.singleOrNull()?.name == "Carving" && members() == listOf(3L, 4L) }
        assertEquals(setOf(1L, 3L, 4L), gate())
        assertEquals(emptyList<String>(), model.stoppedFollowing.value)
    }

    @Test
    fun `another folder under the same id is not followed, and it is said once`() {
        val model = model(followingFolder("Gossip", stored = listOf(2, 3), now = listOf(8, 9)), store)
        eventually { model.stoppedFollowing.value == listOf("Woodwork") }
        assertTrue(choice().folders.isEmpty())
        assertEquals(setOf(1L), gate())
        onMain { model.stoppedFollowingShown() }
        assertEquals(emptyList<String>(), model.stoppedFollowing.value)
    }

    @Test
    fun `a chat put into a followed folder is shown without a new load`() {
        val account = followingFolder("Woodwork", stored = listOf(2), now = listOf(2))
        val model = model(account, store)
        onMain { model.wantFolders(FolderReader.Followed) }
        model.await { it.chats.any { c -> c.folderIds == listOf(5) } }
        eventually { account.folderChanges.subscriptionCount.value > 0 }
        account.folderChats[5] = listOf(2L, 6L)
        onMain { account.folderChanges.tryEmit(5) }
        eventually { members() == listOf(2L, 6L) }
        assertEquals(setOf(1L, 2L, 6L), gate())
    }

    @Test
    fun `an empty folder list before the first sync forgets nothing`() {
        val account = followingFolder(null, stored = listOf(2), now = listOf(2))
        account.folders = emptyList()
        val sync = CompletableDeferred<Unit>()
        account.syncGate = sync
        account.listed.value = emptyList()
        model(account, store)
        runBlocking { delay(500) }
        assertEquals(1, choice().folders.size)
        assertEquals(listOf(2L), members())
        sync.complete(Unit)
        eventually { choice().folders.isEmpty() }
    }

    @Test
    fun `an empty folder list before the first sync keeps Home's folder rows and names`() {
        val account = FakeAccount(3)
        val key = com.tmplayer.data.HomeOrder.folderKey(5)
        runBlocking {
            store.setHomeFolder(5, true)
            store.setHomeRowName(key, "Shed")
        }
        val sync = CompletableDeferred<Unit>()
        account.syncGate = sync
        account.listed.value = emptyList()
        model(account, store)
        fun layout() = runBlocking { store.homeLayout.first() }
        runBlocking { delay(500) }
        assertEquals(listOf(5), layout().folders)
        assertEquals("Shed", layout().rowNames[key])
        sync.complete(Unit)
        eventually { layout().folders.isEmpty() && key !in layout().rowNames }
    }

    @Test
    fun `members read for a profile that was switched away are not written`() {
        val account = followingFolder("Woodwork", stored = listOf(2), now = listOf(2))
        val model = model(account, store)
        onMain { model.wantFolders(FolderReader.Followed) }
        model.await { it.chats.any { c -> c.folderIds == listOf(5) } }
        eventually { account.folderChanges.subscriptionCount.value > 0 }
        var asked = false
        account.onMyId = {
            account.signedOut = true
            asked = true
        }
        account.folderChats[5] = listOf(2L, 6L)
        onMain { account.folderChanges.tryEmit(5) }
        eventually { asked }
        runBlocking { delay(300) }
        assertEquals(listOf(2L), members())
    }

    /** A message a tenth of a second in chat [id], moving it to the top, for two seconds. */
    private fun busyChat(account: FakeAccount, id: Long) = runBlocking {
        repeat(20) {
            onMain {
                account.main.remove(id)
                account.main.add(0, id)
                account.positions.tryEmit(ChatPositionChange(id, order = 100L + it, isPinned = false, archived = false))
                account.unreadCounts.tryEmit(id to it + 1)
            }
            delay(100)
        }
    }

    private fun hidden(account: FakeAccount) = onMain {
        ChatListViewModel(null, source = account, hiddenSettleMs = 4_000L).also(models::add)
    }.also {
        it.settled()
        it.await { data -> data.chats.size == 5 }
        eventually { account.positions.subscriptionCount.value > 0 && account.unreadCounts.subscriptionCount.value > 0 }
    }

    @Test
    fun `with the Chats page away a busy chat costs no order read until the window ends, then one`() {
        val account = FakeAccount(5)
        val model = hidden(account)
        busyChat(account, 4)
        assertEquals(0, account.orderReads)
        // Counts are never late.
        assertEquals(20, model.await { true }.chats.first { it.id == 4L }.unreadCount)
        eventually { account.orderReads > 0 }
        runBlocking { delay(500) }
        assertEquals(1, account.orderReads)
        assertEquals(listOf(4L, 1L, 2L, 3L, 5L), model.await { true }.ids())
    }

    @Test
    fun `opening the Chats page reads the order at once, and a new chat is not held back`() {
        val account = FakeAccount(5)
        val model = hidden(account)
        account.add(9)
        onMain {
            account.main.remove(9L)
            account.main.add(0, 9L)
            account.positions.tryEmit(ChatPositionChange(9, order = 5L, isPinned = false, archived = false))
        }
        model.await { 9L in it.ids() }
        assertEquals(0, account.orderReads)
        val gone = ChatOrderWatch.show()
        try {
            val opened = System.nanoTime()
            model.await { it.ids().first() == 9L }
            assertTrue((System.nanoTime() - opened) / 1_000_000 < 1_000)
            assertEquals(1, account.orderReads)
            // Shown, it follows each burst as before.
            busyChat(account, 3)
            model.await { it.ids().first() == 3L }
            assertTrue(account.orderReads in 3..8)
        } finally {
            gone()
        }
    }

    /** [hidden] under a player, its hidden window short so a test sees it pass. */
    private fun underVideo(account: FakeAccount, playing: java.util.concurrent.atomic.AtomicBoolean) = onMain {
        ChatListViewModel(null, source = account, hiddenSettleMs = 500L, busy = { playing.get() }, busyRecheckMs = 200L).also(models::add)
    }.also {
        it.settled()
        it.await { data -> data.chats.size == 5 }
        eventually { account.positions.subscriptionCount.value > 0 && account.unreadCounts.subscriptionCount.value > 0 }
    }

    /** [count] messages in chat [id], 20 ms apart, each moving it to the top. */
    private fun burst(account: FakeAccount, id: Long, count: Int = 100) = runBlocking {
        repeat(count) {
            onMain {
                account.main.remove(id)
                account.main.add(0, id)
                account.positions.tryEmit(ChatPositionChange(id, order = 100L + it, isPinned = false, archived = false))
            }
            delay(20)
        }
    }

    @Test
    fun `under a video the order is not read, then once when it ends`() {
        val account = FakeAccount(5)
        val playing = java.util.concurrent.atomic.AtomicBoolean(true)
        val model = underVideo(account, playing)
        burst(account, 4)
        runBlocking { delay(700) }
        println("FM8| 100 positions under a video: ${account.orderReads} order reads")
        assertEquals(0, account.orderReads)
        playing.set(false)
        model.await { it.ids().first() == 4L }
        runBlocking { delay(500) }
        assertEquals(1, account.orderReads)
    }

    @Test
    fun `under a video a new chat is still listed, and the Chats page reads the order at once`() {
        val account = FakeAccount(5)
        val model = underVideo(account, java.util.concurrent.atomic.AtomicBoolean(true))
        account.add(9)
        onMain {
            account.main.remove(9L)
            account.main.add(0, 9L)
            account.positions.tryEmit(ChatPositionChange(9, order = 5L, isPinned = false, archived = false))
        }
        model.await { 9L in it.ids() }
        runBlocking { delay(700) }
        assertEquals(0, account.orderReads)
        val gone = ChatOrderWatch.show()
        try {
            model.await { it.ids().first() == 9L }
            assertEquals(1, account.orderReads)
        } finally {
            gone()
        }
    }

    @Test
    fun `signed out while a video plays, the waiting order read is dropped`() {
        val account = FakeAccount(5)
        val playing = java.util.concurrent.atomic.AtomicBoolean(true)
        underVideo(account, playing)
        burst(account, 4, count = 5)
        runBlocking { delay(700) }
        account.signedOut = true
        playing.set(false)
        runBlocking { delay(600) }
        assertEquals(0, account.orderReads)
    }

    @Test
    fun `saved messages first, then pins, then Telegram's order, the archive after`() {
        val account = FakeAccount()
        account.add(1)
        account.add(2, pinned = true)
        account.add(3, kind = ChatKind.Saved)
        account.add(4)
        account.add(5, archived = true)
        account.saved = 3
        val model = model(account)
        model.settled()
        val data = model.await { it.chats.size == 5 }
        assertEquals(listOf(3L, 2L, 1L, 4L, 5L), data.ids())
        assertEquals(listOf(5L), data.chats.filter { it.isArchived }.map { it.id })
        assertEquals("Ada", data.account?.name)
    }

    @Test
    fun `picked chats only, in the same order, and never an unpicked or locked one`() {
        val account = FakeAccount(200)
        account.add(1000, archived = true)
        account.change(7) { it.copy(isPinned = true) }
        picked(150, 7, 3, 1000)
        ChatGate.set(setOf(7L, 150L, 1000L, 5L))
        runBlocking { withTimeout(10_000) { ChatGate.browsing.first { it == setOf(7L, 150L, 1000L) } } }
        val model = model(account)
        model.settled()
        val data = model.await { it.chats.size == 3 }
        assertEquals(listOf(7L, 150L, 1000L), data.ids())
        assertEquals(data.ids(), data.withStarred.map { it.id })
    }

    @Test
    fun `a starred chat that was not picked reaches Favourites, and a star added later does too`() {
        val account = FakeAccount(200)
        picked(2)
        runBlocking { store.toggleFavorite(180) }
        val model = model(account, store)
        model.await { it.withStarred.map { c -> c.id } == listOf(2L, 180L) }
        model.settled()
        runBlocking { store.toggleFavorite(190) }
        val data = model.await { it.withStarred.size == 3 }
        assertEquals(listOf(2L, 180L, 190L), data.withStarred.map { it.id })
        assertEquals(listOf(2L), data.ids())
    }

    @Test
    fun `a chat picked from elsewhere, a restore or a sync, appears without a refresh`() {
        val account = FakeAccount(200)
        picked(2)
        val model = model(account)
        model.settled()
        model.await { it.ids() == listOf(2L) }
        picked(2, 170)
        assertEquals(listOf(2L, 170L), model.await { it.chats.size == 2 }.ids())
    }

    @Test
    fun `renamed, read, muted and re-photographed chats change in place`() {
        val account = FakeAccount(100)
        picked(5, 90)
        val model = model(account)
        model.settled()
        model.await { it.chats.size == 2 }
        eventually { account.mutes.subscriptionCount.value > 0 }
        account.titles.tryEmit(90L to "Renamed")
        account.unreadCounts.tryEmit(90L to 4)
        account.mutes.tryEmit(90L to true)
        account.photos.tryEmit(Triple(90L, null, 77))
        account.titles.tryEmit(40L to "Not picked")
        val row = model.await { it.chats.last().photoFileId == 77 }.chats.last()
        assertEquals("Renamed", row.title)
        assertEquals(4, row.unreadCount)
        assertTrue(row.isMuted)
        assertEquals(listOf(5L, 90L), model.await { true }.ids())
    }

    @Test
    fun `a chat left meanwhile is gone after the next load`() {
        val account = FakeAccount(100)
        picked(5, 90)
        val model = model(account)
        model.settled()
        model.await { it.chats.size == 2 }
        account.leave(90)
        onMain { model.load() }
        assertEquals(listOf(5L), model.await { it.chats.size == 1 }.ids())
    }

    @Test
    fun `a new message moves a chat up and a new chat joins the list, never an unpicked one under a pick`() {
        for (pick in listOf(false, true)) {
            val account = FakeAccount(100)
            if (pick) picked(5, 90, 500) else AddedChats.set(AddedChoice())
            val model = model(account)
            model.settled()
            model.await { it.chats.size >= 2 }
            eventually { account.positions.subscriptionCount.value > 0 }
            account.add(500)
            account.add(501)
            account.main.remove(90L)
            account.main.add(0, 90L)
            account.positions.tryEmit(ChatPositionChange(500, 9, false, false))
            account.positions.tryEmit(ChatPositionChange(501, 8, false, false))
            account.positions.tryEmit(ChatPositionChange(90, 10, false, false))
            val data = model.await { it.ids().contains(500L) && it.ids().first() == 90L }
            if (pick) assertEquals(listOf(90L, 5L, 500L), data.ids()) else assertEquals(102, data.chats.size)
        }
    }

    @Test
    fun `no network keeps what the database holds`() {
        val account = FakeAccount(10).apply { online = false }
        picked(3)
        val model = model(account)
        model.settled()
        assertEquals(listOf(3L), model.await { true }.ids())
    }

    @Test
    fun `no network and nothing held stays loading, never an empty account`() {
        val account = FakeAccount(0).apply { online = false }
        val model = model(account)
        runBlocking { delay(200) }
        assertTrue(model.state.value is UiState.Loading)
    }

    @Test
    fun `a slow network shows the database's list while the sync waits`() {
        val gate = CompletableDeferred<Unit>()
        val account = FakeAccount(20).apply { syncGate = gate }
        picked(4, 11)
        val model = model(account)
        assertEquals(listOf(4L, 11L), model.await { true }.ids())
        assertTrue(model.refreshing.value)
        account.change(11) { it.copy(title = "Fresh") }
        gate.complete(Unit)
        model.settled()
        assertEquals(listOf(4L, 11L), model.await { true }.ids())
    }

    @Test
    fun `an account with no chats says so, and one with one chat shows it`() {
        val none = model(FakeAccount(0))
        none.settled()
        assertTrue(runBlocking { withTimeout(10_000) { none.state.first { it is UiState.Empty } } } is UiState.Empty)
        val one = model(FakeAccount(1))
        one.settled()
        assertEquals(listOf(1L), one.await { true }.ids())
    }

    @Test
    fun `nothing picked among 100 chats says to pick`() {
        picked()
        val model = model(FakeAccount(100))
        model.settled()
        val empty = runBlocking { withTimeout(10_000) { model.state.first { it is UiState.Empty } } } as UiState.Empty
        assertEquals(com.tmplayer.ui.components.StateAction.AddChats, empty.action)
    }

    @Test
    fun `Try again without a connection ends the spinner and keeps the failure`() {
        val account = FakeAccount(3)
        // A chat TDLib will not describe: the list is short and says so.
        account.main += 99
        val model = model(account)
        model.settled()
        eventually { model.paging.value.partial && model.paging.value.failure != null }
        account.online = false
        onMain { model.loadMoreChats() }
        model.settled()
        eventually { !model.paging.value.loading }
        assertTrue(model.paging.value.partial)
        assertTrue(model.paging.value.failure != null)
    }

    @Test
    fun `Try again after a failure with no further page reads the list again`() {
        val account = FakeAccount(300)
        val model = model(account)
        model.settled()
        eventually { model.paging.value.more }
        account.loadFails = "boom"
        onMain { model.loadMoreChats() }
        eventually { !model.paging.value.loading }
        assertTrue(model.paging.value.failure != null && !model.paging.value.more && !model.paging.value.partial)
        account.loadFails = null
        onMain { model.loadMoreChats() }
        model.settled()
        eventually { model.paging.value.failure == null }
    }

    @Test
    fun `of 3000 chats, a picked chat past the first page appears once the list is paged to it`() {
        val account = FakeAccount(3_000)
        (5_001L..5_500L).forEach { account.add(it, archived = true) }
        picked(1, 700, 5_400)
        val model = model(account)
        model.settled()
        assertEquals(listOf(1L, 5_400L), model.await { true }.ids())
        repeat(3) {
            onMain { model.loadMoreChats() }
            eventually { !model.paging.value.loading }
        }
        assertEquals(listOf(1L, 700L, 5_400L), model.await { it.chats.size == 3 }.ids())
    }

    @Test
    fun `the picker is given every chat, archived ones too`() {
        val account = FakeAccount(250)
        account.add(900, archived = true)
        picked(1)
        val model = model(account)
        model.settled()
        onMain { model.wantEveryChat() }
        val all = runBlocking { withTimeout(10_000) { model.everything.first { it.size == 251 } } }
        assertEquals((1L..250L).toList() + 900L, all.map { it.id })
        assertEquals(listOf(1L), model.await { true }.ids())
    }

    @Test
    fun `the folders reach the picked rows`() {
        val account = FakeAccount(100, folders = listOf(7))
        account.folderChats[7] = listOf(90L, 2L)
        picked(5, 90)
        val model = model(account)
        model.settled()
        onMain { model.wantFolders(FolderReader.ChatsPage) }
        val data = model.await { it.chats.any { c -> c.folderIds.isNotEmpty() } }
        assertEquals(listOf(emptyList(), listOf(7)), data.chats.map { it.folderIds })
    }

    @Test
    fun `a chat put into a folder or taken out in Telegram follows without a new load`() {
        val account = FakeAccount(10, folders = listOf(7))
        account.folderChats[7] = listOf(2L)
        val model = model(account)
        model.settled()
        onMain { model.wantFolders(FolderReader.ChatsPage) }
        model.await { it.chats.any { c -> c.folderIds == listOf(7) } }
        eventually { account.folderChanges.subscriptionCount.value > 0 }

        account.folderChats[7] = listOf(5L)
        onMain { account.folderChanges.tryEmit(7) }

        val data = model.await { it.chats.first { c -> c.id == 5L }.folderIds == listOf(7) }
        assertEquals(listOf(5L), data.chats.filter { it.folderIds.isNotEmpty() }.map { it.id })
    }

    @Test
    fun `an account switch in the middle of a load shows the new account alone`() {
        val gate = CompletableDeferred<Unit>()
        val first = FakeAccount(10).apply { syncGate = gate }
        val second = FakeAccount()
        second.add(77, "Other account")
        val model = model(first)
        model.await { it.chats.size == 10 }
        first.signedOut = true
        onMain { model.reset() }
        first.live = second
        onMain { model.load() }
        gate.complete(Unit)
        model.settled()
        assertEquals(listOf("Other account"), model.await { it.chats.size == 1 }.titles())
        assertEquals(listOf(77L), model.everything.value.map { it.id })
    }

    @Test
    fun `the stored snapshot is the head of the whole list, and paints it after a process death`() {
        val account = FakeAccount(200)
        account.saved = 180
        account.change(180) { it.copy(kind = ChatKind.Saved) }
        account.change(150) { it.copy(isPinned = true) }
        // Telegram lists pinned chats first.
        account.main.remove(150L)
        account.main.add(0, 150L)
        account.add(900, archived = true, pinned = true)
        picked(3, 120)
        val model = model(account, store)
        model.settled()
        val expected = arrangeChats((account.main + account.archive).map { account.rows.getValue(it) })
        eventually { runBlocking { store.cachedChatSnapshot() }.isNotEmpty() }
        assertEquals(ChatSnapshot.decode(ChatSnapshot.encode(expected)), runBlocking { store.cachedChatSnapshot() })

        // A new process: nothing but the store, and a client that is not up yet.
        val cold = model(FakeAccount().apply { signedOut = true }, store)
        assertEquals(listOf(3L), cold.await { true }.ids())
        assertEquals(60, cold.everything.value.size)
    }

    @Test
    fun `a cold start with the lock unread publishes nothing, then only allowed chats`() {
        val account = FakeAccount(20)
        runBlocking { store.saveChatSnapshot(arrangeChats(account.main.map { account.rows.getValue(it) })) }
        ChatGate.unreadForTest()
        val model = model(FakeAccount().apply { signedOut = true }, store)
        val seen = java.util.concurrent.CopyOnWriteArrayList<UiState<BrowseData>>()
        // Unconfined on the model's thread: every state is recorded, not just the last.
        val recording = model.viewModelScope.launch(Dispatchers.Unconfined) { model.state.collect { seen.add(it) } }
        runBlocking { delay(500) }
        onMain {}
        assertEquals(emptyList<UiState<BrowseData>>(), seen.filter { it !is UiState.Loading })
        ChatGate.set(setOf(3L))
        model.await { true }
        onMain {}
        val contents = seen.filterIsInstance<UiState.Content<BrowseData>>()
        assertTrue(contents.isNotEmpty())
        assertTrue(contents.all { it.value.ids() == listOf(3L) })
        recording.cancel()
    }

    private fun all() = AddedChats.set(AddedChoice(AddedMode.All))

    @Test
    fun `picks given up for All read the whole list, and a partial one is never called whole`() {
        val account = FakeAccount(200)
        picked(2)
        val model = model(account)
        model.settled()
        assertTrue(model.narrowed.value)
        assertTrue(!model.wholeList())
        all()
        model.await { it.chats.size == 200 }
        eventually { !model.narrowed.value }
        model.settled()
        assertTrue(model.wholeList())
    }

    @Test
    fun `All chosen during a load that ends offline still reads every chat`() {
        val gate = CompletableDeferred<Unit>()
        val account = FakeAccount(200).apply { connectGate = gate }
        picked(2)
        val model = model(account)
        model.await { it.ids() == listOf(2L) }
        all()
        // The gate has caught up and the model has seen it while its load still runs: nothing later tells it again.
        runBlocking { withTimeout(10_000) { ChatGate.browsing.first { it == null } } }
        onMain {}
        account.online = false
        gate.complete(Unit)
        model.await { it.chats.size == 200 }
        eventually { !model.narrowed.value }
    }

    @Test
    fun `an account switch forgets the picker's ask and reads only the picks again`() {
        val account = FakeAccount(200)
        picked(2)
        val model = model(account)
        model.settled()
        onMain { model.wantEveryChat() }
        model.settled()
        assertTrue(!model.narrowed.value)
        onMain { model.reset() }
        assertTrue(!model.narrowed.value)
        onMain { model.load() }
        model.settled()
        assertTrue(model.narrowed.value)
        assertTrue(model.everything.value.size < 200)
    }

    @Test
    fun `a picked archived chat past the hundredth is read`() {
        val account = FakeAccount(10)
        (1_001L..1_300L).forEach { account.add(it, archived = true) }
        picked(1_250)
        val model = model(account)
        model.settled()
        assertEquals(listOf(1_250L), model.await { true }.ids())
    }

    @Test
    fun `a flood wait on a newly picked chat says the list is short and reads it after the wait`() {
        val account = FakeAccount(200)
        picked(2)
        val model = model(account)
        model.settled()
        account.flooded += 170L
        picked(2, 170)
        eventually { model.paging.value.partial }
        assertEquals(listOf(2L, 170L), model.await { it.chats.size == 2 }.ids())
        eventually { !model.paging.value.partial }
    }

    @Test
    fun `ids wanted from outside are read with the picks`() {
        val account = FakeAccount(200)
        picked(2)
        val model = model(account)
        model.settled()
        onMain { model.wantAlso(setOf(150L)) }
        eventually { model.everything.value.any { it.id == 150L } }
        assertEquals(listOf(2L), model.await { true }.ids())
    }

    @Test
    fun `a copy card fetches the picture of a chat that was not read`() {
        ChatBriefs.remember(emptyList())
        val asked = mutableListOf<Long>()
        runBlocking {
            ChatBriefs.fetch(listOf(9L, 9L)) { id ->
                asked += id
                ChatSummary(id, "Club", null, 5, ChatKind.Channel)
            }
        }
        assertEquals(listOf(9L), asked)
        assertEquals(5, ChatBriefs.of(9L, "Club")?.photoFileId)
        ChatBriefs.forget()
    }
}
