package com.tmplayer.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sets whose part number Telegram cut out of the name: every file arrives called the same. */
class CutSetsTest {

    private var nextId = 1L

    @After
    fun forget() = VideoCorrections.set(emptyMap())

    private val stem = "Harbour.Notes.The.Long.Winter.Of.The.Lighthouse.Keeper.2024.1080p"

    private fun file(size: Long, name: String = "$stem.mkv", sender: Long = 3, id: Long = nextId++, duration: Int = 0) = MediaItem(
        chatId = 7,
        messageId = id,
        fileId = id.toInt() + 500,
        title = name,
        sizeBytes = size,
        durationSec = duration,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = id.toInt(),
        fileName = name,
        senderId = sender,
    )

    /** A RAR5 volume's first bytes saying it is part [number] of a set. */
    private fun header(number: Long): ByteArray =
        RarFixtures.rar5(volume = if (number == 1L) null else number - 1).also { bytes ->
            // The first volume of a set says it is a volume and states no number.
            if (number == 1L) bytes[FLAGS_AT] = 1
        }

    private val name = "$stem.rar"

    private suspend fun open(files: List<MediaItem>, lead: MediaItem, numbers: Map<String, Long>): List<MediaItem>? =
        SplitPieces.lookUp(lead, head = { numbers[it.id]?.let(::header) }) { _, _ -> MediaPage(files, MediaCursors(), endReached = true) }

    @Test
    fun `a cut name is never numbered by its place in the chat`() {
        for (ending in listOf("rar", "zip", "mkv", "mp4")) {
            val files = listOf(file(FULL, "$stem.$ending"), file(FULL, "$stem.$ending"), file(LAST, "$stem.$ending"))
            assertTrue(SplitPieces.join(files).none { it.isJoined })
            // Two full parts are not one file posted twice.
            assertEquals(3, SameVideo.group(files).size)
            assertTrue(VideoCopies.versionsAmong(files[0], files).isEmpty())
        }
        // A double post of an ordinary size stays copies.
        assertEquals(1, SameVideo.group(listOf(file(LAST), file(LAST))).size)
    }

    @Test
    fun `headers number a rar set whatever order it was posted in`() = runBlocking {
        val (c, a, b) = listOf(file(LAST, name), file(FULL, name), file(FULL, name))
        val numbers = mapOf(a.id to 1L, b.id to 2L, c.id to 3L)
        val found = open(listOf(b, a, c), a, numbers)!!
        assertEquals(listOf(a.id, b.id, c.id), found.map { it.id })
        assertEquals((1..3).map { "$stem.part$it.rar" }, found.map { it.fileName })
        assertTrue(found.all { ArchiveWindows.isRarVolume(it.fileName) })
    }

    @Test
    fun `parts three and four loaded alone keep their numbers`() = runBlocking {
        val three = file(FULL, name)
        val four = file(LAST, name)
        val found = open(listOf(four, three), three, mapOf(three.id to 3L, four.id to 4L))!!
        assertEquals(listOf("$stem.part3.rar", "$stem.part4.rar"), found.map { it.fileName })
        assertEquals(0, SplitPieces.report(found).playable)
    }

    @Test
    fun `a missing part ends what plays there`() = runBlocking {
        val one = file(FULL, name)
        val three = file(LAST, name)
        val found = open(listOf(three, one), one, mapOf(one.id to 1L, three.id to 3L))!!
        assertEquals(listOf(one.id), SplitPieces.playablePieces(found).map { it.id })
    }

    @Test
    fun `without proof or with two claims to a number nothing is joined`() = runBlocking {
        val one = file(FULL, name)
        val two = file(LAST, name)
        assertNull(open(listOf(two, one), one, emptyMap()))
        assertNull(open(listOf(two, one), one, mapOf(one.id to 1L, two.id to 1L)))
    }

    @Test
    fun `two episodes with one cut name and unlike sizes are neither joined nor folded`() {
        val episode = "Harbour.Notes.The.Long.Winter.Of.The.Lighthouse.Keeper.2024.S01.mkv"
        val episodes = listOf(file(1_300 * MB, episode), file(1_100 * MB, episode))
        assertTrue(SplitPieces.join(episodes).none { it.isJoined })
        assertEquals(2, SameVideo.group(episodes).size)
    }

    @Test
    fun `mkv, zip and rar pieces of one stem are three sets`() {
        val files = listOf("mkv", "zip", "rar").flatMap { inner -> (1..2).map { file(if (it == 2) LAST else FULL, "Harbour.2024.1080p.$inner.00$it") } }
        val sets = SplitPieces.join(files).filter { it.isJoined }
        assertEquals(3, sets.size)
        assertTrue(sets.all { set -> set.pieces.map { it.fileName.substringBeforeLast('.') }.toSet().size == 1 })
        // A number alone still bridges to the one set there is.
        val bridged = listOf(file(FULL, "Harbour.2024.1080p.001"), file(LAST, "Harbour.2024.1080p.zip.002"))
        assertEquals(2, SplitPieces.join(bridged).single().pieces.size)
    }

    /** Pages of the chat, newest first; [asked] counts the reads. */
    private class Pages(private val pages: List<List<MediaItem>>) {
        var asked = 0
        val fetch: suspend (String, MediaCursors) -> MediaPage? = { _, cursors ->
            asked++
            val at = cursors.video.toInt()
            MediaPage(pages[at], MediaCursors(video = at + 1L), endReached = at == pages.lastIndex)
        }
    }

    @Test
    fun `an older page that claims a number again ends it`() = runBlocking {
        val a1 = file(FULL, name)
        val b2 = file(LAST, name)
        val a2 = file(FULL, name)
        val a3 = file(LAST - 1, name)
        val b1 = file(FULL, name)
        val numbers = mapOf(a1.id to 1L, b2.id to 2L, a2.id to 2L, a3.id to 3L, b1.id to 1L)
        val pages = Pages(listOf(listOf(a1, b2), listOf(a2, a3, b1)))
        assertNull(SplitPieces.lookUp(a1, head = { numbers[it.id]?.let(::header) }, fetch = pages.fetch))
    }

    @Test
    fun `a whole long name with its part number is not searched by headers`() = runBlocking {
        val parts = listOf(file(FULL, "$stem.part1.rar"), file(LAST, "$stem.part2.rar"))
        var heads = 0
        val pages = Pages(listOf(parts))
        val found = SplitPieces.lookUp(parts[0], known = parts, head = { heads++; null }, fetch = pages.fetch)
        assertEquals(parts.map { it.id }, found?.map { it.id })
        assertEquals(0, heads)
        assertEquals(0, pages.asked)
    }

    @Test
    fun `a lead kept under its proven name finds its set again`() = runBlocking {
        val one = file(FULL, name)
        val two = file(LAST, name)
        val numbers = mapOf(one.id to 1L, two.id to 2L)
        val kept = one.copy(fileName = "$stem.part1.rar")
        val found = SplitPieces.lookUp(kept, head = { numbers[it.id]?.let(::header) }, fetch = Pages(listOf(listOf(two, one))).fetch)
        assertEquals(listOf(one.id, two.id), found?.map { it.id })
    }

    @Test
    fun `a first file that is no volume ends it before the chat is read`() = runBlocking {
        val single = file(FULL, name)
        val pages = Pages(listOf(listOf(single)))
        assertNull(SplitPieces.lookUp(single, head = { RarFixtures.rar5() }, fetch = pages.fetch))
        assertEquals(0, pages.asked)
    }

    @Test
    fun `a head that failed is not asked for again`() = runBlocking {
        val one = file(FULL, name)
        val two = file(LAST, name)
        val dead = file(FULL, name)
        val numbers = mapOf(one.id to 1L, two.id to 2L)
        val asked = HashMap<String, Int>()
        val pages = Pages(listOf(listOf(dead, one), listOf(dead, two)))
        SplitPieces.lookUp(one, head = { asked.merge(it.id, 1, Int::plus); numbers[it.id]?.let(::header) }, fetch = pages.fetch)
        assertEquals(1, asked[dead.id])
    }

    @Test
    fun `heads that take too long end the lookup with nothing joined`() = runTest {
        val parts = (1..6).map { file(if (it == 6) LAST else FULL, name) }
        val numbers = parts.withIndex().associate { (at, item) -> item.id to at + 1L }
        val slow: suspend (MediaItem) -> ByteArray? = { delay(9_000); header(numbers.getValue(it.id)) }
        assertNull(SplitPieces.lookUp(parts[0], head = slow, fetch = Pages(listOf(parts)).fetch))
    }

    private companion object {
        const val MB = 1024L * 1024
        const val FULL = 2_000 * MB
        const val LAST = 700 * MB

        /** The signature, the checksum, then size, type and flags: the archive's flags byte. */
        const val FLAGS_AT = 8 + 4 + 3
    }
}
