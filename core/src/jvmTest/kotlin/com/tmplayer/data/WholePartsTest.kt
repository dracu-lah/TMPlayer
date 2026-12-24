package com.tmplayer.data

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Whole videos posted as "Name.part001.mkv", "Name.part002.mkv" or "001.mkv", "002.mkv", beside raw byte pieces named alike. */
class WholePartsTest {

    private val mb = 1024L * 1024

    private fun file(
        id: Long,
        name: String,
        size: Long,
        duration: Int,
        sender: Long = 7,
    ) = MediaItem(
        chatId = 1, messageId = id shl 20, fileId = id.toInt(), title = name.substringBeforeLast('.'),
        sizeBytes = size, durationSec = duration, mimeType = "video/x-matroska",
        thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name, senderId = sender,
    )

    private fun long(show: String = "Night.Train.2019") = listOf(
        file(10, "$show.part001.mkv", 39969 * mb / 10, 5666),
        file(11, "$show.part002.mkv", 3196 * mb / 10, 457),
    )

    private fun tiles(items: List<MediaItem>) = SeriesShelf.arrange(items, emptyMap()).filterIsInstance<ShelfEntry.File>().map { it.item }

    @Test
    fun `parts with a length of their own are not joined byte by byte`() {
        assertEquals(2, SplitPieces.join(long()).size)
        assertTrue(SplitPieces.join(long()).all { it.pieces.isEmpty() })
    }

    @Test
    fun `they are one video in two parts, whatever their sizes, with a year or without`() {
        for (name in listOf("Night.Train.2019", "Night.Train", "Night.Train.2019.1080p.WEB")) {
            val tile = tiles(long(name).reversed()).single()
            assertEquals(listOf(10L, 11L), tile.parts.map { it.messageId shr 20 }, name)
        }
    }

    @Test
    fun `the player goes on to the second part`() {
        val items = long()
        assertTrue(EpisodeNeighbours.showOf(items[0]) != null)
        assertEquals(items[1].id, EpisodeNeighbours.around(items[0], items).next?.id)
        assertEquals(items[0].id, EpisodeNeighbours.around(items[1], items).previous?.id)
        assertTrue(SplitPieces.forPlayer(items).isEmpty())
    }

    @Test
    fun `an episode in two parts plays both before the next episode`() {
        val items = long("Night.Train.S01E01") + file(12, "Night.Train.S01E02.mkv", 4000 * mb, 6000)
        assertEquals(items[1].id, EpisodeNeighbours.around(items[0], items).next?.id)
        assertEquals(items[2].id, EpisodeNeighbours.around(items[1], items).next?.id)
    }

    @Test
    fun `raw byte pieces go on being joined when only the first states a length`() {
        val items = listOf(
            file(10, "Night.Train.2019.part001.mkv", 2000 * mb, 7200),
            file(11, "Night.Train.2019.part002.mkv", 300 * mb, 0),
        )
        assertEquals(2, SplitPieces.join(items).single().pieces.size)
        assertEquals(2, SplitPieces.forPlayer(items).size)
    }

    @Test
    fun `bare numbers with lengths are parts of one video`() {
        val items = listOf(file(10, "001.mkv", 3996 * mb, 5666), file(11, "002.mkv", 320 * mb, 457))
        val tile = tiles(items.reversed()).single()
        assertEquals(listOf("001.mkv", "002.mkv"), tile.parts.map { it.fileName })
        assertEquals("002.mkv", EpisodeNeighbours.around(items[0], items).next?.fileName)
    }

    @Test
    fun `bare numbers cut alike without lengths are joined`() {
        val items = listOf(file(10, "001.mkv", 2000 * mb, 7200), file(11, "002.mkv", 2000 * mb, 0), file(12, "003.mkv", 90 * mb, 0))
        val joined = SplitPieces.join(items.reversed()).single()
        assertEquals(listOf("001.mkv", "002.mkv", "003.mkv"), joined.pieces.map { it.fileName })
        assertEquals(3, SplitPieces.report(joined)!!.playable)
        assertEquals(3, SplitPieces.forPlayer(joined.pieces).size)
        assertEquals(1, SplitPieces.join(SplitPieces.join(items)).size)
    }

    @Test
    fun `bare numbers that could be episodes are left alone`() {
        fun alone(vararg items: MediaItem) {
            val out = SplitPieces.join(items.toList())
            assertEquals(items.size, out.size)
            assertTrue(out.all { it.pieces.isEmpty() && it.parts.isEmpty() })
        }
        // Too small to have been cut for Telegram's limit.
        alone(file(10, "001.mkv", 700 * mb, 1400), file(11, "002.mkv", 690 * mb, 1400))
        // Not cut alike.
        alone(file(10, "001.mkv", 3000 * mb, 5000), file(11, "002.mkv", 2500 * mb, 5000), file(12, "003.mkv", 100 * mb, 50))
        // Another sender, far apart, and no first one.
        alone(file(10, "001.mkv", 3996 * mb, 5666), file(11, "002.mkv", 320 * mb, 457, sender = 8))
        alone(file(10, "001.mkv", 3996 * mb, 5666), file(400, "002.mkv", 320 * mb, 457))
        alone(file(10, "002.mkv", 3996 * mb, 5666), file(11, "003.mkv", 320 * mb, 457))
    }

    @Test
    fun `any name is read without a fault`() {
        val random = Random(20261224)
        val alphabet = "0123456789part._- ()[]mkvé"
        val items = (1L..600L).map { n ->
            val junk = String(CharArray(random.nextInt(0, 80)) { alphabet[random.nextInt(alphabet.length)] })
            val name = when (n % 3) {
                0L -> junk
                1L -> "$junk.mkv"
                else -> "00${random.nextInt(10)}.mkv"
            }
            file(n, name, random.nextLong(-5, 5000 * mb), random.nextInt(-2, 9000), random.nextLong(3))
        }
        items.forEach { SplitPieces.bareNumber(it.fileName) }
        val out = SplitPieces.join(items)
        val held = out.sumOf { maxOf(1, it.pieces.size, it.parts.size) }
        assertTrue(held <= items.size)
        tiles(items)
        assertNull(SplitPieces.bareNumber("9999999999999999999.mkv"))
    }
}
