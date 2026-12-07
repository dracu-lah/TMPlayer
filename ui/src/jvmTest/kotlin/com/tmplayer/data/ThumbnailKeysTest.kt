package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A group report: the account chip kept the old account's picture, or showed a channel's, after a switch. */
class ThumbnailKeysTest {

    private val first = AccountStamp(1L, null)
    private val second = AccountStamp(2L, "p4k2q9")

    @Test
    fun `the same file number in two profiles is two pictures`() {
        assertNotEquals(ThumbnailKeys.file(first, 5), ThumbnailKeys.file(second, 5))
        assertNotEquals(ThumbnailKeys.backdrop(first, 5), ThumbnailKeys.backdrop(second, 5))
    }

    @Test
    fun `switching back to a profile is a new turn, so what was cached before is not served`() {
        assertNotEquals(ThumbnailKeys.file(first, 5), ThumbnailKeys.file(AccountStamp(3L, null), 5))
    }

    @Test
    fun `a file picture and a backdrop of one file never share a key`() {
        assertNotEquals(ThumbnailKeys.file(first, 5), ThumbnailKeys.backdrop(first, 5))
    }

    @Test
    fun `one profile and file always give the same key`() {
        assertEquals(ThumbnailKeys.file(second, 7), ThumbnailKeys.file(AccountStamp(2L, "p4k2q9"), 7))
    }

    @Test
    fun `odd folders and file numbers still give distinct, well formed keys`() {
        val folders = listOf(null, "", "-", ":", "a:b", "‮راما", "x".repeat(10_000))
        val keys = folders.flatMap { folder -> listOf(0, -1, Int.MAX_VALUE, Int.MIN_VALUE).map { ThumbnailKeys.file(AccountStamp(Long.MAX_VALUE, folder), it) } }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.all { it.startsWith("file:") })
    }
}
