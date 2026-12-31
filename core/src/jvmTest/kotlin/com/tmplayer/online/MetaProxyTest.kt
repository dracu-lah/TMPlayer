package com.tmplayer.online

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * TVmaze and AniList through TMPlayer's cache (T5, 2026-12-12) over a fake network: a marked 200 or
 * 404 is the answer; a 429, a 503, a timeout, a garbled or unmarked answer goes to the API directly
 * and that service skips the cache for ten minutes (a network change ends that); a 400 or the
 * server's own busy 503 goes direct for that call only; Jikan is never carried; and the call carries
 * nothing but the path, the body and three headers.
 */
class MetaProxyTest {

    private var clock = 1_800_000_000_000L
    private val requests = mutableListOf<HttpRequest>()
    private val marked = mapOf(TmdbRoute.ROUTE_HEADER to "1")
    private val directAnswer = HttpResponse(200, body = """{"direct":true}""".encodeToByteArray())

    /** What the cache answers; the APIs themselves always answer [directAnswer]. */
    private var cache: (HttpRequest) -> HttpResponse = { HttpResponse(200, marked, """{"id":1}""".encodeToByteArray()) }

    private val http = HttpTransport { request ->
        requests += request
        if (request.url.startsWith(MetaProxy.BASE)) cache(request) else directAnswer
    }

    private val proxy = MetaProxy(http, MetaProxy.BASE, { clock })

    private val search = HttpRequest(
        "GET",
        "${TvMazeApi.BASE}/singlesearch/shows?q=a+show",
        mapOf("Accept" to "application/json", "User-Agent" to "TMPlayer/test", "Authorization" to "Bearer x", "Cookie" to "c"),
    )
    private val jikan = HttpRequest("GET", "${JikanApi.BASE}/anime/5114/episodes?page=2")
    private val anilist = HttpRequest("POST", AniListApi.BASE, mapOf("Content-Type" to "application/json"), """{"query":"q","variables":{"id":1}}""")

    private fun send(request: HttpRequest) = runBlocking { proxy.send(request) }

    private fun urls() = requests.map { it.url }

    @Test
    fun aMarkedAnswerIsTheAnswerAndCarriesOnlyThePathAndThreeHeaders() {
        val got = send(search)
        assertEquals("""{"id":1}""", got.text)
        assertEquals(listOf("https://web.tmplayer.org/tmdb/tvmaze/singlesearch/shows?q=a+show"), urls())
        val sent = requests.single()
        assertEquals(mapOf("Accept" to "application/json", "User-Agent" to "TMPlayer/test"), sent.headers)
        assertEquals(MetaProxy.CONNECT_MS, sent.connectTimeoutMs)
        assertEquals(MetaProxy.READ_MS, sent.readTimeoutMs)
    }

    @Test
    fun aniListGoesToItsOwnPath() {
        send(anilist)
        assertEquals(listOf("https://web.tmplayer.org/tmdb/anilist"), urls())
        val posted = requests.last()
        assertEquals("POST", posted.method)
        assertEquals(anilist.body, posted.body)
        assertEquals(mapOf("Content-Type" to "application/json"), posted.headers)
    }

    private val datedSearch = HttpRequest(
        "POST",
        AniListApi.BASE,
        mapOf("Content-Type" to "application/json"),
        """{"query":"{ id format seasonYear startDate { year month day } title { romaji } }","variables":{"search":"a"}}""",
    )

    /** The server as deployed before the release day: the search that asks for it is refused. */
    private fun olderServer() {
        cache = {
            if ("month day" in it.body.orEmpty()) HttpResponse(400, marked, "{}".encodeToByteArray())
            else HttpResponse(200, marked, """{"old":true}""".encodeToByteArray())
        }
    }

    @Test
    fun anOlderServerRefusingTheDatedSearchSendsItToAniList() {
        olderServer()
        assertSame(directAnswer, send(datedSearch))
        assertEquals(listOf("https://web.tmplayer.org/tmdb/anilist", AniListApi.BASE), urls())
        assertEquals(datedSearch.body, requests.last().body)
    }

    @Test
    fun withAniListUnreachableTheOlderServerIsAskedTheSearchItKnows() {
        olderServer()
        val blocked = MetaProxy(
            { request ->
                requests += request
                if (!request.url.startsWith(MetaProxy.BASE)) throw UnknownHostException()
                cache(request)
            },
            MetaProxy.BASE,
            { clock },
        )
        assertEquals("""{"old":true}""", runBlocking { blocked.send(datedSearch) }.text)
        assertTrue("startDate { year } title" in requests.last().body.orEmpty())
        assertEquals(3, requests.size)
    }

    @Test
    fun aMarked404IsUpstreamsNoMatch() {
        cache = { HttpResponse(404, marked, "{}".encodeToByteArray()) }
        assertEquals(404, send(search).code)
        assertEquals(1, requests.size)
    }

    @Test
    fun otherHostsAndPicturesAreNotCarried() {
        val others = listOf(
            HttpRequest("GET", "${TmdbApi.BASE}/search/tv?query=x"),
            HttpRequest("GET", "${KitsuApi.BASE}/anime?filter%5Btext%5D=x"),
            jikan,
            HttpRequest("GET", "https://static.tvmaze.com/uploads/images/medium_portrait/1/1.jpg"),
            HttpRequest("GET", "https://s4.anilist.co/file/cover.jpg"),
            HttpRequest("HEAD", "${TvMazeApi.BASE}/shows/1"),
            HttpRequest("GET", AniListApi.BASE),
        )
        for (request in others) send(request)
        assertEquals(others.map { it.url }, urls())
    }

    private fun assertFallsBackAndRemembers(label: String) {
        assertSame(label, directAnswer, send(search))
        assertEquals(label, listOf("https://web.tmplayer.org/tmdb/tvmaze/singlesearch/shows?q=a+show", search.url), urls())
        // Remembered: the next TVmaze call goes straight to TVmaze, with its own headers.
        requests.clear()
        assertSame(label, directAnswer, send(search))
        assertEquals(label, listOf(search.url), urls())
        assertEquals(label, search, requests.single())
        // Another service still asks the cache.
        requests.clear()
        cache = { HttpResponse(200, marked, "{}".encodeToByteArray()) }
        send(anilist)
        assertTrue(label, urls().single().startsWith(MetaProxy.BASE))
    }

    @Test
    fun a429GoesDirectAndIsRemembered() {
        cache = { HttpResponse(429, marked + ("Retry-After" to "30"), """{"error":"throttled"}""".encodeToByteArray()) }
        assertFallsBackAndRemembers("429")
    }

    @Test
    fun a503GoesDirectAndIsRemembered() {
        cache = { HttpResponse(503, emptyMap(), "<html>Service unavailable</html>".encodeToByteArray()) }
        assertFallsBackAndRemembers("503")
    }

    @Test
    fun a502GoesDirectAndIsRemembered() {
        cache = { HttpResponse(502, marked, """{"error":"unavailable"}""".encodeToByteArray()) }
        assertFallsBackAndRemembers("502")
    }

    @Test
    fun aTimeoutGoesDirectAndIsRemembered() {
        cache = { throw SocketTimeoutException("Read timed out") }
        assertFallsBackAndRemembers("timeout")
    }

    @Test
    fun anUnreachableCacheGoesDirectAndIsRemembered() {
        cache = { throw UnknownHostException("web.tmplayer.org") }
        assertFallsBackAndRemembers("dns")
    }

    @Test
    fun garbageGoesDirectAndIsRemembered() {
        for (body in listOf("<html>blocked</html>", "", "   ", """{"id":1""", "[1,2", "null", "\"text\"")) {
            requests.clear()
            clock += MetaProxy.SKIP_MS
            cache = { HttpResponse(200, marked, body.encodeToByteArray()) }
            assertFallsBackAndRemembers("garbage '$body'")
        }
    }

    @Test
    fun anUnmarkedAnswerIsNeverTakenForUpstreams() {
        cache = { HttpResponse(404, emptyMap(), "Not found".encodeToByteArray()) }
        assertFallsBackAndRemembers("unmarked 404")
    }

    @Test
    fun aRefusalGoesDirectForThatCallOnly() {
        cache = { HttpResponse(400, marked, """{"error":"bad request"}""".encodeToByteArray()) }
        assertSame(directAnswer, send(search))
        assertEquals(listOf("https://web.tmplayer.org/tmdb/tvmaze/singlesearch/shows?q=a+show", search.url), urls())
        requests.clear()
        send(search)
        assertEquals(2, requests.size)
    }

    @Test
    fun theServersOwnBusyAnswerGoesDirectForThatCallOnly() {
        cache = { HttpResponse(503, marked + (MetaProxy.BUSY_HEADER to "busy") + ("Retry-After" to "1"), """{"error":"busy"}""".encodeToByteArray()) }
        assertSame(directAnswer, send(search))
        assertEquals(listOf("https://web.tmplayer.org/tmdb/tvmaze/singlesearch/shows?q=a+show", search.url), urls())
        // No pause: the next call asks the cache again.
        cache = { HttpResponse(200, marked, "{}".encodeToByteArray()) }
        requests.clear()
        assertEquals("{}", send(search).text)
        assertEquals(1, requests.size)
    }

    @Test
    fun aBusyWordWithoutTheRouteMarkStillPauses() {
        cache = { HttpResponse(503, mapOf(MetaProxy.BUSY_HEADER to "busy")) }
        assertFallsBackAndRemembers("unmarked busy")
    }

    @Test
    fun theCacheIsAskedAgainAfterTenMinutesOrANetworkChange() {
        cache = { HttpResponse(429, marked) }
        send(search)
        cache = { HttpResponse(200, marked, "{}".encodeToByteArray()) }
        clock += MetaProxy.SKIP_MS - 1
        requests.clear()
        send(search)
        assertEquals(listOf(search.url), urls())
        clock += 1
        requests.clear()
        send(search)
        assertTrue(urls().single().startsWith(MetaProxy.BASE))

        cache = { HttpResponse(503, marked) }
        send(search)
        proxy.networkChanged()
        cache = { HttpResponse(200, marked, "{}".encodeToByteArray()) }
        requests.clear()
        send(search)
        assertTrue(urls().single().startsWith(MetaProxy.BASE))
    }

    @Test
    fun aDirectFailureAfterTheCacheFailedIsTheCallersFailure() {
        val failing = MetaProxy(HttpTransport { throw UnknownHostException(it.url) }, MetaProxy.BASE, { clock })
        val thrown = runCatching { runBlocking { failing.send(search) } }.exceptionOrNull()
        assertTrue(thrown is UnknownHostException)
    }

    @Test
    fun aBlankBaseAsksTheApisDirectly() {
        val off = MetaProxy(http, " ", { clock })
        runBlocking { off.send(search); off.send(anilist) }
        assertEquals(listOf(search.url, AniListApi.BASE), urls())
    }

    @Test
    fun theTvMazeParserReadsTheCachesAnswerAsItReadsTvMazes() = runBlocking {
        cache = { HttpResponse(200, marked, """{"id":82,"name":"A show","premiered":"2011-04-17","summary":"<p>Words.</p>"}""".encodeToByteArray()) }
        val reply = TvMazeApi(proxy, RateLimiter(0, { clock }, { }), "TMPlayer/test").show("a show")
        val show = (reply as MetaReply.Ok).value
        assertEquals("82", show?.id)
        assertEquals(2011, show?.year)
        assertEquals(1, requests.size)
    }
}
