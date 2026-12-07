package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AddedChatsSearchTest {

    @Test
    fun `a chat that fails does not hide the others, and is counted`() = runTest {
        val reading = AddedChatsSearch.read(listOf(1L, 2L, 3L, 4L, 5L), atOnce = 3) { id ->
            if (id == 2L) error("CHAT_ID_INVALID") else "chat $id"
        }
        assertEquals(listOf("chat 1", "chat 3", "chat 4", "chat 5"), reading.answers)
        assertEquals(1, reading.failed)
    }

    @Test
    fun `every chat failing throws the first refusal, so the screen says failed and not nothing found`() = runTest {
        try {
            AddedChatsSearch.read(listOf(1L, 2L, 3L), atOnce = 2) { id -> error("refused $id") }
            fail("expected the first refusal")
        } catch (e: IllegalStateException) {
            assertEquals("refused 1", e.message)
        }
    }

    @Test
    fun `chats skipped on purpose are neither answers nor failures`() = runTest {
        val reading = AddedChatsSearch.read(listOf(1L, 2L), atOnce = 3) { null as String? }
        assertTrue(reading.answers.isEmpty())
        assertEquals(0, reading.failed)
    }

    @Test
    fun `a refusal beside a skipped chat is still a failed search`() = runTest {
        try {
            AddedChatsSearch.read(listOf(1L, 2L), atOnce = 3) { id -> if (id == 1L) null else error("flood") }
            fail("expected the refusal")
        } catch (e: IllegalStateException) {
            assertEquals("flood", e.message)
        }
    }

    @Test
    fun `cancellation is not counted as a failure`() = runTest {
        try {
            AddedChatsSearch.read(listOf(1L, 2L), atOnce = 3) { id -> if (id == 2L) throw CancellationException("typed again") else "x" }
            fail("expected cancellation")
        } catch (e: CancellationException) {
            assertEquals("typed again", e.message)
        }
    }

    // ---- stream: chats one by one, answers as they come (2026-12-06) ----

    @Test
    fun `stream hands each answer over the moment it comes, a free place taking the next chat at once`() = runTest {
        val done = mutableListOf<Pair<Long, Long>>()
        // Chat 1 is slow; with two places, chats 2, 3 and 4 go through the other place meanwhile.
        val read = AddedChatsSearch.stream(listOf(1L, 2L, 3L, 4L), atOnce = 2, ask = { id -> delay(if (id == 1L) 1_000 else 100); "chat $id" }) { id, _ ->
            done += id to testScheduler.currentTime
        }
        assertEquals(listOf(2L to 100L, 3L to 200L, 4L to 300L, 1L to 1_000L), done)
        assertEquals(4, read.next)
        assertEquals(4, read.answered)
    }

    @Test
    fun `stream lets a chat that does not answer in time go, and counts it as slow`() = runTest {
        val answers = mutableListOf<String?>()
        val read = AddedChatsSearch.stream(listOf(1L, 2L), atOnce = 2, timeoutMs = 6_000, ask = { id -> delay(if (id == 2L) 60_000 else 10); "chat $id" }) { _, a -> answers += a }
        assertEquals(listOf(2L), read.slow)
        assertEquals(listOf("chat 1", null), answers)
        assertTrue(testScheduler.currentTime <= 6_000)
    }

    @Test
    fun `stream pauses every chat for a short flood wait, then asks that chat again`() = runTest {
        val asked = mutableListOf<Pair<Long, Long>>()
        var flooded = false
        val waits = mutableListOf<Int>()
        val read = AddedChatsSearch.stream(listOf(1L, 2L, 3L, 4L), atOnce = 2, onWait = { waits += it }, ask = { id ->
            asked += id to testScheduler.currentTime
            delay(100)
            if (id == 1L && !flooded) {
                flooded = true
                error("FLOOD_WAIT_5")
            }
            "chat $id"
        }) { _, _ -> }
        assertEquals(listOf(5, 0), waits)
        assertEquals(4, read.answered)
        assertTrue(read.failed.isEmpty())
        assertTrue("nothing asked during the pause: $asked", asked.none { it.second in 101 until 5_100 })
    }

    @Test
    fun `stream ends on a flood wait too long to sit out, and counts the chat as failed`() = runTest {
        val read = AddedChatsSearch.stream(listOf(1L, 2L, 3L), atOnce = 1, ask = { id -> if (id == 1L) error("FLOOD_WAIT_600") else "chat $id" }) { _, _ -> }
        assertEquals(listOf(1L), read.failed)
        assertEquals(600, read.waitedOut)
        assertEquals(1, read.next)
    }

    @Test
    fun `stream stops taking chats once there is enough, and finishes the ones under way`() = runTest {
        var answered = 0
        val read = AddedChatsSearch.stream((1L..100L).toList(), atOnce = 4, enough = { answered >= 6 }, ask = { id -> delay(100); "chat $id" }) { _, _ -> answered++ }
        assertTrue("read ${read.next}", read.next in 6..10)
        assertEquals(read.next, read.answered)
    }

    @Test
    fun `stream throws a fatal failure and asks nothing more`() = runTest {
        var asks = 0
        try {
            AddedChatsSearch.stream((1L..20L).toList(), atOnce = 2, fatal = { it is java.io.IOException }, ask = {
                asks++
                delay(10)
                throw java.io.IOException("offline")
            }) { _, _ -> }
            fail("expected the fatal failure")
        } catch (e: java.io.IOException) {
            assertEquals("offline", e.message)
        }
        assertTrue("asked $asks", asks <= 2)
    }

    @Test
    fun `stream of no chats ends at once`() = runTest {
        val read = AddedChatsSearch.stream(emptyList(), ask = { "never" }) { _, _ -> fail("nothing to hand over") }
        assertEquals(0, read.next)
    }

    @Test
    fun `a stream cancelled part way asks nothing more`() = runTest {
        var asks = 0
        val job = launch {
            AddedChatsSearch.stream((1L..100L).toList(), atOnce = 4, ask = {
                asks++
                delay(100)
                "x"
            }) { _, _ -> }
        }
        testScheduler.advanceTimeBy(250)
        job.cancel()
        testScheduler.advanceUntilIdle()
        assertEquals(12, asks)
    }
}
