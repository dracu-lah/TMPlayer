package com.tmplayer.online

import com.tmplayer.data.NetworkFacts
import com.tmplayer.data.NetworkKind
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Asking again for what could not be had (2026-12-07): only what is waiting with an unknown answer
 * asks, once per bump; a known answer never does; the network changes that bump it, and a host
 * whose breaker had opened answering again.
 */
class MetaEpochTest {

    @Test
    fun onlyAnUnknownAnswerAsksAgainOncePerBump() = runBlocking {
        val epoch = MetaEpoch()
        var asked = 0
        val answers = ArrayDeque(listOf<String?>(null, null, "poster"))
        val seen = mutableListOf<String?>()
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) {
            epoch.untilKnown(ask = { asked++; answers.removeFirst() }, unknown = { it == null }, answer = { seen += it })
        }
        assertEquals(1, asked)
        repeat(3) { yield() }
        assertEquals("nothing asks until the bump", 1, asked)
        epoch.bump()
        repeat(3) { yield() }
        assertEquals(2, asked)
        epoch.bump()
        waiting.join()
        assertEquals(3, asked)
        assertEquals(listOf(null, null, "poster"), seen)
        // Known: further bumps ask nothing.
        epoch.bump()
        repeat(3) { yield() }
        assertEquals(3, asked)
    }

    @Test
    fun aBumpDuringAnAskIsNotMissed() = runBlocking {
        val epoch = MetaEpoch()
        var asked = 0
        epoch.untilKnown(
            ask = {
                asked++
                if (asked == 1) epoch.bump()
                if (asked == 1) null else "found"
            },
            unknown = { it == null },
            answer = {},
        )
        assertEquals(2, asked)
    }

    @Test
    fun aKnownAnswerNeverWaits() = runBlocking {
        val epoch = MetaEpoch()
        var asked = 0
        epoch.untilKnown(ask = { asked++; "nothing matched" }, unknown = { false }, answer = {})
        assertEquals(1, asked)
    }

    @Test
    fun aPauseThatEndsBumpsOnceAndNotBefore() = runTest {
        val epoch = MetaEpoch { testScheduler.currentTime }
        // Shorter than the floor, and twice over: one end.
        epoch.resumeAfter(1_000)
        epoch.resumeAfter(1_200)
        val waiters = List(3) { launch { epoch.after(0) } }
        advanceTimeBy(MetaEpoch.MIN_RESUME_MS - 1)
        assertEquals(0, epoch.value.value)
        advanceUntilIdle()
        assertTrue(waiters.all { it.isCompleted })
        assertEquals(1, epoch.value.value)
        val next = launch { epoch.after(1) }
        advanceTimeBy(60 * 60_000L)
        assertEquals("nothing more without another pause", 1, epoch.value.value)
        next.cancel()
    }

    @Test
    fun aPauseThatEndsInTheBackgroundWaitsForTheApp() = runTest {
        val epoch = MetaEpoch { testScheduler.currentTime }
        epoch.foreground.value = false
        epoch.resumeAfter(10_000)
        val waiter = launch { epoch.after(0) }
        advanceTimeBy(60_000)
        assertEquals(0, epoch.value.value)
        epoch.foreground.value = true
        advanceUntilIdle()
        assertTrue(waiter.isCompleted)
        assertEquals(1, epoch.value.value)
    }

    @Test
    fun theNetworkChangesThatAskAgain() {
        val wifi = NetworkFacts(known = true, kind = NetworkKind.WiFi, id = "100")
        val mobile = NetworkFacts(known = true, kind = NetworkKind.Mobile, id = "101")
        val none = NetworkFacts(known = true, hasNetwork = false, internet = false)
        assertFalse("the first reading at start", wifi.reopensFrom(NetworkFacts()))
        assertTrue("Wi-Fi to the hotspot", mobile.reopensFrom(wifi))
        assertTrue("back after none", wifi.reopensFrom(none))
        assertFalse("losing the network asks nothing", none.reopensFrom(wifi))
        assertFalse("the same network's other capabilities", wifi.copy(captivePortal = true).reopensFrom(wifi))
        assertTrue("a portal signed in to", wifi.reopensFrom(wifi.copy(validated = false)))
        assertFalse("validation lost", wifi.copy(validated = false).reopensFrom(wifi))
    }

    @Test
    fun aRecoveredHostAndANetworkChangeBumpTheMetadatasEpoch() {
        var clock = 1_000L
        val dir: File = Files.createTempDirectory("tm-epoch").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        val online = OnlineMetadata(
            "k", store, MetadataCache(File(dir, "cache"), now = { clock }), "t",
            HttpTransport { HttpResponse(200, body = "{}".toByteArray()) },
            now = { clock },
            elapsed = { clock },
        )
        assertEquals(0, online.epoch.value.value)
        online.networkChanged()
        assertEquals(1, online.epoch.value.value)
        repeat(3) { online.health.failed("image.tmdb.org", NetworkFailure.Kind.Dns, true) }
        clock += SourceHealth.FIRST_SKIP_MS
        online.health.answered("image.tmdb.org", 200)
        assertEquals("the breaker closed", 2, online.epoch.value.value)
        online.health.answered("image.tmdb.org", 200)
        assertEquals("an answer with nothing open is not news", 2, online.epoch.value.value)
        // Where the platform watches the network itself, Telegram reconnecting adds nothing.
        val before = OnlineMetadata.platformWatchesNetwork
        try {
            OnlineMetadata.platformWatchesNetwork = true
            online.telegramReconnected()
            assertEquals(2, online.epoch.value.value)
            OnlineMetadata.platformWatchesNetwork = false
            online.telegramReconnected()
            assertEquals(3, online.epoch.value.value)
        } finally {
            OnlineMetadata.platformWatchesNetwork = before
        }
    }
}
