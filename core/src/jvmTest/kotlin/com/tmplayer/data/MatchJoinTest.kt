package com.tmplayer.data

import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import java.net.URLDecoder
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Two spellings of one title are one card once both are surely matched to it, and nothing else is. */
class MatchJoinTest {

    private val mb = 1L shl 20

    private val long = "Harbour The Keeper"
    private val iya = "Meghamalhariya Rathrikal"
    private val ya = "Meghamalharya Rathrikal"

    private fun file(message: Long, name: String, length: Int = 0, sensitive: Boolean = false) = MediaItem(
        chatId = 1, messageId = message, fileId = message.toInt(), title = name, sizeBytes = (900 + message) * mb,
        durationSec = length, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
        date = message.toInt(), fileName = name, sensitive = sensitive,
    )

    private val short = file(1, "Harbour.2019.1080p.mkv")
    private val full = file(2, "Harbour.The.Keeper.2019.720p.mkv")
    private val fuller = file(3, "Harbour.The.Keeper.2019.1080p.mkv")

    /** TMDB with two titles of 2019, found by the first word asked. */
    private class Fake : HttpTransport {
        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = URLDecoder.decode(request.url, "UTF-8").lowercase()
            val found = when {
                "search/movie" !in url -> null
                "harbour" in url -> 7 to "Harbour: The Keeper"
                "meghamal" in url -> 9 to "Meghamalhariya Rathrikal"
                else -> null
            }
            val results = found?.let { """{"id":${it.first},"title":"${it.second}","release_date":"2019-03-01"}""" }.orEmpty()
            return HttpResponse(200, body = """{"results":[$results]}""".toByteArray())
        }
    }

    /** Lookups on, with an answer in memory for each of [items]. */
    private fun matched(vararg items: MediaItem) = runBlocking {
        val dir = Files.createTempDirectory("tm-join").toFile()
        val store = MetadataStore(java.io.File(dir, "metadata.properties"))
        store.update { it.copy(enabled = true) }
        var clock = 1_800_000_000_000L
        val online = OnlineMetadata("key", store, MetadataCache(java.io.File(dir, "cache"), now = { clock }), "test", Fake(), { clock }, { clock += it }, { "en" })
        items.forEach { online.lookup(VideoCorrections.queryOf(it)!!) }
        OnlineMetadata.current = online
        online
    }

    @After
    fun clear() {
        OnlineMetadata.current = null
        VideoCorrections.set(emptyMap())
    }

    private fun files(entries: List<ShelfEntry>): List<List<MediaItem>> =
        entries.map { (it as ShelfEntry.File).item }.map { it.versions.ifEmpty { listOf(it) } }

    /** The chat page and the rows: [cards] of them, no file lost and each with its own progress. */
    private fun assertCards(cards: Int, items: List<MediaItem>) {
        val shelf = files(SeriesShelf.arrange(items))
        assertEquals("chat page", cards, shelf.size)
        assertEquals(items.map { it.id }.sorted(), shelf.flatten().map { it.id }.sorted())
        assertEquals(items.size, shelf.flatten().map { it.progressKey }.toSet().size)
        val rows = files(SameTitle.dedupe(items.map { ShelfEntry.File(it) }))
        assertEquals("rows", cards, rows.size)
        assertEquals(items.map { it.id }.sorted(), rows.flatten().map { it.id }.sorted())
    }

    @Test
    fun `a title with and without its subtitle is one card`() {
        val items = listOf(short, full, fuller)
        assertEquals(2, SeriesShelf.arrange(items).size)
        matched(*items.toTypedArray())
        assertCards(1, items)
        assertEquals(2, VideoCopies.versionsAmong(short, items).size)
    }

    @Test
    fun `two spellings are one card`() {
        val items = listOf(file(1, "$iya (2019).mkv"), file(2, "$ya (2019).mkv"))
        assertEquals(2, SeriesShelf.arrange(items).size)
        matched(*items.toTypedArray())
        assertCards(1, items)
    }

    @Test
    fun `a song or a clip under the same match keeps its own card`() {
        val film = file(1, "Harbour.2019.1080p.mkv", 7200)
        val song = file(2, "Harbour.The.Keeper.2019.mkv", 200)
        matched(film, song)
        assertCards(2, listOf(film, song))
        assertEquals(emptyList<MediaItem>(), VideoCopies.versionsAmong(film, listOf(film, song)).filter { it.id != film.id })
    }

    @Test
    fun `a video taken apart or turned down stays apart everywhere`() {
        for (correction in listOf(VideoCorrection(separate = true), VideoCorrection(wrongMatch = true))) {
            VideoCorrections.set(emptyMap())
            matched(full, fuller)
            VideoCorrections.set(mapOf(full.id to correction))
            val rows = SameTitle.dedupe(listOf(short, full).map { ShelfEntry.File(it) })
            assertEquals(2, rows.size)
        }
    }

    @Test
    fun `parts of one title are not copies by their match`() {
        val one = file(1, "Harbour.2019.Part.1.mkv")
        val two = file(2, "Harbour.2019.Part.2.mkv")
        matched(one, two, full)
        // Home, folders and Search: the chat page stacks the parts into one tile of their own.
        assertEquals(3, SameTitle.dedupe(listOf(one, two, full).map { ShelfEntry.File(it) }).size)
    }

    @Test
    fun `without a match on both sides nothing changes`() {
        matched(full)
        assertCards(2, listOf(short.copy(fileName = "Harbor.2019.mkv"), full))
    }

    @Test
    fun `lookups off leaves the cards as their names give them`() {
        matched(short, full).setEnabled(false)
        assertCards(2, listOf(short, full))
    }

    @Test
    fun `a song named after the film is not the film`() {
        val song = file(4, "Harbour - Title Song (2019).mkv")
        matched(full, song)
        assertCards(2, listOf(full, song))
    }

    @Test
    fun `a card of two spellings holds those files only, comes apart and goes back`() = runBlocking {
        val items = listOf(short, full)
        matched(short, full)
        val card = (SeriesShelf.arrange(items).single() as ShelfEntry.File).item
        // What Watched, Fix video and Continue watching reach: the files the versions list shows.
        assertEquals(items.map { it.id }.toSet(), VideoCorrections.filesOf(card).map { it.id }.toSet())
        val correct: suspend (List<MediaItem>, (VideoCorrection) -> VideoCorrection) -> Unit = { files, change ->
            VideoCorrections.set(VideoCorrections.current + files.associate { it.id to change(VideoCorrections.current[it.id] ?: VideoCorrection()) })
        }
        HandMerge.split(card, correct)
        assertCards(2, items)
        HandMerge.rejoin(card, correct)
        assertCards(1, items)
    }

    @Test
    fun `one wrong match among a title's files and it joins nothing`() {
        VideoCorrections.set(mapOf(fuller.id to VideoCorrection(wrongMatch = true)))
        assertEquals(2, cards(listOf(short, full, fuller), one(short, full, fuller)))
    }

    // ---- the rules alone, with the matches given ----

    private fun cards(items: List<MediaItem>, ids: Map<String, String>): Int {
        val claims = items.map { TitleMerge.Claim(it, SeriesShelf.candidateKey(it)) }
        val sure = { item: MediaItem -> ids[item.id]?.let { SureFilm(it, item.parsedName.title, named = true) } }
        val merged = TitleMerge.merge(claims, VideoCorrections.current, sure = sure, match = { null })
        return claims.map { merged.key(it) ?: it.item.id }.toSet().size
    }

    private fun one(vararg items: MediaItem) = items.associate { it.id to "a" }

    @Test
    fun `only one sure title for both joins two keys`() {
        assertEquals(1, cards(listOf(short, full), one(short, full)))
        assertEquals(2, cards(listOf(short, full), mapOf(short.id to "a", full.id to "b")))
        assertEquals(2, cards(listOf(short, full), one(short)))
        val later = file(4, "Harbour.2024.mkv")
        assertEquals(2, cards(listOf(later, full), one(later, full)))
        // Two titles among one key's files: it joins nothing.
        assertEquals(2, cards(listOf(short, full, fuller), mapOf(short.id to "a", full.id to "a", fuller.id to "b")))
    }

    @Test
    fun `an 18 plus file is never moved by a match`() {
        val adult = file(5, "Harbour.2019.mkv", sensitive = true)
        assertEquals(2, cards(listOf(adult, full), one(adult, full)))
    }

    @Test
    fun `two keys both taken out of a card stay apart`() {
        VideoCorrections.set(mapOf(short.id to VideoCorrection(unmerged = true), full.id to VideoCorrection(unmerged = true)))
        assertEquals(2, cards(listOf(short, full), one(short, full)))
        VideoCorrections.set(mapOf(short.id to VideoCorrection(unmerged = true)))
        assertEquals(1, cards(listOf(short, full), one(short, full)))
    }

    @Test
    fun `most of the words is not the same title`() {
        for ((a, b) in listOf("Harbour Notes" to "Harbour Notes Returns", "Harbour Notes 2" to "Harbour Notes 3")) {
            assertEquals(false, SameTitle.sameTitleName(a, b, yearAgrees = true))
        }
        assertEquals(true, SameTitle.sameTitleName("Harbour", "Harbour: The Keeper", yearAgrees = true))
        assertEquals(false, SameTitle.sameTitleName("Harbour - Title Song", "Harbour", yearAgrees = true))
        assertEquals(false, SameTitle.sameTitleName("Harbour: The Keeper", "Harbour", yearAgrees = true))
        assertEquals(true, SameTitle.sameTitleName(iya, ya, yearAgrees = true))
    }
}
