package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The rounds over a line that will not come up, against a client that only counts (GitHub #71). */
class LineRoundTest {

    private class FakeClient : LineClient {
        var auth: AuthState = AuthState.Ready
        var link = TelegramLink.Connecting
        var network = NetworkFacts(known = true, kind = NetworkKind.WiFi)
        var foreground = true
        var proxy = false
        var current = true
        var fresh = 0
        var reopened = 0
        var asked = 0
        override var evidence = LineEvidence()

        override fun facts() = LineFacts(auth, link, network, foreground, proxy)
        override fun isCurrent() = current
        override suspend fun stillSignedIn(): Boolean {
            asked++
            return true
        }
        override suspend fun reopen() {
            reopened++
        }

        override fun startFresh() {
            fresh++
        }
    }

    private val answers = LineEvidence(internet = true, telegram = true)

    private suspend fun round(client: FakeClient, probe: LineEvidence = answers, flowing: Boolean = false) =
        LineRound.run(client, probe = { probe }, flowing = { flowing })

    @Test
    fun `one new client, then the connections reopened every 20 s until the line is up`() = runTest {
        val client = FakeClient()
        val stuck = MutableStateFlow(true)
        val watch = launch { AuthStall.repeatWhile(stuck, 20_000L) { round(client) } }
        advanceTimeBy(65_000)
        runCurrent()
        assertEquals(1, client.fresh)
        assertEquals(3, client.reopened)
        // Connected, while the banner's flag still holds through its hysteresis.
        client.link = TelegramLink.Updating
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(3, client.reopened)
        watch.cancel()
    }

    @Test
    fun `nothing is nudged offline, in the background, at a login step, through a proxy or while bytes arrive`() = runTest {
        val cases = listOf<Pair<String, FakeClient.() -> Unit>>(
            "offline" to { network = NetworkFacts(known = true, hasNetwork = false, internet = false) },
            "waiting for network" to { link = TelegramLink.WaitingForNetwork },
            "background" to { foreground = false },
            "phone step" to { auth = AuthState.Phone() },
            "password step" to { auth = AuthState.Password("") },
            "proxy" to { proxy = true },
            "connected" to { link = TelegramLink.Ready },
            "another client" to { current = false },
        )
        for ((name, set) in cases) {
            val client = FakeClient().apply { evidence = answers.copy(freshClientTried = true) }.apply(set)
            round(client)
            assertEquals(name, 0, client.reopened)
            assertEquals(name, 0, client.fresh)
        }
        val playing = FakeClient().apply { evidence = answers.copy(freshClientTried = true) }
        round(playing, flowing = true)
        assertEquals(0, playing.reopened)
    }

    @Test
    fun `the session is still asked about through a proxy or with no network, only not in the background`() = runTest {
        for (set in listOf<FakeClient.() -> Unit>(
            { proxy = true },
            { link = TelegramLink.ConnectingToProxy },
            { link = TelegramLink.WaitingForNetwork },
        )) {
            val client = FakeClient().apply(set)
            round(client)
            assertEquals(1, client.asked)
            assertEquals(0, client.reopened + client.fresh)
        }
        val away = FakeClient().apply { foreground = false }
        round(away)
        assertEquals(0, away.asked)
    }

    @Test
    fun `a line that came up or went to the background while it was checked is left alone`() = runTest {
        for (change in listOf<FakeClient.() -> Unit>({ link = TelegramLink.Ready }, { foreground = false }, { current = false })) {
            val client = FakeClient().apply { evidence = answers.copy(freshClientTried = true) }
            LineRound.run(client, probe = {
                client.change()
                answers
            }, flowing = { false })
            assertEquals(0, client.reopened)
        }
    }
}
