package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A set of parts is judged by its total: a small part is never lost, and a small set of nothing stays out. */
class SplitSetsKeptTest {

    private var nextId = 1L
    private val mb = 1024L * 1024

    private fun file(name: String, size: Long, duration: Int = 0, sender: Long = 0) = MediaItem(
        chatId = 7, messageId = nextId++, fileId = nextId.toInt() + 500, title = name, sizeBytes = size,
        durationSec = duration, mimeType = "", thumbnailFileId = 0, miniThumbnail = null, date = nextId.toInt(),
        fileName = name, senderId = sender,
    )

    private fun grid(items: List<MediaItem>, max: Long = SizeFilter.DEFAULT_MAX) =
        SizeFilter.shown(items, SizeFilter.DEFAULT_MIN, max)

    private fun whole(names: List<Pair<String, Long>>) = names.map { file(it.first, it.second) }

    private fun assertOneVideo(files: List<MediaItem>) {
        files.forEach { assertTrue(it.fileName, listed(it)) }
        val split = grid(files)
        assertEquals(0, split.hidden)
        val joined = SplitPieces.join(split.kept).single()
        assertEquals(files.size, joined.pieces.size)
    }

    private fun listed(item: MediaItem) = MediaText.looksLikeVideo(item.fileName, "", item.sizeBytes) ||
        MediaText.listsAsVideoArchive(item.fileName, item.sizeBytes)

    private fun set(pattern: (Int) -> String, count: Int, full: Long, last: Long = full) =
        whole((1..count).map { pattern(it) to if (it == count) last else full })

    @Test
    fun `a small last part stays with its set`() {
        assertOneVideo(set({ "Night.Train.2019.1080p.mkv.00$it" }, 4, 1000 * mb, 30 * mb))
        assertOneVideo(set({ "Night.Train.2019.1080p.part$it.rar" }, 4, 1000 * mb, 12 * mb))
        assertOneVideo(set({ "Night Train.part$it.rar" }, 4, 1000 * mb, 40 * mb))
        assertOneVideo(set({ "example.site cc7d3ef76033c9.zip.00$it" }, 4, 1000 * mb, 90 * mb))
    }

    @Test
    fun `parts under the floor make the video their total says`() {
        assertOneVideo(set({ "Night.Train.2019.1080p.zip.%03d".format(it) }, 20, 45 * mb))
        assertOneVideo(set({ "Night Train.zip.%03d".format(it) }, 4, 150 * mb))
        assertOneVideo(set({ "Night Train.part%02d.rar".format(it) }, 11, 95 * mb))
    }

    @Test
    fun `a small set named like nothing is no video`() {
        val files = set({ "Night Train.zip.00$it" }, 4, 100 * mb)
        assertTrue(SplitPieces.join(grid(files).kept).isEmpty())
        assertTrue(SplitPieces.join(listOf(file("Night Train.zip.001", 100 * mb))).isEmpty())
    }

    @Test
    fun `photo packs and backups are no video parts`() {
        listOf("holiday photos.zip.001", "PhoneBackup_2024.zip.002", "The.Album.2024.zip.001", "scans.part2.rar").forEach {
            assertFalse(it, MediaText.listsAsVideoArchive(it, 95 * mb))
        }
    }

    @Test
    fun `a last part alone on its page is not lost`() {
        listOf("Night.Train.2019.mkv.004", "Night.Train.2019.part004.mkv", "Night.Train.2019.zip.004").forEach {
            assertEquals(it, 0, grid(listOf(file(it, 30 * mb))).hidden)
        }
        // A whole video named as a part is still judged alone.
        assertEquals(1, grid(listOf(file("Night.Train.part002.mkv", 30 * mb, duration = 60))).hidden)
    }

    @Test
    fun `a whole set of scraps stays hidden, and the total is held to the largest too`() {
        assertEquals(3, grid(set({ "Clip.mkv.00$it" }, 3, 1 * mb, 100_000)).hidden)
        assertEquals(3, grid(set({ "Clip.mkv.00$it" }, 3, 900 * mb, 800 * mb), max = 2048 * mb).hidden)
    }

    @Test
    fun `parts as full as the first may go on`() {
        assertTrue(SplitPieces.mayGoOn(set({ "Clip.mkv.00$it" }, 3, 900 * mb)))
        assertFalse(SplitPieces.mayGoOn(set({ "Clip.mkv.00$it" }, 3, 900 * mb, 30 * mb)))
    }

    @Test
    fun `numbers before the extension join as a dashed run does`() {
        val parts = (1..3).map { file("Night.Train.2019.1080p.00$it.mkv", if (it == 3) 700 * mb else 2000 * mb, sender = 5) }
        assertEquals(3, SplitPieces.join(parts).single().pieces.size)
    }
}
