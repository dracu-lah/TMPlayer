package com.tmplayer.ui.components

import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.MediaItem
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before

class PromoCoverBookTest {
    private var next = 1L

    private fun video(name: String, mini: ByteArray?) = MediaItem(
        chatId = 1, messageId = next++, fileId = 1, title = name, sizeBytes = 1, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = mini, date = 1, fileName = name,
    )

    @After
    fun clear() = PromoCoverBook.clear()

    @Test
    fun anAdvertFoundInOneListIsKnownToEveryTile() {
        val ad = byteArrayOf(5, 4, 3, 2, 1)
        assertFalse(PromoCoverBook.isPromo(ad))
        PromoCoverBook.observe(
            listOf(
                video("Harbour Notes (2026).mkv", ad.copyOf()),
                video("Lantern Road (2025).mkv", ad.copyOf()),
                video("Quiet River (2024).mkv", ad.copyOf()),
            ),
        )
        assertTrue(PromoCoverBook.isPromo(ad.copyOf()))
        assertFalse(PromoCoverBook.isPromo(byteArrayOf(1, 1, 1)))
        assertFalse(PromoCoverBook.isPromo(null))
        assertFalse(PromoCoverBook.isPromo(ByteArray(0)))
    }

    @Test
    fun theEpisodesOfOneShowLeaveTheBookEmpty() {
        val art = byteArrayOf(7, 7, 7)
        PromoCoverBook.observe((1..5).map { video("Harbour.Notes.S01E0$it.mkv", art.copyOf()) })
        assertFalse(PromoCoverBook.isPromo(art))
    }

    @Test
    fun theBookKeepsAtMostItsCap() {
        repeat(PromoCoverBook.MAX_KEYS + 50) { n ->
            val art = byteArrayOf(n.toByte(), (n shr 8).toByte(), 9, 9)
            PromoCoverBook.observe(listOf("Alpha (2020)", "Bravo (2021)", "Charlie (2022)").map { video("$it.mkv", art.copyOf()) })
        }
        assertFalse(PromoCoverBook.isPromo(byteArrayOf(0, 0, 9, 9)))
        val last = PromoCoverBook.MAX_KEYS + 49
        assertTrue(PromoCoverBook.isPromo(byteArrayOf(last.toByte(), (last shr 8).toByte(), 9, 9)))
    }

    @Test
    fun aSharpPictureOnThreeTitlesIsKnownToEveryTile() {
        PromoCoverBook.noteSharp(77L, "a", "appakutty")
        PromoCoverBook.noteSharp(77L, "b", "crime 302")
        assertFalse(PromoCoverBook.isSharpPromo(77L))
        PromoCoverBook.noteSharp(77L, "c", "mookuthi amman")
        assertTrue(PromoCoverBook.isSharpPromo(77L))
        assertFalse(PromoCoverBook.isSharpPromo(0L))
        PromoCoverBook.noteSharp(0L, "", "")
    }

    @Test
    fun aSeriesCoverOnThreeEpisodesIsNoAdvert() {
        PromoCoverBook.clear()
        for (n in 1..3) PromoCoverBook.noteSharp(88L, "ep$n", PromoCoverBook.seriesKey("Harbour Notes S01E0$n"))
        assertFalse(PromoCoverBook.isSharpPromo(88L))
        PromoCoverBook.noteSharp(88L, "other", PromoCoverBook.seriesKey("Another Show S02E01"))
        assertTrue(PromoCoverBook.isSharpPromo(88L))
    }

    private lateinit var dir: File

    @Before
    fun folder() {
        dir = java.nio.file.Files.createTempDirectory("promo-book").toFile()
        HomeThumbs.dir = dir
    }

    @After
    fun unfolder() {
        HomeThumbs.dir = null
        dir.deleteRecursively()
    }

    private fun keep(key: String, bytes: ByteArray) {
        val src = File(dir, "src-$key")
        src.writeBytes(bytes)
        HomeThumbs.keep(key, src)
    }

    @Test
    fun thumbnailsOnTheDiskAreHashedWithNoTileAndFlagTheLogo() {
        val logo = ByteArray(300) { (it % 7).toByte() }
        val keys = listOf("AQADpCEA" to "Appakutty (2026)", "AQADnCEA" to "Crime 302 (2026)", "AQADgiEA" to "O.M (2026)", "AQADPCEA" to "Sathyavan (2026)")
        for ((k, _) in keys) keep(k, logo)
        PromoCoverBook.seedKeys(keys)
        val hash = com.tmplayer.data.PromoCovers.keyOf(logo)
        assertTrue(PromoCoverBook.isSharpPromo(hash))
        // The flag is kept: a fresh run reads it back.
        PromoCoverBook.clear()
        assertFalse(PromoCoverBook.isSharpPromo(hash))
        PromoCoverBook.load()
        assertTrue(PromoCoverBook.isSharpPromo(hash))
    }

    @Test
    fun oneTitleOnFourFilesOrASeriesCoverIsNotFlagged() {
        val art = ByteArray(300) { (it % 5).toByte() }
        val keys = (1..4).map { "AQAD${it}xxxx" to "Wednesday S01E0$it" }
        for ((k, _) in keys) keep(k, art)
        PromoCoverBook.seedKeys(keys)
        assertFalse(PromoCoverBook.isSharpPromo(com.tmplayer.data.PromoCovers.keyOf(art)))
        assertFalse(File(dir, "promo-covers.txt").exists())
    }

    @Test
    fun garbageStoreAndEmptyFilesFlagNothing() {
        File(dir, "promo-covers.txt").writeText("::,abc,0,\u0000,--")
        PromoCoverBook.load()
        assertFalse(PromoCoverBook.isSharpPromo(1L))
        val keys = listOf("AQADaaaa" to "A (2020)", "AQADbbbb" to "B (2021)", "AQADcccc" to "C (2022)")
        for ((k, _) in keys) File(HomeThumbs.dir, "x").also { keep(k, ByteArray(0)) }
        PromoCoverBook.seedKeys(keys)
        assertFalse(PromoCoverBook.isSharpPromo(0L))
    }
}
