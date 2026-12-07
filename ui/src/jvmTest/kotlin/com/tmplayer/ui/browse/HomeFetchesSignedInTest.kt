package com.tmplayer.ui.browse

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home drawn from the disk before Telegram is ready (UX2, EarlyHome): its rows are asked for at once
 * and each fetch waits for the session, outside the budget and outside the stall clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeFetchesSignedInTest {

    @Test
    fun `fetches wait for the session and then run once`() = runTest {
        var signedIn = false
        val fetches = HomeFetches(backgroundScope, parallel = 3, clock = { testScheduler.currentTime }, signedIn = { signedIn })
        var runs = 0
        listOf("chat:1", "chat:2", "recent").forEach { key ->
            fetches.ask(key) {
                runs++
                HomeFetches.Outcome.Done
            }
        }
        advanceTimeBy(30_000)
        assertEquals("nothing is asked of Telegram before it is ready", 0, runs)
        assertEquals(0, fetches.started)
        signedIn = true
        advanceTimeBy(500)
        assertEquals(3, runs)
        assertFalse(fetches.busy.value)
    }

    @Test
    fun `waiting for Telegram to open is not Telegram being slow`() = runTest {
        var signedIn = false
        val fetches = HomeFetches(backgroundScope, parallel = 3, clock = { testScheduler.currentTime }, signedIn = { signedIn })
        fetches.ask("chat:1") { HomeFetches.Outcome.Done }
        // A cold start on the slowest stick takes this long to reach Ready, and Home stays quiet.
        advanceTimeBy(HomeFetches.STALL_MS * 6)
        assertFalse("no slow line while TDLib is still opening its database", fetches.stalled.value)
        signedIn = true
        advanceTimeBy(500)
        assertFalse(fetches.stalled.value)
        assertTrue(fetches.settled("chat:1"))
    }

    @Test
    fun `once signed in a slow answer still shows the slow line`() = runTest {
        val fetches = HomeFetches(backgroundScope, parallel = 3, clock = { testScheduler.currentTime }, signedIn = { true })
        fetches.ask("chat:1") {
            kotlinx.coroutines.delay(HomeFetches.STALL_MS * 3)
            HomeFetches.Outcome.Done
        }
        advanceTimeBy(HomeFetches.STALL_MS + 1_000)
        assertTrue(fetches.stalled.value)
    }

    @Test
    fun `a session that ends and returns holds the fetches in between`() = runTest {
        var signedIn = true
        val fetches = HomeFetches(backgroundScope, parallel = 3, clock = { testScheduler.currentTime }, signedIn = { signedIn })
        var runs = 0
        fetches.ask("chat:1") { runs++; HomeFetches.Outcome.Done }
        advanceTimeBy(500)
        assertEquals(1, runs)
        signedIn = false
        fetches.ask("chat:1", fresh = true) { runs++; HomeFetches.Outcome.Done }
        advanceTimeBy(10_000)
        assertEquals("a fresh ask waits while the session is not ready", 1, runs)
        signedIn = true
        advanceTimeBy(500)
        assertEquals(2, runs)
    }
}
