package com.tmplayer.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.UnknownHostException
import java.nio.file.Files
import javax.net.ssl.SSLException

/**
 * TMPlayer's route to TMDB (2026-12-07) over a fake network: a call TMDB's hosts give no answer to
 * (DNS, a reset handshake) goes through the route and the host stays there until the network
 * changes; an answer from TMDB (404, a refused key) never moves it; the route's 429 or 503 is
 * Unavailable with no second ask; an answer that is not the route's own is never taken for TMDB's;
 * and what is sent carries no key.
 */
class TmdbRouteTest {

    private var clock = 1_800_000_000_000L
    private val dir: File = Files.createTempDirectory("tm-route").toFile()
    private val requests = java.util.Collections.synchronizedList(mutableListOf<HttpRequest>())

    /** What the fake network does with a request: answer it or throw. */
    private var network: (HttpRequest) -> HttpResponse = { HttpResponse(404, body = "{}".toByteArray()) }

    private val http = HttpTransport { request ->
        requests += request
        network(request)
    }

    private fun metadata(key: String = "build-key", sleep: suspend (Long) -> Unit = { clock += it }): OnlineMetadata {
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        return OnlineMetadata(
            buildKey = key,
            store = store,
            cache = MetadataCache(File(dir, "cache"), now = { clock }),
            appVersion = "test",
            http = http,
            now = { clock },
            elapsed = { clock },
            sleep = sleep,
            language = { "en" },
        )
    }

    private fun query(name: String) = MetaQuery.of(name, null) ?: error("no query for $name")

    private val search = """{"results":[{"id":10378,"title":"Big Buck Bunny","original_title":"Big Buck Bunny",
        "release_date":"2008-04-10","overview":"A giant rabbit has had enough.","poster_path":"/bbbposter1.jpg"}]}"""
    private val details = """{"id":10378,"title":"Big Buck Bunny","original_title":"Big Buck Bunny","release_date":"2008-04-10",
        "overview":"A giant rabbit has had enough.","poster_path":"/bbbposter1.jpg","images":{"posters":[]}}"""

    private val marked = mapOf(TmdbRoute.ROUTE_HEADER to "1", "content-type" to "application/json")

    /** TMDB's answers, from TMDB itself or through the route. */
    private fun tmdb(request: HttpRequest, headers: Map<String, String> = emptyMap()): HttpResponse = when {
        "search/movie" in request.url -> HttpResponse(200, headers, search.toByteArray())
        "movie/10378" in request.url -> HttpResponse(200, headers, details.toByteArray())
        "/img/" in request.url || "/t/p/" in request.url -> HttpResponse(200, headers + ("content-type" to "image/jpeg"), byteArrayOf(1, 2, 3))
        else -> HttpResponse(404, headers, """{"success":false,"status_code":34}""".toByteArray())
    }

    private fun route(request: HttpRequest) = tmdb(request, marked)

    private fun toRoute() = requests.filter { hostOf(it.url) == TmdbApi.ROUTE_HOST }
    private fun toTmdb() = requests.filter { hostOf(it.url) == TmdbApi.API_HOST || hostOf(it.url) == TmdbApi.IMAGE_HOST }

    @Test
    fun aBlockedNameGoesThroughTheRouteWithNoKeyAndStaysThere() = runBlocking {
        network = { r ->
            when (hostOf(r.url)) {
                TmdbApi.API_HOST, TmdbApi.IMAGE_HOST -> throw UnknownHostException("api.themoviedb.org")
                else -> route(r)
            }
        }
        val online = metadata()
        val found = online.lookup(query("Big.Buck.Bunny.2008.mkv"))
        assertTrue("found through the route: $found", found is MetaResult.Found)
        assertEquals("TMDB was asked once, then the route took over", 1, toTmdb().size)
        val sent = toRoute()
        assertTrue(sent.isNotEmpty())
        sent.forEach { r ->
            assertTrue(r.url, r.url.startsWith("https://web.tmplayer.org/tmdb/raw/3/"))
            assertFalse("no key in ${r.url}", "api_key" in r.url || "build-key" in r.url)
            assertNull(r.headers["Authorization"])
            assertEquals(setOf("Accept", "User-Agent"), r.headers.keys)
        }
        assertTrue(sent.first().url.startsWith("https://web.tmplayer.org/tmdb/raw/3/search/movie?query=Big+Buck+Bunny"))
        assertTrue(online.health.routes(TmdbApi.API_HOST))

        // The picture: its own host failed too, so it comes through the route and is kept under TMDB's address.
        val poster = "https://image.tmdb.org/t/p/w342/bbbposter1.jpg"
        network = { r ->
            when (hostOf(r.url)) {
                TmdbApi.IMAGE_HOST -> throw SSLException("Connection reset")
                TmdbApi.API_HOST -> throw UnknownHostException("api.themoviedb.org")
                else -> route(r)
            }
        }
        assertNotNull(online.image(poster))
        assertEquals("https://web.tmplayer.org/tmdb/img/w342/bbbposter1.jpg", requests.last().url)
        assertTrue(online.hasImage(poster))
        val before = toTmdb().size
        assertNotNull(online.image("https://image.tmdb.org/t/p/w780/bbbbackdrop.jpg"))
        assertEquals("the picture host stays on the route on this network", before, toTmdb().size)
    }

    @Test
    fun anAnswerFromTmdbNeverMovesToTheRoute() = runBlocking {
        // A 404 everywhere: "no such title", an answer.
        network = { HttpResponse(404, body = """{"success":false,"status_code":34}""".toByteArray()) }
        val online = metadata()
        online.lookup(query("Big.Buck.Bunny.2008.mkv"))
        assertNull(online.image("https://image.tmdb.org/t/p/w342/bbbposter1.jpg"))
        assertTrue(toRoute().isEmpty())
        // TMDB refusing the key: TMDB's say, not the network's.
        network = { HttpResponse(401, body = """{"success":false,"status_code":7,"status_message":"Invalid API key"}""".toByteArray()) }
        val other = metadata(key = "other-key")
        other.lookup(query("Sintel.2010.mkv"))
        assertTrue(toRoute().isEmpty())
        // A carrier's page in the way is an answer too: the network let something through.
        network = { HttpResponse(403, mapOf("content-type" to "text/html"), "<html>blocked</html>".toByteArray()) }
        metadata(key = "third-key").lookup(query("Tears.of.Steel.2012.mkv"))
        assertTrue(toRoute().isEmpty())
        assertFalse(other.health.routes(TmdbApi.API_HOST))
    }

    @Test
    fun aDroppedReadIsNotABlock() = runBlocking {
        network = { r ->
            if (hostOf(r.url) == TmdbApi.API_HOST) throw java.net.SocketTimeoutException("Read timed out") else route(r)
        }
        val online = metadata()
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertTrue(toRoute().isEmpty())
    }

    @Test
    fun theRoutesThrottleIsUnavailableWithNoSecondAsk() = runBlocking {
        network = { r ->
            when (hostOf(r.url)) {
                TmdbApi.API_HOST, TmdbApi.IMAGE_HOST -> throw UnknownHostException("blocked")
                else -> HttpResponse(429, marked + ("retry-after" to "30"), """{"error":"too many requests"}""".toByteArray())
            }
        }
        val online = metadata()
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertEquals("one ask of the route, no retry", 1, toRoute().size)
        assertEquals(MetaResult.Unavailable, online.lookup(query("Sintel.2010.mkv")))
        // Pictures have a pause of their own: one ask of theirs, then left alone as well.
        assertNull(online.image("https://image.tmdb.org/t/p/w342/bbbposter1.jpg"))
        assertNull(online.image("https://image.tmdb.org/t/p/w342/bbbposter2.jpg"))
        assertEquals("left alone while it asked to be", 2, toRoute().size)
        assertEquals(0L, online.cacheBytes())
        assertFalse("an answer never opens the route's breaker", online.health.skips(TmdbApi.ROUTE_HOST))
        // Its time up, the route is asked again.
        clock += 31_000
        network = { r -> if (hostOf(r.url) == TmdbApi.ROUTE_HOST) route(r) else throw UnknownHostException("blocked") }
        assertTrue(online.lookup(query("Sintel.2010.mkv")) !is MetaResult.Off)
        assertTrue(toRoute().size > 2)
    }

    @Test
    fun theRoutesOutageIsUnavailableWithNoSecondAsk() = runBlocking {
        network = { r ->
            when (hostOf(r.url)) {
                TmdbApi.API_HOST -> throw UnknownHostException("blocked")
                else -> HttpResponse(503, marked + ("retry-after" to "30"), """{"error":"unavailable"}""".toByteArray())
            }
        }
        val online = metadata()
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertEquals(1, toRoute().size)
        assertEquals(0L, online.cacheBytes())
    }

    @Test
    fun anAnswerThatIsNotTheRoutesOwnIsNeverTakenForTmdbs() = runBlocking {
        // An older deploy without the route, or a page in the way: a 404 not marked as the route's.
        network = { r ->
            when (hostOf(r.url)) {
                TmdbApi.API_HOST -> throw UnknownHostException("blocked")
                else -> HttpResponse(404, mapOf("content-type" to "text/plain"), "Not found".toByteArray())
            }
        }
        val online = metadata()
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertEquals("nothing kept: not a \"no match\"", 0L, online.cacheBytes())
        assertEquals(1, toRoute().size)
        assertEquals(MetaResult.Unavailable, online.lookup(query("Sintel.2010.mkv")))
        assertEquals("left alone a while", 1, toRoute().size)
    }

    @Test
    fun aNetworkChangeAsksTmdbDirectlyFirst() = runBlocking {
        network = { r ->
            when (hostOf(r.url)) {
                TmdbApi.API_HOST, TmdbApi.IMAGE_HOST -> throw UnknownHostException("blocked")
                else -> route(r)
            }
        }
        val online = metadata()
        assertTrue(online.lookup(query("Big.Buck.Bunny.2008.mkv")) is MetaResult.Found)
        assertTrue(online.health.routes(TmdbApi.API_HOST))
        // Off the hotspot: TMDB answers again.
        network = { r -> if (hostOf(r.url) == TmdbApi.ROUTE_HOST) error("the route is not asked") else tmdb(r) }
        online.networkChanged()
        assertFalse(online.health.routes(TmdbApi.API_HOST))
        val routed = toRoute().size
        assertTrue(online.lookup(query("Sintel.2010.mkv")) !is MetaResult.Unavailable)
        assertEquals(routed, toRoute().size)
        assertEquals(TmdbApi.API_HOST, hostOf(requests.last().url))
    }

    private fun blocked(request: HttpRequest): HttpResponse =
        if (hostOf(request.url) == TmdbApi.ROUTE_HOST) route(request) else throw UnknownHostException("blocked")

    @Test
    fun aBlockedTmdbIsTriedDirectlyOnlyNowAndThen() = runBlocking {
        network = ::blocked
        val online = metadata()
        // An hour of new titles, one a minute.
        repeat(60) { i ->
            assertTrue(online.lookup(query("Clip.Number.$i.2008.mkv")) !is MetaResult.Off)
            clock += 60_000
        }
        assertTrue("a few direct tries in an hour, not one per title: ${toTmdb().size}", toTmdb().size in 2..5)
        assertTrue(online.health.routes(TmdbApi.API_HOST))
    }

    @Test
    fun aTmdbThatAnswersAgainLeavesTheRoute() = runBlocking {
        network = ::blocked
        val online = metadata()
        online.lookup(query("Big.Buck.Bunny.2008.mkv"))
        assertTrue(online.health.routes(TmdbApi.API_HOST))
        network = { r -> tmdb(r, if (hostOf(r.url) == TmdbApi.ROUTE_HOST) marked else emptyMap()) }
        clock += 6 * 60_000
        online.lookup(query("Sintel.2010.mkv"))
        assertFalse(online.health.routes(TmdbApi.API_HOST))
        assertEquals(TmdbApi.API_HOST, hostOf(requests.last().url))
    }

    @Test
    fun aPauseForAnswersLeavesPicturesAlone() = runBlocking {
        network = { r ->
            if (hostOf(r.url) == TmdbApi.ROUTE_HOST && "/raw/" in r.url) {
                HttpResponse(429, marked + ("retry-after" to "30"), "{}".toByteArray())
            } else {
                blocked(r)
            }
        }
        val online = metadata()
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertNotNull(online.image("https://image.tmdb.org/t/p/w342/bbbposter1.jpg"))
    }

    @Test
    fun aTitleCutOffHalfWayDoesNotAskAgainForWhatItHas() = runBlocking {
        var busy = true
        network = { r ->
            when {
                hostOf(r.url) != TmdbApi.ROUTE_HOST -> throw UnknownHostException("blocked")
                "search/movie" in r.url -> HttpResponse(200, marked, """{"results":[]}""".toByteArray())
                busy -> HttpResponse(429, marked + ("retry-after" to "5"), "{}".toByteArray())
                else -> HttpResponse(200, marked, """{"results":[]}""".toByteArray())
            }
        }
        val online = metadata()
        // No year and no episode: asked as a film, then as a show.
        val name = query("Harbour Notes.mkv")
        assertEquals(MetaResult.Unavailable, online.lookup(name))
        val films = toRoute().count { "search/movie" in it.url }
        assertTrue("cut off at the show", toRoute().any { "search/tv" in it.url })
        busy = false
        clock += 6_000
        online.lookup(name)
        assertEquals("the film search was not asked again", films, toRoute().count { "search/movie" in it.url })
    }

    @Test
    fun callsAfterAPauseAreSpacedOut() = runBlocking {
        network = { r ->
            if (hostOf(r.url) == TmdbApi.ROUTE_HOST) HttpResponse(429, marked + ("retry-after" to "5"), "{}".toByteArray()) else blocked(r)
        }
        val online = metadata()
        online.image("https://image.tmdb.org/t/p/w342/bbbposter0.jpg")
        network = ::blocked
        clock += 6_000
        val start = clock
        repeat(9) { assertNotNull(online.image("https://image.tmdb.org/t/p/w342/bbbposter${it + 1}.jpg")) }
        assertTrue("9 pictures over ${clock - start} ms", clock - start >= 2_000)
    }

    @Test
    fun aDirect429HoldsTheCallsAlreadyInLine() = runBlocking {
        // The refusal takes a moment, less than the limiter's gap, which really passes: the other
        // calls are standing in line by the time the first one is refused.
        network = {
            Thread.sleep(30)
            HttpResponse(429, mapOf("retry-after" to "30"), "{}".toByteArray())
        }
        val online = metadata(sleep = { delay(60) })
        (0 until 20).map { i -> async(Dispatchers.Default) { online.lookup(query("Clip.Number.$i.2008.mkv")) } }.awaitAll()
        assertTrue("20 titles at once, one refused call or a few: ${toTmdb().size}", toTmdb().size <= 3)
    }

    /** A sleep that never ends for the route's gap, so whatever is paced stands in line for good. */
    private suspend fun stuckWhenPaced(ms: Long) {
        if (ms > 100) kotlinx.coroutines.awaitCancellation()
        clock += ms
    }

    @Test
    fun aPacedPictureQueueLeavesOtherSourcesPermits() = runBlocking {
        network = { r ->
            if (hostOf(r.url) == TmdbApi.ROUTE_HOST) HttpResponse(429, marked + ("retry-after" to "5"), "{}".toByteArray()) else blocked(r)
        }
        val online = metadata(sleep = ::stuckWhenPaced)
        online.image("https://image.tmdb.org/t/p/w342/bbbposter0.jpg")
        network = { r ->
            if (hostOf(r.url) == "static.tvmaze.com") HttpResponse(200, mapOf("content-type" to "image/jpeg"), byteArrayOf(1)) else blocked(r)
        }
        clock += 6_000
        val tiles = (1..10).map { launch(Dispatchers.Default) { online.image("https://image.tmdb.org/t/p/w342/bbbposter$it.jpg") } }
        delay(300)
        assertNotNull(withTimeoutOrNull(3_000) { online.image("https://static.tvmaze.com/uploads/images/1.jpg") })
        tiles.forEach { it.cancel() }
    }

    @Test
    fun whatTheViewerOpensIsNotPacedBehindTheTiles() = runBlocking {
        network = { r ->
            if (hostOf(r.url) == TmdbApi.ROUTE_HOST) HttpResponse(429, marked + ("retry-after" to "5"), "{}".toByteArray()) else blocked(r)
        }
        val online = metadata(sleep = ::stuckWhenPaced)
        online.lookup(query("Big.Buck.Bunny.2008.mkv"))
        // While the pause runs, a search is held like anything else.
        var asked = toRoute().size
        assertEquals(PosterChoices.Unavailable, online.candidates(query("Sintel.2010.mkv")))
        assertEquals(asked, toRoute().size)
        network = ::blocked
        clock += 6_000
        // A tile books the slot and stands in line for the next.
        val tile = launch(Dispatchers.Default) { online.lookup(query("Harbour.Notes.2008.mkv")) }
        delay(300)
        asked = toRoute().size
        assertNotNull(withTimeoutOrNull(3_000) { online.candidates(query("Sintel.2010.mkv")) })
        assertTrue(toRoute().size > asked)
        tile.cancel()
    }

    @Test
    fun routeAddresses() {
        val key = "abcdef0123456789"
        assertEquals(
            "https://web.tmplayer.org/tmdb/raw/3/search/movie?query=Big+Buck+Bunny&include_adult=false&language=en-US&year=2008",
            TmdbApi.routeUrl("https://api.themoviedb.org/3/search/movie?query=Big+Buck+Bunny&include_adult=false&language=en-US&year=2008&api_key=$key"),
        )
        assertEquals(
            "https://web.tmplayer.org/tmdb/raw/3/movie/2/watch/providers",
            TmdbApi.routeUrl("https://api.themoviedb.org/3/movie/2/watch/providers?&api_key=$key"),
        )
        assertEquals("https://elsewhere.test/tmdb/img/w500/logoabcdefgh.png", TmdbApi.routeUrl("https://image.tmdb.org/t/p/w500/logoabcdefgh.png", "https://elsewhere.test/tmdb"))
        assertNull("a size the route lacks", TmdbApi.routeUrl("https://image.tmdb.org/t/p/original/abcdefgh12.jpg"))
        assertNull("an SVG", TmdbApi.routeUrl("https://image.tmdb.org/t/p/w500/abcdefgh12.svg"))
        assertNull("the warm-up's", TmdbApi.routeUrl("https://image.tmdb.org/t/p/w92/"))
        assertNull(TmdbApi.routeUrl("https://api.themoviedb.org/3/"))
        assertNull(TmdbApi.routeUrl("https://api.themoviedb.org/3/movie/%2e%2e/account?api_key=$key"))
        assertNull(TmdbApi.routeUrl("https://api.tvmaze.com/shows/1"))
        assertNull(TmdbApi.routeUrl("https://api.themoviedb.org.evil.test/3/movie/2"))
    }
}
