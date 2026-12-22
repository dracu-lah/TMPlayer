package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatListLoad
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ChatSync
import com.tmplayer.data.FolderMembership
import com.tmplayer.ui.components.UiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * What loading the chat list costs on [SyntheticAccount]'s 4,500 chats (3,000 and an archive of
 * 1,500) with 20 picked (W2): TDLib requests and the time the main thread was busy. Prints lines
 * starting "W2|". The times are for reading; only the request counts are held to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatListCostTest {

    private val executor = Executors.newSingleThreadExecutor()
    private val busy = AtomicLong()
    private val main = Executor { task ->
        executor.execute {
            val from = System.nanoTime()
            task.run()
            busy.addAndGet(System.nanoTime() - from)
        }
    }.asCoroutineDispatcher()

    private class Source(val account: SyntheticAccount) : ChatListSource, ChatListSession {
        /** Off the main thread, as [ChatRepository] reads it; one thread, since the account is not thread safe. */
        private val io = Dispatchers.IO.limitedParallelism(1)

        override val generation = 1L
        override fun isCurrent() = true
        override suspend fun me() = null
        override suspend fun authorized(): ChatListSession = this
        override suspend fun connected(): ChatListSession = this
        override suspend fun awaitSignedOut() = awaitCancellation()
        override fun folderIds(): List<Int> = emptyList()
        override suspend fun cached(limit: Int, known: List<ChatSummary>, archiveLimit: Int, only: Set<Long>?): ChatSync =
            withContext(io) { ChatListLoad.cached(account.listCalls, limit, known, archiveLimit, only = only) }

        override suspend fun sync(limit: Int, known: List<ChatSummary>, only: Set<Long>?): ChatSync =
            withContext(io) { ChatListLoad.sync(account.listCalls, limit, known, ChatRepository.ARCHIVE_LIMIT, only) }

        override suspend fun order(limit: Int): List<Long> =
            withContext(io) { account.listCalls.chatIds(com.tmplayer.data.ChatListRef.Main, limit) }

        override suspend fun membership() = FolderMembership()
        override suspend fun summary(chatId: Long) =
            withContext(io) { account.listCalls.summary(chatId, account.listCalls.myId()) }
        override val titles = MutableSharedFlow<Pair<Long, String>>(extraBufferCapacity = 256)
        override val photos = MutableSharedFlow<Triple<Long, ByteArray?, Int>>()
        override val positions = MutableSharedFlow<ChatPositionChange>()
        override val unreadCounts = MutableSharedFlow<Pair<Long, Int>>()
        override val mutes = MutableSharedFlow<Pair<Long, Boolean>>()
    }

    @Test
    fun `requests and main thread work to load 4500 chats with 20 picked`() {
        val parent = CoroutineScope(Dispatchers.Default + Job())
        val account = SyntheticAccount(parent, System::currentTimeMillis, warm = true)
        val picks = (1L..20L).map { it * 14 }
        AddedChats.set(AddedChoice(AddedMode.Picked, picks.map { AddedChat(it, "Chat $it") }))
        ChatGate.set(null)
        runBlocking { withTimeout(10_000) { ChatGate.browsing.first { it == picks.toSet() } } }
        Dispatchers.setMain(main)
        val source = Source(account)
        try {
            val model = runBlocking(main) { ChatListViewModel(source = source) }
            runBlocking {
                withTimeout(60_000) {
                    model.state.first { it is UiState.Content && it.value.chats.size == picks.size }
                    model.refreshing.first { !it }
                }
            }
            val asked = account.calls["getChat"] ?: 0
            println("W2| load: ${account.calls}, ${model.everything.value.size} chats held, main thread busy ${busy.get() / 1_000_000} ms")
            busy.set(0)
            runBlocking {
                repeat(200) { source.titles.emit(picks[0] to "Name $it") }
                withTimeout(30_000) { model.state.first { it is UiState.Content && it.value.chats.first().title == "Name 199" } }
            }
            println("W2| 200 chat updates: main thread busy ${busy.get() / 1_000_000} ms")
            val all = model.everything.value
            val from = System.nanoTime()
            repeat(20) { filterChats(all, BrowseSection.of(BrowseTab.Chats), emptySet(), "chat 1") }
            println("W2| one search keystroke over ${all.size} chats: ${(System.nanoTime() - from) / 20_000_000} ms")
            runBlocking(main) { model.viewModelScope.cancel() }
            assertTrue("$asked getChat", asked in picks.size..200)
        } finally {
            AddedChats.set(AddedChoice())
            Dispatchers.resetMain()
            executor.shutdown()
            parent.cancel()
        }
    }
}
