package com.tmplayer.online

import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.VideoCorrections
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The limits on the only requests New releases makes: a show's episode dates. */
class EpisodeDatesTest {

    /** 1 January 2027. */
    private val today = 20_819
    private var clock = today * MetaKeep.DAY_MS + 1
    private val dir = Files.createTempDirectory("tm-dates").toFile()
    private val asked = mutableListOf<String>()
    private var code = 200
    private var episodes = 3
    private var inFlight = 0
    private var most = 0

    private val http = HttpTransport { request ->
        asked += request.url
        most = maxOf(most, ++inFlight)
        delay(5)
        inFlight--
        val seasons = Regex("""season/(\d+)""").findAll(request.url).map { it.groupValues[1].toInt() }.toList()
        val body = seasons.joinToString(",", "{", "}") { season ->
            val list = (1..episodes).joinToString(",") { """{"episode_number":$it,"air_date":"2026-12-20"}""" }
            """"season/$season":{"episodes":[$list]}"""
        }
        HttpResponse(code, body = body.toByteArray())
    }

    private fun metadata(enabled: Boolean = true): OnlineMetadata {
        val store = MetadataStore(File(dir, "metadata.properties"))
        store.update { it.copy(enabled = enabled) }
        return OnlineMetadata(
            buildKey = "build-key",
            store = store,
            cache = MetadataCache(File(dir, "cache"), now = { clock }),
            appVersion = "test",
            http = http,
            now = { clock },
            sleep = { clock += it },
            language = { "en" },
        )
    }

    @Before
    fun fresh() {
        PlayPolicy.storeBuild = false
        LibraryIndex.genresOn = true
        LibraryIndex.loader = null
        LibraryIndex.switchTo(Accounts.stamp)
        LibraryIndex.clear()
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
    }

    @After
    fun tidy() {
        LibraryIndex.clear()
        dir.deleteRecursively()
    }

    private fun episode(show: Int, number: Int, daysAgo: Int = 2, season: Int = 1) = MediaItem(
        chatId = 1, messageId = show * 100_000L + season * 1_000 + number, fileId = 1, title = "",
        sizeBytes = 900_000_000, durationSec = 2_400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = (today - daysAgo) * 86_400, fileName = "Harbour Lights ${'A' + show}.S%02dE%02d.mkv".format(season, number),
    )

    /** A match kept on this device, as the show's cover leaves one. */
    private fun matched(item: MediaItem, id: String, released: Int? = 10_000) {
        val query = VideoCorrections.queryOf(item)!!.showOnly()
        val info = MetaInfo(MetaProvider.Tmdb, id, MetaKind.Show, query.title, released = released)
        MetadataCache(File(dir, "cache"), now = { clock }).putAnswer(query.cacheKey("en-US"), MetaResult.Found(info))
    }

    private fun shows(count: Int) {
        val items = (0 until count).map { episode(it, 1) }
        items.forEachIndexed { i, item -> matched(item, "$i") }
        LibraryIndex.note(items)
    }

    private suspend fun OnlineMetadata.ask(weak: Boolean = false) =
        askEpisodeDates(LibraryIndex.recentShows(setOf(1L), EpisodeDates.RECENT_DAYS, today), weak)

    private suspend fun aired(item: MediaItem) =
        LibraryIndex.recentShows(setOf(1L), 400, today).flatten().first { it.id == item.id }.aired

    @Test
    fun `a long runner's new episode is dated by one request and then stands in the row`() = runBlocking {
        val old = episode(0, 1, daysAgo = 300)
        val new = episode(0, 2)
        matched(new, "7")
        LibraryIndex.note(listOf(old, new))
        assertTrue(LibraryIndex.releases(setOf(1L), today = today).isEmpty())
        assertEquals(EpisodeDates.Outcome.Learnt, metadata().ask())
        assertEquals(1, asked.size)
        assertTrue(asked.single().contains("tv/7?") && asked.single().contains("season/1"))
        assertEquals(releaseDay("2026-12-20"), aired(new))
        assertEquals(1, LibraryIndex.releases(setOf(1L), today = today).size)
    }

    @Test
    fun `a show is asked once a week`() = runBlocking {
        val online = metadata()
        shows(1)
        online.ask()
        // An episode TMDB did not list: still undated, but no second request this week.
        LibraryIndex.note(listOf(episode(0, 9)))
        assertEquals(EpisodeDates.Outcome.Nothing, online.ask())
        assertEquals(1, asked.size)
        clock += MetaKeep.EPISODE_DAYS_TTL_MS + MetaKeep.DAY_MS
        online.ask()
        assertEquals(2, asked.size)
    }

    @Test
    fun `eight requests a day, four on a weak television`() = runBlocking {
        shows(12)
        val online = metadata()
        repeat(4) { assertEquals(EpisodeDates.Outcome.Learnt, online.ask(weak = true)) }
        assertEquals(EpisodeDates.Outcome.Spent, online.ask(weak = true))
        assertEquals(4, asked.size)
        repeat(4) { online.ask() }
        assertEquals(EpisodeDates.Outcome.Spent, online.ask())
        assertEquals(8, asked.size)
        clock += MetaKeep.DAY_MS
        assertEquals(EpisodeDates.Outcome.Learnt, online.ask())
    }

    @Test
    fun `a failed answer counts, is not retried, and the count survives a restart`() = runBlocking {
        shows(12)
        code = 500
        val first = metadata()
        repeat(4) { first.ask(weak = true) }
        assertEquals("one request each, no second try", 4, asked.size)
        assertEquals(4, asked.map { it.substringBefore('?') }.toSet().size)
        assertEquals(EpisodeDates.Outcome.Spent, metadata().ask(weak = true))
        assertEquals(4, asked.size)
    }

    @Test
    fun `posters and online titles off asks nothing`() = runBlocking {
        shows(2)
        assertEquals(EpisodeDates.Outcome.Nothing, metadata(enabled = false).ask())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `only the shows the plan names are asked about`() = runBlocking {
        val newPremiere = episode(0, 1)
        val quiet = episode(1, 1, daysAgo = 31)
        val unmatched = episode(2, 1)
        matched(newPremiere, "1", released = today - 300)
        matched(quiet, "2")
        LibraryIndex.note(listOf(newPremiere, quiet, unmatched))
        assertEquals(EpisodeDates.Outcome.Nothing, metadata().ask())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `asked right before the request, and a no asks nothing and counts nothing`() = runBlocking {
        shows(1)
        val online = metadata()
        val outcome = online.askEpisodeDates(LibraryIndex.recentShows(setOf(1L), 30, today), weak = false, mayAsk = { false })
        assertEquals("not a reason to stop asking", EpisodeDates.Outcome.Later, outcome)
        assertTrue(asked.isEmpty())
        assertEquals(0, MetadataCache(File(dir, "cache"), now = { clock }).releaseAsks(today))
    }

    @Test
    fun `a season the show's page already read costs no request`() = runBlocking {
        val item = episode(0, 1)
        matched(item, "5")
        LibraryIndex.note(listOf(item))
        MetadataCache(File(dir, "cache"), now = { clock })
            .putSeason("season|Tmdb|5|1|en-US", listOf(MetaEpisode(1, 1, "", "", null, "2026-12-01")))
        assertEquals(EpisodeDates.Outcome.Learnt, metadata().ask())
        assertTrue(asked.isEmpty())
        assertEquals(releaseDay("2026-12-01"), aired(item))
    }

    @Test
    fun `a season of a thousand episodes`() = runBlocking {
        episodes = 1_000
        val item = episode(0, 999)
        matched(item, "3")
        LibraryIndex.note(listOf(item))
        metadata().ask()
        assertEquals(releaseDay("2026-12-20"), aired(item))
        assertEquals(1, asked.size)
    }

    @Test
    fun `one request at a time`() = runBlocking {
        shows(3)
        val online = metadata()
        coroutineScope { List(3) { async { online.ask() } }.awaitAll() }
        assertEquals(1, most)
    }

    @Test
    fun `home has to rest thirty seconds, unplayed, on a free line`() {
        val rest = HomeRest(since = 0)
        fun due(now: Long, shown: Boolean = true, playing: Boolean = false, metered: Boolean = false, input: Long = 0) =
            rest.due(now, shown, playing, metered, input)
        assertFalse(due(29_999))
        assertTrue(due(30_000))
        assertFalse("a key", due(50_000, input = 40_000))
        assertTrue(due(70_000, input = 40_000))
        assertFalse(due(80_000, playing = true))
        assertFalse("the rest starts again after playing", due(100_000))
        assertTrue(due(110_000))
        assertFalse(due(111_000, metered = true))
        assertFalse(due(120_000, shown = false))
        assertFalse(due(149_999))
        assertTrue(due(150_000))
        rest.restart(150_000)
        assertFalse(due(170_000))
    }
}
