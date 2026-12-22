package com.tmplayer.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The kids lock and the added chats across a profile switch and a cold start, followed for real. */
@OptIn(ExperimentalCoroutinesApi::class)
class GateSwitchTest {

    private val dir: File = Files.createTempDirectory("gates").toFile()
    private lateinit var book: AccountBook

    private class Kids(val chats: Set<Long>?)

    /** Two profiles' stored values, each answered only once the test releases it. */
    private class FakeStore : AllowedChatsSource, AddedChatsSource {
        private val kids = mapOf<String?, MutableStateFlow<Kids?>>(null to MutableStateFlow(null), "bbbbbb" to MutableStateFlow(null))
        private val added = mapOf<String?, MutableStateFlow<AddedChoice?>>(null to MutableStateFlow(null), "bbbbbb" to MutableStateFlow(null))

        override val kidsAllowedChats: Flow<Set<Long>?> =
            Accounts.activeFolder.flatMapLatest { kids.getValue(it).filterNotNull().map { held -> held.chats } }
        override val addedChats: Flow<AddedChoice> = Accounts.activeFolder.flatMapLatest { added.getValue(it).filterNotNull() }

        fun lock(folder: String?, chats: Set<Long>?) {
            kids.getValue(folder).value = Kids(chats)
        }

        fun pick(folder: String?, vararg ids: Long) {
            added.getValue(folder).value = AddedChoice(AddedMode.Picked, ids.map { AddedChat(it, "Chat $it") })
        }
    }

    private lateinit var source: FakeStore

    @Before
    fun coldStart() {
        Accounts.resetForTest()
        book = Accounts.open(dir)
        book.update { it.copy(profiles = it.profiles + Profile("b", "bbbbbb")) }
        source = FakeStore()
        start()
    }

    private fun start() {
        ChatGate.unreadForTest()
        AddedChats.unreadForTest()
        ChatGate.follow(source)
        AddedChats.follow(source)
    }

    private fun stop() {
        ChatGate.unfollowForTest()
        AddedChats.unfollowForTest()
    }

    @After
    fun tidy() {
        stop()
        ChatGate.set(null)
        AddedChats.set(AddedChoice())
        Accounts.resetForTest()
        dir.deleteRecursively()
    }

    private fun switch(id: String) = book.update { it.copy(activeId = id) }

    private fun first(chats: Set<Long>?) = runBlocking {
        source.lock(null, chats)
        source.pick(null, 1, 2, 3)
        withTimeout(5_000) { ChatGate.untilRead() }
    }

    /** Well under the two seconds a reading that never lands would take. */
    private fun <T> promptly(block: suspend () -> T): T = runBlocking { withTimeout(1_500) { block() } }

    @Test
    fun `a slow store at a cold start stays closed`() = runBlocking {
        assertEquals(emptySet<Long>(), ChatGate.allowed.value)
        assertEquals(emptySet<Long>(), ChatGate.browsingNow())
        assertEquals(emptySet<Long>(), ChatGate.awaitReady())
        assertEquals(emptySet<Long>(), AddedChats.awaitReady())
        assertFalse(ChatGate.readNow())
    }

    @Test
    fun `the lock off is off as soon as it is read`() {
        source.lock(null, null)
        assertNull(promptly { ChatGate.awaitReady() })
    }

    @Test
    fun `a gate lagging after a switch never answers with the last profile's list`() = runBlocking {
        first(setOf(1L, 2L))
        switch("b")
        assertFalse(ChatGate.readNow())
        assertEquals(emptySet<Long>(), ChatGate.allowed.value)
        assertEquals(emptySet<Long>(), ChatGate.browsingNow())
        val asked = async(Dispatchers.Default) { ChatGate.awaitBrowsing() }
        delay(100)
        assertFalse(asked.isCompleted)
        source.lock("bbbbbb", setOf(2L))
        source.pick("bbbbbb", 2, 3)
        assertEquals(setOf(2L), withTimeout(1_500) { asked.await() })
    }

    @Test
    fun `equal lists in both profiles are read without waiting out the timeout`() {
        first(setOf(1L))
        source.lock("bbbbbb", setOf(1L))
        source.pick("bbbbbb", 1, 2, 3)
        switch("b")
        assertEquals(setOf(1L), promptly { ChatGate.awaitReady() })
        assertEquals(setOf(1L, 2L, 3L), promptly { AddedChats.awaitReady() })
    }

    @Test
    fun `there and back again ends on the first profile's lists`() {
        first(setOf(1L))
        switch("b")
        switch(AccountRules.ADOPTED_ID)
        source.lock("bbbbbb", setOf(9L))
        source.pick("bbbbbb", 9)
        assertEquals(setOf(1L), promptly { ChatGate.awaitReady() })
        assertEquals(setOf(1L, 2L, 3L), promptly { AddedChats.awaitReady() })
    }

    @Test
    fun `a store silent for the new profile gives no chats`() = runBlocking {
        first(setOf(1L))
        switch("b")
        assertEquals(emptySet<Long>(), ChatGate.awaitReady())
        assertEquals(emptySet<Long>(), AddedChats.awaitReady())
    }

    @Test
    fun `a switch leaves a lock that is off off`() = runBlocking {
        first(null)
        switch("b")
        assertNull(ChatGate.awaitReady())
    }

    @Test
    fun `a viewer's records are passed on only once the open profile's lock is read`() = runBlocking {
        first(setOf(1L))
        val records = MutableStateFlow(listOf(1L, 2L))
        val seen = java.util.concurrent.CopyOnWriteArrayList<List<Long>>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            scope.launch { ChatGate.gated(records) { all, allowed -> KidsLock.filter(all, allowed) { it } }.collect { seen.add(it) } }
            withTimeout(5_000) { while (seen.lastOrNull() != listOf(1L)) delay(5) }
            switch("b")
            records.value = listOf(1L, 3L)
            delay(100)
            assertEquals(listOf(listOf(1L)), seen.toList())
            source.lock("bbbbbb", setOf(3L))
            withTimeout(5_000) { while (seen.lastOrNull() != listOf(3L)) delay(5) }
            assertEquals(listOf(listOf(1L), listOf(3L)), seen.toList())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `browsing is never open right after the cold start wait, 500 times`() = runBlocking {
        source.lock(null, setOf(1L))
        source.pick(null, 1, 2)
        // [ChatGate.browsing] outlives the tests: let it hear of the lock before the first round.
        stop()
        ChatGate.unreadForTest(closed = true)
        withTimeout(5_000) { ChatGate.browsing.first { it != null } }
        repeat(500) {
            stop()
            // Closed, as a process that follows a store starts.
            ChatGate.unreadForTest(closed = true)
            AddedChats.unreadForTest()
            ChatGate.follow(source)
            AddedChats.follow(source)
            assertEquals(setOf(1L), withTimeout(5_000) { ChatGate.awaitBrowsing() })
            assertEquals(setOf(1L), ChatGate.browsingNow())
            // The shared flow may be a step behind, but never open or wider than the lock.
            val behind = ChatGate.browsing.value
            assertTrue("behind: $behind", behind != null && setOf(1L).containsAll(behind))
        }
    }

    @Test
    fun `an alert pass is refused while a gate is unread`() = runBlocking {
        assertNull(ChatGate.readBrowsing())
        source.lock(null, setOf(1L))
        assertNull(ChatGate.readBrowsing())
        source.pick(null, 1, 2)
        assertEquals(setOf(1L), ChatGate.readBrowsing()?.chats)
    }

    @Test
    fun `a row waits for the reading instead of coming out empty`() = runBlocking {
        val asked = async(Dispatchers.Default) { ChatGate.browsingWhenRead() }
        // Past the two seconds [ChatGate.awaitBrowsing] gives up at.
        delay(2_300)
        assertFalse(asked.isCompleted)
        source.lock(null, setOf(1L))
        source.pick(null, 1, 2)
        assertEquals(setOf(1L), withTimeout(1_500) { asked.await() })
    }

    @Test
    fun `an answer of the last profile arriving after the close is refused`() = runBlocking {
        first(setOf(1L))
        val before = ProfileTurn.now
        // As a switch begins: the stamp has moved and the gates are closed, the stores not yet.
        ProfileTurn.now = AccountStamp(before.generation + 1, "bbbbbb")
        try {
            ChatGate.close()
            AddedChats.close()
            source.lock(null, setOf(9L))
            source.pick(null, 9)
            delay(200)
            assertEquals(emptySet<Long>(), ChatGate.allowed.value)
            assertEquals(emptySet<Long>(), AddedChats.ids.value)
        } finally {
            ProfileTurn.now = before
        }
    }
}
