package com.tmplayer.data

import kotlinx.coroutines.CancellationException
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
}
