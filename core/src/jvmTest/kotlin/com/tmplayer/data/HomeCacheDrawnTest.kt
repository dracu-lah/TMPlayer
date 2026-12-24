package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files

/** Version 7 of [HomeCache]: the carousel's pages and Home's layout, kept for the next start. */
class HomeCacheDrawnTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("home-cache-drawn-test").toFile()
        HomeCache.file = File(dir, "home-cache.json")
        HomeCache.clear()
    }

    @After
    fun tearDown() {
        HomeCache.file = null
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private fun film(chatId: Long, id: Long, name: String) = MediaItem(
        chatId = chatId, messageId = id, fileId = id.toInt(), title = "$name.2019.1080p.mkv", sizeBytes = 900_000_000L + id,
        durationSec = 7_200, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
        fileName = "$name.2019.1080p.mkv",
    )

    private val night = film(7, 1, "Night.Train")

    private fun snapshot(hero: List<String>? = null, layout: HomeLayout? = null) = HomeCache.Snapshot(
        loaded = mapOf(7L to listOf(night)), recent = listOf(night), partial = emptySet(), art = emptyMap(), savedAt = 5L,
        heroKeys = hero, layout = layout,
    )

    private fun read(bytes: ByteArray) = HomeCache.decode(bytes)

    private val moved = HomeLayout(carousel = false, order = listOf("recent", "carousel"), off = setOf("hints"))

    private fun checksummed(bytes: ByteArray): ByteArray {
        var h = -0x7ee3623b
        for (i in 9 until bytes.size) h = (h xor (bytes[i].toInt() and 0xFF)) * 0x01000193
        ByteBuffer.wrap(bytes).putInt(5, h)
        return bytes
    }

    @Test
    fun `pages and layout come back, and not known stays apart from none`() {
        val full = read(HomeCache.encodeBinary(snapshot(listOf("a", "b"), moved)))!!
        assertEquals(listOf("a", "b"), full.heroKeys)
        assertEquals(moved, full.layout)
        assertEquals(emptyList<String>(), read(HomeCache.encodeBinary(snapshot(hero = emptyList())))!!.heroKeys)
        val unknown = read(HomeCache.encodeBinary(snapshot()))!!
        assertNull(unknown.heroKeys)
        assertNull(unknown.layout)
    }

    @Test
    fun `a version 6 file opens as before`() {
        // Version 6 ends where version 7's two "is it there" bytes and the card shape byte begin.
        val seven = HomeCache.encodeBinary(snapshot())
        val six = seven.copyOf(seven.size - 3).also { it[4] = 6 }
        val read = read(checksummed(six))
        assertNotNull(read)
        assertEquals(listOf(night.messageId), read!!.recent!!.map { it.messageId })
        assertNull(read.heroKeys)
        assertNull(read.layout)
    }

    @Test
    fun `the card shape is kept, and unknown where it was not`() {
        for (shape in listOf(true, false, null)) {
            assertEquals(shape, read(HomeCache.encodeBinary(snapshot().copy(cardsLandscape = shape)))!!.cardsLandscape)
        }
        HomeCache.save(snapshot())
        HomeCache.save(snapshot().copy(cardsLandscape = true))
        HomeCache.clearMemoryForTest()
        assertEquals(true, HomeCache.load()?.cardsLandscape)
    }

    @Test
    fun `a lying count or a cut tail is no cache`() {
        val bytes = HomeCache.encodeBinary(snapshot(hero = emptyList()))
        // The tail: hero there (1), its count (4 bytes), no layout (1), the card shape (1).
        val lying = bytes.copyOf().also { ByteBuffer.wrap(it).putInt(it.size - 6, Int.MAX_VALUE) }
        assertNull(read(checksummed(lying)))
        // One byte short is a file from before the card shape was written: it opens, shape not known.
        assertNull(read(checksummed(bytes.copyOf(bytes.size - 1)))!!.cardsLandscape)
        for (cut in 2..6) assertNull(read(checksummed(bytes.copyOf(bytes.size - cut))))
    }

    @Test
    fun `a huge layout and too many pages are cut, not dropped with the whole cache`() {
        val many = List(100_000) { "key$it" }
        HomeCache.save(snapshot(many + "x".repeat(100_000), HomeLayout(order = many, off = many.toSet())))
        HomeCache.clearMemoryForTest()
        val read = HomeCache.load()!!
        assertEquals(16, read.heroKeys!!.size)
        assertTrue(read.layout!!.order.size in 1..2_048)
        assertTrue(read.layout!!.off.size in 1..2_048)
    }

    @Test
    fun `a change of the pages or the layout alone is written`() {
        HomeCache.save(snapshot(emptyList()))
        HomeCache.save(snapshot(listOf("a")))
        HomeCache.clearMemoryForTest()
        assertEquals(listOf("a"), HomeCache.load()?.heroKeys)
        HomeCache.save(snapshot(listOf("a"), moved))
        HomeCache.clearMemoryForTest()
        assertEquals(moved, HomeCache.load()?.layout)
    }

    @Test
    fun `a second profile has pages and layout of its own`() {
        val book = Accounts.open(dir)
        val first = book.active.id
        book.update { it.copy(profiles = it.profiles + Profile(id = "p2", folder = "k8m3n1")) }
        HomeCache.save(snapshot(listOf("mine"), moved))
        book.update { it.copy(activeId = "p2") }
        assertNull(HomeCache.load())
        book.update { it.copy(activeId = first) }
        HomeCache.clearMemoryForTest()
        assertEquals(listOf("mine"), HomeCache.load()?.heroKeys)
    }

    @Test
    fun `a saved key finds its page only among the rows and videos handed over`() {
        val paper = film(8, 2, "Paper.Moons")
        val entries = listOf<ShelfEntry>(ShelfEntry.File(night), ShelfEntry.File(paper))
        val keys = HomeFeatured.pick(entries).map { it.key }
        assertEquals(keys, HomeFeatured.saved(keys, entries, emptyList())!!.map { it.key })
        // The chat of one of them locked: its entry is not in the filtered row, so its key finds nothing.
        val allowed = HomeFeatured.saved(keys, entries.take(1), emptyList())!!
        assertEquals(listOf(7L), allowed.map { it.item.chatId })
        // Being watched: found by its Continue watching video.
        assertEquals(keys.size, HomeFeatured.saved(keys, emptyList(), listOf(night, paper))!!.size)
        assertNull(HomeFeatured.saved(keys, emptyList(), emptyList()))
        assertNull(HomeFeatured.saved(emptyList(), entries, emptyList()))
        assertNull(HomeFeatured.saved(null, entries, emptyList()))
    }
}
