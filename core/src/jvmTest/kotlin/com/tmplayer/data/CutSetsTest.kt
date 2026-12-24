package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

    private fun set(name: String = "$stem.mkv") = listOf(file(FULL, name), file(FULL, name), file(LAST, name))

    @Test
    fun `equal parts of one cut name and a smaller last one are one video in posting order`() {
        val parts = set()
        val joined = SplitPieces.join(parts.reversed()).single()
        assertEquals(parts.map { it.id }, joined.pieces.map { it.id })
        assertEquals((1..3).map { "$stem.mkv.00$it" }, joined.pieces.map { it.fileName })
        assertTrue(SplitPieces.report(joined)!!.complete)
        assertEquals(1, SameVideo.group(parts.reversed()).size)
        // Joined once, a list that still holds the files drops them.
        assertEquals(listOf(joined.id), SplitPieces.join(listOf(joined) + parts).map { it.id })
    }

    @Test
    fun `a rar set of one cut name is read as volumes`() {
        val joined = SplitPieces.join(set("$stem.rar")).single()
        assertEquals((1..3).map { "$stem.part$it.rar" }, joined.pieces.map { it.fileName })
        assertTrue(joined.pieces.all { ArchiveWindows.isRarVolume(it.fileName) })
        assertEquals(3, SplitPieces.report(joined)!!.playable)
    }

    @Test
    fun `anything less certain is left as it was`() {
        fun left(items: List<MediaItem>) = assertTrue(SplitPieces.join(items).none { it.isJoined })
        left(listOf(file(FULL), file(FULL), file(FULL)))
        left(listOf(file(FULL), file(LAST), file(FULL), file(LAST - 1)))
        left(listOf(file(FULL), file(FULL - 1), file(LAST)))
        left(listOf(file(700 * MB), file(LAST)))
        left(listOf(file(FULL), file(LAST, sender = 4)))
        left(listOf(file(FULL, sender = 0), file(LAST, sender = 0)))
        left(listOf(file(FULL), file(10 * MB, "Something.else.mkv"), file(LAST)))
        left(listOf(file(FULL, id = 100), file(LAST, id = 200)))
        left(listOf(file(FULL, duration = 3_000), file(LAST, duration = 3_000)))
        left(set("Harbour.Notes.mkv"))
    }

    @Test
    fun `two episodes with one cut name and unlike sizes are neither joined nor folded`() {
        val name = "Harbour.Notes.The.Long.Winter.Of.The.Lighthouse.Keeper.2024.S01.mkv"
        val episodes = listOf(file(1_300 * MB, name), file(1_100 * MB, name))
        assertTrue(SplitPieces.join(episodes).none { it.isJoined })
        assertEquals(2, SameVideo.group(episodes).size)
        assertTrue(VideoCopies.versionsAmong(episodes[0], episodes).isEmpty())
        // The same size is the same file posted twice.
        assertEquals(1, SameVideo.group(listOf(file(LAST), file(LAST))).size)
    }

    @Test
    fun `a player handed one part finds the rest over pages`() = runBlocking {
        val parts = set()
        val lead = SplitPieces.join(parts).single().pieces.first()
        val pages = listOf(listOf(parts[2]), listOf(parts[1], parts[0]))
        var page = 0
        val found = SplitPieces.lookUp(lead, known = emptyList(), deep = false) { _, _ ->
            val items = pages.getOrNull(page++) ?: return@lookUp null
            MediaPage(items, MediaCursors(video = page.toLong()), endReached = page == pages.size)
        }
        assertEquals(parts.map { it.id }, found?.map { it.id })
    }

    private companion object {
        const val MB = 1024L * 1024
        const val FULL = 2_000 * MB
        const val LAST = 700 * MB
    }
}
