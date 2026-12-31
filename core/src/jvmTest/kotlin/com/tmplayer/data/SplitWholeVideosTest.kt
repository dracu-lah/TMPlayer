package com.tmplayer.data

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Name.part001.mkv" files that are each a whole video: played one after another, never joined as bytes. */
class SplitWholeVideosTest {

    private fun part(number: Int, size: Long, name: String = "Night.Train.2019") = MediaItem(
        chatId = 7,
        messageId = number.toLong(),
        fileId = 500 + number,
        title = "$name.part%03d.mkv".format(number),
        sizeBytes = size,
        durationSec = 0,
        mimeType = "video/x-matroska",
        thumbnailFileId = 900 + number,
        miniThumbnail = null,
        date = number,
        fileName = "$name.part%03d.mkv".format(number),
    )

    private val first = part(1, 3_990 * MB)
    private val second = part(2, 1_420 * MB)
    private val pair = listOf(second, first)

    @Before
    @After
    fun forget() = PieceHeads.clear()

    private fun read(items: List<MediaItem>, bytes: ByteArray? = EBML) = runBlocking { PieceHeads.ask(items) { bytes } }

    private fun joinedPieces(items: List<MediaItem>) = SplitPieces.join(items).single().pieces.size

    @Test
    fun `parts that open as videos stay two files of one video and the first steps to the second`() {
        for (start in listOf(EBML, MP4)) {
            PieceHeads.clear()
            read(pair, start)
            assertTrue(SplitPieces.join(pair).none { it.isJoined })
            val card = SameVideo.cards(pair).single()
            assertEquals(listOf(first.id, second.id), card.parts.map { it.id })
            assertEquals(second.id, EpisodeNeighbours.around(first, pair).next?.id)
        }
    }

    @Test
    fun `byte pieces stay joined unread and read, whatever pictures they carry`() {
        assertEquals(2, joinedPieces(pair))
        read(pair, ByteArray(64) { 7 })
        assertEquals(false, PieceHeads.answer(second))
        assertEquals(2, joinedPieces(pair))
        assertTrue(PieceHeads.wholeParts.value.isEmpty())
    }

    @Test
    fun `a failed read is no answer and is not asked again at once`() {
        var asked = 0
        val heads: List<suspend (MediaItem) -> ByteArray?> = listOf({ null }, { ByteArray(3) }, { error("offline") })
        for (head in heads) {
            PieceHeads.clear()
            asked = 0
            repeat(3) { runBlocking { PieceHeads.ask(pair) { asked++; head(it) } } }
            assertEquals(1, asked)
            assertNull(PieceHeads.answer(second))
            assertEquals(2, joinedPieces(pair))
        }
    }

    @Test
    fun `a slow read holds the page up once at most`() = runBlocking {
        val slow: suspend (MediaItem) -> ByteArray? = { awaitCancellation() }
        val started = System.nanoTime()
        PieceHeads.ask(pair, waitMs = 50, head = slow)
        PieceHeads.ask(pair, waitMs = 60_000, head = slow)
        assertTrue(System.nanoTime() - started < 10_000_000_000L)
    }

    @Test
    fun `every set on a page is read, one part each`() {
        val items = (1..20).flatMap { set ->
            (1..3).map { part(it, 900 * MB, name = "Set$set").copy(messageId = set * 10L + it) }
        }
        val asked = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        runBlocking { PieceHeads.ask(items) { asked.add(it.splitPiece?.number ?: 0); EBML } }
        assertEquals(List(20) { 2 }, asked.toList())
        assertTrue(SplitPieces.join(items).none { it.isJoined })
    }

    @Test
    fun `two uploads of one name are each read`() {
        val again = listOf(part(2, 700 * MB).copy(messageId = 4), part(1, 2_000 * MB).copy(messageId = 3))
        val asked = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        runBlocking { PieceHeads.ask(again + pair) { asked.add(it.messageId); EBML } }
        assertEquals(listOf(2L, 4L), asked.sorted())
    }

    @Test
    fun `a read that failed offline is asked again when the line returns`() = runBlocking {
        var online = false
        var asked = 0
        PieceHeads.ask(pair) { asked++; if (online) EBML else null }
        online = true
        PieceHeads.lineBack()?.join()
        assertEquals(2, asked)
        assertEquals(true, PieceHeads.answer(second))
        assertNull(PieceHeads.lineBack())
    }

    @Test
    fun `answers survive the file they are kept in and garbage says nothing`() {
        read(pair)
        val file = File.createTempFile("piece-heads", null)
        try {
            PieceHeadsDisk.save(file)
            PieceHeads.clear()
            PieceHeadsDisk.load(file)
            assertEquals(true, PieceHeads.answer(second))
            assertEquals(1, PieceHeads.wholeParts.value.size)
            var asked = 0
            runBlocking { PieceHeads.ask(pair) { asked++; null } }
            assertEquals(0, asked)

            PieceHeads.clear()
            for (bad in listOf("", "\u0000\u0001", "7:2 1", "7:2:3 9", "x".repeat(300_000))) {
                file.writeText(bad)
                PieceHeadsDisk.load(file)
            }
            assertTrue(PieceHeads.state.value.isEmpty())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `a card joined before its parts were read is handed to a player as its first file`() {
        val card = SplitPieces.join(pair).single()
        assertSame(card, SplitPieces.asPlayed(card))
        read(pair)
        assertEquals(first.sizeBytes, SplitPieces.asPlayed(card).sizeBytes)
        assertTrue(SplitPieces.asPlayed(card).pieces.isEmpty())
    }

    @Test
    fun `the first file keeps the card's other copies`() {
        val other = part(9, 900 * MB, name = "Night.Train.2019.720p")
        val joined = SplitPieces.join(pair).single()
        val card = joined.copy(versions = listOf(joined, other))
        read(pair)
        val played = SplitPieces.asPlayed(card)
        assertTrue(played.pieces.isEmpty())
        assertEquals(listOf(first.id, other.id), played.versions.map { it.id })
        assertTrue(played.versions.all { it.pieces.isEmpty() })
    }

    @Test
    fun `three whole parts step one after another`() {
        val listed = listOf(part(3, 800 * MB), part(2, 3_990 * MB), first)
        read(listed)
        assertEquals(3, SameVideo.cards(listed).single().parts.size)
        assertEquals(part(3, 800 * MB).id, EpisodeNeighbours.around(part(2, 3_990 * MB), listed).next?.id)
    }

    @Test
    fun `the size limits judge whole parts each on its own and keep both`() {
        read(pair)
        assertEquals(pair, SizeFilter.keep(pair, SizeFilter.DEFAULT_MIN, SizeFilter.CEILING))
        assertEquals(listOf(first), SizeFilter.keep(pair, 2_000 * MB, SizeFilter.CEILING))
    }

    private companion object {
        val EBML = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(60)
        val MP4 = byteArrayOf(0, 0, 0, 0x20) + "ftypisom".encodeToByteArray() + ByteArray(52)

        const val MB = 1024L * 1024
    }
}
