package com.tmplayer.ui.auth

import com.tmplayer.data.Country
import com.tmplayer.ui.auth.PrefetchedCountry.Source
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CountryPrefetchTest {
    private val gb = Country("GB", "United Kingdom", listOf("44"))
    private val india = Country("IN", "India", listOf("91"))
    private val list = listOf(gb, india)

    private fun TestScope.prefetcher(
        client: suspend () -> Unit = {},
        countries: suspend () -> List<Country> = { list },
        iso: suspend () -> String = { "IN" },
        budget: Long = 10_000,
    ) = CountryPrefetcher(backgroundScope, client, countries, iso, budget)

    @Test
    fun `ready before the pane, from Telegram`() = runTest {
        val p = prefetcher()
        p.start { "GB" }
        runCurrent()
        val s = p.state.value
        assertTrue(s.ready)
        assertEquals(india, s.country)
        assertEquals(Source.Telegram, s.source)
        assertEquals(list, s.countries)
    }

    @Test
    fun `late guess is awaited and the offline one shows meanwhile`() = runTest {
        val p = prefetcher(iso = { delay(2_000); "IN" })
        p.start { "gb" }
        runCurrent()
        assertEquals(Source.Offline, p.state.value.source)
        assertEquals("GB", p.state.value.country?.iso)
        assertFalse(p.state.value.ready)
        p.awaitFinished()
        assertEquals(2_000L, currentTime)
        assertEquals("IN", p.state.value.country?.iso)
    }

    @Test
    fun `Telegram blank gives the device's answer from the list`() = runTest {
        val p = prefetcher(iso = { "" })
        p.start { "GB" }
        runCurrent()
        assertEquals(Source.Device, p.state.value.source)
        assertEquals(gb, p.state.value.country)
    }

    @Test
    fun `an empty list is not kept and the next start retries`() = runTest {
        var calls = 0
        val p = prefetcher(countries = { calls += 1; if (calls == 1) emptyList() else list })
        p.start { "" }
        runCurrent()
        assertTrue(p.state.value.countries.isEmpty())
        assertNull(p.state.value.country)
        p.start { "" }
        runCurrent()
        assertEquals(2, calls)
        assertEquals(list, p.state.value.countries)
    }

    @Test
    fun `waits for the client before asking`() = runTest {
        val up = CompletableDeferred<Unit>()
        var asked = false
        val p = prefetcher(client = { up.await() }, countries = { asked = true; list })
        p.start { "GB" }
        runCurrent()
        assertFalse(asked)
        up.complete(Unit)
        runCurrent()
        assertTrue(asked)
        assertTrue(p.state.value.ready)
    }

    @Test
    fun `a client that never comes up ends at the budget with the offline guess kept`() = runTest {
        val p = prefetcher(client = { awaitCancellation() })
        p.start { "IN" }
        advanceTimeBy(9_999)
        runCurrent()
        p.awaitFinished()
        assertEquals(10_000L, currentTime)
        assertEquals(Source.Offline, p.state.value.source)
        assertTrue(p.state.value.countries.isEmpty())
    }

    @Test
    fun `start is idempotent while running and after a ready guess`() = runTest {
        var calls = 0
        val p = prefetcher(countries = { calls += 1; delay(100); list })
        p.start { "GB" }
        p.start { "GB" }
        runCurrent()
        advanceTimeBy(200)
        p.start { "GB" }
        runCurrent()
        assertEquals(1, calls)
    }

    @Test
    fun `clear cancels a run and forgets`() = runTest {
        val p = prefetcher(iso = { awaitCancellation() })
        p.start { "GB" }
        runCurrent()
        p.clear()
        runCurrent()
        assertEquals(PrefetchedCountry(), p.state.value)
        p.awaitFinished()
    }

    @Test
    fun `garbage device answers give no offline guess and nothing breaks`() = runTest {
        for (bad in listOf("", "xx", "USA", "\u0000", "  ")) {
            val p = prefetcher(client = { awaitCancellation() })
            p.start { bad }
            runCurrent()
            assertNull("'$bad'", p.state.value.country)
        }
        val throwing = prefetcher(client = { awaitCancellation() })
        throwing.start { error("no telephony") }
        runCurrent()
        assertNull(throwing.state.value.country)
    }

    @Test
    fun `lowercase device ISO is accepted`() = runTest {
        val p = prefetcher(client = { awaitCancellation() })
        p.start { "in" }
        runCurrent()
        assertEquals("IN", p.state.value.country?.iso)
    }

    @Test
    fun `a throwing Telegram guess falls back to the device`() = runTest {
        val p = prefetcher(iso = { error("offline") })
        p.start { "GB" }
        runCurrent()
        assertEquals(Source.Device, p.state.value.source)
        assertEquals(gb, p.state.value.country)
    }

    @Test
    fun `a list with no match keeps the offline guess`() = runTest {
        val p = prefetcher(countries = { listOf(gb) }, iso = { "" })
        p.start { "IN" }
        runCurrent()
        assertEquals("IN", p.state.value.country?.iso)
        assertTrue(p.state.value.ready)
    }

    @Test
    fun `the offline guess is named, not coded`() = runTest {
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.ENGLISH)
        try {
            assertEquals("India", offlineCountry("in")?.name)
            assertNull(offlineCountry("xx"))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }
}
