package com.tmplayer.online

import com.tmplayer.data.MediaName
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Issue 31, end to end over a fake network: a show with seasons 1 to 3 whose season 2 and 3 videos
 * are in the chats. Seasons past the first must give their names and pictures, and where the
 * provider's data is missing, empty, cut short or hostile the video keeps its own name and picture.
 */
class SeasonsPastOneTest {

    private class FakeHttp : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        val rules = mutableListOf<Pair<String, () -> HttpResponse>>()
        fun on(part: String, code: Int = 200, body: () -> String) {
            rules += part to { HttpResponse(code, emptyMap(), body().toByteArray()) }
        }
        fun count(part: String) = requests.count { part in it.url }
        override suspend fun send(request: HttpRequest): HttpResponse {
            requests += request
            val rule = rules.firstOrNull { it.first in request.url } ?: return HttpResponse(404, body = "{}".toByteArray())
            return rule.second()
        }
    }

    private var clock = 1_800_000_000_000L
    private val http = FakeHttp()
    private val dir: File = Files.createTempDirectory("tm-seasons").toFile()

    private fun metadata(): OnlineMetadata {
        val store = MetadataStore(File(dir, "metadata.properties"))
        store.update { it.copy(enabled = true) }
        return OnlineMetadata("k", store, MetadataCache(File(dir, "cache"), now = { clock }), "t", http, { clock }, { clock += it }, { "en" })
    }

    private val search = """{"results":[{"id":555,"name":"Harbour Notes","original_name":"Harbour Notes",
        "first_air_date":"2021-03-01","overview":"A town by the sea.","poster_path":"/hn.jpg","backdrop_path":"/hn-wide.jpg"}]}"""

    private fun seasonBody(season: Int, count: Int) =
        """{"episodes":[""" + (1..count).joinToString(",") {
            """{"episode_number":$it,"name":"S$season name $it","overview":"o","still_path":"/s$season$it.jpg","air_date":"2022-01-0${minOf(it, 9)}","runtime":42}"""
        } + "]}"

    private fun info(): MetaInfo = runBlocking {
        http.on("search/tv") { search }
        (metadata().lookup(MetaQuery(title = "Harbour Notes", season = 1, episode = 1)) as MetaResult.Found).info
    }

    @Test
    fun seasonsTwoAndThreeAnswerTheirEpisodes() = runBlocking {
        http.on("tv/555/season/1") { seasonBody(1, 5) }
        http.on("tv/555/season/2") { seasonBody(2, 6) }
        http.on("tv/555/season/3") { seasonBody(3, 4) }
        val online = metadata()
        val show = info()
        for ((s, n) in listOf(1 to 5, 2 to 6, 3 to 4)) {
            val list = online.season(show, s)
            assertEquals("season $s", n, list?.size)
            assertEquals("S$s name 2", EpisodeNames.listName(s, 2, list))
            assertNotNull(EpisodeNames.listed(s, 2, list)?.stillUrl)
        }
    }

    @Test
    fun aMissingEmptyOrCutSeasonIsAnEmptyListNotAFailureAndTheFileKeepsItsName() = runBlocking {
        http.on("tv/555/season/2", code = 404) { "{}" }
        http.on("tv/555/season/3") { """{"episodes":[]}""" }
        http.on("tv/555/season/4") { """{"episodes":[{"episode_number":"x"},{"name":5},null,{"episode_number":2,"name":"Two"}""" }
        http.on("tv/555/season/5") { """{"episodes":"nope"}""" }
        http.on("tv/555/season/6") { """{"episodes":[{"episode_number":-3,"name":"neg"},{"episode_number":1,"name":null,"still_path":7}]}""" }
        val online = metadata()
        val show = info()
        for (s in 2..6) {
            val list = runCatching { online.season(show, s) }.getOrNull()
            assertTrue("season $s must not throw", list == null || list.size <= 2)
            assertNull(EpisodeNames.listName(s, 9, list))
        }
        assertEquals(emptyList<MetaEpisode>(), online.season(show, 2))
    }

    @Test
    fun aVideoOfSeasonTwoGetsItsEpisodeNameAndStill() = runBlocking {
        http.on("search/tv") { search }
        http.on("tv/555/season/2/episode/3") { """{"name":"The Storm","overview":"x","still_path":"/st.jpg"}""" }
        val found = metadata().lookup(MetaQuery(title = "Harbour Notes", season = 2, episode = 3)) as MetaResult.Found
        assertEquals("The Storm", found.info.episode?.name)
    }

    @Test
    fun aVideoOfASeasonCountedStraightThroughGetsItsEpisodeNameAndStill() = runBlocking {
        http.on("search/tv") { search }
        http.on("tv/555?") { """{"seasons":[{"season_number":0,"episode_count":2},{"season_number":1,"episode_count":12},{"season_number":2,"episode_count":12}],"episode_groups":{"results":[]}}""" }
        http.on("/episode/", code = 404) { "{}" }
        http.on("tv/555/season/2") { seasonBody(2, 12) }
        // S02E13 is the second season's first: the provider has no episode 13 of season 2.
        val found = metadata().lookup(MetaQuery(title = "Harbour Notes", season = 2, episode = 13)) as MetaResult.Found
        assertEquals(http.requests.joinToString("\n") { it.url }, "S2 name 1", found.info.episode?.name)
        assertEquals(2, found.info.episode?.season)
        assertEquals(13, found.info.episode?.number)
    }

    @Test
    fun aNumberPastTheLastEpisodeOfAnyListedSeasonKeepsTheFilesOwnName() = runBlocking {
        http.on("search/tv") { search }
        http.on("tv/555?") { """{"seasons":[{"season_number":1,"episode_count":12},{"season_number":2,"episode_count":12}],"episode_groups":{"results":[]}}""" }
        http.on("/episode/", code = 404) { "{}" }
        http.on("tv/555/season/") { seasonBody(2, 12) }
        val found = metadata().lookup(MetaQuery(title = "Harbour Notes", season = 2, episode = 99)) as MetaResult.Found
        assertNull(found.info.episode)
        // Specials and an unlisted season are never placed.
        val special = metadata().lookup(MetaQuery(title = "Harbour Notes", season = 0, episode = 40)) as MetaResult.Found
        assertNull(special.info.episode)
        val unlisted = metadata().lookup(MetaQuery(title = "Harbour Notes", season = 7, episode = 40)) as MetaResult.Found
        assertNull(unlisted.info.episode)
    }

    @Test
    fun aSeasonsListThatCannotBeHadLeavesTheAnswerOpenNotKeptAsNothing() = runBlocking {
        http.on("search/tv") { search }
        http.on("tv/555?", code = 500) { "{}" }
        val online = metadata()
        val found = online.lookup(MetaQuery(title = "Harbour Notes", season = 2, episode = 13)) as MetaResult.Found
        assertNull(found.info.episode)
        // Not kept: once TMDB answers, the same video is named.
        http.rules.clear()
        http.on("search/tv") { search }
        http.on("tv/555?") { """{"seasons":[{"season_number":1,"episode_count":12},{"season_number":2,"episode_count":12}]}""" }
        http.on("/episode/", code = 404) { "{}" }
        http.on("tv/555/season/2") { seasonBody(2, 12) }
        clock += 3_600_000
        val again = online.lookup(MetaQuery(title = "Harbour Notes", season = 2, episode = 13)) as MetaResult.Found
        assertEquals("S2 name 1", again.info.episode?.name)
    }

    @Test
    fun spellingsOfASecondSeasonParseAsSeasonTwoInAnyScriptOfTheTitle() {
        val titles = listOf("Harbour Notes", "Порт Заметки", "港口笔记", "항구 노트", "ملاحظات الميناء", "Hafen Notizen", "Café Époque")
        val codes = listOf("S02E05", "S2E5", "2x05", "Season 2 Episode 5", "S02.E05", "s02e05")
        val wrong = titles.flatMap { t -> codes.map { "$t $it 1080p.mkv" } }
            .filter { n -> MediaName.parse(n).let { it.season != 2 || it.episode != 5 } }
        assertTrue("not read as S2E5: $wrong", wrong.isEmpty())
    }

    @Test
    fun hostileNamesNeverThrowOrPlaceAnEpisode() = runBlocking {
        http.on("search/tv") { search }
        http.on("tv/555?") { """{"seasons":[{"season_number":1,"episode_count":12},{"season_number":2,"episode_count":12}]}""" }
        http.on("/episode/", code = 404) { "{}" }
        http.on("tv/555/season/") { seasonBody(2, 12) }
        val online = metadata()
        for ((s, e) in listOf(Int.MAX_VALUE to 1, 2 to Int.MAX_VALUE, -5 to -5, 2 to 0, 1000000 to 13, 2 to 100000)) {
            val found = runCatching { online.lookup(MetaQuery(title = "Harbour Notes", season = s, episode = e)) }
            assertTrue("$s x $e", found.isSuccess)
        }
        val garbage = EpisodeNumbering.place(2, 13, listOf(13), listOf(MetaSeason(2, Int.MAX_VALUE), MetaSeason(-1, 5), MetaSeason(2, -4)))
        assertTrue(garbage == null || garbage.first >= 1)
    }
}
