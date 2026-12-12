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
}
