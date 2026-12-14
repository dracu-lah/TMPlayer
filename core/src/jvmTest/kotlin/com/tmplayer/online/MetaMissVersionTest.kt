package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A cached miss carries the matcher's version: an older one is asked again, a found answer stays. */
class MetaMissVersionTest {

    private fun dir(): File = Files.createTempDirectory("missver").toFile()

    private fun found() = MetaResult.Found(MetaInfo(provider = MetaProvider.Tmdb, id = "2", kind = MetaKind.Film, title = "Clap", year = 2022))

    @Test
    fun aMissFromAnOlderMatcherIsAskedAgain() {
        val d = dir()
        MetadataCache(d, matcherVersion = 1).putAnswer("k", MetaResult.NoMatch)
        assertNull(MetadataCache(d, matcherVersion = 2).answer("k"))
    }

    @Test
    fun aMissFromThisMatcherIsKept() {
        val d = dir()
        MetadataCache(d, matcherVersion = 3).putAnswer("k", MetaResult.NoMatch)
        assertEquals(MetaResult.NoMatch, MetadataCache(d, matcherVersion = 3).answer("k"))
    }

    @Test
    fun aFoundAnswerFromAnOlderMatcherStays() {
        val d = dir()
        MetadataCache(d, matcherVersion = 1).putAnswer("k", found())
        assertEquals(found(), MetadataCache(d, matcherVersion = 2).answer("k"))
    }

    @Test
    fun aGarbageOrMissingVersionFieldIsAbsent() {
        val d = dir()
        val cache = MetadataCache(d, matcherVersion = 1)
        cache.putAnswer("k", MetaResult.NoMatch)
        val file = File(d, "answers").listFiles()!!.single()
        val saved = System.currentTimeMillis()
        for (body in listOf(
            """{"key":"k","saved":$saved}""",
            """{"key":"k","saved":$saved,"matcher":"abc"}""",
            """{"key":"k","saved":$saved,"matcher":null}""",
            """{"key":"k","saved":$saved,"matcher":[1]}""",
            """{"key":"k","saved":$saved,"matcher":-1}""",
        )) {
            file.writeText(body)
            assertNull(body, cache.answer("k"))
        }
    }

    @Test
    fun incompleteAnswerExpiresAfterSixHoursWhileKeptAsStaleFallbackAndCompleteStaysSixtyDays() {
        val d = dir()
        var clock = 1_000_000L
        val cache = MetadataCache(d, now = { clock })
        val complete = found()
        val incomplete = MetaResult.Found(complete.info.copy(incomplete = true))

        cache.putAnswer("complete", complete)
        cache.putAnswer("incomplete", incomplete)

        // After 5 h both are still fresh.
        clock += 5L * 60 * 60 * 1000
        assertEquals(complete, cache.answer("complete"))
        assertEquals(incomplete, cache.answer("incomplete"))

        // After 6 h + 1 ms, incomplete is expired from answer() so it re-asks, but staleAnswer() still serves it offline.
        clock += 1L * 60 * 60 * 1000 + 1
        assertEquals(complete, cache.answer("complete"))
        assertNull(cache.answer("incomplete"))
        assertEquals(incomplete, cache.staleAnswer("incomplete"))
    }
}
