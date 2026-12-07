package com.tmplayer.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** HX54: a thumbnail download waiting for a place is dropped without withdrawing anything. */
@OptIn(ExperimentalCoroutinesApi::class)
class ThumbnailSlotTest {

    @Test
    fun `a caller cancelled while queued withdraws nothing, one cancelled while running does`() = runTest {
        val gate = Semaphore(1)
        val withdrawn = mutableListOf<String>()
        val hold = CompletableDeferred<Unit>()
        val running = launch { Thumbnails.inSlot(gate, { withdrawn += "running" }) { hold.await() } }
        runCurrent()
        val queued = launch { Thumbnails.inSlot(gate, { withdrawn += "queued" }) { hold.await() } }
        runCurrent()
        queued.cancel()
        runCurrent()
        assertEquals(emptyList<String>(), withdrawn)
        running.cancel()
        runCurrent()
        assertEquals(listOf("running"), withdrawn)
        var ran = false
        Thumbnails.inSlot(gate, { }) { ran = true }
        assertEquals(true, ran)
    }

    /**
     * HX97 (2026-12-03): profile pictures turned into video posters. A decoded picture was kept
     * under its TDLib file id alone, and the next client (another profile after a switch, a new
     * client after a restart) hands the same number to another file: its picture came back from
     * the cache. The key now carries the client the id came from.
     */
    @Test
    fun `a picture is kept under the client its file id came from`() {
        assertTrue(Thumbnails.fileKey(42, 3), Thumbnails.fileKey(42, 3).endsWith(":3:42"))
        assertNotEquals(Thumbnails.fileKey(42, 3), Thumbnails.fileKey(42, 4))
        val before = FileIdScope.generation
        try {
            FileIdScope.started(before + 7)
            assertEquals(Thumbnails.fileKey(42, before + 7), Thumbnails.fileKey(42))
            assertEquals(null, Thumbnails.peekFull(42))
        } finally {
            FileIdScope.started(before)
        }
    }
}
