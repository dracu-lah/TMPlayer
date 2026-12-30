package com.tmplayer.online

import com.tmplayer.data.MediaItem
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * A video posted with a one line caption "Title (YYYY)" in Portuguese, TMDB's own spelling, gets
 * that title's poster: with no file name, with one that finds nothing, and with one that finds
 * another video. Every title here is made up.
 */
class CaptionPosterTest {

    private var clock = 1_800_000_000_000L
    private val dir: File = Files.createTempDirectory("tm-caption").toFile()

    private class Film(val id: Int, val title: String, val year: Int)

    private val films = listOf(
        Film(1, "O Farol: A Última Maré", 2009),
        Film(2, "Lua & Maré - O Regresso", 2011),
        Film(3, "Pedra Azul", 1999),
    )

    private fun json(film: Film) = """{"id":${film.id},"title":"${film.title}","original_title":"${film.title}",
        "release_date":"${film.year}-04-10","overview":"Palavras.","poster_path":"/${film.id}.jpg","runtime":100}"""

    /** TMDB's search, forgiving about signs and accents as the real one is. */
    private fun answer(url: String): String? {
        val id = Regex("""/movie/(\d+)\?""").find(url)?.groupValues?.get(1)?.toInt()
        if (id != null) return films.firstOrNull { it.id == id }?.let(::json)
        if ("search/movie" !in url) return if ("search/" in url) """{"results":[]}""" else null
        fun words(s: String) = MetaMatch.normalise(s).split(' ').filterNot { it == "and" || it == "e" }
        val asked = words(URLDecoder.decode(url.substringAfter("query=").substringBefore('&'), "UTF-8"))
        val year = Regex("""[?&]year=(\d{4})""").find(url)?.groupValues?.get(1)?.toInt()
        val hits = films.filter { words(it.title) == asked && (year == null || year == it.year) }
        return """{"results":[${hits.joinToString(",", transform = ::json)}]}"""
    }

    private fun metadata(): OnlineMetadata {
        val store = MetadataStore(File(dir, "metadata.properties"))
        store.update { it.copy(enabled = true) }
        val http = HttpTransport { request ->
            val body = answer(request.url) ?: return@HttpTransport HttpResponse(404, body = "{}".encodeToByteArray())
            HttpResponse(200, emptyMap(), body.encodeToByteArray())
        }
        return OnlineMetadata(
            buildKey = "k", store = store, cache = MetadataCache(File(dir, "cache"), now = { clock }),
            appVersion = "test", http = http, now = { clock }, elapsed = { clock }, sleep = { clock += it },
            language = { "pt-BR" }, metaProxy = "",
        )
    }

    private fun video(fileName: String, caption: String) = MediaItem(
        chatId = 7, messageId = 1, fileId = 101,
        title = fileName.ifBlank { caption },
        fileName = fileName, caption = caption,
        sizeBytes = 1_500_000_000, durationSec = 6_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1,
    )

    /** What the poster tile ends up with: the lookup, then what backs its answer. */
    private suspend fun poster(online: OnlineMetadata, item: MediaItem): String? {
        val info = (online.lookup(item.metaQuery!!) as? MetaResult.Found)?.info ?: return null
        assertEquals("the first frame's answer", info, (online.peek(item.metaQuery!!) as MetaResult.Found).info)
        return online.matched(item, item.parsedName, info)?.info?.title
    }

    private val captions = listOf(
        "O Farol: A Última Maré (2009)" to "O Farol: A Última Maré",
        "O Farol - A Ultima Mare (2009)" to "O Farol: A Última Maré",
        "Lua e Maré: O Regresso (2011)" to "Lua & Maré - O Regresso",
        "Lua & Maré - O Regresso (2011)" to "Lua & Maré - O Regresso",
    )

    @Test
    fun withNoFileName() = runBlocking {
        for ((caption, title) in captions) {
            assertEquals(caption, title, poster(metadata(), video("", caption)))
        }
    }

    @Test
    fun withAFileNameThatFindsNothing() = runBlocking {
        for ((caption, title) in captions) {
            assertEquals(caption, title, poster(metadata(), video("01-05 A Saga Nome.mp4", caption)))
        }
    }

    @Test
    fun theCaptionWinsOverAFileNameThatFindsAnotherVideo() = runBlocking {
        for ((caption, title) in captions) {
            assertEquals(caption, title, poster(metadata(), video("Pedra Azul.mp4", caption)))
        }
    }

    @Test
    fun aMatchingNameStaysWhereTheCaptionFindsNothing() = runBlocking {
        assertEquals("Pedra Azul", poster(metadata(), video("Pedra Azul.mp4", "Bons Momentos (2009)")))
    }

    @Test
    fun aVideoRememberedAsNoMatchIsAskedByItsCaptionOnce() = runBlocking {
        val item = video("01-05 A Saga Nome.mp4", "O Farol: A Última Maré (2009)")
        // What 1.29.12 asked and kept: the file name alone.
        val online = metadata()
        assertEquals(MetaResult.NoMatch, online.lookup(item.metaQuery!!.copy(others = emptyList())))
        assertNotNull(poster(online, item))
    }
}
