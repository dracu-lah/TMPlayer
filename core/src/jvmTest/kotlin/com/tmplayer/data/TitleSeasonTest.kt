package com.tmplayer.data

import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetaResult
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import java.net.URLDecoder
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A file that names no season, whose title is TMDB's own name of season 2, is season 2. */
class TitleSeasonTest {

    private fun file(message: Long, name: String, chat: Long = 1) = MediaItem(
        chatId = chat, messageId = message, fileId = message.toInt(), title = name, sizeBytes = (200 + message) shl 20,
        durationSec = 1400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = message.toInt(), fileName = name,
    )

    private val first = (1..23).map { file(it.toLong(), "Clannad - %02d.mp4".format(it)) }
    private val after = (1..25).map { file(100L + it, "Clannad after story - %02d.mp4".format(it)) }

    private val asked = java.util.Collections.synchronizedList(mutableListOf<String>())

    /** One TMDB show of two named seasons of 23 and 22 episodes, found by its other title too. */
    private inner class Fake : HttpTransport {
        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = URLDecoder.decode(request.url, "UTF-8")
            asked += url
            val episode = Regex("""/tv/24835/season/(\d+)/episode/(\d+)""").find(url)
            val body = when {
                episode != null -> {
                    val (season, number) = episode.destructured
                    if (number.toInt() > if (season == "1") 23 else 22) return HttpResponse(404, body = "{}".toByteArray())
                    """{"name":"S$season E$number"}"""
                }
                "search/tv" in url && "clannad" in url.lowercase() ->
                    """{"results":[{"id":24835,"name":"Clannad","original_name":"Clannad","first_air_date":"2007-10-05"}]}"""
                "alternative_titles" in url -> """{"results":[{"title":"CLANNAD AFTER STORY"}]}"""
                "/tv/24835?" in url ->
                    """{"id":24835,"name":"Clannad","original_name":"Clannad","first_air_date":"2007-10-05",
                    "seasons":[{"season_number":1,"name":"Clannad","episode_count":23},{"season_number":2,"name":"Clannad: After Story","episode_count":22}]}"""
                else -> """{"results":[]}"""
            }
            return HttpResponse(200, body = body.toByteArray())
        }
    }

    private fun online(): OnlineMetadata {
        val dir = Files.createTempDirectory("tm-season").toFile()
        val store = MetadataStore(java.io.File(dir, "metadata.properties"))
        store.update { it.copy(enabled = true) }
        var clock = 1_800_000_000_000L
        return OnlineMetadata("key", store, MetadataCache(java.io.File(dir, "cache"), now = { clock }), "test", Fake(), { clock }, { clock += it }, { "en" })
            .also { OnlineMetadata.current = it }
    }

    private fun matched(items: List<MediaItem>): OnlineMetadata = online().also { online ->
        runBlocking { items.forEach { online.lookup(VideoCorrections.queryOf(it)!!) } }
    }

    private fun shows(items: List<MediaItem>): List<Series> =
        SeriesShelf.arrange(items.sortedWith(FeedMerge.newestFirst)).filterIsInstance<ShelfEntry.Show>().map { it.series }.sortedBy { it.key }

    @After
    fun clear() {
        OnlineMetadata.current = null
        VideoCorrections.set(emptyMap())
    }

    @Test
    fun `the sequel is season two of its own card, the first stays season one`() {
        matched(first + after)
        val (one, two) = shows(first + after)
        assertEquals("clannad" to "clannad after story", one.key to two.key)
        assertEquals(listOf(1) to 23, one.seasons.map { it.number } to one.episodeCount)
        assertEquals(listOf(2) to 25, two.seasons.map { it.number } to two.episodeCount)
        assertNull(one.titleSeason)
        assertEquals(2, two.titleSeason)
        // A search that brings older files keeps the season.
        val merged = SeriesFill.merge(shows(after.drop(5)).single(), after)
        assertEquals(listOf(2) to 25, merged.seasons.map { it.number } to merged.episodeCount)
    }

    @Test
    fun `both cards stay on a shared listing, and one show in two chats is still one`() {
        val other = after.map { it.copy(chatId = 2) }
        matched(first + after)
        val entries = shows(first + after).map { ShelfEntry.Show(it) }
        assertEquals(2, SameTitle.dedupe(entries).size)
        assertEquals(2, SameTitle.dedupe(entries.reversed()).size)
        val twice = (shows(after) + shows(other)).map { ShelfEntry.Show(it) }
        assertEquals(1, SameTitle.dedupe(twice).size)
    }

    @Test
    fun `a card moved to season two by its title folds with the files and packs that say season two`() {
        val named = (1..3).map { file(200L + it, "Clannad S02E%02d.mp4".format(it), chat = 2) }
        val pack = file(300, "Clannad S02 Complete.zip", chat = 3)
        val one = (1..3).map { file(400L + it, "Clannad S01E%02d.mp4".format(it), chat = 4) }
        matched(after + named + pack + one)
        val titled = ShelfEntry.Show(shows(after).single())
        for (other in listOf(shows(named).single(), shows(named + pack).single(), shows(one + named).single())) {
            assertNull(other.titleSeason)
            assertEquals(1, SameTitle.dedupe(listOf(titled, ShelfEntry.Show(other))).size)
            assertEquals(1, SameTitle.dedupe(listOf(ShelfEntry.Show(other), titled)).size)
        }
        assertEquals(2, SameTitle.dedupe(listOf(titled, ShelfEntry.Show(shows(one).single()))).size)
    }

    @Test
    fun `an answer kept before seasons were named is asked again, once`() = runBlocking {
        val dir = Files.createTempDirectory("tm-season-old").toFile()
        val answers = java.io.File(dir, "cache/answers")
        var clock = 1_800_000_000_000L
        fun launch(): OnlineMetadata {
            val store = MetadataStore(java.io.File(dir, "metadata.properties"))
            store.update { it.copy(enabled = true) }
            return OnlineMetadata("key", store, MetadataCache(java.io.File(dir, "cache"), now = { clock }), "test", Fake(), { clock }, { clock += it }, { "en" })
                .also { OnlineMetadata.current = it }
        }
        val show = VideoCorrections.queryOf(after[0])!!.showOnly()
        val own = VideoCorrections.queryOf(first[0])!!.showOnly()
        launch().let { it.lookup(show); it.lookup(own) }
        // As an earlier build left them.
        answers.listFiles()!!.forEach { file ->
            val json = com.tmplayer.json.JSONObject(file.readText())
            json.remove("seasonsRead")
            json.getJSONObject("info").remove("titleSeason")
            file.writeText(json.toString())
        }
        asked.clear()
        val online = launch()
        online.lookup(own)
        assertEquals("the show's own name is no season's", emptyList<String>(), asked.toList())
        assertEquals(2, (online.lookup(show) as MetaResult.Found).info.titleSeason)
        asked.clear()
        launch().lookup(show)
        assertEquals(emptyList<String>(), asked.toList())
    }

    @Test
    fun `the episodes of the sequel ask season two, and past its end keep their names`() = runBlocking {
        val online = online()
        suspend fun episode(item: MediaItem) = (online.lookup(VideoCorrections.queryOf(item)!!) as MetaResult.Found).info.episode
        val got = episode(after[0])!!
        assertEquals("S2 E1", got.name)
        assertEquals(1 to 1, got.season to got.number)
        assertNull(episode(after[22]))
        assertEquals("S1 E1", episode(first[0])!!.name)
        val written = file(500, "Clannad after story S01E01.mp4")
        assertEquals("S1 E1", episode(written)!!.name)
        // Either order: the two never share one answer.
        assertEquals("S2 E1", episode(after[0])!!.name)
        assertEquals("S2 E1", (online.peek(VideoCorrections.queryOf(after[0])!!) as MetaResult.Found).info.episode!!.name)
        val other = online()
        other.lookup(VideoCorrections.queryOf(written)!!)
        assertEquals("S2 E1", (other.lookup(VideoCorrections.queryOf(after[0])!!) as MetaResult.Found).info.episode!!.name)
    }

    @Test
    fun `a file that names a season, a wrong match and lookups off change nothing`() {
        val named = file(500, "Clannad after story S01E26.mp4")
        matched(after + named)
        assertEquals(listOf(1), shows(after + named).single().seasons.map { it.number })
        VideoCorrections.set(mapOf(after.last().id to VideoCorrection(wrongMatch = true)))
        assertEquals(listOf(1), shows(after).single().seasons.map { it.number })
        VideoCorrections.set(emptyMap())
        OnlineMetadata.current = null
        assertEquals(listOf(1), shows(after).single().seasons.map { it.number })
    }

    @Test
    fun `watched marks and the next episode survive the season changing`() {
        val before = shows(after).single()
        matched(after)
        val later = shows(after).single()
        assertEquals(2, later.titleSeason)
        val seen = after.take(3).map { it.id }.toSet()
        fun progress(series: Series) = SeriesShelf.progress(series, { it.id in seen }, { 0f })
        assertEquals(3, progress(later).watched)
        assertEquals(progress(before).next!!.item.id, progress(later).next!!.item.id)
        assertEquals(before.key, later.key)
        assertEquals(before.episodes.map { it.item.progressKey }, later.episodes.map { it.item.progressKey })
    }

    @Test
    fun `what was saved of a file stays its own when the title moves it to season two`() {
        fun keys(item: MediaItem) = listOf(
            SeriesShelf.sameVideoKey(item), item.progressKey, VideoCorrections.queryOf(item),
            com.tmplayer.online.UserSkipMarks.seasonKeyOf(item), EpisodeNeighbours.tagOf(item),
        )
        val before = after.map(::keys)
        matched(after)
        assertEquals(before, after.map(::keys))
        val seen = after.take(3).map { WatchedRecord(it.chatId, it.messageId, it.fileId, it.title, "c", it.sizeBytes, it.durationSec, 1_800_000_000_000L + it.messageId, false, it.fileName) }
        val reached = NewEpisodes.inProgress(emptyList(), seen).single()
        val rows = UpNext.cards(listOf(reached), mapOf(reached.key to after), emptyList(), seen, now = 1_800_000_001_000L)
        assertEquals(listOf(after[3].messageId), rows.map { it.messageId })
    }

    @Test
    fun `the listing is told once when the answer arrives`() = runBlocking {
        val online = online()
        assertEquals(0, SameTitle.joinStamp(after))
        val before = online.filmsBrought.value
        online.lookup(VideoCorrections.queryOf(after.last())!!.showOnly())
        assertEquals(true, online.filmsBrought.value > before)
        val stamp = SameTitle.joinStamp(after)
        assertEquals(false, stamp == 0)
        assertEquals(stamp, SameTitle.joinStamp(after))
    }

    @Test
    fun `the season is kept with the answer, and a bad one is dropped`() {
        val info = MetaInfo(MetaProvider.Tmdb, "24835", MetaKind.Show, "Clannad", titleSeason = 2)
        assertEquals(2, MetaInfo.fromJson(info.toJson())!!.titleSeason)
        for (bad in listOf<Any>(0, -1, 9999, "two")) {
            assertNull(MetaInfo.fromJson(info.toJson().put("titleSeason", bad))!!.titleSeason)
        }
    }
}
