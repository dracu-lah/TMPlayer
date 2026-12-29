package com.tmplayer.online

import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files

/**
 * The per-host health of the metadata sources (2026-12-07, posters blank on a network that blocks
 * TMDB): how failures are sorted, the breaker and its doubling skips, what resets it, the shorter
 * connect timeouts, and the once-a-minute log line that never carries a key, a title or a path.
 * All on a fake clock and a fake network.
 */
class SourceHealthTest {

    private var clock = 1_000_000L
    private val lines = mutableListOf<String>()
    private val before = Logger.sink

    init {
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) {
                lines += "I/$tag: $message"
            }

            override fun w(tag: String, message: String, error: Throwable?) {
                lines += "W/$tag: $message"
            }
        }
    }

    @After
    fun restore() {
        Logger.sink = before
    }

    private val dns = NetworkFailure.Kind.Dns

    // ---- sorting ----------------------------------------------------------------------------

    @Test
    fun theirOwnExceptionsAreSortedByWhereTheyFailed() {
        fun sorted(e: Throwable) = NetworkFailure.sort(e)
        assertEquals(NetworkFailure.Kind.Dns to true, sorted(java.net.UnknownHostException("api.themoviedb.org")))
        assertEquals(NetworkFailure.Kind.Refused to true, sorted(java.net.ConnectException("Connection refused")))
        assertEquals(NetworkFailure.Kind.Refused to true, sorted(java.net.NoRouteToHostException("No route")))
        assertEquals(NetworkFailure.Kind.ConnectTimeout to true, sorted(java.net.SocketTimeoutException("connect timed out")))
        assertEquals(NetworkFailure.Kind.ConnectTimeout to true, sorted(java.net.SocketTimeoutException("failed to connect to image.tmdb.org/1.2.3.4 (port 443) after 6000ms")))
        assertEquals(NetworkFailure.Kind.ReadTimeout to false, sorted(java.net.SocketTimeoutException("Read timed out")))
        assertEquals(NetworkFailure.Kind.Reset to true, sorted(javax.net.ssl.SSLException("Connection reset")))
        assertEquals(NetworkFailure.Kind.Tls to true, sorted(javax.net.ssl.SSLHandshakeException("PKIX path building failed")))
        assertEquals(NetworkFailure.Kind.Reset to true, sorted(java.net.SocketException("Connection reset")))
        assertEquals(NetworkFailure.Kind.Other to false, sorted(java.io.IOException("connection reset")))
        assertEquals(NetworkFailure.Kind.Other to false, sorted(java.io.EOFException()))
        assertEquals(NetworkFailure.Kind.Dns to true, sorted(java.io.IOException("wrapped", java.net.UnknownHostException("x"))))
        assertEquals(NetworkFailure.Kind.Reset to false, sorted(NetworkFailure(NetworkFailure.Kind.Reset, false, "SocketException")))
    }

    // ---- the breaker ------------------------------------------------------------------------

    @Test
    fun threeConnectFailuresInARowSkipTheHostThirtySecondsDoublingToFiveMinutes() {
        val health = SourceHealth { clock }
        val host = "image.tmdb.org"
        assertFalse(health.failed(host, dns, true))
        assertFalse(health.failed(host, NetworkFailure.Kind.Reset, true))
        assertFalse(health.skips(host))
        assertTrue("the third opens it", health.failed(host, NetworkFailure.Kind.ConnectTimeout, true))
        assertTrue(health.skips(host))
        assertFalse("another host is not touched", health.skips("api.themoviedb.org"))
        // Requests in flight when it opened fail too: they do not double the skip.
        assertFalse(health.failed(host, dns, true))
        clock += 29_999
        assertTrue(health.skips(host))
        clock += 1
        assertFalse("30 s only", health.skips(host))
        // Each failure after a skip doubles the next: 60 s, 120 s, 240 s, then 300 s, and 300 s it stays.
        for (skip in listOf(60_000L, 120_000L, 240_000L, 300_000L, 300_000L)) {
            assertTrue(health.failed(host, dns, true))
            clock += skip - 1
            assertTrue("open for ${skip / 1000} s", health.skips(host))
            clock += 1
            assertFalse("not past ${skip / 1000} s", health.skips(host))
        }
        assertEquals("dns", health.last(host)?.word)
    }

    @Test
    fun anyAnswerClosesTheBreakerAndSaysSoOnce() {
        val health = SourceHealth { clock }
        var recovered = 0
        health.onRecovered = { recovered++ }
        val host = "api.themoviedb.org"
        assertFalse("an answer with nothing open is not a recovery", health.answered(host, 200))
        repeat(3) { health.failed(host, dns, true) }
        assertTrue(health.skips(host))
        clock += 30_000
        // A 403 is an answer too: the network let the host through.
        assertTrue(health.answered(host, 403))
        assertFalse(health.skips(host))
        assertEquals(1, recovered)
        assertEquals(SourceHealth.Outcome("http", 403, clock), health.last(host))
        assertTrue(lines.any { it == "I/TMPlayer: Metadata TMDB api.themoviedb.org reachable again" })
        // Closed afresh: three failures again before a skip, and the first skip is 30 s again.
        repeat(2) { health.failed(host, dns, true) }
        assertFalse(health.skips(host))
        health.failed(host, dns, true)
        clock += 30_000
        assertFalse(health.skips(host))
        assertTrue(health.answered(host, 200))
        assertEquals(2, recovered)
    }

    @Test
    fun slowAnswersOfflineAndSkipsNeverOpenIt() {
        val health = SourceHealth { clock }
        val host = "api.themoviedb.org"
        repeat(10) {
            health.failed(host, NetworkFailure.Kind.ReadTimeout, false)
            health.failed(host, NetworkFailure.Kind.Reset, false)
            health.failed(host, NetworkFailure.Kind.Offline, true)
            health.failed(host, NetworkFailure.Kind.Skipped, true)
            health.failed(host, NetworkFailure.Kind.Other, false)
        }
        assertFalse(health.skips(host))
        // Failures with an answer between them are not in a row.
        repeat(10) {
            health.failed(host, dns, true)
            health.failed(host, dns, true)
            health.answered(host, 200)
        }
        assertFalse(health.skips(host))
    }

    @Test
    fun aNetworkChangeGivesEveryHostAFreshChance() {
        val health = SourceHealth { clock }
        for (host in listOf("api.themoviedb.org", "image.tmdb.org")) repeat(3) { health.failed(host, dns, true) }
        assertTrue(health.skips("api.themoviedb.org") && health.skips("image.tmdb.org"))
        health.networkChanged()
        assertFalse(health.skips("api.themoviedb.org"))
        assertFalse(health.skips("image.tmdb.org"))
        assertEquals("the outcome is kept", "dns", health.last("image.tmdb.org")?.word)
        // And the skip starts again at 30 s, not where it had doubled to.
        repeat(3) { health.failed("image.tmdb.org", dns, true) }
        clock += 30_000
        assertFalse(health.skips("image.tmdb.org"))
    }

    @Test
    fun theHostTableIsBounded() {
        val health = SourceHealth { clock }
        repeat(SourceHealth.MAX_HOSTS * 5) { health.failed("h$it.example", dns, true) }
        assertNull(health.last("h0.example"))
        assertEquals("dns", health.last("h${SourceHealth.MAX_HOSTS * 5 - 1}.example")?.word)
    }

    // ---- the transport ----------------------------------------------------------------------

    private class Network(var fail: Throwable? = null) : HttpTransport {
        val sent = mutableListOf<HttpRequest>()
        var answer: (HttpRequest) -> HttpResponse = { HttpResponse(200, body = "{}".toByteArray()) }

        override suspend fun send(request: HttpRequest): HttpResponse {
            sent += request
            fail?.let { throw it }
            return answer(request)
        }
    }

    private fun request(url: String) = HttpRequest("GET", url)

    @Test
    fun anOpenHostIsNotAskedUntilItsSkipEnds() = runBlocking {
        val network = Network(java.net.UnknownHostException("api.themoviedb.org"))
        val watched = WatchedTransport(network, SourceHealth { clock })
        val url = "https://api.themoviedb.org/3/search/movie?query=Big+Buck+Bunny&api_key=SECRET"
        repeat(3) { runCatching { watched.send(request(url)) } }
        assertEquals(3, network.sent.size)
        val skipped = runCatching { watched.send(request(url)) }.exceptionOrNull()
        assertTrue("skipped at once: $skipped", skipped is NetworkFailure && skipped.kind == NetworkFailure.Kind.Skipped)
        assertEquals("not sent", 3, network.sent.size)
        // Pictures are another host, and still asked.
        network.fail = null
        watched.send(request("https://image.tmdb.org/t/p/w342/a.jpg"))
        assertEquals(4, network.sent.size)
        clock += SourceHealth.FIRST_SKIP_MS
        watched.send(request(url))
        assertEquals("asked again after the skip", 5, network.sent.size)
    }

    @Test
    fun metadataGetsShorterConnectTimeoutsUnlessARequestSetsItsOwn() = runBlocking {
        val network = Network()
        val watched = WatchedTransport(network, SourceHealth { clock })
        watched.send(request("https://api.themoviedb.org/3/movie/1"))
        watched.send(request("https://image.tmdb.org/t/p/w342/a.jpg"))
        watched.send(request("https://s4.anilist.co/cover.jpg"))
        watched.send(HttpRequest("GET", "https://api.tvmaze.com/shows/1", connectTimeoutMs = 2_000))
        assertEquals(listOf(8_000, 6_000, 6_000, 2_000), network.sent.map { it.connectTimeoutMs })
    }

    @Test
    fun oneLinePerHostPerMinuteWithTheKindButNoPathKeyOrTitle() = runBlocking {
        val network = Network(java.net.UnknownHostException("api.themoviedb.org"))
        val watched = WatchedTransport(network, SourceHealth { clock })
        val secret = "https://api.themoviedb.org/3/search/movie?query=Big+Buck+Bunny&api_key=SECRET"
        repeat(2) { runCatching { watched.send(request(secret)) } }
        network.fail = java.net.SocketTimeoutException("connect timed out")
        runCatching { watched.send(request("https://image.tmdb.org/t/p/w342/Big.Buck.Bunny.2008.mkv.jpg")) }
        assertEquals(
            listOf(
                "W/TMPlayer: Metadata TMDB api.themoviedb.org failed: dns (UnknownHostException)",
                "W/TMPlayer: Metadata TMDB image.tmdb.org failed: connect-timeout (SocketTimeoutException)",
            ),
            lines,
        )
        // A minute on, the next line says how many were left out.
        clock += 60_000
        network.fail = null
        network.answer = { HttpResponse(403, mapOf("Content-Type" to "text/html"), "<html>blocked</html>".toByteArray()) }
        watched.send(request(secret))
        assertEquals("W/TMPlayer: Metadata TMDB api.themoviedb.org failed: HTTP 403, 1 more since the last line", lines.last())
        for (line in lines) {
            for (word in listOf("SECRET", "Bunny", "query", "/3/", "w342", ".mkv", "http")) {
                assertFalse("$word in: $line", word in line.replace("HTTP", ""))
            }
        }
    }

    @Test
    fun aPageInPlaceOfAnAnswerIsLoggedButA404OrAWarmUpIsNot() = runBlocking {
        val network = Network()
        val watched = WatchedTransport(network, SourceHealth { clock })
        network.answer = { HttpResponse(404, body = "{}".toByteArray()) }
        watched.send(request("https://api.tvmaze.com/singlesearch/shows?q=x"))
        network.answer = { HttpResponse(401) }
        watched.send(HttpRequest("HEAD", "https://api.themoviedb.org/3/"))
        assertTrue(lines.toString(), lines.isEmpty())
        network.answer = { HttpResponse(200, mapOf("Content-Type" to "text/html; charset=utf-8"), "<html>Sign in to the Wi-Fi</html>".toByteArray()) }
        watched.send(request("https://static.tvmaze.com/a.jpg"))
        assertEquals(listOf("W/TMPlayer: Metadata TVmaze static.tvmaze.com failed: HTTP 200, a web page"), lines)
    }

    // ---- with the metadata ------------------------------------------------------------------

    private val dir: File = Files.createTempDirectory("tm-health").toFile()

    private fun metadata(network: HttpTransport): OnlineMetadata {
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        return OnlineMetadata(
            "build-key", store, MetadataCache(File(dir, "cache"), now = { clock }), "t", network,
            now = { clock }, elapsed = { clock }, sleep = { clock += it }, language = { "en" },
        )
    }

    @Test
    fun aBlockedTmdbIsUnknownNotKeptAndSkippedAfterThreeTries() = runBlocking {
        val network = Network(java.net.UnknownHostException("api.themoviedb.org"))
        val online = metadata(network)
        assertEquals(MetaResult.Unavailable, online.lookup(MetaQuery.of("Big.Buck.Bunny.2008.mkv", null)!!))
        assertEquals(MetaResult.Unavailable, online.lookup(MetaQuery.of("Sintel.2010.mkv", null)!!))
        val asked = network.sent.size
        // TMDB itself once; then TMPlayer's route (TmdbRoute), blocked here too, until its breaker opens.
        assertEquals(1, network.sent.count { "api.themoviedb.org" in it.url })
        assertTrue(online.health.routes("api.themoviedb.org"))
        assertTrue("at least the three that opened it: $asked", asked >= SourceHealth.TRIP_AFTER)
        assertTrue(online.health.skips(TmdbApi.ROUTE_HOST))
        assertEquals(MetaResult.Unavailable, online.lookup(MetaQuery.of("Elephants.Dream.2006.mkv", null)!!))
        assertEquals("skipped, not asked", asked, network.sent.size)
        assertEquals(0L, online.cacheBytes())
        assertEquals(TmdbState.AppKey, online.tmdbState())
        // Pictures: a blocked picture host, then (on another network) a portal's page in place of a picture; neither is kept.
        assertNull(online.image("https://image.tmdb.org/t/p/w342/abcdefgh12.jpg"))
        online.networkChanged()
        network.fail = null
        network.answer = { HttpResponse(200, mapOf("Content-Type" to "text/html"), "<html>portal</html>".toByteArray()) }
        assertNull(online.image("https://image.tmdb.org/t/p/w342/abcdefgh12.jpg"))
        assertEquals("image.tmdb.org", hostOf(network.sent.last().url))
        assertEquals(0L, online.imageBytes())
    }

    // ---- the JVM transport ------------------------------------------------------------------

    @Test
    fun theJvmTransportSaysTheConnectionWasRefusedWhileConnecting() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val failure = runCatching { UrlConnectionTransport.send(HttpRequest("GET", "http://127.0.0.1:$port/", connectTimeoutMs = 2_000)) }.exceptionOrNull()
        assertTrue("$failure", failure is NetworkFailure && failure.connecting)
        // 127.0.0.1 is a loopback address: what a DNS block answers, so it is said as one.
        assertEquals(NetworkFailure.Kind.BogusAddress, (failure as NetworkFailure).kind)
        assertEquals("ConnectException", failure.message)
        assertTrue(failure.cause is java.net.ConnectException)
        assertEquals("the log names what it wraps", "ConnectException: " + failure.cause?.message, ProviderLog.describe(failure))
    }

    @Test
    fun theJvmTransportSaysANameThatDoesNotResolveIsDns() = runBlocking {
        val failure = runCatching { UrlConnectionTransport.send(HttpRequest("GET", "https://no-such-host.invalid/", connectTimeoutMs = 2_000)) }.exceptionOrNull()
        assertTrue("$failure", failure is NetworkFailure && failure.connecting && failure.kind == NetworkFailure.Kind.Dns)
    }
}
