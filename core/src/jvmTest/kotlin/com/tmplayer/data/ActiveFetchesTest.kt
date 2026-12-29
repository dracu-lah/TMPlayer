package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ActiveFetchesTest {
    private val big = 100L * 1024 * 1024
    private val fetches = ActiveFetches()

    private fun grow(id: Int, atMs: Long, bytes: Long, size: Long = big, active: Boolean = true) =
        fetches.note(id, active, bytes, size, atMs)

    @Test
    fun `a big file still growing that nobody owns is named with what it grew by`() {
        for (second in 0..30) grow(5, second * 1_000L, second * 1_000_000L)
        grow(6, 29_000, 0)
        grow(6, 30_000, 2_000_000)
        assertEquals(listOf(5 to 10_000_000L), fetches.strangers(30_000) { it == 6 })
    }

    @Test
    fun `a file that stopped, ended or is small is left alone`() {
        grow(1, 0, 0)
        grow(1, 1_000, 5_000_000)
        grow(2, 19_000, 0, size = 1_000_000)
        grow(2, 20_000, 900_000, size = 1_000_000)
        grow(3, 19_000, 0)
        grow(3, 19_500, 5_000_000)
        grow(3, 20_000, 5_000_000, active = false)
        grow(4, 20_000, 5_000_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fetches.strangers(20_000) { false })
    }

    @Test
    fun `garbage is dropped and the list stays small`() {
        grow(0, 0, 5)
        grow(-3, 0, 5)
        grow(7, 0, -1)
        grow(8, 0, 0, size = 0)
        grow(8, 1_000, 0, size = -5)
        for (id in 100..400) {
            grow(id, 1_000, 0)
            grow(id, 2_000, 1_000)
        }
        assertEquals((337..400).toList(), fetches.strangers(2_000) { false }.map { it.first })
        fetches.clear()
        assertEquals(emptyList<Pair<Int, Long>>(), fetches.strangers(2_000) { false })
    }
}
