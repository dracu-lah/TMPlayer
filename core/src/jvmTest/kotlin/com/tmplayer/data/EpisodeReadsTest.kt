package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a missing neighbour may be called missing: only after the chat was really read. */
class EpisodeReadsTest {

    @Test
    fun `a read that answers in full leaves the steps read`() = runBlocking {
        val reads = EpisodeReads()
        assertEquals("page", reads.read { "page" })
        assertFalse(reads.unread)
    }

    @Test
    fun `a failed read leaves them unread, whatever answers after it`() = runBlocking {
        val reads = EpisodeReads()
        assertNull(reads.read<String> { throw IllegalStateException("offline") })
        assertEquals("page", reads.read { "page" })
        assertTrue(reads.unread)
    }

    @Test
    fun `a page with a search unanswered leaves them unread`() = runBlocking {
        val reads = EpisodeReads()
        assertEquals("page", reads.read(partial = { true }) { "page" })
        assertTrue(reads.unread)
    }
}
