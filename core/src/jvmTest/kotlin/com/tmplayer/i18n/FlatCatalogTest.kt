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
        val english = Translator.parse(File(dir, "en.json").readText())
        val keys = FlatCatalog.readKeys(flat("keys") ?: throw AssertionError("no flat keys"))!!
        assertEquals(english.keys.toList(), keys.names)
        for (file in catalogs) {
            val tag = file.nameWithoutExtension
            val read = FlatCatalog.read(keys, flat(tag) ?: throw AssertionError("no flat $tag"))
            assertEquals(tag, Translator.parse(file.readText()).filterKeys { it in english }, read)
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

    private val twoKeys = listOf("a.b", "a.c")

    private fun keys(names: List<String>) = FlatCatalog.readKeys(FlatCatalog.writeKeys(names))!!

    @Test
    fun `text with tabs, newlines and backslashes comes back`() {
        val texts = mapOf("a.b" to "one\ttwo\nthree\r\\four\\n", "a.c" to "{x}", "a.d" to "", "a.e" to "\t")
        val names = texts.keys.toList()
        assertEquals(texts, FlatCatalog.read(keys(names), FlatCatalog.write(names, texts)))
    }

    @Test
    fun `a key with no text is left out, so it reads in english`() {
        val names = listOf("a.b", "a.c", "a.d")
        val texts = mapOf("a.b" to "Bee", "a.d" to "")
        assertEquals(texts, FlatCatalog.read(keys(names), FlatCatalog.write(names, texts)))
    }

    @Test
    fun `texts written against another key list are refused`() {
        val texts = FlatCatalog.write(twoKeys, mapOf("a.b" to "Bee", "a.c" to "Sea"))
        for (other in listOf(listOf("a.c", "a.b"), listOf("a.b", "a.d"), listOf("a.b"), listOf("a.b", "a.c", "a.d"))) {
            assertNull("$other", FlatCatalog.read(keys(other), texts))
        }
    }

    @Test
    fun `a truncated or garbage flat file is refused`() {
        val good = FlatCatalog.write(twoKeys, mapOf("a.b" to "Bee", "a.c" to "Sea"))
        val keys = keys(twoKeys)
        for (cut in 0 until good.length) assertNull("cut at $cut", FlatCatalog.read(keys, good.take(cut)))
        val head = good.substringBefore('\n') + "\n"
        for (bad in listOf(
            "garbage", "tmflat2", "tmflat2\t-1\n", "tmflat1\t2\nx\ny\n", head + "x\n", head + "x\ny\nz\n",
            head + "bad \\q\ny\n", head + "ends \\\ny\n", head + "x\ty\ny\n", "\u0000\u0001\n",
        )) assertNull(bad, FlatCatalog.read(keys, bad))
        val list = FlatCatalog.writeKeys(twoKeys)
        for (cut in 0 until list.length) assertNull("keys cut at $cut", FlatCatalog.readKeys(list.take(cut)))
        for (bad in listOf(
            "garbage", "tmkeys1\t-1\n", "tmkeys1\t999999999999\n", "tmkeys1\t1\t0\n\n", "tmkeys1\t1\t0\na\tb\n",
            list + "a.d\n",
        )) assertNull(bad, FlatCatalog.readKeys(bad))
        val twice = listOf("a.b", "a.b")
        assertNull(FlatCatalog.read(keys(twice), FlatCatalog.write(twice, mapOf("a.b" to "x"))))
    }

    @Test
    fun `a bad flat file falls back to the json`() {
        val json = """{"a":{"b":"From JSON"}}"""
        val names = listOf("a.b")
        val good = FlatCatalog.write(names, mapOf("a.b" to "Flat"))
        for (bad in listOf(null, "", "garbage", "tmflat2\t5\t0\nx\n")) {
            assertEquals(mapOf("a.b" to "From JSON"), Translator.textsFrom("fr", keys(names), bad, json))
        }
        assertEquals(mapOf("a.b" to "Flat"), Translator.textsFrom("fr", keys(names), good, json))
        assertEquals(mapOf("a.b" to "From JSON"), Translator.textsFrom("fr", null, good, json))
        assertNull(Translator.textsFrom("fr", keys(names), null, null))
        assertNull(Translator.textsFrom("fr", keys(names), "garbage", "not json"))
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
            val keys = FlatCatalog.readKeys(text("i18n/keys.flat") ?: throw AssertionError("no flat keys"))!!
            val source = Translator.textsFrom("en", keys, text("i18n/en.flat"), null)!!
            val english = source.mapValues { LazyPattern(it.value) }
            assertEquals(Translator.parse(File(dir, "en.json").readText()), Translator.parse(text("i18n/en.json")!!))
            for (file in catalogs) {
                val tag = file.nameWithoutExtension
                val read = FlatCatalog.read(keys, text("i18n/$tag.flat") ?: throw AssertionError("no flat $tag"))
                assertEquals(tag, Translator.parse(file.readText()).filterKeys { it in source }, read)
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
