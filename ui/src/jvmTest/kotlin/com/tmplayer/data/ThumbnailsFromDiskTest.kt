package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * SP1 (2026-12-08): a tile drawn from Home's cache has no file id yet, only Telegram's stable id of
 * its picture; the copy kept on the disk ([HomeThumbs]) is drawn without asking TDLib, and kept in
 * memory so the live row's file id finds it too. A file that does not decode is dropped.
 */
class ThumbnailsFromDiskTest {

    private lateinit var dir: File

    @Before
    fun open() {
        dir = Files.createTempDirectory("tm-thumbs-disk").toFile()
        HomeThumbs.dir = dir
        HomeThumbs.resetForTest()
        Thumbnails.trim(everything = true)
    }

    @After
    fun close() {
        Thumbnails.trim(everything = true)
        HomeThumbs.dir = null
        HomeThumbs.resetForTest()
        dir.deleteRecursively()
    }

    private fun png(name: String, width: Int): File {
        val image = java.awt.image.BufferedImage(width, width * 9 / 16, java.awt.image.BufferedImage.TYPE_INT_RGB)
        return File(dir, name).also { javax.imageio.ImageIO.write(image, "png", it) }
    }

    @Test
    fun `a kept picture is drawn with no file id, and found by the stable id after`() = runBlocking {
        HomeThumbs.keep("AQADFAADr8YxGw", png("a.png", 64))
        val drawn = Thumbnails.full(0, "AQADFAADr8YxGw")
        assertNotNull(drawn)
        assertEquals(64, drawn!!.width)
        // The live row's file id is not in memory yet, the stable id is: the tile keeps its picture.
        assertEquals(drawn, Thumbnails.peekFull(12345, "AQADFAADr8YxGw"))
    }

    @Test
    fun `nothing kept, a bad id or no id draws nothing and asks nothing`() = runBlocking {
        assertNull(Thumbnails.full(0, "AQADmissing"))
        assertNull(Thumbnails.full(0, "../../x"))
        assertNull(Thumbnails.full(0, ""))
        assertNull(Thumbnails.peekFull(0, "../../x"))
    }

    @Test
    fun `a protected video's picture is neither drawn from the disk nor kept there`() = runBlocking {
        val item = MediaItem(
            chatId = 1, messageId = 2, fileId = 3, title = "a", sizeBytes = 1, durationSec = 1, mimeType = "video/mp4",
            thumbnailFileId = 0, miniThumbnail = null, date = 5, pictureKey = "AQADprotected", canBeSaved = false,
        )
        // A copy a version before the fix kept: the item's key is empty, so it is not looked up.
        HomeThumbs.keep("AQADprotected", png("p.png", 64))
        assertEquals("", item.thumbnailKey)
        assertNull(Thumbnails.full(item.thumbnailFileId, item.thumbnailKey, keep = true))
        assertNull(Thumbnails.peekFull(item.thumbnailFileId, item.thumbnailKey))
        // With no id and no key the call never reaches the disk cache, so nothing is added to it.
        assertEquals(1, File(dir, "home-thumbs").listFiles().orEmpty().size)
        // The same picture on a savable item is still drawn: behaviour for savable videos is unchanged.
        val savable = item.copy(canBeSaved = true)
        assertNotNull(Thumbnails.full(savable.thumbnailFileId, savable.thumbnailKey))
    }

    @Test
    fun `a kept file that is not a picture is dropped`() = runBlocking {
        val garbage = File(dir, "garbage.bin").apply { writeBytes(ByteArray(600) { (it * 31).toByte() }) }
        HomeThumbs.keep("AQADgarbage", garbage)
        assertNotNull(HomeThumbs.find("AQADgarbage"))
        assertNull(Thumbnails.full(0, "AQADgarbage"))
        assertNull(HomeThumbs.find("AQADgarbage"))
    }

    @Test
    fun `the stable id's picture in memory is the open profile's only`() {
        val stamp = AccountStamp(1L, null)
        assertNotEquals(ThumbnailKeys.stable(stamp, "AQADkey"), ThumbnailKeys.stable(AccountStamp(1L, "p4k2q9"), "AQADkey"))
        assertNotEquals(ThumbnailKeys.stable(stamp, "AQADkey"), ThumbnailKeys.stable(AccountStamp(2L, null), "AQADkey"))
        assertNotEquals(ThumbnailKeys.stable(stamp, "AQADkey"), ThumbnailKeys.file(stamp, 5))
    }
}
