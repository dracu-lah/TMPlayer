package com.tmplayer.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/**
 * The flat catalogs the build writes beside the JSON (`i18n/<tag>.flat`), which the apps read so
 * that the first frame does not wait for a JSON tree and two thousand parsed patterns.
 */
class FlatCatalogTest {

    private val dir = File("src/commonMain/resources/i18n")
    private val catalogs = dir.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }

    private fun flat(tag: String): String? =
        javaClass.getResourceAsStream("/i18n/$tag.flat")?.use { it.readBytes().decodeToString() }

    @Test
    fun `every catalog says the same words flat as in json`() {
        assertEquals(22, catalogs.size)
        for (file in catalogs) {
            val tag = file.nameWithoutExtension
            val read = FlatCatalog.read(flat(tag) ?: throw AssertionError("no flat $tag"))
            assertEquals(tag, Translator.parse(file.readText()), read)
        }
    }

    @Test
    fun `every catalog renders every key as an eager parse did`() {
        val english = Translator.parse(File(dir, "en.json").readText())
        val args = english.mapValues { Icu.parse(it.value).args }
        for (file in catalogs) {
            val tag = file.nameWithoutExtension
            val own = Translator.parse(file.readText())
            val loaded = Translator.load(tag)
            val eager = Translator.build(tag, file.readText(), english.mapValues { LazyPattern(it.value) })
            for ((key, kinds) in args) {
                val values = kinds.mapValues { (_, kind) -> if (kind == Icu.ArgKind.SELECT) "tv" else 3 }
                assertEquals("$tag $key", eager.format(key, values), loaded.format(key, values))
                assertEquals("$tag $key", key in own, loaded.translates(key))
            }
        }
    }

    @Test
    fun `no pattern is parsed until it is used`() {
        for (tag in listOf("en", "de", Languages.PSEUDO)) {
            val messages = Translator.load(tag)
            val before = messages.parsedPatterns()
            if (tag != "en") assertEquals(tag, 0, before)
            messages.commonRetry
            assertTrue(tag, messages.parsedPatterns() <= before + 2)
        }
        val texts = mapOf("a.b" to LazyPattern("B"), "a.c" to LazyPattern("C {"))
        val fresh = Messages("en", texts, texts)
        assertEquals(0, fresh.parsedPatterns())
        assertEquals("B", fresh.text("a.b"))
        assertEquals(1, fresh.parsedPatterns())
    }

    @Test
    fun `text with tabs, newlines and backslashes comes back`() {
        val texts = mapOf("a.b" to "one\ttwo\nthree\r\\four\\n", "a.c" to "{x}", "a.d" to "")
        assertEquals(texts, FlatCatalog.read(FlatCatalog.write(texts)))
    }

    @Test
    fun `a truncated or garbage flat file is refused`() {
        val good = FlatCatalog.write(mapOf("a.b" to "Bee", "a.c" to "Sea"))
        for (cut in 0 until good.length) assertNull("cut at $cut", FlatCatalog.read(good.take(cut)))
        for (bad in listOf(
            "garbage", "tmflat1", "tmflat1\t-1\n", "tmflat1\t999999999999\n", "tmflat1\t2\na.b\tx\n",
            good + "a.d\tx\n", "tmflat1\t1\nno tab\n", "tmflat1\t1\na.b\tbad \\q\n", "tmflat1\t1\na.b\tends \\\n",
            "tmflat1\t2\na.b\tx\na.b\ty\n", "tmflat1\t1\n\tx\n", "tmflat1\t1\na.b\tx\ty\n", "\u0000\u0001\n",
        )) assertNull(bad, FlatCatalog.read(bad))
    }

    @Test
    fun `a bad flat file falls back to the json`() {
        val json = """{"a":{"b":"From JSON"}}"""
        for (bad in listOf(null, "", "garbage", "tmflat1\t5\na.b\tx\n")) {
            assertEquals(mapOf("a.b" to "From JSON"), Translator.textsFrom("fr", bad, json))
        }
        assertEquals(mapOf("a.b" to "Flat"), Translator.textsFrom("fr", "tmflat1\t1\na.b\tFlat\n", json))
        assertNull(Translator.textsFrom("fr", null, null))
        assertNull(Translator.textsFrom("fr", "garbage", "not json"))
    }

    @Test
    fun `a damaged flat file with no json beside it reads in english`() {
        // What the Android package holds for every language but English. `xx-broken.flat` is a
        // test resource cut off in its second line.
        val messages = Translator.load("xx-broken")
        assertEquals("xx-broken", messages.tag)
        assertEquals(Translator.english().commonRetry, messages.commonRetry)
        assertEquals(false, Translator.hasCatalog("xx-broken"))
    }

    /** Run with TM_APK set to a built APK: what is really in the package, read by the app's reader. */
    @Test
    fun `every language loads from the packaged apk`() {
        val path = System.getenv("TM_APK")
        assumeTrue("TM_APK is not set", !path.isNullOrEmpty())
        ZipFile(path).use { apk ->
            fun text(name: String) = apk.getEntry(name)?.let { apk.getInputStream(it).readBytes().decodeToString() }
            val english = Translator.textsFrom("en", text("i18n/en.flat"), null)!!.mapValues { LazyPattern(it.value) }
            assertEquals(Translator.parse(File(dir, "en.json").readText()), Translator.parse(text("i18n/en.json")!!))
            for (file in catalogs) {
                val tag = file.nameWithoutExtension
                val read = FlatCatalog.read(text("i18n/$tag.flat") ?: throw AssertionError("no flat $tag"))
                assertEquals(tag, Translator.parse(file.readText()), read)
                Translator.build(tag, file.readText(), english).commonRetry
            }
            val json = apk.entries().asSequence().map { it.name }.filter { it.startsWith("i18n/") && it.endsWith(".json") }
            assertEquals(listOf("i18n/en.json"), json.toList())
        }
    }

    @Test
    fun `two threads reading one language get the same words`() {
        repeat(20) {
            val messages = Translator.load("ru")
            val keys = CATALOG_KEYS.take(400)
            val start = CountDownLatch(1)
            val out = arrayOfNulls<List<String>>(2)
            val threads = (0..1).map { n ->
                thread {
                    start.await()
                    out[n] = keys.map { messages.format(it, "count" to 5) }
                }
            }
            start.countDown()
            threads.forEach { it.join() }
            assertEquals(out[0], out[1])
        }
    }
}
