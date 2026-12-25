package com.tmplayer.data

import org.junit.Assert.assertNotEquals
import kotlinx.coroutines.Dispatchers
import com.tmplayer.online.MetaQuery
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
class LateStampTest {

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
    fun `the stamp is zero with nothing to join and the same while the matches are`() {
        val items = listOf(short, full)
        assertEquals(0, SameTitle.joinStamp(items))
        matched(*items.toTypedArray())
        val stamp = SameTitle.joinStamp(items)
        assertNotEquals(0, stamp)
        assertEquals(stamp, SameTitle.joinStamp(items))
    }

    @Test
    fun `kept answers are read from the disk, with no request`() = runBlocking {
        val items = listOf(short, full)
        val dir = Files.createTempDirectory("tm-late").toFile()
        val first = online(dir, Fake())
        items.forEach { first.lookup(VideoCorrections.queryOf(it)!!) }
        assertEquals(2, first.filmsBrought.value)
        val offline = object : HttpTransport {
            override suspend fun send(request: HttpRequest): HttpResponse = error("no request")
        }
        OnlineMetadata.current = online(dir, offline)
        assertEquals(0, SameTitle.joinStamp(items))
        SameTitle.readKept(items, HashSet(), Dispatchers.Default)
        assertNotEquals(0, SameTitle.joinStamp(items))
    }

    @Test
    fun `kept answers are read two hundred at most, and none while a video plays`() = runBlocking {
        OnlineMetadata.current = online(Files.createTempDirectory("tm-late").toFile(), Fake())
        val items = (0 until 250).map { file(it + 10L, "Tale ${'a' + it / 26}${'a' + it % 26}x (2019).mkv") }
        val asked = HashSet<MetaQuery>()
        SameTitle.readKept(items, asked, Dispatchers.Default) { true }
        assertEquals(0, asked.size)
        SameTitle.readKept(items, asked, Dispatchers.Default)
        SameTitle.readKept(items, asked, Dispatchers.Default)
        assertEquals(SameTitle.KEPT_READS, asked.size)
    }

    private fun online(dir: java.io.File, transport: HttpTransport): OnlineMetadata {
        val store = MetadataStore(java.io.File(dir, "metadata.properties"))
        store.update { it.copy(enabled = true) }
        var clock = 1_800_000_000_000L
        return OnlineMetadata("key", store, MetadataCache(java.io.File(dir, "cache"), now = { clock }), "test", transport, { clock }, { clock += it }, { "en" })
    }
}
