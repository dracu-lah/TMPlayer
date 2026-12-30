package com.tmplayer.online

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What else a video is asked by when its file name finds nothing: the caption's title, then the name
 * without a collection's number. Every title here is made up.
 */
class OtherTitlesTest {

    private fun asked(name: String, caption: String? = null): List<Pair<String, Int?>> {
        val query = MetaQuery.of(name, caption) ?: return emptyList()
        return listOf(query.title to query.year) + query.others.map { it.title to it.year }
    }

    @Test
    fun aCollectionNumberIsDroppedForTheSecondAsk() {
        for (name in listOf(
            "01 - A Saga Nome.mkv", "01-05 A Saga Nome.mkv", "1. A Saga Nome.mp4",
            "#1 A Saga Nome.mkv", "01 A Saga Nome.mkv", "01_-_A_Saga_Nome.mkv",
        )) {
            assertEquals(name, listOf("A Saga Nome" to null), asked(name).drop(1))
        }
        assertEquals(listOf("A Saga Nome" to 2009), asked("01 - A Saga Nome 2009 1080p.mkv").drop(1))
    }

    @Test
    fun aTitleThatBeginsWithANumberStays() {
        for (name in listOf("12 Lanterns.mkv", "9 Harbours.mkv", "12.Lanterns.2009.mkv", "Nome 01.mkv", "A Saga Nome 01-05.mkv")) {
            assertEquals(name, 1, asked(name).size)
        }
        assertEquals("12 Lanterns", asked("12 Lanterns.mkv").single().first)
    }

    @Test
    fun theCaptionsTitleComesBeforeTheStrippedName() {
        val expected = listOf("Nome Longo" to 2009, "A Saga Nome" to null)
        for (caption in listOf(
            "Nome Longo (2009)",
            "Titulo: Nome Longo (2009)",
            "🎬 Título: Nome Longo\n📅 Ano: 2009\n#saga @canal",
            "🎬 Nome Longo (2009) 🍿\nhttps://t.me/canal",
            "#saga\n@canal\nNome Longo 2009 #dublado",
            "Título original: Nome Longo\nAno: 2009",
        )) {
            assertEquals(caption, expected, asked("01 - A Saga Nome.mkv", caption).drop(1))
        }
    }

    @Test
    fun aNameThatSaysNothingGoesByTheCaption() {
        for (name in listOf("01.mkv", "01-05.mkv", "VID_2024.mp4")) {
            assertEquals(name, listOf("Nome Longo" to null), asked(name, "Nome Longo\n#saga"))
            assertEquals(name, listOf("Nome Longo" to 2009), asked(name, "🎬 Título: Nome Longo\n📅 Ano: 2009"))
        }
        assertNull(MetaQuery.of("01.mkv", null))
    }

    @Test
    fun anAdvertIsNoTitle() {
        for (caption in listOf(
            "Entre no nosso canal e veja mais! https://t.me/canal",
            "📢 Siga o canal @canal",
            "#saga #dublado",
            "Gostou? Compartilhe com os amigos",
            "Entre no grupo para receber todos os novos episodios da semana",
            "https://t.me/canal",
        )) {
            assertNull(caption, MetaQuery.of("01.mkv", caption))
            assertEquals(caption, 1, asked("Nome 01.mkv", caption).size)
        }
    }

    @Test
    fun anEpisodeAsksNothingElse() {
        assertEquals(1, asked("Harbour Notes S01E02.mkv", "Nome Longo (2009)").size)
        assertEquals(1, asked("01 - A Saga Nome.mkv", "Harbour Notes S02E04").size)
    }

    // ---- the lookup -------------------------------------------------------------------------

    private var clock = 1_800_000_000_000L
    private val requests = mutableListOf<String>()
    private val dir: File = Files.createTempDirectory("tm-other").toFile()

    private val saga = """{"results":[{"id":77,"title":"A Saga Nome","original_title":"A Saga Nome",
        "release_date":"2009-04-10","overview":"Words.","poster_path":"/s.jpg"}]}"""

    private fun metadata(): OnlineMetadata {
        val store = MetadataStore(File(dir, "metadata.properties"))
        store.update { it.copy(enabled = true) }
        val http = HttpTransport { request ->
            requests += request.url
            val body = when {
                "search/movie" in request.url && "query=A+Saga+Nome&" in request.url -> saga
                "/movie/77" in request.url -> """{"id":77,"title":"A Saga Nome","release_date":"2009-04-10","runtime":100}"""
                "search/" in request.url -> """{"results":[]}"""
                else -> return@HttpTransport HttpResponse(404, body = "{}".encodeToByteArray())
            }
            HttpResponse(200, emptyMap(), body.encodeToByteArray())
        }
        return OnlineMetadata(
            buildKey = "k", store = store, cache = MetadataCache(File(dir, "cache"), now = { clock }),
            appVersion = "test", http = http, now = { clock }, elapsed = { clock }, sleep = { clock += it },
            language = { "en" }, metaProxy = "",
        )
    }

    private fun searches(title: String) = requests.count { "search/" in it && "query=${title.replace(' ', '+')}&" in it }

    @Test
    fun theStrippedNameIsFoundAfterTheNameAndBothAnswersAreKept() = runBlocking {
        val online = metadata()
        val query = MetaQuery.of("01-05 A Saga Nome.mkv")!!.withLength(LONG)
        assertNull(online.peek(query))
        assertEquals("A Saga Nome", (online.lookup(query) as MetaResult.Found).info.title)
        assertEquals(1, searches("A Saga Nome"))
        assertEquals("A Saga Nome", (online.peek(query) as MetaResult.Found).info.title)
        assertEquals("A Saga Nome", online.cachedMatch(query)?.title)
        val before = requests.size
        online.lookup(query)
        assertEquals(before, requests.size)
    }

    @Test
    fun aMissIsKeptTooAndCostsOneSearchForEachOtherTitle() = runBlocking {
        val online = metadata()
        val query = MetaQuery.of("01 - Nothing Here.mkv", "Also Nothing")!!.withLength(LONG)
        assertEquals(MetaResult.NoMatch, online.lookup(query))
        assertEquals(1, searches("Also Nothing"))
        assertEquals(1, searches("Nothing Here"))
        assertEquals(MetaResult.NoMatch, online.peek(query))
        val before = requests.size
        assertEquals(MetaResult.NoMatch, online.lookup(query))
        assertEquals(before, requests.size)
    }

    @Test
    fun aRetryNeedsAYearOrAFittingLength() = runBlocking {
        val online = metadata()
        for (length in listOf(0, 45)) {
            for (query in listOf(MetaQuery.of("01.mkv", "A Saga Nome")!!, MetaQuery.of("01 - A Saga Nome.mkv")!!)) {
                val found = online.lookup(query.withLength(length))
                assertEquals("$length ${query.title}", MetaResult.NoMatch, found)
            }
        }
        // The other length is another film's.
        assertEquals(MetaResult.NoMatch, online.lookup(MetaQuery.of("02.mkv", "A Saga Nome")!!.withLength(1_200)))
    }

    @Test
    fun aLongVideoOfACollectionMatchesByItsCaptionAndLength() = runBlocking {
        val online = metadata()
        for (query in listOf(MetaQuery.of("01.mkv", "A Saga Nome")!!, MetaQuery.of("01 - Nothing Here.mkv", "A Saga Nome")!!)) {
            val found = online.lookup(query.withLength(LONG))
            assertEquals(query.title, "A Saga Nome", (found as? MetaResult.Found)?.info?.title)
        }
    }

    private companion object {
        /** 100 minutes, the runtime the fake provider gives. */
        const val LONG = 6_000
    }
}
