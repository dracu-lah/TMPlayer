package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Home's thumbnails kept under Telegram's stable picture id (SP1, 2026-12-08): bad ids never name
 * a file, another profile's pictures are never found, the least recently used go first past the
 * cap, and sign out and Free up space empty them.
 */
class HomeThumbsTest {

    private lateinit var dir: File
    private val capBefore = HomeThumbs.capBytes

    @Before
    fun open() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("tm-home-thumbs").toFile()
        HomeThumbs.dir = dir
        HomeThumbs.resetForTest()
    }

    @After
    fun close() {
        HomeThumbs.dir = null
        HomeThumbs.capBytes = capBefore
        HomeThumbs.resetForTest()
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private fun picture(name: String, bytes: Int): File =
        File(dir, "src-$name.jpg").apply { writeBytes(ByteArray(bytes) { (it % 251).toByte() }) }

    private val here: AccountStamp get() = Accounts.stamp

    @Test
    fun `only Telegram's alphabet and length name a picture`() {
        for (good in listOf("AQADFAADr8YxGw", "AgADFQADYeQxGw", "abcd", "a-b_c-9", "A".repeat(100))) assertTrue(good, HomeThumbs.validKey(good))
        val bad = listOf(
            null, "", "abc", "A".repeat(101), "../../etc/passwd", "a/b/c/d", "a\\b", "a b c d", "abc\u0000d",
            "AQAD.jpg", "..", "....", "é".repeat(10), "😀😀😀😀", "\uD800abcd", "AQAD\nFAAD", "C:abcd", "%2e%2e%2f",
        )
        for (key in bad) assertFalse(key.toString(), HomeThumbs.validKey(key))
        for (key in bad.filterNotNull()) {
            HomeThumbs.keep(key, picture("x", 100))
            assertNull(HomeThumbs.find(key))
        }
        // Nothing was written anywhere for them, inside the folder or beside it.
        assertEquals(listOf("src-x.jpg"), dir.listFiles()!!.map { it.name })
    }

    @Test
    fun `a kept picture is found again by its id, and two ids differing only in case are two files`() {
        HomeThumbs.keep("AQADFAADr8YxGw", picture("a", 2_000))
        HomeThumbs.keep("aqadfaadr8yxgw", picture("b", 3_000))
        val upper = HomeThumbs.find("AQADFAADr8YxGw")
        val lower = HomeThumbs.find("aqadfaadr8yxgw")
        assertNotNull(upper)
        assertNotNull(lower)
        assertNotEquals(upper!!.name, lower!!.name)
        assertEquals(2_000L, upper.length())
        assertEquals(3_000L, lower.length())
        assertEquals(5_000L, HomeThumbs.bytes())
    }

    @Test
    fun `another profile never finds this one's pictures, and a profile no longer open keeps nothing`() {
        HomeThumbs.keep("AQADFAADr8YxGw", picture("a", 2_000))
        assertNotNull(HomeThumbs.find("AQADFAADr8YxGw", here))
        assertNull(HomeThumbs.find("AQADFAADr8YxGw", AccountStamp(here.generation, "p4k2q9")))
        assertNull(HomeThumbs.find("AQADFAADr8YxGw", AccountStamp(here.generation + 1, "p4k2q9")))
        // A write for a profile that is not the open one (a switch came while the picture arrived) is dropped.
        HomeThumbs.keep("AgADFQADYeQxGw", picture("b", 2_000), AccountStamp(here.generation + 1, "zz9"))
        assertNull(HomeThumbs.find("AgADFQADYeQxGw", AccountStamp(here.generation + 1, "zz9")))
        assertNull(HomeThumbs.find("AgADFQADYeQxGw"))
    }

    @Test
    fun `past the cap the least recently used go first`() {
        HomeThumbs.capBytes = 10_000
        val keys = (1..3).map { "AQADkey$it" }
        keys.forEachIndexed { i, key ->
            HomeThumbs.keep(key, picture("p$i", 3_000))
            // Each older than the next, as minutes apart.
            HomeThumbs.find(key)!!.setLastModified(1_000_000_000L + i * 60_000L)
        }
        assertEquals(9_000L, HomeThumbs.bytes())
        // The first one drawn again just now: no longer the oldest.
        HomeThumbs.find(keys[0])
        HomeThumbs.keep("AQADkey4", picture("p4", 3_000))
        assertTrue("under the cap: ${HomeThumbs.bytes()}", HomeThumbs.bytes() <= 10_000)
        assertNotNull("touched just now, kept", HomeThumbs.find(keys[0]))
        assertNull("the oldest went", HomeThumbs.find(keys[1]))
        assertNull("the next oldest went, down to four fifths of the cap", HomeThumbs.find(keys[2]))
        assertNotNull("the newest stays", HomeThumbs.find("AQADkey4"))
    }

    @Test
    fun `nothing that is not a thumbnail is kept`() {
        HomeThumbs.keep("AQADempty", picture("e", 0))
        HomeThumbs.keep("AQADhuge", picture("h", (HomeThumbs.MAX_FILE_BYTES + 1).toInt()))
        HomeThumbs.keep("AQADgone", File(dir, "missing.jpg"))
        assertNull(HomeThumbs.find("AQADempty"))
        assertNull(HomeThumbs.find("AQADhuge"))
        assertNull(HomeThumbs.find("AQADgone"))
        assertEquals(0L, HomeThumbs.bytes())
    }

    @Test
    fun `a picture that did not decode is forgotten`() {
        HomeThumbs.keep("AQADbroken", picture("x", 500))
        HomeThumbs.forget("AQADbroken")
        assertNull(HomeThumbs.find("AQADbroken"))
    }

    @Test
    fun `sign out empties the profile's pictures, Free up space every profile's`() {
        HomeThumbs.keep("AQADFAADr8YxGw", picture("a", 2_000))
        // Another profile's folder, as a switch would have left it.
        val other = File(dir, "home-thumbs-p4k2q9").apply { mkdirs() }
        File(other, "41514144").writeBytes(ByteArray(700))
        assertEquals(2_700L, HomeThumbs.bytes())
        HomeCache.clear()
        assertNull("the signed out profile's are gone at once", HomeThumbs.find("AQADFAADr8YxGw"))
        HomeThumbs.clearAll()
        assertEquals(0L, HomeThumbs.bytes())
        assertTrue(other.listFiles().isNullOrEmpty())
    }

    @Test
    fun `the stable id survives the Home cache written by another run, the file ids do not`() {
        val item = MediaItem(
            chatId = 1, messageId = 2, fileId = 3, title = "a", sizeBytes = 1, durationSec = 1, mimeType = "video/mp4",
            thumbnailFileId = 44, miniThumbnail = null, date = 5, thumbnailKey = "AQADFAADr8YxGw",
        )
        val json = HomeCache.itemJson(item)
        val later = HomeCache.itemOf(json, keepIds = false)!!
        assertEquals(0, later.thumbnailFileId)
        assertEquals("AQADFAADr8YxGw", later.thumbnailKey)
        // A cache from before this version, and one with a key that could not be a name.
        assertEquals("", HomeCache.itemOf(org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3}"), keepIds = false)!!.thumbnailKey)
        assertEquals("", HomeCache.itemOf(org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"tk\":\"../../x\"}"), keepIds = false)!!.thumbnailKey)
        assertEquals("", HomeCache.itemOf(org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"tk\":5}"), keepIds = false)!!.thumbnailKey)
    }
}
