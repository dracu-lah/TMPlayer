package com.tmplayer.online

import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Online subtitles against a fake HTTP layer: what is asked of OpenSubtitles and SubDL, and what
 * the app does with each kind of answer. No test here touches the network.
 */
class OnlineSubtitlesTest {

    /** Answers by path, in turn; remembers every request. */
    private class FakeHttp : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        private val routes = mutableMapOf<String, ArrayDeque<HttpResponse>>()

        fun on(pathPart: String, vararg responses: HttpResponse) {
            routes.getOrPut(pathPart) { ArrayDeque() }.addAll(responses)
        }

        /** A request whose caller goes away while it is on its way. */
        var cancelledPath: String? = null

        fun count(pathPart: String) = requests.count { pathPart in it.url }

        override suspend fun send(request: HttpRequest): HttpResponse {
            requests += request
            if (cancelledPath?.let { it in request.url } == true) throw CancellationException("dialog closed")
            val route = routes.entries.firstOrNull { request.url.contains(it.key) }
                ?: error("unexpected request ${request.method} ${request.url}")
            return route.value.removeFirstOrNull() ?: error("no answer left for ${route.key}")
        }
    }

    private var clock = 1_800_000_000_000L
    private val sleeps = mutableListOf<Long>()
    private val dir: File = Files.createTempDirectory("tm-online").toFile()
    private val http = FakeHttp()
    private val store = OnlineSubtitlesStore(File(dir, "online.properties"))
    private val cache = SubtitleCache(File(dir, "cache"), now = { clock })

    private fun online(key: String = "test-key") = OnlineSubtitles(
        apiKey = key,
        store = store,
        cache = cache,
        appVersion = "1.0.0",
        http = http,
        now = { clock },
        sleep = { sleeps += it; clock += it },
    )

    private fun json(code: Int, body: String, headers: Map<String, String> = emptyMap()) =
        HttpResponse(code, headers, body.toByteArray())

    private fun hit(fileId: Int, lang: String = "en", release: String = "Night.Sky.S01E02.WEB.$fileId", hash: Boolean = false, downloads: Int = 10, machine: Boolean = false) = """
        {"id":"$fileId","type":"subtitle","attributes":{"language":"$lang","release":"$release","download_count":$downloads,
         "hearing_impaired":false,"moviehash_match":$hash,"ai_translated":$machine,"machine_translated":false,
         "files":[{"file_id":$fileId,"file_name":"$release.srt"}]}}
    """.trimIndent()

    private fun page(vararg hits: String) = json(200, """{"total_count":${hits.size},"data":[${hits.joinToString(",")}]}""")

    private val episode = SubtitleTarget(
        fileName = "Night.Sky.S01E02.1080p.WEB.mkv",
        sizeBytes = 1_000_000,
        hash = "8e245d9679d31e12",
        languages = listOf("en", "es"),
    )

    private fun signIn(o: OnlineSubtitles, allowed: Int = 20, remaining: Int = 20) = runBlocking {
        http.on("/login", json(200, """{"user":{"allowed_downloads":$allowed},"base_url":"vip-api.opensubtitles.com","token":"tok-1","status":200}"""))
        http.on("/infos/user", json(200, """{"data":{"allowed_downloads":$allowed,"remaining_downloads":$remaining}}"""))
        assertEquals(OnlineSubtitles.SignIn.Ok, o.signIn("viewer", "secret"))
    }

    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHola\n"

    // ---- search ----------------------------------------------------------------------------

    @Test
    fun `search by hash sends the hash, the key, and sorted lower case parameters`() = runBlocking {
        val o = online()
        http.on("/subtitles", page(hit(1, "en", hash = false, downloads = 900), hit(2, "es", hash = true, downloads = 3), hit(3, "es", downloads = 50)))
        val result = o.search(episode.copy(languages = listOf("es", "en")))

        val request = http.requests.single()
        assertEquals("GET", request.method)
        assertEquals(
            "https://api.opensubtitles.com/api/v1/subtitles?ai_translated=exclude&languages=en,es&moviehash=8e245d9679d31e12",
            request.url.replace("%2C", ","),
        )
        assertEquals("test-key", request.headers["Api-Key"])
        assertEquals("TMPlayer v1.0.0", request.headers["User-Agent"])
        assertNull("a search carries no account token", request.headers["Authorization"])
        // Hash match first, then the wanted languages in order, then downloads.
        assertEquals(listOf("2", "3", "1"), result.hits.map { it.id })
        assertTrue(result.hits.first().hashMatch)
        assertNull("not signed in is no reason to hold a download back", result.notice)
        assertNull(o.blockedFor(result.hits.first()))
    }

    @Test
    fun `a hash hit in English only does not stop the name search for Arabic`() = runBlocking {
        val o = online()
        http.on("moviehash=", page(hit(1, "en", hash = true)))
        http.on("query=", page(hit(2, "ar"), hit(3, "en")))
        val result = o.search(episode.copy(languages = listOf("ar", "en")))

        assertEquals(2, http.requests.size)
        assertEquals("the Arabic hit is on offer, ranked after the hash match", listOf("1", "2", "3"), result.hits.map { it.id })
        assertEquals(setOf("1", "2", "3"), result.hits.map { it.id }.toSet())
    }

    @Test
    fun `for one video the languages from Settings come before the remembered one`() {
        assertEquals(listOf("ar", "en"), OnlineSubtitles.languagesForVideo(listOf("ar"), "en"))
        assertEquals(listOf("fr", "en"), OnlineSubtitles.languagesForVideo(emptyList(), "fr"))
        assertEquals(listOf("ar", "en"), OnlineSubtitles.languagesForVideo(listOf("ar"), null))
        for (garbage in listOf("und", "", "zzzz")) {
            assertEquals(listOf("ar", "en"), OnlineSubtitles.languagesForVideo(listOf("ar"), garbage))
        }
    }

    @Test
    fun `an English track remembered from the file does not end the search for Arabic`() = runBlocking {
        val o = online()
        http.on("moviehash=", page(hit(1, "en", hash = true)))
        http.on("query=", page(hit(2, "ar"), hit(3, "en")))
        val result = o.search(episode.copy(languages = OnlineSubtitles.languagesForVideo(listOf("ar"), "en")))

        assertEquals(2, http.requests.size)
        assertTrue("2" in result.hits.map { it.id })
    }

    @Test
    fun `a hash hit in the first wanted language still settles with one call`() = runBlocking {
        val o = online()
        http.on("moviehash=", page(hit(1, "ar", hash = true), hit(2, "en")))
        val result = o.search(episode.copy(languages = listOf("ar", "en")))

        assertEquals(1, http.requests.size)
        assertEquals("1", result.hits.first().id)
    }

    @Test
    fun `blank language codes fall back to English and search once`() = runBlocking {
        val o = online()
        http.on("moviehash=", page(hit(1, "en", hash = true)))
        val result = o.search(episode.copy(languages = listOf("", "  ")))

        assertEquals(1, http.requests.size)
        assertEquals("1", result.hits.first().id)
    }

    @Test
    fun `no hash match falls back to the name with season and episode`() = runBlocking {
        val o = online()
        http.on("moviehash=", page())
        http.on("query=", page(hit(7, "en")))
        val result = o.search(episode)

        assertEquals(2, http.requests.size)
        val byName = http.requests[1].url
        assertTrue(byName, "query=night+sky" in byName)
        assertTrue(byName, "season_number=1" in byName)
        assertTrue(byName, "episode_number=2" in byName)
        assertFalse(byName, "moviehash" in byName)
        assertEquals(listOf("7"), result.hits.map { it.id })
    }

    // ---- ranking: the video's own subtitles above other people's films ------------------------

    @Test
    fun `a name search with a year drops the other films of that year and keeps the match`() = runBlocking {
        val o = online()
        // OpenSubtitles matches the year as a word, so every 2026 release comes back, the most
        // downloaded first. This is the list the TV showed, with Supergirl on top.
        http.on(
            "/subtitles",
            page(
                hit(1, release = "Supergirl.2026.1080P.WEB.H264-POKE", downloads = 18_485),
                hit(2, release = "Bethlehem.Kudumba.Unit.2026.2160p.JHS.WEB-DL.MULTi.DDP5.1.H.265-LRTX", downloads = 9_435),
                hit(3, release = "They.Will.Kill.You.2026.1080P.WEB.H264-POKE.engSDH", downloads = 3_784),
            ),
        )
        val result = o.search(SubtitleTarget("Bethlehem Kudumba Unit (2026) Malayalam 1080p WEB-DL.mkv", 0, languages = listOf("en")))
        assertEquals(listOf("2"), result.hits.map { it.id })
    }

    @Test
    fun `a hash nobody has seen does not end the search, the name still runs and wins`() = runBlocking {
        val o = online()
        http.on("moviehash=", page(hit(1, release = "Supergirl.2026.1080P.WEB.H264-POKE", downloads = 18_485)))
        http.on("query=", page(hit(7, release = "Night.Sky.S01E02.720p.WEB")))
        val result = o.search(episode)
        assertEquals(2, http.requests.size)
        assertEquals(listOf("7"), result.hits.map { it.id })

        // The same again comes from the cache, both queries of it, with the same answer.
        val again = o.search(episode)
        assertEquals(2, http.requests.size)
        assertEquals(listOf("7"), again.hits.map { it.id })
    }

    @Test
    fun `the right episode and year rank above a more downloaded wrong one`() = runBlocking {
        val o = online()
        http.on(
            "/subtitles",
            page(
                hit(1, release = "Night.Sky.S01E03.1080p.WEB", downloads = 5_000),
                hit(2, release = "Night.Sky.S01E02.1080p.WEB", downloads = 40),
                hit(3, release = "Night.Sky.Live.2019.1080p", downloads = 9_000),
            ),
        )
        assertEquals(listOf("2", "3", "1"), o.search(episode).hits.map { it.id })
    }

    @Test
    fun `the picker keeps the right episode above a far more downloaded wrong one`() = runBlocking {
        val o = online()
        http.on(
            "/subtitles",
            page(
                hit(1, release = "Night.Sky.S01E03.1080p.WEB", downloads = 9_000),
                hit(2, release = "Night.Sky.S01E02.1080p.WEB", downloads = 500),
            ),
        )
        val grouped = OnlineSubtitles.groupByLanguage(o.search(episode).hits, order = listOf("en"))
        assertEquals(listOf("2", "1"), grouped.single().second.map { it.id })
    }

    private val withId = episode.copy(hash = null, languages = listOf("en"), tmdb = "0042", imdb = "tt0012345", show = true)

    @Test
    fun `an episode is asked for by the show's id first, and an agreeing answer ends the search`() = runBlocking {
        val o = online()
        http.on("parent_tmdb_id=", page(hit(1)))
        assertEquals(listOf("1"), o.search(withId).hits.map { it.id })
        assertEquals(
            "https://api.opensubtitles.com/api/v1/subtitles?ai_translated=exclude&episode_number=2&languages=en&parent_tmdb_id=42&season_number=1",
            http.requests.single().url,
        )
    }

    @Test
    fun `a film is asked for by its IMDb id as bare digits`() = runBlocking {
        val o = online()
        http.on("imdb_id=", page(hit(1, release = "Harbour.2020.1080p")))
        o.search(SubtitleTarget("Harbour.2020.mkv", 0, imdb = "tt0012345"))
        assertTrue(http.requests.single().url.contains("&imdb_id=12345&"))
    }

    @Test
    fun `a title in another script is found by id, listed after the name's own hits`() = runBlocking {
        val o = online()
        val other = "\u041d\u043e\u0447\u044c"
        http.on("parent_tmdb_id=", page(filed(1, "$other.S01E02", other, episode = 2)))
        http.on("query=", page(hit(2)))
        assertEquals(listOf("2", "1"), o.search(withId).hits.map { it.id })
        assertEquals(2, http.requests.size)
        // Kept under the id, and still marked when read back.
        assertEquals(listOf("2", "1"), o.search(withId).hits.map { it.id })
        assertEquals(2, http.requests.size)
    }

    @Test
    fun `a 400 on the id query goes on to the name`() = runBlocking {
        val o = online()
        http.on("parent_tmdb_id=", json(400, "{}"))
        http.on("query=", page(hit(2)))
        assertEquals(listOf("2"), o.search(withId).hits.map { it.id })
    }

    @Test
    fun `a garbage id, a film's id for an episode or typed words send no id`() = runBlocking {
        val o = online()
        http.on("query=", page(hit(1)), page(hit(1)), page(hit(1)))
        o.search(withId.copy(tmdb = "12&query=x", imdb = "tt000", languages = listOf("en")))
        o.search(withId.copy(show = false, languages = listOf("es")))
        o.search(withId.copy(searchById = false, languages = listOf("fr")))
        assertEquals(3, http.requests.size)
        assertFalse(http.requests.any { "_id=" in it.url })
    }

    @Test
    fun `a release group named like the show is not the show, and the exact title outranks a longer one`() = runBlocking {
        val o = online()
        // The list a real search for Loki S01E04 gave on the phone, in OpenSubtitles' own order.
        http.on(
            "/subtitles",
            page(
                hit(1, release = "Loki.S01E04.720p.WEB.H264-EXPLOIT", downloads = 69_863),
                hit(2, release = "Entourage.S1E04.DVDRip-LOKi", downloads = 10_305),
                hit(3, release = "Thor & Loki Blood Brothers - 01x04 - Episode 4.Unspecified", downloads = 5_283),
                hit(4, release = "Loki.S01E04.The.Nexus.Event.1080p.TrueHD.Atmos.7.1.AVC.HYBRID.REMUX-FraMeSToR", downloads = 3_278),
                hit(5, release = "loki ep04_engcp", downloads = 2_119),
                hit(6, release = "Thief s01e04 No Direction Home Dsr-Loki", downloads = 728),
            ),
        )
        val ids = o.search(SubtitleTarget("Loki.S01E04.1080p.WEB.mkv", 0, languages = listOf("en"))).hits.map { it.id }

        // Entourage and Thief carry Loki only as the release group after the dash.
        assertFalse(ids.toString(), "2" in ids)
        assertFalse(ids.toString(), "6" in ids)
        // Both real Loki S01E04 releases first, then the rest.
        assertEquals(ids.toString(), setOf("1", "4"), ids.take(2).toSet())
        assertTrue(ids.toString(), ids.indexOf("3") > ids.indexOf("4"))
    }

    /** A hit as OpenSubtitles files it: [show] is the feature's parent title for an episode. */
    private fun filed(fileId: Int, release: String, show: String, season: Int? = 1, episode: Int? = 4, downloads: Int = 10) = """
        {"id":"$fileId","type":"subtitle","attributes":{"language":"en","release":"$release","download_count":$downloads,
         "hearing_impaired":false,"moviehash_match":false,"ai_translated":false,"machine_translated":false,
         "feature_details":{"feature_type":"Episode","title":"Episode $fileId","parent_title":"$show",
           "season_number":${season ?: 0},"episode_number":${episode ?: 0},"year":2021},
         "files":[{"file_id":$fileId,"file_name":"$release.srt"}]}}
    """.trimIndent()

    @Test
    fun `OpenSubtitles' own filing decides which show a release is, not its release group`() = runBlocking {
        val o = online()
        // The tail of a real search for Loki S01E04: LOKi is a release group of other shows'
        // rips, and the real episode also comes under names that never say Loki.
        http.on(
            "/subtitles",
            page(
                filed(1, "Loki.S01E04.720p.WEB.H264-EXPLOIT", "Loki", downloads = 69_863),
                filed(2, "1080p.DSNP.WEB-DL.DDP5.1.H.264-EVO", "Loki", downloads = 770_100),
                filed(3, "DSRip.XviD-LOKi", "Entourage", downloads = 2_911),
                filed(4, "Season 1 whole (AC3.DVDRip.XviD-LOKi)", "Entourage", episode = null, downloads = 6_124),
                filed(5, "Project.Loki.S01E04.1080p.VMX.WEB-DL.AAC2.0.H.264", "Loki", downloads = 393),
                filed(6, "Thor & Loki Blood Brothers - 01x04 - Episode 4.Unspecified", "Thor & Loki: Blood Brothers", downloads = 5_283),
            ),
        )
        val ids = o.search(SubtitleTarget("Loki.S01E04.1080p.WEB.mkv", 0, languages = listOf("en"))).hits.map { it.id }

        assertFalse(ids.toString(), "3" in ids)
        assertFalse(ids.toString(), "4" in ids)
        // Filed under Loki S01E04, whatever the release is called; the longer show under it.
        assertEquals(ids.toString(), setOf("1", "2", "5"), ids.take(3).toSet())
        assertEquals(ids.toString(), "6", ids.last())
    }

    @Test
    fun `without OpenSubtitles' filing, a release group and a season pack are not the show`() = runBlocking {
        val o = online()
        http.on(
            "/subtitles",
            page(
                hit(1, release = "Loki.S01E04.720p.WEB.H264-EXPLOIT"),
                hit(2, release = "DSRip.XviD-LOKi"),
                hit(3, release = "Season 1 whole (AC3.DVDRip.XviD-LOKi)"),
                hit(4, release = "Project.Loki.S01E04.1080p.VMX.WEB-DL.AAC2.0.H.264", downloads = 9_000),
            ),
        )
        val ids = o.search(SubtitleTarget("Loki.S01E04.1080p.WEB.mkv", 0, languages = listOf("en"))).hits.map { it.id }
        // The exact title first, the longer one after it, the release groups gone.
        assertEquals(listOf("1", "4"), ids)
    }

    @Test
    fun `a title in another script keeps every result, since release names cannot be compared with it`() = runBlocking {
        val o = online()
        http.on("/subtitles", page(hit(1, release = "Harbour.Notes.2026.1080p.WEB")))
        val result = o.search(SubtitleTarget("ഹാർബർ നോട്ട്സ് (2026).mkv", 0, languages = listOf("en")))
        assertEquals(listOf("1"), result.hits.map { it.id })
    }

    @Test
    fun `a film without a hash is searched by title and year`() = runBlocking {
        val o = online()
        http.on("/subtitles", page(hit(9)))
        o.search(SubtitleTarget("The.Matrix.1999.1080p.BluRay.mkv", 0, languages = listOf("en")))
        assertTrue(http.requests.single().url, "query=the+matrix+1999" in http.requests.single().url)
    }

    @Test
    fun `machine translations are left out unless switched on`() = runBlocking {
        val o = online()
        http.on("/subtitles", page(hit(1, machine = true), hit(2)))
        assertEquals(listOf("2"), o.search(episode).hits.map { it.id })

        o.setIncludeMachine(true)
        http.on("/subtitles", page(hit(1, machine = true), hit(2)))
        val withMachine = o.search(episode)
        assertTrue("ai_translated=include" in http.requests.last().url)
        assertEquals(setOf("1", "2"), withMachine.hits.map { it.id }.toSet())
    }

    @Test
    fun `a repeated search comes from the cache until it goes stale`() = runBlocking {
        val o = online()
        http.on("/subtitles", page(hit(1)))
        o.search(episode)
        val again = o.search(episode)
        assertEquals(1, http.requests.size)
        assertTrue(again.fromCache)
        assertEquals(listOf("1"), again.hits.map { it.id })

        clock += SubtitleCache.SEARCH_TTL_MS + 1
        http.on("/subtitles", page(hit(2)))
        val fresh = o.search(episode)
        assertEquals(2, http.requests.size)
        assertFalse(fresh.fromCache)
        assertEquals(listOf("2"), fresh.hits.map { it.id })
    }

    @Test
    fun `a 429 on search backs off for Retry-After and tries once more`() = runBlocking {
        val o = online()
        http.on("/subtitles", json(429, """{"message":"Throttle limit reached"}""", mapOf("Retry-After" to "2")), page(hit(1)))
        val result = o.search(episode)
        assertEquals(listOf("1"), result.hits.map { it.id })
        assertTrue("waited the 2 s asked for: $sleeps", 2_000L in sleeps)
    }

    @Test
    fun `two 429s in a row say busy, and nothing is cached`() = runBlocking {
        val o = online()
        http.on("/subtitles", json(429, "{}"), json(429, "{}"))
        val result = o.search(episode)
        assertEquals(SubtitleNotice.Busy, result.notice)
        assertTrue(result.hits.isEmpty())
        http.on("/subtitles", page(hit(1)))
        assertEquals(listOf("1"), o.search(episode).hits.map { it.id })
    }

    @Test
    fun `requests are spaced to five a second`() = runBlocking {
        val o = online()
        repeat(5) { i ->
            http.on("/subtitles", page(hit(i + 1, release = "Film$i.WEB")))
            o.search(episode.copy(hash = "%016x".format(i + 1L), fileName = "Film$i.mkv"))
        }
        assertEquals(5, http.requests.size)
        // The clock only moves when the limiter sleeps, so four gaps of 200 ms are four sleeps.
        assertEquals(listOf(200L, 200L, 200L, 200L), sleeps)
    }

    @Test
    fun `no connection says offline`() = runBlocking {
        val o = online()
        val failing = OnlineSubtitles("k", store, cache, "1.0.0", http = { throw java.io.IOException("down") }, now = { clock }, sleep = { clock += it })
        assertEquals(SubtitleNotice.Offline, failing.search(episode).notice)
        assertTrue(o.inBuild)
    }

    // ---- error mapping and the log line -------------------------------------------------------

    /** Every line the shared code logs while [block] runs. */
    private fun logged(block: () -> Unit): List<String> {
        val lines = mutableListOf<String>()
        val before = Logger.sink
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) { lines += "I/$tag: $message" }
            override fun w(tag: String, message: String, error: Throwable?) { lines += "W/$tag: $message" }
        }
        try {
            block()
        } finally {
            Logger.sink = before
        }
        return lines
    }

    private fun failingWith(error: Exception) =
        OnlineSubtitles("secret-app-key", store, cache, "1.0.0", http = { throw error }, now = { clock }, sleep = { clock += it })

    @Test
    fun `a failed connection is logged under TMPlayer, with where and why but never the key`() {
        val lines = logged {
            val result = runBlocking { failingWith(java.net.UnknownHostException("api.opensubtitles.com")).search(episode) }
            assertEquals(SubtitleNotice.Offline, result.notice)
        }
        val line = lines.single()
        assertTrue(line, line.startsWith("W/TMPlayer: OpenSubtitles GET https://api.opensubtitles.com/api/v1/subtitles failed: UnknownHostException"))
        assertFalse("the key never reaches the log", "secret-app-key" in line)
        assertFalse("nor the query string", "moviehash" in line)
    }

    @Test
    fun `an exception that is not an IOException is still offline, logged, and does not escape`() {
        val lines = logged {
            val result = runBlocking { failingWith(SecurityException("Permission denied (missing INTERNET permission?)")).search(episode) }
            assertEquals(SubtitleNotice.Offline, result.notice)
        }
        assertTrue(lines.single().contains("SecurityException: Permission denied"))
    }

    @Test
    fun `a server error is offline and the log line carries its status and words`() = runBlocking {
        val o = online()
        http.on("/subtitles", json(503, """{"message":"Service unavailable"}"""))
        val lines = logged { assertEquals(SubtitleNotice.Offline, runBlocking { o.search(episode) }.notice) }
        assertEquals(
            listOf("""W/TMPlayer: OpenSubtitles GET https://api.opensubtitles.com/api/v1/subtitles failed: HTTP 503: {"message":"Service unavailable"}"""),
            lines,
        )
    }

    @Test
    fun `an answer that is not JSON is offline and logged`() = runBlocking {
        val o = online()
        http.on("/subtitles", json(200, "<html>captive portal</html>"))
        val lines = logged { assertEquals(SubtitleNotice.Offline, runBlocking { o.search(episode) }.notice) }
        assertTrue(lines.single(), lines.single().endsWith("failed: HTTP 200: <html>captive portal</html>"))
    }

    @Test
    fun `a query the service turns down is not the connection failing, and the name still gets its turn`() = runBlocking {
        val o = online()
        http.on("moviehash=", json(400, """{"errors":["Not enough parameters"],"status":400}"""))
        http.on("query=", page(hit(7)))
        val lines = logged {
            val result = runBlocking { o.search(episode) }
            assertEquals(listOf("7"), result.hits.map { it.id })
            assertNull(result.notice)
        }
        assertTrue(lines.single().contains("HTTP 400"))
        assertTrue(Reply.Failed(400).refusedRequest)
        assertFalse(Reply.Failed(0).refusedRequest)
        assertFalse(Reply.Failed(502).refusedRequest)
    }

    @Test
    fun `a refused query with nothing else to try is no results, not unreachable`() = runBlocking {
        val o = online()
        http.on("/subtitles", json(400, """{"errors":["Query is too short"],"status":400}"""))
        val result = o.search(SubtitleTarget(fileName = "Movie title.mkv", sizeBytes = 0, languages = listOf("en")))
        assertTrue(result.hits.isEmpty())
        assertNull(result.notice)
    }

    @Test
    fun `a title under three letters is never sent, since OpenSubtitles answers it with a 400`() = runBlocking {
        val o = online()
        val result = o.search(SubtitleTarget(fileName = "Up.mkv", sizeBytes = 0, languages = listOf("en")))
        assertTrue(http.requests.isEmpty())
        assertNull(result.notice)
    }

    @Test
    fun `searches no longer send machine_translated, which the API now answers with a redirect`() = runBlocking {
        val o = online()
        http.on("/subtitles", page(hit(1)))
        o.search(episode)
        assertFalse(http.requests.single().url.contains("machine_translated"))
    }

    // ---- account ---------------------------------------------------------------------------

    @Test
    fun `sign in keeps the token and the quota, never the password`() = runBlocking {
        val o = online()
        signIn(o, allowed = 20, remaining = 17)
        val login = http.requests.first { "/login" in it.url }
        assertEquals("https://api.opensubtitles.com/api/v1/login", login.url)
        assertTrue(login.body!!.contains("\"password\":\"secret\""))
        val info = http.requests.first { "/infos/user" in it.url }
        assertEquals("https://vip-api.opensubtitles.com/api/v1/infos/user", info.url)
        assertEquals("Bearer tok-1", info.headers["Authorization"])

        assertEquals(OnlineStatus.SignedIn("viewer", 17, 20), o.status())
        val saved = File(dir, "online.properties").readText()
        assertFalse("the password is not on the disk", saved.contains("secret"))
        // A second instance reads the same account back.
        assertEquals("tok-1", OnlineSubtitlesStore(File(dir, "online.properties")).now.token)
    }

    @Test
    fun `a wrong password says so and stores nothing`() = runBlocking {
        val o = online()
        http.on("/login", json(401, """{"message":"Error, invalid username/password","status":401}"""))
        assertEquals(OnlineSubtitles.SignIn.WrongPassword, o.signIn("viewer", "nope"))
        assertEquals(OnlineStatus.SignedOut, o.status())
    }

    @Test
    fun `sign ins are spaced a second apart`() = runBlocking {
        val o = online()
        http.on("/login", json(401, "{}"), json(401, "{}"))
        o.signIn("a", "b")
        o.signIn("a", "c")
        assertTrue("waited about a second: $sleeps", sleeps.any { it >= 800 })
    }

    @Test
    fun `sign out tells OpenSubtitles and forgets the account`() = runBlocking {
        val o = online()
        signIn(o)
        http.on("/logout", json(200, """{"message":"token successfully destroyed","status":200}"""))
        o.signOut()
        assertEquals("DELETE", http.requests.last().method)
        assertEquals(OnlineStatus.SignedOut, o.status())
        assertFalse(store.now.signedIn)
    }

    @Test
    fun `sign out forgets the account when the dialog closes during logout`() = runBlocking {
        val o = online()
        signIn(o)
        http.cancelledPath = "/logout"
        assertTrue(runCatching { o.signOut() }.exceptionOrNull() is CancellationException)
        assertFalse(store.now.signedIn)
    }

    // ---- download --------------------------------------------------------------------------

    private val osHit = SubtitleHit(SubtitleProvider.OpenSubtitles, "4242", "es", "Night.Sky.S01E02", "Night.Sky.S01E02.srt")

    @Test
    fun `download spends a download, writes UTF-8, and a second one comes from the cache`() = runBlocking {
        val o = online()
        signIn(o, remaining = 10)
        http.on(
            "/download",
            json(200, """{"link":"https://dl.opensubtitles.org/x/4242.srt","file_name":"Night.Sky.S01E02.srt","requests":11,"remaining":9,"reset_time_utc":"2027-01-15T10:00:00.000Z"}"""),
        )
        // Saved by its uploader in the Windows code page: "ñ" is one byte, 0xF1.
        http.on("dl.opensubtitles.org", HttpResponse(200, body = "1\n00:00:01,000 --> 00:00:02,000\nMañana\n".toByteArray(Charsets.ISO_8859_1)))
        val done = o.download(osHit) as DownloadResult.Done

        val ask = http.requests.first { "/download" in it.url }
        assertEquals("POST", ask.method)
        assertEquals("https://vip-api.opensubtitles.com/api/v1/download", ask.url)
        assertEquals("Bearer tok-1", ask.headers["Authorization"])
        assertTrue(ask.body!!.contains("\"file_id\":4242"))
        assertTrue(done.file.name.endsWith(".srt"))
        assertTrue(done.file.readText(Charsets.UTF_8).contains("Mañana"))
        assertFalse(done.fromCache)
        assertEquals(9, store.now.remaining)
        assertEquals(OnlineStatus.SignedIn("viewer", 9, 20), o.status())

        val before = http.requests.size
        val again = o.download(osHit) as DownloadResult.Done
        assertTrue(again.fromCache)
        assertEquals(before, http.requests.size)
        assertEquals(done.file, again.file)
    }

    @Test
    fun `a downloaded file expires after six months at most`() = runBlocking {
        val o = online()
        signIn(o)
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/a","file_name":"a.srt","remaining":19}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        o.download(osHit)
        clock += SubtitleCache.MAX_TTL_MS + 1
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/a","file_name":"a.srt","remaining":18}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        assertFalse((o.download(osHit) as DownloadResult.Done).fromCache)
        assertEquals(2, http.count("/download"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a cache may not keep anything longer than six months`() {
        SubtitleCache(dir, searchTtlMs = SubtitleCache.MAX_TTL_MS + 1)
    }

    @Test
    fun `not signed in, a download goes with the app key alone and keeps the free quota apart`() = runBlocking {
        val o = online()
        // The answer a live download without an account gave on 2026-10-06.
        http.on(
            "/download",
            json(200, """{"link":"https://dl.opensubtitles.org/x/4242.srt","file_name":"Night.Sky.S01E02.srt","requests":1,"remaining":99,"message":"Your quota will be renewed in 07 hours","reset_time":"07 hours","reset_time_utc":"2027-01-15T23:59:59.999Z","uk":"app_ud_1"}"""),
        )
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        val done = o.download(osHit) as DownloadResult.Done

        val ask = http.requests.first { "/download" in it.url }
        assertEquals("POST", ask.method)
        assertEquals("https://api.opensubtitles.com/api/v1/download", ask.url)
        assertNull("no account, no Authorization", ask.headers["Authorization"])
        assertEquals("test-key", ask.headers["Api-Key"])
        assertEquals("TMPlayer v1.0.0", ask.headers["User-Agent"])
        assertTrue(done.file.readText().contains("Hola"))
        assertEquals(99, store.now.anonRemaining)
        assertEquals(java.time.Instant.parse("2027-01-15T23:59:59.999Z").toEpochMilli(), store.now.anonResetAt)
        // The account's own figures are not touched.
        assertEquals(-1, store.now.remaining)
        assertEquals(OnlineStatus.SignedOut, o.status())
    }

    @Test
    fun `the free quota spent says when it renews, offers a sign in, and sends nothing more`() = runBlocking {
        val o = online()
        http.on(
            "/download",
            json(429, """{"requests":101,"remaining":0,"message":"You have downloaded your allowed 100 subtitles for 24h","reset_time_utc":"2027-01-15T23:59:59.999Z"}"""),
        )
        val reset = java.time.Instant.parse("2027-01-15T23:59:59.999Z").toEpochMilli()
        assertEquals(DownloadResult.Failed(SubtitleNotice.FreeQuotaUsed(reset)), o.download(osHit))
        assertEquals(0, store.now.anonRemaining)
        assertEquals(OnlineStatus.FreeQuotaUsed(reset), o.status())

        // Before the reset: refused here, the results greyed out, and the search says why.
        val before = http.requests.size
        assertEquals(DownloadResult.Failed(SubtitleNotice.FreeQuotaUsed(reset)), o.download(osHit.copy(id = "5555")))
        assertEquals(before, http.requests.size)
        assertEquals(SubtitleNotice.FreeQuotaUsed(reset), o.blockedFor(osHit.copy(id = "5555")))
        http.on("/subtitles", page(hit(1)))
        assertEquals(SubtitleNotice.FreeQuotaUsed(reset), o.search(episode).notice)
        assertTrue(OnlineWords.notice(SubtitleNotice.FreeQuotaUsed(null)).contains("Sign in"))

        // Signing in brings the viewer's own quota, whatever the free one says.
        signIn(o)
        assertNull(o.blockedFor(osHit.copy(id = "5555")))
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/c","file_name":"c.srt","remaining":19}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        assertTrue(o.download(osHit.copy(id = "5555")) is DownloadResult.Done)
        assertEquals("Bearer tok-1", http.requests.last { "/download" in it.url }.headers["Authorization"])

        // Signed out again after the reset: the free downloads are back.
        http.on("/logout", json(200, "{}"))
        o.signOut()
        clock = reset + 1
        assertEquals(OnlineStatus.SignedOut, o.status())
        assertNull(o.blockedFor(osHit.copy(id = "6666")))
    }

    @Test
    fun `406 and remaining zero spend the free quota too`() = runBlocking {
        val o = online()
        http.on("/download", json(406, """{"message":"You have downloaded your allowed 100 subtitles for 24h","remaining":0}"""))
        val failed = o.download(osHit) as DownloadResult.Failed
        // No time in the answer: a day from now.
        assertEquals(SubtitleNotice.FreeQuotaUsed(clock + SubtitleCache.DAY_MS), failed.notice)

        clock += SubtitleCache.DAY_MS + 1
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/b","file_name":"b.srt","remaining":0}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        assertTrue(o.download(osHit) is DownloadResult.Done)
        assertTrue((o.download(osHit.copy(id = "5555")) as DownloadResult.Failed).notice is SubtitleNotice.FreeQuotaUsed)
        assertEquals(2, http.count("/download"))
    }

    @Test
    fun `a 429 without the quota on a download without an account backs off and tries once more`() = runBlocking {
        val o = online()
        http.on(
            "/download",
            json(429, "{}", mapOf("Retry-After" to "2")),
            json(200, """{"link":"https://dl.opensubtitles.org/a","file_name":"a.srt","remaining":98}"""),
        )
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        assertTrue(o.download(osHit) is DownloadResult.Done)
        assertEquals(listOf(2_000L), sleeps.filter { it >= 1_000 })
        assertEquals(98, store.now.anonRemaining)
    }

    @Test
    fun `a download without an account that OpenSubtitles refuses with a 401 asks for a sign in`() = runBlocking {
        val o = online()
        http.on("/download", json(401, """{"message":"You must be logged in"}"""))
        assertEquals(DownloadResult.Failed(SubtitleNotice.SignInToDownload), o.download(osHit))
        assertFalse(store.now.expired)
    }

    @Test
    fun `a 429 carrying the quota means no downloads until the reset time`() = runBlocking {
        val o = online()
        signIn(o)
        http.on(
            "/download",
            json(429, """{"requests":21,"remaining":0,"message":"You have downloaded your allowed 20 subtitles for 24h","reset_time":"7 hours","reset_time_utc":"2027-01-15T10:00:00.000Z"}"""),
        )
        val reset = java.time.Instant.parse("2027-01-15T10:00:00Z").toEpochMilli()
        assertEquals(DownloadResult.Failed(SubtitleNotice.QuotaUsed(reset)), o.download(osHit))
        assertEquals(0, store.now.remaining)
        assertEquals(OnlineStatus.QuotaUsed("viewer", reset), o.status())

        // Asked again before the reset: refused here, without spending a request.
        val before = http.requests.size
        assertEquals(DownloadResult.Failed(SubtitleNotice.QuotaUsed(reset)), o.download(osHit))
        assertEquals(before, http.requests.size)
        // Searching still works, and says why downloading does not.
        http.on("/subtitles", page(hit(1)))
        assertEquals(SubtitleNotice.QuotaUsed(reset), o.search(episode).notice)
    }

    @Test
    fun `406 is the quota too`() = runBlocking {
        val o = online()
        signIn(o)
        http.on("/download", json(406, """{"message":"You have downloaded your allowed 20 subtitles for 24h","remaining":0}"""))
        val failed = o.download(osHit) as DownloadResult.Failed
        assertTrue(failed.notice is SubtitleNotice.QuotaUsed)
    }

    @Test
    fun `remaining zero after a download blocks the next one until the reset passes`() = runBlocking {
        val o = online()
        signIn(o, remaining = 1)
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/b","file_name":"b.srt","remaining":0,"reset_time_utc":"2027-01-15T10:00:00.000Z"}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        assertTrue(o.download(osHit) is DownloadResult.Done)
        clock = java.time.Instant.parse("2027-01-15T09:00:00Z").toEpochMilli()
        val other = osHit.copy(id = "5555")
        assertTrue((o.download(other) as DownloadResult.Failed).notice is SubtitleNotice.QuotaUsed)
        assertEquals(1, http.count("/download"))

        clock = java.time.Instant.parse("2027-01-15T10:00:01Z").toEpochMilli()
        assertEquals(OnlineStatus.SignedIn("viewer", 20, 20), o.status())
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/c","file_name":"c.srt","remaining":19}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        assertTrue(o.download(other) is DownloadResult.Done)
    }

    @Test
    fun `an expired token signs the viewer out and says so`() = runBlocking {
        val o = online()
        signIn(o)
        http.on("/download", json(401, """{"message":"invalid token"}"""))
        assertEquals(DownloadResult.Failed(SubtitleNotice.SignInExpired), o.download(osHit))
        assertFalse(store.now.signedIn)
        assertEquals(OnlineStatus.Expired("viewer"), o.status())
        // The next download does not try the dead token again: it goes without an account.
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/a","file_name":"a.srt","remaining":99}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        assertTrue(o.download(osHit) is DownloadResult.Done)
        assertNull(http.requests.last { "/download" in it.url }.headers["Authorization"])
        http.on("/subtitles", page(hit(1)))
        val result = o.search(episode)
        assertEquals(SubtitleNotice.SignInExpired, result.notice)
        assertNull("an expired sign in greys nothing out", o.blockedFor(osHit.copy(id = "5555")))
    }

    // ---- a revoked key ---------------------------------------------------------------------

    @Test
    fun `a refused key turns the feature off, keeps the cache, and comes back with a new key`() = runBlocking {
        val o = online()
        // Cached before the key went bad.
        http.on("/subtitles", page(hit(1)))
        o.search(episode)

        http.on("/subtitles", json(403, """{"message":"You cannot consume this service"}"""))
        val refused = o.search(episode.copy(hash = "0000000000000001", fileName = "Other.Film.2001.mkv"))
        assertEquals(SubtitleNotice.Unavailable, refused.notice)
        assertEquals(OnlineStatus.Unavailable, o.status())
        assertFalse("the key itself is never stored", File(dir, "online.properties").readText().contains("test-key"))

        // Nothing more is sent with the refused key, for searches, downloads or sign ins.
        val before = http.requests.size
        assertEquals(SubtitleNotice.Unavailable, o.search(episode.copy(hash = "0000000000000002", fileName = "Third.mkv")).notice)
        assertEquals(DownloadResult.Failed(SubtitleNotice.Unavailable), o.download(osHit))
        assertEquals(OnlineSubtitles.SignIn.Failed(SubtitleNotice.Unavailable), o.signIn("a", "b"))
        assertEquals(before, http.requests.size)

        // An update with a new key works at once.
        val updated = online(key = "new-key")
        assertEquals(OnlineStatus.SignedOut, updated.status())
        http.on("/subtitles", page(hit(3, release = "Fourth.1080p.WEB")))
        assertEquals(listOf("3"), updated.search(episode.copy(hash = "0000000000000004", fileName = "Fourth.mkv")).hits.map { it.id })
        assertEquals("new-key", http.requests.last().headers["Api-Key"])
    }

    @Test
    fun `a refused key is tried again a day later`() = runBlocking {
        val o = online()
        http.on("/subtitles", json(403, "{}"))
        o.search(episode)
        clock += OnlineSubtitles.REFUSED_RETRY_MS + 1
        assertEquals(OnlineStatus.SignedOut, o.status())
    }

    @Test
    fun `a build without a key is not in the build`() {
        val o = online(key = "")
        assertFalse(o.inBuild)
        assertEquals(OnlineStatus.NotInBuild, o.status())
    }

    // ---- SubDL -----------------------------------------------------------------------------

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            entries.forEach { (name, text) ->
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `SubDL is searched when OpenSubtitles has nothing, and its zip gives the right episode`() = runBlocking {
        val o = online()
        o.setSubdlKey("  subdl-key ")
        http.on("api.opensubtitles.com", page(), page())
        http.on(
            "api.subdl.com",
            json(200, """{"status":true,"results":[],"subtitles":[{"release_name":"Night.Sky.S01","name":"Night.Sky.S01.zip","lang":"spanish","language":"ES","url":"/subtitle/123-456.zip","hi":false}]}"""),
        )
        val result = o.search(episode.copy(languages = listOf("es", "en")))
        val search = http.requests.first { "api.subdl.com" in it.url }.url
        assertTrue(search, "api_key=subdl-key" in search)
        assertTrue(search, "film_name=Night+Sky" in search)
        assertTrue(search, "languages=ES%2CEN" in search)
        assertTrue(search, "type=tv" in search)
        assertEquals(SubtitleProvider.Subdl, result.hits.single().provider)
        assertEquals("es", result.hits.single().language)
        assertNull(result.notice)

        http.on("dl.subdl.com", HttpResponse(200, body = zip("Night.Sky.S01E01.srt" to "one", "Night.Sky.S01E02.srt" to srt)))
        val done = o.download(result.hits.single(), episode) as DownloadResult.Done
        assertEquals("https://dl.subdl.com/subtitle/123-456.zip", http.requests.last().url)
        assertEquals(srt, done.file.readText())
    }

    @Test
    fun `a refused SubDL key says so and is not tried again`() = runBlocking {
        val o = online()
        o.setSubdlKey("bad")
        http.on("api.opensubtitles.com", page(), page())
        http.on("api.subdl.com", json(200, """{"status":false,"error":"Invalid API key"}"""))
        assertEquals(SubtitleNotice.SubdlKeyRefused, o.search(episode).notice)
        assertTrue(store.now.subdlRefused)
    }

    @Test
    fun `SubDL stands in when the OpenSubtitles key is refused`() = runBlocking {
        val o = online()
        o.setSubdlKey("k")
        http.on("api.opensubtitles.com", json(403, "{}"))
        http.on("api.subdl.com", json(200, """{"status":true,"subtitles":[{"release_name":"R","name":"R.zip","language":"EN","url":"/subtitle/1.zip"}]}"""))
        val result = o.search(episode)
        assertEquals(1, result.hits.size)
        assertEquals(SubtitleNotice.Unavailable, result.notice)
    }

    // ---- cache housekeeping ----------------------------------------------------------------

    @Test
    fun `purge empties the cache and the next search asks again`() = runBlocking {
        val o = online()
        signIn(o)
        http.on("/subtitles", page(hit(1)))
        o.search(episode)
        http.on("/download", json(200, """{"link":"https://dl.opensubtitles.org/a","file_name":"a.srt","remaining":19}"""))
        http.on("dl.opensubtitles.org", HttpResponse(200, body = srt.toByteArray()))
        o.download(osHit)
        assertTrue(o.cacheBytes() > 0)

        o.purge()
        assertEquals(0, o.cacheBytes())
        assertTrue("the account survives a purge", store.now.signedIn)
        http.on("/subtitles", page(hit(1)))
        assertFalse(o.search(episode).fromCache)
    }

    @Test
    fun `prune drops only what has gone stale`() {
        cache.putSearch("old", emptyList())
        clock += SubtitleCache.SEARCH_TTL_MS + 1
        cache.putSearch("new", emptyList())
        cache.prune()
        assertNull(cache.search("old"))
        assertNotNull(cache.search("new"))
    }

    // ---- hash ------------------------------------------------------------------------------

    @Test
    fun `the hash is the size plus the words at both ends`() {
        val zeros = File(dir, "zeros.bin").apply { writeBytes(ByteArray(131_072)) }
        assertEquals("0000000000020000", MovieHash.of(zeros))

        val pattern = File(dir, "pattern.bin").apply { writeBytes(ByteArray(200_000) { ((it * 31 + 7) and 0xff).toByte() }) }
        // Worked out separately, in Python, from the published algorithm.
        assertEquals("5f9fe02060a3cd40", MovieHash.of(pattern))

        assertNull("too short to hash", MovieHash.of(File(dir, "short.bin").apply { writeBytes(ByteArray(1000)) }))
    }

    @Test
    fun `languages come as two letter codes, Brazilian Portuguese kept apart`() {
        assertEquals("en", OnlineSubtitles.iso1("eng"))
        assertEquals("de", OnlineSubtitles.iso1("ger"))
        assertEquals("pt-br", OnlineSubtitles.iso1("pt-BR"))
        assertEquals("ml", OnlineSubtitles.iso1("ml"))
        assertNull(OnlineSubtitles.iso1("und"))
        assertEquals(listOf("ml", "en"), OnlineSubtitles.languagesFor("mal"))
    }

    @Test
    fun `the Subtitle language setting is searched when no series choice exists`() {
        assertEquals(listOf("ar", "en"), OnlineSubtitles.languagesFor(null, listOf("ar")))
    }

    @Test
    fun `a series choice comes first and the settings list follows in order`() {
        assertEquals(listOf("en", "ar"), OnlineSubtitles.languagesFor("en", listOf("ar")))
        assertEquals(listOf("fr", "ar", "de", "en"), OnlineSubtitles.languagesFor("fra", listOf("ar", "ger", "fr")))
    }

    @Test
    fun `garbage language codes are dropped and the list is capped at five`() {
        assertEquals(listOf("ar", "en"), OnlineSubtitles.languagesFor("und", listOf("", " ", "und", "ar", "zzzz", "qaa")))
        val many = listOf("ar", "fr", "de", "es", "it", "ja", "ko")
        assertEquals(listOf("ar", "fr", "de", "es", "it"), OnlineSubtitles.languagesFor(null, many))
    }

    @Test
    fun `picked chip leads languagesFor, defaultQuery formats episode and film, and groupByLanguage orders hash matches first`() {
        assertEquals(listOf("es", "fr", "ar", "en"), OnlineSubtitles.languagesFor("fr", listOf("ar"), picked = "es"))
        assertEquals("Night Sky S01E02", OnlineSubtitles.defaultQuery(SubtitleTarget("Night.Sky.S01E02.1080p.mkv", 1000)))
        assertEquals("Harbour 2020", OnlineSubtitles.defaultQuery(SubtitleTarget("Harbour.2020.1080p.mkv", 1000)))
        val hits = listOf(
            SubtitleHit(SubtitleProvider.OpenSubtitles, "1", "es", "rel1", downloads = 50, hashMatch = false),
            SubtitleHit(SubtitleProvider.OpenSubtitles, "2", "en", "rel2", downloads = 10, hashMatch = false),
            SubtitleHit(SubtitleProvider.OpenSubtitles, "3", "en", "rel3", downloads = 2, hashMatch = true),
        )
        val grouped = OnlineSubtitles.groupByLanguage(hits, order = listOf("en", "es"))
        assertEquals(listOf("en", "es"), grouped.map { it.first })
        assertEquals(listOf("3", "2"), grouped[0].second.map { it.id })
        assertTrue(OnlineWords.hitDetail(hits[2]).contains("Fits this file"))
    }
}
