package com.tmplayer.online

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The metadata rules over a fake network: matching films, shows and anime, the safe "no match",
 * a 429, a refused key, the cache and its TTL, the purge, and the language fallback. Nothing here
 * reaches the internet.
 */
class OnlineMetadataTest {

    /** Answers by the first rule whose text the URL (or the POST body) contains; records every request. */
    private class FakeHttp : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        val rules = mutableListOf<Pair<(HttpRequest) -> Boolean, (HttpRequest) -> HttpResponse>>()

        fun on(part: String, code: Int = 200, headers: Map<String, String> = emptyMap(), body: () -> String) {
            rules += { r: HttpRequest -> part in r.url || (r.body?.contains(part) == true) } to { _: HttpRequest ->
                HttpResponse(code, headers, body().toByteArray())
            }
        }

        fun count(part: String) = requests.count { part in it.url || it.body?.contains(part) == true }

        override suspend fun send(request: HttpRequest): HttpResponse {
            requests += request
            val rule = rules.firstOrNull { it.first(request) } ?: return HttpResponse(404, body = "{}".toByteArray())
            return rule.second(request)
        }
    }

    private var clock = 1_800_000_000_000L
    private val http = FakeHttp()
    private val dir: File = Files.createTempDirectory("tm-meta").toFile()

    private fun metadata(
        key: String = "build-key",
        lang: String = "en",
        enabled: Boolean = true,
        cache: MetadataCache = MetadataCache(File(dir, "cache"), now = { clock }),
        metaProxy: String = "",
        omdbProxy: String = "",
    ): OnlineMetadata {
        val store = MetadataStore(File(dir, "metadata.properties"))
        store.update { it.copy(enabled = enabled) }
        return OnlineMetadata(
            buildKey = key,
            store = store,
            cache = cache,
            appVersion = "test",
            http = http,
            now = { clock },
            elapsed = { clock },
            sleep = { clock += it },
            language = { lang },
            omdbProxyUrl = omdbProxy,
            // The APIs' own answers here; MetaProxyTest covers the cache in front of them.
            metaProxy = metaProxy,
        )
    }

    private fun query(name: String, caption: String? = null) = MetaQuery.of(name, caption) ?: error("no query for $name")

    // ---- canned answers ---------------------------------------------------------------------

    private val bunnySearch = """{"results":[{"id":10378,"title":"Big Buck Bunny","original_title":"Big Buck Bunny",
        "release_date":"2008-04-10","overview":"A giant rabbit has had enough.","poster_path":"/bbb.jpg","backdrop_path":"/bbb-wide.jpg"}]}"""

    private val harbourSearch = """{"results":[{"id":555,"name":"Harbour Notes","original_name":"Harbour Notes",
        "first_air_date":"2021-03-01","overview":"A town by the sea.","poster_path":"/hn.jpg","backdrop_path":"/hn-wide.jpg"}]}"""

    private val harbourEpisode = """{"name":"The Storm","overview":"The storm reaches the harbour.","still_path":"/hn-1-2.jpg"}"""

    private val frieren = """{"data":{"Page":{"media":[{"id":154587,"format":"TV","seasonYear":2023,
        "title":{"romaji":"Sousou no Frieren","english":"Frieren: Beyond Journey's End","native":"x"},
        "synonyms":[],"description":"An elf mage<br>outlives her friends.","coverImage":{"large":"https://s4.anilist.co/f.jpg"},
        "bannerImage":"https://s4.anilist.co/fb.jpg"}]}}}"""

    // ---- matching ---------------------------------------------------------------------------

    @Test
    fun aFilmIsMatchedByTitleAndYear() = runBlocking {
        http.on("search/movie") { bunnySearch }
        val result = metadata().lookup(query("Big.Buck.Bunny.2008.1080p.BluRay.x264.mkv"))
        val info = (result as MetaResult.Found).info
        assertEquals(MetaProvider.Tmdb, info.provider)
        assertEquals(MetaKind.Film, info.kind)
        assertEquals("Big Buck Bunny", info.title)
        assertEquals(2008, info.year)
        assertEquals("A giant rabbit has had enough.", info.overview)
        assertEquals("https://image.tmdb.org/t/p/w342/bbb.jpg", info.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w780/bbb-wide.jpg", info.backdropUrl)
        val sent = http.requests.first().url
        assertTrue(sent, "query=Big+Buck+Bunny" in sent && "year=2008" in sent && "language=en-US" in sent)
        assertTrue("the key travels as api_key", "api_key=build-key" in sent)
    }

    @Test
    fun aBracketedSecondTitleIsSearchedOnceWhenTheMainTitleFindsNothing() = runBlocking {
        val alt = """{"results":[{"id":4242,"title":"Udhiram The Blood Wood","original_title":"Udhiram The Blood Wood",
            "release_date":"2026-02-01","overview":"A forest thriller.","poster_path":"/u.jpg"}]}"""
        http.on("query=Udhiram") { alt }
        http.on("search/movie") { """{"results":[]}""" }
        val q = query("O.M Operation Mole (Udhiram The Blood Wood) (2026) 1080p.mkv")
        assertEquals("O.M Operation Mole", q.title)
        assertEquals("Udhiram The Blood Wood", q.altTitle)
        val info = (metadata().lookup(q) as MetaResult.Found).info
        assertEquals("Udhiram The Blood Wood", info.title)
        assertEquals(1, http.count("query=Udhiram"))
    }

    @Test
    fun aBracketedSecondTitleIsNotSearchedWhenTheMainTitleMatches() = runBlocking {
        http.on("query=Udhiram") { bunnySearch }
        http.on("search/movie") { bunnySearch }
        val info = (metadata().lookup(query("Big Buck Bunny (Udhiram The Blood Wood) 2008 1080p.mkv")) as MetaResult.Found).info
        assertEquals("Big Buck Bunny", info.title)
        assertEquals(0, http.count("query=Udhiram"))
    }

    @Test
    fun anEpisodeWhoseNameHoldsNoneOfTheFilesGuestsLosesItsWords() = runBlocking {
        val igl = """{"results":[{"id":777,"name":"India's Got Latent","original_name":"India's Got Latent",
            "first_air_date":"2024-01-01","overview":"A comedy show.","poster_path":"/igl.jpg"}]}"""
        http.on("search/tv") { igl }
        http.on("tv/777/season/2/episode/9") { """{"name":"Ft. Raftaar, Balraj Ghai","overview":"Other guests.","still_path":"/s.jpg"}""" }
        val other = (metadata().lookup(query("Indias.Got.Latent.S02E09.Exclusive.Ft.Huma.Qureshi.Krushna.Abhishek.720p.mkv")) as MetaResult.Found).info
        assertEquals("India's Got Latent", other.title)
        assertEquals("A comedy show.", other.overview)
        assertEquals("", other.episode?.name)
        assertEquals("", other.episode?.overview)
        assertEquals(null, other.episode?.stillUrl)
        assertEquals(9, other.episode?.number)
        val same = (metadata().lookup(query("Indias.Got.Latent.S02E09.Ft.Raftaar.Balraj.Ghai.720p.mkv")) as MetaResult.Found).info
        assertEquals("Ft. Raftaar, Balraj Ghai", same.episode?.name)
        val plain = (metadata().lookup(query("Indias.Got.Latent.S02E09.720p.mkv")) as MetaResult.Found).info
        assertEquals("Ft. Raftaar, Balraj Ghai", plain.episode?.name)
    }

    @Test
    fun aReadTokenTravelsAsABearerHeaderNotInTheAddress() = runBlocking {
        http.on("search/movie") { bunnySearch }
        val token = "eyJ" + "a".repeat(60)
        metadata(key = token).lookup(query("Big Buck Bunny (2008).mp4"))
        val sent = http.requests.first()
        assertFalse(token in sent.url)
        assertEquals("Bearer $token", sent.headers["Authorization"])
    }

    @Test
    fun aYearOneOffIsStillTakenAfterASecondSearchWithoutIt() = runBlocking {
        http.on("year=2009") { """{"results":[]}""" }
        http.on("search/movie") { bunnySearch }
        val result = metadata().lookup(query("Big.Buck.Bunny.2009.mkv"))
        assertTrue(result is MetaResult.Found)
        assertEquals(2, http.count("search/movie"))
    }

    @Test
    fun aSeriesEpisodeTakesTheShowAndItsEpisodeFromTmdb() = runBlocking {
        http.on("search/tv") { harbourSearch }
        http.on("tv/555/season/2/episode/3") { harbourEpisode }
        val info = (metadata().lookup(query("Harbour.Notes.S02E03.1080p.WEB-DL.mkv")) as MetaResult.Found).info
        assertEquals(MetaKind.Show, info.kind)
        assertEquals("Harbour Notes", info.title)
        assertEquals("A town by the sea.", info.overview)
        val episode = info.episode ?: error("no episode")
        assertEquals(2, episode.season)
        assertEquals(3, episode.number)
        assertEquals("The Storm", episode.name)
        assertEquals("https://image.tmdb.org/t/p/w300/hn-1-2.jpg", info.wideUrl)
    }

    @Test
    fun withoutAKeyShowsComeFromTvMazeWithTheirEpisodes() = runBlocking {
        http.on("singlesearch/shows") {
            """{"id":169,"name":"Harbour Notes","premiered":"2021-03-01","summary":"<p><b>Harbour Notes</b> is set by the sea.</p>",
            "image":{"medium":"https://static.tvmaze.com/hn.jpg"}}"""
        }
        http.on("shows/169/episodebynumber?season=1&number=2") {
            """{"name":"Low Tide","summary":"<p>The boats stay in.</p>","image":{"medium":"https://static.tvmaze.com/e.jpg"}}"""
        }
        val online = metadata(key = "")
        assertEquals(TmdbState.NoKey, online.tmdbState())
        val info = (online.lookup(query("Harbour Notes 1x02.mp4")) as MetaResult.Found).info
        assertEquals(MetaProvider.TvMaze, info.provider)
        assertEquals("Harbour Notes is set by the sea.", info.overview)
        assertEquals("Low Tide", info.episode?.name)
        assertEquals("The boats stay in.", info.episode?.overview)
        assertEquals(0, http.count("themoviedb"))
    }

    @Test
    fun animeGoesToAniListFirst() = runBlocking {
        http.on("graphql.anilist.co") { frieren }
        val q = query("[SubsPlease] Sousou no Frieren - 05 (1080p) [ABCD1234].mkv")
        assertTrue("fansub shapes read as anime", q.anime)
        // The show alone: an episode's name is also asked for, from the episode guide (AnimeEpisodesTest).
        val info = (metadata().lookup(q.showOnly()) as MetaResult.Found).info
        assertEquals(MetaProvider.AniList, info.provider)
        assertEquals("Frieren: Beyond Journey's End", info.title)
        assertEquals("An elf mage\noutlives her friends.", info.overview)
        assertEquals("https://s4.anilist.co/fb.jpg", info.wideUrl)
        assertEquals(0, http.count("themoviedb"))
        assertEquals("one POST to AniList", 1, http.requests.size)
        assertEquals("POST", http.requests.single().method)
    }

    @Test
    fun aForcedTmdbIdSkipsTheSearch() = runBlocking {
        http.on("movie/10378") { bunnySearch.substringAfter("[").substringBeforeLast("]") }
        val info = (metadata().lookup(query("my-copy {tmdb-10378}.mkv")) as MetaResult.Found).info
        assertEquals("10378", info.id)
        assertEquals(0, http.count("search"))
    }

    private val lokiSearch = """{"results":[{"id":84958,"name":"Loki","original_name":"Loki",
        "first_air_date":"2021-06-09","overview":"The god of mischief steps out.","poster_path":"/loki.jpg","backdrop_path":"/loki-wide.jpg"}]}"""

    /** A chat with both seasons of a show whose second season's files carry that season's year. */
    private fun lokiSeries(): com.tmplayer.data.Series {
        var id = 1L
        fun video(name: String) = com.tmplayer.data.MediaItem(
            chatId = 7, messageId = id, fileId = 0, title = name, sizeBytes = 1, durationSec = 60, mimeType = "video/x-matroska",
            thumbnailFileId = 0, miniThumbnail = null, date = (id++).toInt(), fileName = name, caption = "",
        )
        val files = (1..6).map { video("Loki 2021 S01E0$it 1080p BluRay x265 10bit DDP5.1.mkv") } +
            (1..6).map { video("Loki 2023 S02E0$it 1080p BluRay x265 10bit DDP5.1.mkv") }
        return com.tmplayer.data.SeriesShelf.arrange(files)
            .filterIsInstance<com.tmplayer.data.ShelfEntry.Show>().single().series
    }

    @Test
    fun aSeriesTileFindsItsShowWhenTheNewestFileCarriesALaterSeasonsYear() = runBlocking {
        // TMDB files Loki under 2021, so a search filtered to 2023 comes back empty.
        http.on("first_air_date_year=2023") { """{"results":[]}""" }
        http.on("search/tv") { lokiSearch }
        val series = lokiSeries()
        assertEquals("Loki", series.title)
        // The tile and the series page ask with the newest file, the last of season two.
        val q = query(series.cover.fileName).showOnly()
        assertEquals(2023, q.year)
        val info = (metadata().lookup(q) as? MetaResult.Found)?.info ?: error("no match for ${q.title} ${q.year}")
        assertEquals("84958", info.id)
        assertEquals("The god of mischief steps out.", info.overview)
        assertEquals("https://image.tmdb.org/t/p/w342/loki.jpg", info.posterUrl)
    }

    private fun tvmazeAkas(name: String, akas: String) =
        """{"id":7,"name":"$name","premiered":"2021-03-01","summary":"<p>x</p>","_embedded":{"akas":$akas}}"""

    @Test
    fun aTvMazeShowIsAcceptedByOneOfItsOtherNames() = runBlocking {
        http.on("singlesearch/shows") { tvmazeAkas("Guardian: The Lonely and Great God", """[{"name":"Goblin"},{"name":"Dokkaebi"}]""") }
        val info = (metadata(key = "").lookup(query("Goblin.S01E01.mkv")) as MetaResult.Found).info
        assertEquals(MetaProvider.TvMaze, info.provider)
        assertEquals("Guardian: The Lonely and Great God", info.title)
        assertTrue("embed=akas" in http.requests.first { "singlesearch" in it.url }.url)
    }

    @Test
    fun aTrailingCountryTagIsDroppedBeforeComparing() = runBlocking {
        http.on("singlesearch/shows") { tvmazeAkas("Shameless (US)", "[]") }
        val info = (metadata(key = "").lookup(query("Shameless.S01E01.mkv")) as MetaResult.Found).info
        assertEquals("Shameless (US)", info.title)
        assertEquals("Shameless", TvMazeApi.withoutCountryTag("Shameless (US)"))
        assertEquals("Skins UK", TvMazeApi.withoutCountryTag("Skins UK"))
        assertEquals("Skins Original Cast", TvMazeApi.withoutCountryTag("Skins Original Cast UK"))
        assertEquals("This Is Us", TvMazeApi.withoutCountryTag("This Is Us"))
        assertEquals("THIS IS US", TvMazeApi.withoutCountryTag("THIS IS US"))
        assertEquals("Shameless US", TvMazeApi.withoutCountryTag("Shameless US"))
        assertEquals("", TvMazeApi.withoutCountryTag(""))
        assertEquals("   ", TvMazeApi.withoutCountryTag("   "))
        assertEquals("US", TvMazeApi.withoutCountryTag("US"))
        assertEquals("(US)", TvMazeApi.withoutCountryTag("(US)"))
        assertEquals("Focus", TvMazeApi.withoutCountryTag("Focus"))
    }

    @Test
    fun garbageOtherNamesFromTvMazeAreSafe() = runBlocking {
        val huge = (1..500).joinToString(",", "[", "]") { """{"name":"Alias $it"}""" }
        val cases = listOf(huge, "[]", "null", "\"akas\"", "[1,null,\"x\",[],{}]", """[{"name":null},{"name":""},{"name":"<html>junk</html>"}]""", "<html>nope</html>")
        for (akas in cases) {
            val local = FakeHttp()
            local.on("singlesearch/shows") { tvmazeAkas("Harbour Notes", akas) }
            val reply = TvMazeApi(local, RateLimiter(0, { clock }, { clock += it }), "test").show("Harbour Notes")
            if (reply is MetaReply.Ok) {
                val names = reply.value?.names.orEmpty()
                assertTrue(names.size <= 2 * (TvMazeApi.MAX_AKAS + 1))
                assertEquals("Harbour Notes", names.firstOrNull())
            }
        }
        val htmlBody = FakeHttp().apply { on("singlesearch/shows") { "<html>blocked</html>" } }
        assertTrue(TvMazeApi(htmlBody, RateLimiter(0, { clock }, { clock += it }), "test").show("x") is MetaReply.Failed)
    }

    private fun tvmazeBridge(premiered: String = "2021-03-01", externals: String = """{"thetvdb":71663,"imdb":"tt0096697"}""") =
        """{"id":7,"name":"Harbour Notes","premiered":"$premiered","summary":"<p>x</p>","externals":$externals}"""

    private val harbourTmdb = """{"id":555,"name":"Harbour Notes","original_name":"Harbour Notes","first_air_date":"2021-03-01",
        "overview":"A town by the sea.","poster_path":"/hn.jpg","backdrop_path":"/hn-wide.jpg"}"""

    @Test
    fun aTvMazeMatchIsAnsweredByTmdbThroughItsImdbIdWithArtAndLogo() = runBlocking {
        http.on("singlesearch/shows") { tvmazeBridge() }
        http.on("find/tt0096697") { """{"movie_results":[],"tv_results":[{"id":555}]}""" }
        http.on("tv/555/images") { """{"logos":[{"file_path":"/logo.png","iso_639_1":"en","width":500,"height":200,"aspect_ratio":2.5,"vote_average":5.0,"vote_count":3}]}""" }
        http.on("tv/555") { harbourTmdb }
        val online = metadata()
        val info = (online.lookup(query("Harbour Notes S01E01.mp4")) as MetaResult.Found).info
        assertEquals(MetaProvider.Tmdb, info.provider)
        assertEquals("555", info.id)
        assertEquals("https://image.tmdb.org/t/p/w780/hn-wide.jpg", info.backdropUrl)
        assertNotNull(online.logo(info))
        assertEquals(0, http.count("find/71663"))
    }

    @Test
    fun theTvdbNumberBridgesWhenTvMazeListsNoImdbId() = runBlocking {
        http.on("singlesearch/shows") { tvmazeBridge(externals = """{"thetvdb":71663,"imdb":null}""") }
        http.on("find/71663") { """{"tv_results":[{"id":555}]}""" }
        http.on("tv/555") { harbourTmdb }
        val info = (metadata().lookup(query("Harbour Notes S01E01.mp4")) as MetaResult.Found).info
        assertEquals(MetaProvider.Tmdb, info.provider)
        assertTrue("external_source=tvdb_id" in http.requests.first { "find/" in it.url }.url)
    }

    @Test
    fun aTvMazeMatchStaysWhenTmdbKnowsNoShowOrHasItFromAnotherYear() = runBlocking {
        http.on("singlesearch/shows") { tvmazeBridge() }
        http.on("find/") { """{"movie_results":[],"tv_results":[]}""" }
        assertEquals(MetaProvider.TvMaze, (metadata().lookup(query("Harbour Notes S01E01.mp4")) as MetaResult.Found).info.provider)

        http.requests.clear()
        http.rules.clear()
        http.on("singlesearch/shows") { tvmazeBridge() }
        http.on("find/tt0096697") { """{"tv_results":[{"id":555}]}""" }
        http.on("tv/555") { harbourTmdb.replace("2021-03-01", "2009-03-01") }
        val again = metadata(cache = MetadataCache(File(dir, "cache2"), now = { clock }))
        assertEquals(MetaProvider.TvMaze, (again.lookup(query("Harbour Notes S01E01.mp4")) as MetaResult.Found).info.provider)
    }

    @Test
    fun garbageExternalsFromTvMazeAreNeverAsked() = runBlocking {
        val garbage = listOf("null", "[]", """{"imdb":"not-an-id","thetvdb":"x"}""", """{"imdb":"tt1","thetvdb":-5}""", """{"imdb":"tt0096697/../../account","thetvdb":99999999999}""", "7", "\"<html>\"")
        for (externals in garbage) {
            val local = FakeHttp()
            local.on("singlesearch/shows") { tvmazeBridge(externals = externals) }
            val show = (TvMazeApi(local, RateLimiter(0, { clock }, { clock += it }), "test").show("Harbour Notes") as MetaReply.Ok).value
            assertNull(externals, show?.imdbId)
            assertNull(externals, show?.tvdbId)
        }
    }

    @Test
    fun aSubtitledTitleThatFindsNothingIsAskedByItsTitleAloneOnce() = runBlocking {
        http.on("query=Harbour+Notes%3A") { """{"results":[]}""" }
        http.on("search/tv") { harbourSearch }
        val info = (metadata().lookup(query("Harbour Notes: The Long Tide S01E01.mkv")) as MetaResult.Found).info
        assertEquals("Harbour Notes", info.title)
        assertEquals(2, http.count("search/tv"))
        val dashed = (metadata().lookup(query("Harbour Notes - The Long Tide S01E02.mkv")) as MetaResult.Found).info
        assertEquals("555", dashed.id)
    }

    @Test
    fun aSubtitleSearchNeverAsksAThirdTimeAndShortHeadsAreNotRetried() = runBlocking {
        http.on("search/tv") { """{"results":[]}""" }
        http.on("search/movie") { """{"results":[]}""" }
        assertTrue(metadata().lookup(query("Harbour Notes: The Long Tide S01E01.mkv")) is MetaResult.NoMatch)
        assertEquals(2, http.count("search/tv"))
        http.requests.clear()
        assertTrue(metadata().lookup(query("Tide: The Long Night S01E01.mkv")) is MetaResult.NoMatch)
        assertEquals(1, http.count("search/tv"))
        assertEquals(null, MetaMatch.titleBeforeSubtitle("Star: Wars"))
        assertEquals(null, MetaMatch.titleBeforeSubtitle("Abcdefgh: Sequel"))
        assertEquals("Harbour Notes", MetaMatch.titleBeforeSubtitle("Harbour Notes: Tides"))
        assertEquals("Harbour Notes", MetaMatch.titleBeforeSubtitle("Harbour Notes - Tides"))
        for (garbage in listOf("", ":", " : ", "Harbour Notes:", "Harbour Notes: ", "- - -", "a: b: c", "\u0000: \u0000", ": ".repeat(2000))) {
            MetaMatch.titleBeforeSubtitle(garbage)
        }
    }

    @Test
    fun aTitleWithNoLogoAsksTwiceOnceAndNeverAgain() = runBlocking {
        val show = MetaInfo(MetaProvider.Tmdb, "11", MetaKind.Show, "No Logo", 2024)
        http.on("tv/11/images") { """{"logos":[]}""" }
        val online = metadata()
        assertEquals(null, online.logo(show))
        assertEquals(null, online.logo(show))
        assertEquals(2, http.count("tv/11/images"))
    }

    @Test
    fun aThrottledLogoIsNotSettledAndTheSecondAskFindsIt() = runBlocking {
        val show = MetaInfo(MetaProvider.Tmdb, "31", MetaKind.Show, "Late Logo", 2024)
        var busy = true
        http.rules += { r: HttpRequest -> "tv/31/images" in r.url } to { _: HttpRequest ->
            if (busy) {
                HttpResponse(429, mapOf("Retry-After" to "2"), "{}".toByteArray())
            } else {
                HttpResponse(200, body = """{"logos":[{"file_path":"/late.png","iso_639_1":"en","width":500,"height":200,"aspect_ratio":2.5,"vote_average":7.0,"vote_count":4}]}""".toByteArray())
            }
        }
        val online = metadata()
        assertNull(online.logoAnswer(show))
        busy = false
        clock += 600_000
        assertEquals("https://image.tmdb.org/t/p/w500/late.png", online.logoAnswer(show)?.url)
    }

    @Test
    fun aLogoAskedOfflineIsNotSettled() = runBlocking {
        val show = MetaInfo(MetaProvider.Tmdb, "32", MetaKind.Show, "Offline", 2024)
        http.rules += { _: HttpRequest -> true } to { _: HttpRequest -> throw java.io.IOException("offline") }
        assertNull(metadata().logoAnswer(show))
    }

    @Test
    fun aMissForThisYearsTitleIsAskedAgainAfterADayAndAnOldOnesAfterAWeek() = runBlocking {
        http.on("/images") { """{"logos":[]}""" }
        http.on("tv/") { """{"id":1,"name":"N","seasons":[]}""" }
        val new = MetaInfo(MetaProvider.Tmdb, "33", MetaKind.Show, "New", 2027)
        val old = MetaInfo(MetaProvider.Tmdb, "34", MetaKind.Show, "Old", 2009)
        metadata().let { it.logo(new); it.logo(old) }
        clock += 2 * MetaKeep.DAY_MS
        metadata().let { it.logo(new); it.logo(old) }
        assertEquals(4, http.count("tv/33/images"))
        assertEquals(2, http.count("tv/34/images"))
        clock += 6 * MetaKeep.DAY_MS
        metadata().logo(old)
        assertEquals(4, http.count("tv/34/images"))
    }

    @Test
    fun aLogoMissIsNotStoredBeforeTheExtrasAnswer() = runBlocking {
        val show = MetaInfo(MetaProvider.Tmdb, "35", MetaKind.Show, "No Extras", 2009)
        http.on("tv/35/images") { """{"logos":[]}""" }
        // A server error is no answer: the title may yet have the ids a second source needs.
        http.on("tv/35", code = 500) { "{}" }
        metadata().logo(show)
        metadata().logo(show)
        assertEquals(4, http.count("tv/35/images"))
    }

    @Test
    fun garbageInputsToTheNewTitleParsersAreSafe() {
        for (g in listOf("", "A: ", ": B", ":", "::::::::", "a:b:c:d:e:f:g:h", "x".repeat(10_000), "Harbour Notes: ".repeat(2_000), "Harbour Notes - ".repeat(2_000))) {
            val head = MetaMatch.titleBeforeSubtitle(g)
            assertTrue(head == null || head.length <= g.length)
            TvMazeApi.withoutCountryTag(g)
        }
        assertEquals(null, MetaMatch.titleBeforeSubtitle("A: "))
        assertEquals(null, MetaMatch.titleBeforeSubtitle(": B"))
        val base = MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Show, "T")
        for (bad in listOf("x1", "", "5", "a".repeat(500), "m l")) {
            assertEquals(bad, "", MetaInfo.fromJson(base.toJson().put("original", bad))?.originalLanguage)
        }
        assertEquals("ml", MetaInfo.fromJson(base.copy(originalLanguage = "ml").toJson())?.originalLanguage)
        assertEquals("", MetaInfo.fromJson(base.toJson().put("original", 12345))?.originalLanguage)
    }

    @Test
    fun aSecondSeasonEpisodeFindsItsShowOnTvMazeToo() = runBlocking {
        http.on("singlesearch/shows") {
            """{"id":44,"name":"Loki","premiered":"2021-06-09","summary":"<p>The god of mischief.</p>","image":{"medium":"https://static.tvmaze.com/l.jpg"}}"""
        }
        val info = (metadata(key = "").lookup(query(lokiSeries().cover.fileName).showOnly()) as? MetaResult.Found)?.info
        assertEquals("https://static.tvmaze.com/l.jpg", info?.posterUrl)
    }

    // ---- TVmaze's short season raised to TMDB's (T19) ----------------------------------------------

    private fun mochaorejas() =
        """{"id":90061,"name":"El Mochaorejas","premiered":"2026-05-01","summary":"<p>x</p>","externals":{"thetvdb":null,"imdb":"tt39395780"},
            "_embedded":{"seasons":[{"number":1,"episodeOrder":8,"premiereDate":"2026-05-01"}]}}"""

    private fun tmdbTwelve() =
        """{"id":312182,"name":"El Mochaorejas","seasons":[{"season_number":1,"episode_count":12,"air_date":"2026-04-30"}]}"""

    private fun tvmazeEight() = (1..8).joinToString(",", "[", "]") { """{"season":1,"number":$it,"name":"E$it"}""" }

    private fun tmdbTwelveEpisodes() = (1..12).joinToString(",", """{"episodes":[""", "]}") {
        """{"episode_number":$it,"name":"T$it","season_number":1}"""
    }

    @Test
    fun aTvMazeSeasonOfEightTakesTmdbsTwelve() = runBlocking {
        http.on("singlesearch/shows") { mochaorejas() }
        http.on("shows/90061/episodes") { tvmazeEight() }
        http.on("shows/90061?embed") { mochaorejas() }
        val online = metadata()
        val info = (online.lookup(query("El Mochaorejas S01E01.mp4")) as MetaResult.Found).info
        assertEquals(MetaProvider.TvMaze, info.provider)
        http.on("find/tt39395780") { """{"tv_results":[{"id":312182}]}""" }
        http.on("tv/312182/season/1") { tmdbTwelveEpisodes() }
        http.on("tv/312182") { tmdbTwelve() }
        val extras = online.extras(info) ?: error("no extras")
        assertEquals(12, extras.seasonList[0].episodeCount)
        assertEquals("2026-04-30", extras.seasonList[0].airDate)
        assertEquals(12, online.season(info, 1)?.size)
        assertEquals(12, metadata().season(info, 1)?.size)
    }

    @Test
    fun aTvMazeSeasonStaysEightAndIsNotKeptWhileTmdbFails() = runBlocking {
        http.on("singlesearch/shows") { mochaorejas() }
        http.on("shows/90061/episodes") { tvmazeEight() }
        http.on("shows/90061?embed") { mochaorejas() }
        val online = metadata()
        val info = (online.lookup(query("El Mochaorejas S01E01.mp4")) as MetaResult.Found).info
        http.on("find/tt39395780", code = 500) { "{}" }
        assertEquals(8, online.extras(info)?.seasonList?.get(0)?.episodeCount)
        assertEquals(8, online.season(info, 1)?.size)
        val before = http.count("find/tt39395780")
        online.extras(info)
        assertTrue("asked again, not kept", http.count("find/tt39395780") > before)
    }

    // ---- no match, safely ---------------------------------------------------------------------

    @Test
    fun aHomeVideoDoesNotTurnIntoSomebodysFilm() = runBlocking {
        // TMDB always finds something for common words; none of it is this video.
        http.on("search/movie") {
            """{"results":[{"id":1,"title":"The Coast","release_date":"1999-01-01","overview":"x","poster_path":"/c.jpg"},
            {"id":2,"title":"Walk the Line","release_date":"2005-01-01","overview":"y","poster_path":"/w.jpg"}]}"""
        }
        val online = metadata()
        val q = query("coast-walk-day-2-1080p.mp4")
        assertEquals(MetaResult.NoMatch, online.lookup(q))
        // Kept, so the next look costs nothing.
        assertEquals(MetaResult.NoMatch, online.lookup(q))
        assertEquals(1, http.count("search/movie"))
    }

    @Test
    fun squashedWordsMatchAcrossApostrophesHyphensInitialsAndGluedNumbers() {
        fun ok(a: String, b: String, year: Int? = null) = MetaMatch.accepts(a, year, listOf(b), year)
        assertTrue(ok("Indias Got Latent", "India's Got Latent"))
        assertTrue(ok("Indias Got Latent", "India\u2019s Got Latent"))
        assertTrue(ok("Indias Got Latent", "India\u02BCs Got Latent"))
        assertTrue(ok("The Queens Gambit", "The Queen's Gambit"))
        assertTrue(ok("Spiderman No Way Home", "Spider-Man: No Way Home"))
        assertTrue(ok("KGF Chapter 2", "K.G.F: Chapter 2"))
        assertTrue(ok("Stree2", "Stree 2", 2024))
        assertTrue(ok("dAmelie", "d'Amelie"))
        assertFalse(ok("Indias Got Latent", "India's Got Talent"))
        assertFalse(ok("A B", "AB"))
        assertFalse(ok("Bat Man", "Batman"))
        assertTrue("a year agreeing lowers the bar to 6", ok("Bat Man", "Batman", 1989))
        assertFalse(ok("x".repeat(300), "y".repeat(300)))
        assertFalse(ok("\uD83D\uDE00\uD83D\uDE00", "\uD83D\uDE00"))
        val q = MetaQuery(title = "Indias Got Latent", kind = MetaKind.Show)
        val c = MetaCandidate("1", listOf("India's Got Latent"), null, "", null, null)
        assertEquals(16, MetaPick.score(q, c))
    }

    @Test
    fun matchingIsStrict() {
        assertTrue(MetaMatch.accepts("Big Buck Bunny", 2008, listOf("Big Buck Bunny"), 2008))
        assertTrue(MetaMatch.accepts("the office", null, listOf("The Office"), 2005))
        assertTrue("one year apart", MetaMatch.accepts("Night Train", 2019, listOf("Night Train"), 2020))
        assertFalse("years disagree", MetaMatch.accepts("Night Train", 2019, listOf("Night Train"), 1999))
        assertTrue("a later season's year", MetaMatch.accepts("Loki", 2023, listOf("Loki"), 2021, show = true))
        assertFalse("a show's year before its premiere", MetaMatch.accepts("Loki", 2018, listOf("Loki"), 2021, show = true))
        assertFalse("a film's later year", MetaMatch.accepts("Loki", 2023, listOf("Loki"), 2021))
        assertFalse("some words of a show, years apart", MetaMatch.accepts("Harbour Notes Revisited", 2025, listOf("Harbour Notes"), 2021, show = true))
        assertFalse("some words only, no year", MetaMatch.accepts("coast walk day", null, listOf("The Coast"), 1999))
        assertTrue("most words and the year", MetaMatch.accepts("Harbour Notes Revisited", 2021, listOf("Harbour Notes: Revisited"), 2021))
        assertTrue("accents", MetaMatch.accepts("Amelie", 2001, listOf("Amélie"), 2001))
        assertNull("nothing to ask", MetaQuery.of("1080p.mkv"))
    }

    @Test
    fun queriesAreReadFromTheName() {
        val film = query("Night.Train.2019.2160p.BluRay.DV.HDR10.mkv")
        assertEquals("Night Train", film.title)
        assertEquals(2019, film.year)
        assertEquals(MetaKind.Film, film.kind)
        val show = query("Harbour.Notes.S01E04.1080p.WEB-DL.mkv")
        assertEquals(MetaKind.Show, show.kind)
        assertEquals(1, show.season)
        assertEquals(4, show.episode)
        assertFalse(show.anime)
        assertEquals(MetaKind.Show, show.showOnly().kind)
        assertFalse(show.showOnly().wantsEpisode)
        val captioned = query("kitchen_journal_720p_part2.mp4", "Kitchen Journal Ep 2\nNew every Friday")
        assertEquals(MetaKind.Show, captioned.kind)
        assertEquals(10378, query("x {tmdb-10378}.mkv").tmdbId)
    }

    // ---- trouble ------------------------------------------------------------------------------

    @Test
    fun aRateLimitPausesTheProviderAndKeepsNothing() = runBlocking {
        http.on("search/movie", code = 429, headers = mapOf("Retry-After" to "5")) { "{}" }
        val online = metadata()
        val q = query("Big.Buck.Bunny.2008.mkv")
        assertEquals(MetaResult.Unavailable, online.lookup(q))
        assertEquals(1, http.count("search/movie"))
        // Within the five seconds TMDB is not asked again.
        assertEquals(MetaResult.Unavailable, online.lookup(q))
        assertEquals(1, http.count("search/movie"))
        // Afterwards it is, and the answer is kept.
        clock += 6_000
        http.rules.clear()
        http.on("search/movie") { bunnySearch }
        assertTrue(online.lookup(q) is MetaResult.Found)
        assertEquals(2, http.count("search/movie"))
    }

    @Test
    fun aRefusedKeyTurnsTmdbOffButShowsStillComeFromTvMaze() = runBlocking {
        http.on("themoviedb", code = 401) { """{"status_code":7,"status_message":"Invalid API key: You must be granted a valid key.","success":false}""" }
        http.on("singlesearch/shows") { """{"id":9,"name":"Harbour Notes","premiered":"2021-01-01","summary":"By the sea."}""" }
        val online = metadata()
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertEquals(TmdbState.AppKeyRefused, online.tmdbState())
        assertEquals(L_KEY_REFUSED, MetaWords.key(online.tmdbState()))
        // Films wait for a key; TMDB is not asked again for the next one.
        val before = http.count("themoviedb")
        assertEquals(MetaResult.Unavailable, online.lookup(query("Sintel.2010.mkv")))
        assertEquals(before, http.count("themoviedb"))
        // A show still finds its poster.
        assertEquals(MetaProvider.TvMaze, (online.lookup(query("Harbour.Notes.S01E01.mkv")) as MetaResult.Found).info.provider)
        // A key of the viewer's own gets a fresh chance.
        online.setOwnKey("mine")
        assertEquals(TmdbState.OwnKey, online.tmdbState())
        // The build's key is tried again after a day.
        online.setOwnKey("")
        assertEquals(TmdbState.AppKey, online.tmdbState())
    }

    @Test
    fun aBlockPagesForbiddenIsNotARefusedKeyAndNothingIsKept() = runBlocking {
        // A carrier's block page (Jio, 2026-12-07): a 403 in HTML, then the network lets TMDB through.
        http.on("themoviedb", code = 403) { "<html><body>Blocked by your network</body></html>" }
        val online = metadata()
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertEquals(TmdbState.AppKey, online.tmdbState())
        assertEquals("", online.store.now.refusedKey)
        assertEquals(0L, online.cacheBytes())
        http.rules.clear()
        http.on("search/movie") { bunnySearch }
        assertTrue(online.lookup(query("Big.Buck.Bunny.2008.mkv")) is MetaResult.Found)
    }

    @Test
    fun aDroppedConnectionIsTriedOnceMoreThenLeftUnkept() = runBlocking {
        var calls = 0
        val flaky = object : HttpTransport {
            override suspend fun send(request: HttpRequest): HttpResponse {
                calls++
                throw java.io.IOException("connection reset")
            }
        }
        val store = MetadataStore(File(dir, "flaky.properties")).apply { update { it.copy(enabled = true) } }
        val online = OnlineMetadata("k", store, MetadataCache(File(dir, "flaky"), now = { clock }), "t", flaky, { clock }, { clock += it }, { "en" })
        assertEquals(MetaResult.Unavailable, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertEquals(2, calls)
        assertEquals(0L, online.cacheBytes())
    }

    @Test
    fun anAnswerKeptWhileVowelSignsWereDroppedIsStillFound() = runBlocking {
        val cache = MetadataCache(File(dir, "old-keys"), now = { clock })
        val asked = MetaQuery(title = "राजा", year = 2020)
        val old = asked.keyDroppingMarks(metadata(cache = cache).tmdbLanguage()) ?: error("the key did not change")
        fun kept(title: String) = MetaResult.Found(MetaInfo(MetaProvider.entries.first(), "7", MetaKind.Film, title, 2020))
        // Named in Latin letters, the answer cannot tell the two titles apart: it stands.
        cache.putAnswer(old, kept("The King"))
        assertEquals(kept("The King").info, metadata(cache = cache).cachedMatch(asked))
        // Naming the other title of the pair, it was the collision: ask again.
        cache.putAnswer(old, kept("राज"))
        assertNull(metadata(cache = cache).cachedMatch(asked))
    }

    @Test
    fun switchedOffNothingIsAsked() = runBlocking {
        http.on("search/movie") { bunnySearch }
        val online = metadata(enabled = false)
        assertEquals(MetaResult.Off, online.lookup(query("Big.Buck.Bunny.2008.mkv")))
        assertEquals(MetaResult.Off, online.peek(query("Big.Buck.Bunny.2008.mkv")))
        assertNull(online.image("https://image.tmdb.org/t/p/w342/bbb.jpg"))
        assertTrue(http.requests.isEmpty())
    }

    // ---- the cache ------------------------------------------------------------------------------

    @Test
    fun aSecondLookupIsACacheHitEvenAfterARestart() = runBlocking {
        http.on("search/movie") { bunnySearch }
        val q = query("Big.Buck.Bunny.2008.mkv")
        assertTrue(metadata().lookup(q) is MetaResult.Found)
        val restarted = metadata()
        assertNull("memory starts empty", restarted.peek(q))
        assertTrue(restarted.lookup(q) is MetaResult.Found)
        assertTrue("then it is in memory", restarted.peek(q) is MetaResult.Found)
        assertEquals(1, http.count("search/movie"))
    }

    @Test
    fun episodesOfOneShowShareItsLookup() = runBlocking {
        http.on("search/tv") { harbourSearch }
        http.on("/episode/") { harbourEpisode }
        val online = metadata()
        for (n in 1..4) online.lookup(query("Harbour.Notes.S01E0$n.mkv"))
        assertEquals(1, http.count("search/tv"))
        assertEquals(4, http.count("/episode/"))
    }

    @Test
    fun entriesExpireAfterTheirTtl() = runBlocking {
        http.on("search/movie") { bunnySearch }
        val q = query("Big.Buck.Bunny.2008.mkv")
        metadata().lookup(q)
        clock += MetadataCache.FOUND_TTL_MS + 1
        metadata().lookup(q)
        assertEquals("asked again once stale", 2, http.count("search/movie"))

        http.rules.clear()
        http.on("search/movie") { """{"results":[]}""" }
        val miss = query("Nothing.Like.This.2001.mkv")
        metadata().lookup(miss)
        clock += MetadataCache.MISS_TTL_MS - 1
        metadata().lookup(miss)
        val asked = http.count("Nothing")
        clock += 2
        metadata().lookup(miss)
        assertTrue("a miss is asked again after a week", http.count("Nothing") > asked)
    }

    @Test
    fun noTtlMayPassSixMonths() {
        try {
            MetadataCache(dir, foundTtlMs = MetadataCache.MAX_TTL_MS + 1)
            fail("a TTL past six months was accepted")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun purgeEmptiesTheDiskAndMemory() = runBlocking {
        http.on("search/movie") { bunnySearch }
        http.on("image.tmdb.org") { "jpeg bytes" }
        val online = metadata()
        val q = query("Big.Buck.Bunny.2008.mkv")
        val info = (online.lookup(q) as MetaResult.Found).info
        val poster = online.image(info.posterUrl!!)
        assertNotNull(poster)
        assertEquals("jpeg bytes", poster!!.readText())
        online.image(info.posterUrl!!)
        assertEquals("a poster is fetched once", 1, http.count("image.tmdb.org"))
        assertTrue(online.cacheBytes() > 0)
        online.purge()
        assertEquals(0L, online.cacheBytes())
        assertNull(online.peek(q))
        online.lookup(q)
        assertEquals(2, http.count("search/movie"))
    }

    @Test
    fun picturesComeOnlyFromTheProvidersOwnHosts() = runBlocking {
        http.on("evil.example") { "x" }
        val online = metadata()
        assertNull(online.image("https://evil.example/p.jpg"))
        assertNull(online.image("http://image.tmdb.org/t/p/w342/p.jpg"))
        assertTrue(http.requests.isEmpty())
    }

    // ---- language -------------------------------------------------------------------------------

    @Test
    fun anOverviewMissingInTheUiLanguageFallsBackToEnglish() = runBlocking {
        http.on("search/movie") {
            bunnySearch.replace("A giant rabbit has had enough.", "")
        }
        http.on("movie/10378?language=en-US") { """{"id":10378,"title":"Big Buck Bunny","overview":"In English."}""" }
        val info = (metadata(lang = "ml").lookup(query("Big.Buck.Bunny.2008.mkv")) as MetaResult.Found).info
        assertEquals("In English.", info.overview)
        assertEquals("en-US", info.language)
        assertTrue("asked in Malayalam first", http.requests.first().url.contains("language=ml"))
    }

    @Test
    fun anOverviewInTheUiLanguageIsKept() = runBlocking {
        http.on("search/movie") { bunnySearch.replace("A giant rabbit has had enough.", "Un conejo gigante.") }
        val info = (metadata(lang = "es").lookup(query("Big.Buck.Bunny.2008.mkv")) as MetaResult.Found).info
        assertEquals("Un conejo gigante.", info.overview)
        // Asked with a region, as TMDB wants: bare Spanish is es-MX here (the app's own es-419
        // has no TMDB tag).
        assertEquals("es-MX", info.language)
        assertTrue(http.requests.all { "language=es-MX" in it.url || "language=" !in it.url })
        // The search, then the title in Spanish with its posters; no English call.
        assertEquals(2, http.requests.size)
        assertEquals(0, http.count("language=en-US"))
    }

    // ---- another language: the English search, and the poster ---------------------------------

    /** Amélie as TMDB answers in Arabic: no Arabic title, so the French original. */
    private val amelieSearchAr = """{"results":[{"id":433763,"title":"Amelie rennt","original_title":"Amelie rennt","original_language":"de",
        "release_date":"2017-09-21","overview":"","poster_path":"/rennt.jpg"},
        {"id":194,"title":"Le Fabuleux Destin d'Amélie Poulain","original_title":"Le Fabuleux Destin d'Amélie Poulain","original_language":"fr",
        "release_date":"2001-04-25","overview":"","poster_path":"/fr-top.jpg","backdrop_path":"/a-wide.jpg"}]}"""

    private val amelieSearchEn = """{"results":[{"id":194,"title":"Amélie","original_title":"Le Fabuleux Destin d'Amélie Poulain","original_language":"fr",
        "release_date":"2001-04-25","overview":"At a tiny Parisian café...","poster_path":"/en-top.jpg","backdrop_path":"/a-wide.jpg"}]}"""

    /** The film in Arabic with its posters: French, English, wordless, a badge and a banner. */
    private val amelieLocalizedAr = """{"id":194,"title":"Le Fabuleux Destin d'Amélie Poulain","original_title":"Le Fabuleux Destin d'Amélie Poulain",
        "original_language":"fr","release_date":"2001-04-25","overview":"","poster_path":"/fr-top.jpg","backdrop_path":"/a-wide.jpg",
        "images":{"posters":[
          {"file_path":"/fr-top.jpg","iso_639_1":"fr","aspect_ratio":0.667,"width":2000,"height":3000,"vote_average":8.36,"vote_count":6},
          {"file_path":"/badge.jpg","iso_639_1":null,"aspect_ratio":1.0,"width":1000,"height":1000,"vote_average":9.0,"vote_count":3},
          {"file_path":"/banner.jpg","iso_639_1":"en","aspect_ratio":1.778,"width":1920,"height":1080,"vote_average":9.5,"vote_count":2},
          {"file_path":"/en-top.jpg","iso_639_1":"en","aspect_ratio":0.667,"width":2000,"height":3000,"vote_average":6.72,"vote_count":9},
          {"file_path":"/none.jpg","iso_639_1":null,"aspect_ratio":0.667,"width":1280,"height":1920,"vote_average":3.33,"vote_count":1}
        ]}}"""

    @Test
    fun aTitleNotFoundInTheUiLanguageIsFoundInEnglishAndShownInIt() = runBlocking {
        http.on("include_adult=false&language=ar") { amelieSearchAr }
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=ar") { amelieLocalizedAr }
        val info = (metadata(lang = "ar").lookup(query("Amelie.2001.1080p.BluRay.mkv")) as MetaResult.Found).info
        assertEquals("194", info.id)
        assertEquals("Le Fabuleux Destin d'Amélie Poulain", info.title)
        assertEquals("the overview the English search gave, with no third call", "At a tiny Parisian café...", info.overview)
        assertEquals("en-US", info.language)
        // A poster with words (UI language, then English) beats the textless one, ignoring badges and banners.
        assertEquals("https://image.tmdb.org/t/p/w342/en-top.jpg", info.posterUrl)
        val localized = http.requests.single { "movie/194" in it.url }.url
        assertTrue(localized, "append_to_response=images" in localized && "include_image_language=ar,en,null,fr" in localized)
        assertEquals(0, http.count("movie/194?language=en-US"))
    }

    @Test
    fun aPosterInTheUiLanguageComesFirst() = runBlocking {
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=ar") {
            amelieLocalizedAr.replace(""""file_path":"/none.jpg","iso_639_1":null""", """"file_path":"/ar.jpg","iso_639_1":"ar"""")
        }
        val info = (metadata(lang = "ar").lookup(query("Amelie.2001.mkv")) as MetaResult.Found).info
        assertEquals("https://image.tmdb.org/t/p/w342/ar.jpg", info.posterUrl)
    }

    private val wordlessOnlyAr = amelieLocalizedAr.replace(""""iso_639_1":"fr"""", """"iso_639_1":"ta"""").replace(""""iso_639_1":"en"""", """"iso_639_1":"ta"""")
        .replace(""""original_language":"fr"""", """"original_language":"fr","imdb_id":"tt0211915"""")

    @Test
    fun aWordlessPosterGivesWayToIMDbs() = runBlocking {
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=ar") { wordlessOnlyAr }
        http.on("omdb/tt0211915") { """{"Response":"True","Poster":"https://m.media-amazon.com/images/M/amelie.jpg"}""" }
        val info = (metadata(lang = "ar", omdbProxy = OmdbApi.PROXY_URL).lookup(query("Amelie.2001.mkv")) as MetaResult.Found).info
        assertEquals("https://m.media-amazon.com/images/M/amelie.jpg", info.posterUrl)
    }

    @Test
    fun aWordlessPosterStaysWhenIMDbHasNoneOrAnotherHost() = runBlocking {
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=ar") { wordlessOnlyAr }
        http.on("omdb/tt0211915") { """{"Response":"True","Poster":"N/A"}""" }
        val none = (metadata(lang = "ar", omdbProxy = OmdbApi.PROXY_URL).lookup(query("Amelie.2001.mkv")) as MetaResult.Found).info
        assertEquals("https://image.tmdb.org/t/p/w342/none.jpg", none.posterUrl)
    }

    @Test
    fun aPosterFromAnotherHostIsNeverTaken() = runBlocking {
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=ar") { wordlessOnlyAr }
        http.on("omdb/tt0211915") { """{"Response":"True","Poster":"https://evil.example/p.jpg"}""" }
        val info = (metadata(lang = "ar", omdbProxy = OmdbApi.PROXY_URL).lookup(query("Amelie.2001.mkv")) as MetaResult.Found).info
        assertEquals("https://image.tmdb.org/t/p/w342/none.jpg", info.posterUrl)
    }

    @Test
    fun aTitledPosterNeverAsksOMDb() = runBlocking {
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=ar") { amelieLocalizedAr }
        metadata(lang = "ar", omdbProxy = OmdbApi.PROXY_URL).lookup(query("Amelie.2001.mkv"))
        assertEquals(0, http.count("omdb"))
    }

    @Test
    fun aFailedPosterCallKeepsTheSearchsAnswer() = runBlocking {
        http.on("include_adult=false&language=ar") { amelieSearchAr }
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=ar", code = 500) { "{}" }
        val info = (metadata(lang = "ar").lookup(query("Amelie.2001.mkv")) as MetaResult.Found).info
        assertEquals("https://image.tmdb.org/t/p/w342/en-top.jpg", info.posterUrl)
        assertEquals("Amélie", info.title)
        assertEquals("en-US", info.language)
    }

    @Test
    fun englishAlsoAsksImagesForTheTitledArt() = runBlocking {
        http.on("search/movie") { amelieSearchEn }
        http.on("movie/194?language=en-US") { amelieLocalizedAr }
        val info = (metadata(lang = "en").lookup(query("Amelie.2001.mkv")) as MetaResult.Found).info
        assertEquals("https://image.tmdb.org/t/p/w342/en-top.jpg", info.posterUrl)
        val localized = http.requests.single { "movie/194" in it.url }.url
        assertTrue(localized, "append_to_response=images" in localized && "include_image_language=en,null,fr" in localized)
    }

    @Test
    fun aMissKeptBeforeTheEnglishSearchIsAskedAgain() {
        val q = query("Amelie.2001.mkv")
        assertEquals("Film|amelie|2001||||en-US|pv3", q.cacheKey("en-US"))
        assertEquals("Film|amelie|2001||||ar+en|pv3", q.cacheKey("ar"))
    }

    @Test
    fun theFilesAudioLanguagesArePartOfTheKeyOnlyWhenThereAreSome() {
        val tamil = MetaQuery(title = "Idiot", year = 2022, languages = listOf("ta"))
        val hindi = tamil.copy(languages = listOf("hi"))
        val none = tamil.copy(languages = emptyList())
        assertEquals("Film|idiot|2022||||en-US|ta|pv3", tamil.cacheKey("en-US"))
        assertEquals("Film|idiot|2022||||ar+en|hi|pv3", hindi.cacheKey("ar"))
        assertEquals("Film|idiot|2022||||en-US|pv3", none.cacheKey("en-US"))
        assertNotEquals(tamil.cacheKey("en-US"), hindi.cacheKey("en-US"))
    }

    @Test
    fun audioLanguagesInAnyOrderShareOneKey() {
        val a = MetaQuery(title = "Idiot", year = 2022, languages = listOf("ta", "hi"))
        val b = a.copy(languages = listOf("hi", "ta"))
        assertEquals("Film|idiot|2022||||en-US|hi-ta|pv3", a.cacheKey("en-US"))
        assertEquals(a.cacheKey("en-US"), b.cacheKey("en-US"))
    }

    @Test
    fun anEpisodeMissingInTheUiLanguageFallsBackToEnglish() = runBlocking {
        http.on("search/tv") { harbourSearch }
        http.on("episode/1?language=pt-BR") { """{"name":"","overview":"","still_path":null}""" }
        http.on("episode/1?language=en-US") { harbourEpisode }
        val info = (metadata(lang = "pt-BR").lookup(query("Harbour.Notes.S01E01.mkv")) as MetaResult.Found).info
        assertEquals("The Storm", info.episode?.name)
        assertEquals("The storm reaches the harbour.", info.episode?.overview)
    }

    @Test
    fun pseudoLocalesAskInEnglish() {
        val online = metadata()
        assertEquals("en-US", online.tmdbLanguage("en-XA"))
        assertEquals("en-US", online.tmdbLanguage(""))
        assertEquals("ml", online.tmdbLanguage("ml"))
        assertEquals("pt-BR", online.tmdbLanguage("pt-BR"))
    }

    @Test
    fun tmdbAlwaysGetsTheRegionalTag() {
        val online = metadata()
        // Bare Portuguese is Portugal's (Vaiana); Brazil's (Moana) needs the region.
        assertEquals("pt-BR", online.tmdbLanguage("pt"))
        assertEquals("pt-BR", online.tmdbLanguage("pt_br"))
        assertEquals("pt-PT", online.tmdbLanguage("pt-PT"))
        // TMDB has no es-419: the Latin American catalogue asks in Mexico's Spanish.
        assertEquals("es-MX", online.tmdbLanguage("es-419"))
        assertEquals("es-MX", online.tmdbLanguage("es"))
        assertEquals("es-ES", online.tmdbLanguage("es-ES"))
        assertEquals("zh-CN", online.tmdbLanguage("zh"))
        assertEquals("zh-TW", online.tmdbLanguage("zh-Hant"))
        assertEquals("zh-TW", online.tmdbLanguage("zh-TW"))
        assertEquals("fr-CA", online.tmdbLanguage("fr_ca"))
        assertEquals("de", online.tmdbLanguage("de"))
        assertEquals("en-US", online.tmdbLanguage("en-GB"))
    }

    @Test
    fun answersAreKeptPerLanguage() = runBlocking {
        http.on("search/movie") { bunnySearch }
        metadata(lang = "en").lookup(query("Big.Buck.Bunny.2008.mkv"))
        metadata(lang = "es").lookup(query("Big.Buck.Bunny.2008.mkv"))
        assertEquals(2, http.count("search/movie"))
    }

    // ---- picking among results --------------------------------------------------------------

    @Test
    fun theExactTitleAndYearIsTakenOverTheFirstResult() = runBlocking {
        http.on("search/movie") {
            """{"results":[
            {"id":1,"title":"Clap Clap","original_title":"Clap Clap","release_date":"2022-01-01","original_language":"en"},
            {"id":2,"title":"Clap","original_title":"Clap","release_date":"2021-05-01","original_language":"en"},
            {"id":3,"title":"Clap","original_title":"Clap","release_date":"2022-03-11","original_language":"te"}]}"""
        }
        val info = (metadata().lookup(query("Clap.2022.1080p.10bit.AMZN.WEBRip.Tamil-Hindi.DDP2.0.x265.HEVC.ESub-iP0OL.mkv")) as MetaResult.Found).info
        assertEquals("3", info.id)
    }

    @Test
    fun ofTwoTitlesOfOneNameAndYearTheOneInTheFilesLanguageIsTaken() = runBlocking {
        http.on("search/movie") {
            """{"results":[
            {"id":10,"title":"Governor","original_title":"Governor","release_date":"2026-02-01","original_language":"en"},
            {"id":11,"title":"Governor","original_title":"Governor","release_date":"2026-06-01","original_language":"hi"}]}"""
        }
        val info = (metadata().lookup(query("Governor (2026) Hindi 1080p WEB-DL x264 AAC.mkv")) as MetaResult.Found).info
        assertEquals("11", info.id)
    }

    @Test
    fun aNameWithNoEpisodeCodeIsFoundAsAShowWhenNoFilmMatches() = runBlocking {
        http.on("search/movie") { """{"results":[]}""" }
        http.on("search/tv") {
            """{"results":[{"id":96648,"name":"Scam 1992","original_name":"Scam 1992","first_air_date":"2020-10-09","original_language":"hi"}]}"""
        }
        val info = (metadata().lookup(query("Scam 1992 (2020) Complete Hindi 720p WEB-DL.mkv")) as MetaResult.Found).info
        assertEquals(MetaKind.Show, info.kind)
        assertEquals("96648", info.id)
    }

    @Test
    fun alternativeTitlesResolveTopTwoCandidatesOnPrimaryMissAndRejectWrongYears() = runBlocking {
        http.on("search/tv") {
            """{"results":[
                {"id":67915,"name":"Guardian: The Lonely and Great God","original_name":"쓸쓸하고 찬란하神","first_air_date":"2016-12-02","original_language":"ko"},
                {"id":2,"name":"Other Show","original_name":"Other Show","first_air_date":"2020-01-01","original_language":"en"}
            ]}"""
        }
        http.on("tv/67915/alternative_titles") { """{"id":67915,"results":[{"iso_3166_1":"KR","title":"Goblin"}]}""" }
        http.on("tv/67915/season/1/episode/1") { """{"name":"Episode 1","overview":"First."}""" }
        val goblin = (metadata().lookup(query("Goblin.S01E01.720p.mkv")) as MetaResult.Found).info
        assertEquals("67915", goblin.id)
        assertEquals("Guardian: The Lonely and Great God", goblin.title)
        assertEquals(1, http.count("alternative_titles"))

        // An alias on a film of another year is skipped, and at most 2 alternative_titles calls run across 5 candidates.
        http.requests.clear()
        http.rules.clear()
        http.on("search/movie") {
            """{"results":[
                {"id":10,"title":"Wrong Year","original_title":"Wrong Year","release_date":"2015-01-01"},
                {"id":11,"title":"First Candidate","original_title":"First Candidate","release_date":"2024-01-01"},
                {"id":12,"title":"Second Candidate","original_title":"Second Candidate","release_date":"2024-02-01"},
                {"id":13,"title":"Third Candidate","original_title":"Third Candidate","release_date":"2024-03-01"}
            ]}"""
        }
        http.on("movie/11/alternative_titles") { """{"id":11,"titles":[{"title":"Unrelated"}]}""" }
        http.on("movie/12/alternative_titles") { """{"id":12,"titles":[{"title":"Unrelated Two"}]}""" }
        http.on("movie/13/alternative_titles") { """{"id":13,"titles":[{"title":"Secret Alias"}]}""" }
        http.on("search/tv") { """{"results":[]}""" }
        val miss = metadata(cache = MetadataCache(File(dir, "alt-cap"), now = { clock })).lookup(query("Secret.Alias.2024.1080p.mkv"))
        assertEquals(MetaResult.NoMatch, miss)
        assertEquals("never more than 2 extra calls", 2, http.count("alternative_titles"))
        assertEquals("wrong year candidate 10 never asked", 0, http.count("movie/10/alternative_titles"))
    }

    @Test
    fun strippedLanguageWordRetriesWithLanguageAppendedOnMissOrFailedRuntimeConfidence() = runBlocking {
        // Film whose title ends in "English", stripped by MediaName to "Johnny" + [en].
        http.on("query=Johnny&") { """{"results":[]}""" }
        http.on("query=Johnny+English") {
            """{"results":[{"id":9486,"title":"Johnny English","original_title":"Johnny English","release_date":"2003-04-06","original_language":"en"}]}"""
        }
        val johnny = (metadata().lookup(query("Johnny.English.2003.1080p.BluRay.mkv")) as MetaResult.Found).info
        assertEquals("9486", johnny.id)
        assertEquals("Johnny English", johnny.title)

        // Yearless film with container duration: "Johnny" (130 min) fails confidence for an 88 min file, retrying "Johnny English" (88 min).
        http.requests.clear()
        http.rules.clear()
        http.on("query=Johnny&") {
            """{"results":[{"id":500,"title":"Johnny","original_title":"Johnny","release_date":"2010-01-01","original_language":"en"}]}"""
        }
        http.on("movie/500") { """{"id":500,"title":"Johnny","runtime":130,"genres":[]}""" }
        http.on("query=Johnny+English") {
            """{"results":[{"id":9486,"title":"Johnny English","original_title":"Johnny English","release_date":"2003-04-06","original_language":"en"}]}"""
        }
        http.on("movie/9486") { """{"id":9486,"title":"Johnny English","runtime":88,"genres":[]}""" }
        val online = metadata(cache = MetadataCache(File(dir, "lang-runtime"), now = { clock }))
        val yearlessWithDur = query("Johnny.English.1080p.BluRay.mkv").copy(durationSec = 88 * 60)
        val byQueryDur = (online.lookup(yearlessWithDur) as MetaResult.Found).info
        assertEquals("9486", byQueryDur.id)

        // Language-named show: bare search returns Hindi original, extra "<title> Tamil" search wins.
        http.requests.clear()
        http.rules.clear()
        http.on("query=Bigg+Boss&") {
            """{"results":[{"id":100,"name":"Bigg Boss","original_name":"Bigg Boss","first_air_date":"2006-11-03","original_language":"hi"}]}"""
        }
        http.on("query=Bigg+Boss+Tamil") {
            """{"results":[{"id":200,"name":"Bigg Boss Tamil","original_name":"Bigg Boss Tamil","first_air_date":"2017-06-25","original_language":"ta"}]}"""
        }
        val bb = (metadata(cache = MetadataCache(File(dir, "bb-ta"), now = { clock })).lookup(query("Bigg.Boss.S08E01.Tamil.mkv").showOnly()) as MetaResult.Found).info
        assertEquals("200", bb.id)
        assertEquals("Bigg Boss Tamil", bb.title)
    }

    @Test
    fun runtimeBackedYearlessFilmAcceptsSpellingVariantOnlyWhenRuntimeAgrees() = runBlocking {
        http.on("search/movie") {
            """{"results":[{"id":1122,"title":"Manjummel Boys","original_title":"Manjummel Boys","release_date":"2024-02-22","original_language":"ml"}]}"""
        }
        http.on("movie/1122") { """{"id":1122,"title":"Manjummel Boys","runtime":135}""" }
        val online = metadata(cache = MetadataCache(File(dir, "spell-dur"), now = { clock }))
        val base = query("Manjumel.Boys.Malayalam.1080p.WEB-DL.mkv")
        assertEquals(MetaResult.NoMatch, online.lookup(base))
        assertEquals(MetaResult.NoMatch, online.lookup(base.copy(durationSec = 70 * 60)))
        val matched = online.lookup(base.copy(durationSec = 135 * 60))
        assertEquals("1122", (matched as MetaResult.Found).info.id)
    }

    @Test
    fun unconfiguredFanartKeepsTheMissForADayOnly() = runBlocking {
        var fanartConfigured = false
        val routeHeaders = mapOf(TmdbRoute.ROUTE_HEADER to "1")
        http.on("movie/10378/images") { """{"logos":[]}""" }
        http.on("movie/10379/images") { """{"logos":[]}""" }
        http.on("/tmdb/fanart", headers = routeHeaders) {
            if (!fanartConfigured) {
                """{"url":null,"configured":false}"""
            } else {
                """{"url":"https://assets.fanart.tv/fanart/movies/10378/hdmovielogo/bbb.png","configured":true}"""
            }
        }
        val disk = MetadataCache(File(dir, "fanart-unconf"), now = { clock })
        val online = metadata(cache = disk, metaProxy = "https://proxy.example/tmdb")
        val film = MetaInfo(
            provider = MetaProvider.Tmdb,
            kind = MetaKind.Film,
            id = "10378",
            title = "Big Buck Bunny",
            year = 2008,
            overview = "",
            posterUrl = null,
            backdropUrl = null,
        )

        assertNull(online.logo(film))
        assertEquals(LogoAnswer(null, recent = true), disk.logo("logo5|Tmdb|Film|10378|en-US"))

        // The next run within the day asks nobody; a day later the key, set by then, is found.
        fanartConfigured = true
        clock += 23L * 60 * 60_000L
        assertNull(metadata(cache = disk, metaProxy = "https://proxy.example/tmdb").logo(film))
        clock += 2L * 60 * 60_000L
        val later = metadata(cache = disk, metaProxy = "https://proxy.example/tmdb")
        assertEquals("https://assets.fanart.tv/fanart/movies/10378/hdmovielogo/bbb.png", later.logo(film))

        // Conversely, when fanart IS configured and definitively answers null, the miss is persisted to disk.
        http.rules.clear()
        http.on("movie/10379/images") { """{"logos":[]}""" }
        http.on("/tmdb/fanart", headers = routeHeaders) { """{"url":null,"configured":true}""" }
        val noLogoFilm = film.copy(id = "10379")
        assertNull(online.logo(noLogoFilm))
        assertEquals(LogoAnswer(null), disk.logo("logo5|Tmdb|Film|10379|en-US"))
    }

    @Test
    fun edgeResolveBatchesUpToEightPerChatAndStaysSilentWhenDisabledOrPersonal() = runBlocking {
        val routeHeaders = mapOf(TmdbRoute.ROUTE_HEADER to "1")
        val resolveBodies = mutableListOf<com.tmplayer.json.JSONObject>()

        http.rules += ({ r: HttpRequest -> r.url.endsWith("/tmdb/resolve") }) to { req: HttpRequest ->
            val json = com.tmplayer.json.JSONObject(req.body ?: "{}")
            synchronized(resolveBodies) { resolveBodies += json }
            val items = json.getJSONArray("items")
            val results = com.tmplayer.json.JSONArray()
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                val name = item.optString("name")
                results.put(
                    com.tmplayer.json.JSONObject()
                        .put("match", true)
                        .put("provider", "tmdb")
                        .put("id", (5000 + i).toString())
                        .put("kind", "film")
                        .put("title", "Resolved $name")
                        .put("year", 2024)
                        .put("poster", "/poster$i.jpg")
                        .put("backdrop", "/backdrop$i.jpg")
                        .put("overview", "Verified overview $i"),
                )
            }
            HttpResponse(200, routeHeaders, com.tmplayer.json.JSONObject().put("results", results).toString().toByteArray())
        }
        http.on("search/movie") { """{"results":[]}""" }
        http.on("search/tv") { """{"results":[]}""" }

        // 1. MetaSettings.enabled = false makes ZERO network calls.
        val disabled = metadata(enabled = false, metaProxy = "https://proxy.example/tmdb")
        val offItem = com.tmplayer.data.MediaItem(
            chatId = -1_001_234_567_890L,
            messageId = 1L,
            fileId = 1,
            title = "Noisy.Title.2024.mkv",
            sizeBytes = 100_000_000L,
            durationSec = 5_400,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1,
            fileName = "Noisy.Title.2024.mkv",
        )
        assertEquals(MetaResult.Off, disabled.lookup(offItem, chatTitle = "Harbour Channel", chatKind = com.tmplayer.data.ChatKind.Channel))
        assertEquals(0, http.requests.size)

        // 2. VID_ / IMG_ / WhatsApp Video camera clips make ZERO network calls.
        val online = metadata(
            cache = MetadataCache(File(dir, "resolve-batch"), now = { clock }),
            metaProxy = "https://proxy.example/tmdb",
        )
        for (camera in listOf("VID_20241013_120000.mp4", "IMG_3936.MOV", "WhatsApp Video 2024-03-05 at 12.14.50.mp4")) {
            val camItem = offItem.copy(fileName = camera, title = camera)
            assertEquals(MetaResult.NoMatch, online.lookup(camItem, chatTitle = "Harbour Channel", chatKind = com.tmplayer.data.ChatKind.Channel))
        }
        assertEquals(0, http.count("/tmdb/resolve"))

        // 3. 8 concurrent misses in the same chat coalesce into 1 single POST /tmdb/resolve of 8 items!
        val chatA = -1_001_111_222_333L
        val eightQueries = (1..8).map { idx ->
            query("@ChannelSpam Noisy.Promo.Release.$idx.2024.1080p +91 98765 43210.mkv")
                .withChat(chatA, "@ChannelSpam Cinema Vault", com.tmplayer.data.ChatKind.Channel)
        }
        val eightResults = coroutineScope {
            eightQueries.map { q -> async { online.lookup(q) } }.map { it.await() }
        }
        assertEquals("8 concurrent misses in one chat must send 1 batch POST", 1, resolveBodies.size)
        assertEquals(8, resolveBodies[0].getJSONArray("items").length())
        // Verify PII was scrubbed before leaving the client!
        val sentJson = resolveBodies[0].toString()
        assertFalse(sentJson.contains("@ChannelSpam"))
        assertFalse(sentJson.contains("98765"))
        assertTrue(eightResults.all { it is MetaResult.Found })

        // 4. 10 concurrent misses in another chat split into 8 + 2 (2 POSTs).
        resolveBodies.clear()
        val chatB = -1_002_222_333_444L
        val tenQueries = (1..10).map { idx ->
            query("Unmatched.BatchB.Item.$idx.2023.720p.mkv").withChat(chatB, "Second Channel")
        }
        val tenResults = coroutineScope {
            tenQueries.map { q -> async { online.lookup(q) } }.map { it.await() }
        }
        assertEquals(2, resolveBodies.size)
        val batchSizes = resolveBodies.map { it.getJSONArray("items").length() }.sorted()
        assertEquals(listOf(2, 8), batchSizes)
        assertTrue(tenResults.all { it is MetaResult.Found })

        // 5. A follower coroutine cancelled during the coalescing window cancels its waiter and is omitted from the batch POST.
        resolveBodies.clear()
        val chatC = -1_003_333_444_555L
        val qKeep1 = query("Unmatched.BatchC.KeepOne.2024.1080p.mkv").withChat(chatC, "Third Channel")
        val qCancel = query("Unmatched.BatchC.CancelledFollower.2024.1080p.mkv").withChat(chatC, "Third Channel")
        val qKeep2 = query("Unmatched.BatchC.KeepTwo.2024.1080p.mkv").withChat(chatC, "Third Channel")
        coroutineScope {
            val d1 = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { online.lookup(qKeep1) }
            val dCancel = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { online.lookup(qCancel) }
            val d2 = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { online.lookup(qKeep2) }
            dCancel.cancel()
            assertTrue(d1.await() is MetaResult.Found)
            assertTrue(d2.await() is MetaResult.Found)
        }
        assertEquals(1, resolveBodies.size)
        assertEquals(2, resolveBodies[0].getJSONArray("items").length())
        assertFalse("cancelled follower must not be sent in batch", resolveBodies[0].toString().contains("CancelledFollower"))
    }

    @Test
    fun edgeResolve503DoesNotPoisonDiskCacheAndRecoversAfterRetryAfter() = runBlocking {
        var quotaExceeded = true
        val routeHeaders = mapOf(TmdbRoute.ROUTE_HEADER to "1")
        http.on("search/movie") { """{"results":[]}""" }
        http.on("search/tv") { """{"results":[]}""" }
        http.rules += ({ r: HttpRequest -> r.url.endsWith("/tmdb/resolve") }) to { _: HttpRequest ->
            if (quotaExceeded) {
                HttpResponse(
                    code = 503,
                    headers = routeHeaders + ("Retry-After" to "60") + ("Cache-Control" to "no-store"),
                    body = """{"error":"ai quota"}""".toByteArray(),
                )
            } else {
                HttpResponse(
                    code = 200,
                    headers = routeHeaders,
                    body = """{"results":[{"match":true,"provider":"tmdb","id":"7744","kind":"film","title":"Harbour Dawn","year":2024,"poster":"/dawn.jpg","backdrop":null,"overview":"A coastal morning."}]}""".toByteArray(),
                )
            }
        }

        val disk = MetadataCache(File(dir, "resolve-503"), now = { clock })
        val online = metadata(cache = disk, metaProxy = "https://proxy.example/tmdb")
        val q = query("Noisy.Quota.Test.2024.1080p.mkv")

        assertEquals(MetaResult.Unavailable, online.lookup(q))
        assertEquals(1, http.count("/tmdb/resolve"))
        // Not remembered as "nothing matched": the tile goes on asking.
        assertNull(online.peek(q))

        // Disk cache MUST NOT be poisoned by a 503 Retry-After response!
        val freshReader = metadata(cache = disk, metaProxy = "https://proxy.example/tmdb")
        assertNull("503 from /tmdb/resolve must never persist a 7-day miss to disk", freshReader.cachedAnswer(q))

        // During the 60s Retry-After pause, another lookup does not hammer /tmdb/resolve.
        val second = query("Another.Noisy.Quota.2024.1080p.mkv")
        assertEquals(MetaResult.Unavailable, online.lookup(second))
        assertNull(online.peek(second))
        assertEquals("must stay paused during Retry-After", 1, http.count("/tmdb/resolve"))

        // Advance past 60s Retry-After and lift quota: original query resolves and caches!
        clock += 61_000L
        quotaExceeded = false
        val recovered = online.lookup(q)
        assertTrue("expected Found after Retry-After, got $recovered", recovered is MetaResult.Found)
        assertEquals("7744", (recovered as MetaResult.Found).info.id)
        assertTrue(freshReader.cachedAnswer(q) is MetaResult.Found)
    }

    @Test
    fun edgeResolveExcludesPrivateUserChatTitlesAndWorksKeylessForFdroid() = runBlocking {
        val routeHeaders = mapOf(TmdbRoute.ROUTE_HEADER to "1")
        val receivedPayloads = mutableListOf<String>()
        http.on("tv/555/season/1") { """{"episodes":[{"episode_number":1,"name":"Pilot","overview":"First day."}]}""" }
        http.rules += ({ r: HttpRequest -> r.url.endsWith("/tmdb/resolve") }) to { req: HttpRequest ->
            val body = req.body.orEmpty()
            receivedPayloads += body
            HttpResponse(
                code = 200,
                headers = routeHeaders,
                body = """{"results":[{"match":true,"provider":"tmdb","id":"555","kind":"show","title":"Harbour Notes","year":2022,"poster":"/harbour.jpg","backdrop":"/harbourWide.jpg","overview":"Coastal drama."}]}""".toByteArray(),
            )
        }

        // Keyless F-Droid configuration (`key = ""` with `metaProxy` enabled)!
        val fdroidOnline = metadata(
            key = "",
            cache = MetadataCache(File(dir, "resolve-fdroid"), now = { clock }),
            metaProxy = "https://proxy.example/tmdb",
        )

        // 1:1 private user chat (`chatId > 0`, `ChatKind.Direct`): bare S01E01 NEVER sends private person's name!
        val privateBare = com.tmplayer.data.MediaItem(
            chatId = 987_654_321L,
            messageId = 10L,
            fileId = 1,
            title = "S01E01.1080p.mkv",
            sizeBytes = 200_000_000L,
            durationSec = 2_700,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1,
            fileName = "S01E01.1080p.mkv",
        )
        assertEquals(
            MetaResult.NoMatch,
            fdroidOnline.lookup(privateBare, chatTitle = "Alice Private", chatKind = com.tmplayer.data.ChatKind.Direct, showOnly = true),
        )
        assertEquals(0, receivedPayloads.size)

        // Also when a named noisy file in a 1:1 private chat resolves via /tmdb/resolve, `chat` field MUST be omitted!
        val privateNamed = privateBare.copy(messageId = 11L, fileName = "Noisy.Harbour.Notes.S01E01.mkv", title = "Noisy.Harbour.Notes.S01E01.mkv")
        val namedFound = fdroidOnline.lookup(privateNamed, chatTitle = "Alice Private", chatKind = com.tmplayer.data.ChatKind.Direct, showOnly = true)
        assertTrue(namedFound is MetaResult.Found)
        assertEquals(1, receivedPayloads.size)
        assertFalse("1:1 private chat title must never leave the device", receivedPayloads[0].contains("Alice"))
        assertFalse(receivedPayloads[0].contains("\"chat\""))

        // Public/broadcast channel (`chatId < -1_000_000_000_000L`, `ChatKind.Channel`): bare S01E01 includes scrubbed channel title!
        receivedPayloads.clear()
        val channelBare = privateBare.copy(chatId = -1_001_234_567_890L, messageId = 12L)
        val channelFound = fdroidOnline.lookup(
            channelBare,
            chatTitle = "@HarbourOfficial Harbour Notes +91 98765 43210",
            chatKind = com.tmplayer.data.ChatKind.Channel,
            showOnly = true,
        )
        assertTrue("expected Found for channel bare S01E01 on F-Droid keyless build", channelFound is MetaResult.Found)
        val info = (channelFound as MetaResult.Found).info
        assertEquals("555", info.id)
        assertEquals("https://image.tmdb.org/t/p/w342/harbour.jpg", info.posterUrl)
        assertEquals(1, receivedPayloads.size)
        assertTrue(receivedPayloads[0].contains("Harbour Notes"))
        assertFalse(receivedPayloads[0].contains("@HarbourOfficial"))
        assertFalse(receivedPayloads[0].contains("98765"))
    }

    @Test
    fun t19ShowWithYearInTitleRetriesOnceOnMissWhileLaterSeasonYearStaysIntact() = runBlocking {
        http.on("query=Scam&") { """{"results":[]}""" }
        http.on("query=Scam+1992") {
            """{"results":[{"id":9201,"name":"Scam 1992: The Harshad Mehta Story","original_name":"Scam 1992","first_air_date":"2020-10-09","poster_path":"/scam.jpg"}]}"""
        }
        val scam = (metadata().lookup(query("Scam.1992.S01E01.1080p.mkv")) as MetaResult.Found).info
        assertEquals("9201", scam.id)

        // Loki 2023 S02E01 matches on the primary search and never issues a "Loki 2023" search.
        http.on("query=Loki&first_air_date_year=2023") { """{"results":[]}""" }
        http.on("query=Loki&") {
            """{"results":[{"id":84958,"name":"Loki","original_name":"Loki","first_air_date":"2021-06-09","poster_path":"/loki.jpg"}]}"""
        }
        val loki = (metadata().lookup(query("Loki.2023.S02E01.1080p.mkv")) as MetaResult.Found).info
        assertEquals("84958", loki.id)
        assertEquals(0, http.count("query=Loki+2023"))
    }

    @Test
    fun t117SeasonNumberInTitleRetriesBaseShowWhenShowHasEnoughSeasons() = runBlocking {
        http.on("query=Mirzapur+3") { """{"results":[]}""" }
        http.on("query=Mirzapur&") {
            """{"results":[{"id":84105,"name":"Mirzapur","original_name":"Mirzapur","first_air_date":"2018-11-16","poster_path":"/m.jpg"}]}"""
        }
        http.on("tv/84105?language=en-US&include_video_language=") {
            """{"id":84105,"number_of_seasons":3,"seasons":[{"season_number":1,"episode_count":9},{"season_number":2,"episode_count":10},{"season_number":3,"episode_count":10}]}"""
        }
        http.on("tv/84105/season/3/episode/1") {
            """{"name":"Tetua","overview":"Season 3 opener.","still_path":"/s3e1.jpg"}"""
        }
        val mirzapur = (metadata().lookup(query("Mirzapur 3 Episode 1.mkv")) as MetaResult.Found).info
        assertEquals("84105", mirzapur.id)
        assertEquals(3, mirzapur.episode?.season)
        assertEquals(1, mirzapur.episode?.number)
        assertEquals("Tetua", mirzapur.episode?.name)

        // Ben 10 matches directly as "Ben 10" and stays S1E4.
        http.on("query=Ben+10") {
            """{"results":[{"id":4686,"name":"Ben 10","original_name":"Ben 10","first_air_date":"2005-12-27","poster_path":"/b10.jpg"}]}"""
        }
        http.on("tv/4686/season/1/episode/4") {
            """{"name":"Permanent Retirement","overview":"","still_path":"/b10s1e4.jpg"}"""
        }
        val ben10 = (metadata().lookup(query("Ben 10 Episode 4.mkv")) as MetaResult.Found).info
        assertEquals(1, ben10.episode?.season)
        assertEquals(4, ben10.episode?.number)

        // Parse time never splits "Stree 2".
        assertEquals("Stree 2", com.tmplayer.data.MediaName.parse("Stree 2 2024.mkv").title)
    }

    @Test
    fun t129MetaQueryUsesGroupInferredSeasonWhenUnique() {
        val s2Siblings = listOf(
            com.tmplayer.data.MediaName.parse("Indias.Got.Latent.S02E01.mkv"),
            com.tmplayer.data.MediaName.parse("Indias.Got.Latent.S02E10.mkv"),
        )
        val inferred = MetaQuery.inferSeason(9, s2Siblings)
        assertEquals(2, inferred)
        val q = MetaQuery.of("Indias Got Latent Episode 9.mkv", inferredSeason = inferred)!!
        assertEquals(2, q.season)
        assertEquals(9, q.episode)

        // Two seasons both covering episode 9 -> ambiguous -> stays season 1.
        val ambiguous = s2Siblings + listOf(
            com.tmplayer.data.MediaName.parse("Indias.Got.Latent.S01E01.mkv"),
            com.tmplayer.data.MediaName.parse("Indias.Got.Latent.S01E10.mkv"),
        )
        assertNull(MetaQuery.inferSeason(9, ambiguous))
        val fallback = MetaQuery.of("Indias Got Latent Episode 9.mkv", inferredSeason = MetaQuery.inferSeason(9, ambiguous))!!
        assertEquals(1, fallback.season)
    }

    private companion object {
        val L_KEY_REFUSED: String get() = com.tmplayer.i18n.L.metadataKeyAppRefused
    }
}
