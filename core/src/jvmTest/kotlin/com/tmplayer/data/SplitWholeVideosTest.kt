package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Name.part001.mkv" files that are each a whole video: played one after another, never joined as bytes. */
class SplitWholeVideosTest {

    private fun part(number: Int, size: Long, thumbnail: Int = 900 + number) = MediaItem(
        chatId = 7,
        messageId = number.toLong(),
        fileId = 500 + number,
        title = "Night.Train.2019.part%03d.mkv".format(number),
        sizeBytes = size,
        durationSec = 0,
        mimeType = "video/x-matroska",
        thumbnailFileId = thumbnail,
        miniThumbnail = null,
        date = number,
        fileName = "Night.Train.2019.part%03d.mkv".format(number),
    )

    private val first = part(1, 3_990 * MB)
    private val second = part(2, 1_420 * MB)

    @Test
    fun `two files with pictures of their own stay two files of one video and the first steps to the second`() {
        val listed = listOf(second, first)
        assertTrue(SplitPieces.join(listed).none { it.isJoined })

        val card = SameVideo.cards(listed).single()
        assertEquals(listOf(first.id, second.id), card.parts.map { it.id })
        assertEquals(second.id, EpisodeNeighbours.around(first, listed).next?.id)
    }

    @Test
    fun `a start with a container header keeps a part apart without any picture`() = runBlocking {
        for (start in listOf(EBML, MP4)) {
            val listed = SplitPieces.withHeads(listOf(part(2, 1_420 * MB, thumbnail = 0), part(1, 3_990 * MB, thumbnail = 0))) { start }
            assertTrue(SplitPieces.join(listed).none { it.isJoined })
            assertEquals(2, SameVideo.cards(listed).single().parts.size)
        }
    }

    @Test
    fun `a part with no header is a byte piece even with a picture of its own`() = runBlocking {
        val listed = SplitPieces.withHeads(listOf(second, first)) { ByteArray(64) { 7 } }
        assertEquals(2, SplitPieces.join(listed).single().pieces.size)
    }

    @Test
    fun `parts with no picture and no readable start join as before`() = runBlocking {
        val bare = listOf(part(2, 1_420 * MB, thumbnail = 0), part(1, 3_990 * MB, thumbnail = 0))
        val heads: List<suspend (MediaItem) -> ByteArray?> = listOf({ null }, { ByteArray(0) }, { ByteArray(3) }, { error("offline") })
        for (head in heads) {
            val listed = SplitPieces.withHeads(bare, head)
            assertTrue(listed.all { it.opensAsVideo == null })
            assertEquals(2, SplitPieces.join(listed).single().pieces.size)
        }
    }

    @Test
    fun `three whole parts step one after another`() {
        val listed = listOf(part(3, 800 * MB), part(2, 3_990 * MB), first)
        assertEquals(3, SameVideo.cards(listed).single().parts.size)
        assertEquals(part(3, 800 * MB).id, EpisodeNeighbours.around(part(2, 3_990 * MB), listed).next?.id)
    }

    @Test
    fun `numbered pieces with no video name join whatever pictures they carry`() {
        val cut = listOf(2, 1).map { part(it, if (it == 1) 3_990 * MB else 1_420 * MB).copy(fileName = "Night.Train.2019.mkv.00$it") }
        assertEquals(2, SplitPieces.join(cut).single().pieces.size)
    }

    @Test
    fun `the size limits judge whole parts each on its own and keep both`() {
        val listed = listOf(second, first)
        val kept = SizeFilter.keep(listed, SizeFilter.DEFAULT_MIN, SizeFilter.CEILING)
        assertEquals(listed, kept)
        assertEquals(listOf(first), SizeFilter.keep(listed, 2_000 * MB, SizeFilter.CEILING))
    }

    private companion object {
        val EBML = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(60)
        val MP4 = byteArrayOf(0, 0, 0, 0x20) + "ftypisom".encodeToByteArray() + ByteArray(52)

        const val MB = 1024L * 1024
    }
}
