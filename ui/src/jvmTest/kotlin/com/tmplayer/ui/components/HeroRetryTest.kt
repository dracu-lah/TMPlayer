package com.tmplayer.ui.components

import com.tmplayer.data.Thumbnails
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** UR-13: the header photo's fetch retries twice online with a growing wait, stops offline, and has its own download slot. */
class HeroRetryTest {

    @Test
    fun `a failure online is retried twice with 2 s then 4 s`() = runBlocking {
        val waits = mutableListOf<Long>()
        var calls = 0
        val result = HeroRetry.run<String>(online = { true }, wait = { waits += it }) { calls++; null }
        assertNull(result)
        assertEquals(3, calls)
        assertEquals(listOf(2_000L, 4_000L), waits)
    }

    @Test
    fun `the second try can succeed and stops there`() = runBlocking {
        var calls = 0
        val result = HeroRetry.run(online = { true }, wait = {}) { if (++calls == 2) "photo" else null }
        assertEquals("photo", result)
        assertEquals(2, calls)
    }

    @Test
    fun `offline gives up at once for the caller to wait for the line`() = runBlocking {
        var calls = 0
        val result = HeroRetry.run<String>(online = { false }, wait = { error("no wait offline") }) { calls++; null }
        assertNull(result)
        assertEquals(1, calls)
    }

    @Test
    fun `the header photo has its own slot and a higher priority than thumbnails`() {
        assertNotSame(Thumbnails.thumbnailGate, Thumbnails.heroGate)
        assertTrue(Thumbnails.HERO_PRIORITY > Thumbnails.THUMB_PRIORITY)
    }
}
