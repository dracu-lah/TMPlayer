package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One count of a video's versions, whatever surface asks: the parts of a cut video are one. */
class VersionCountTest {

    private fun file(id: Long, name: String, size: Long, date: Int = 1_700_000_000, chat: Long = 7) = MediaItem(
        chatId = chat, messageId = id, fileId = 500 + id.toInt(), title = name, sizeBytes = size, durationSec = 7200,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = date, fileName = name,
    )

    private val one = file(1, "Film.2026.1080p.HEVC.mkv.001", 4_000_000_000)
    private val two = file(2, "Film.2026.1080p.HEVC.mkv.002", 3_000_000_000)
    private val cut = SplitPieces.joined(listOf(one, two))
    private val small = file(3, "Film.2026.720p.mkv", 2_000_000_000)

    private fun count(vararg copies: MediaItem) = VideoCopies.versionCount(cut.copy(versions = copies.toList()), allowed = null)

    private fun rows(vararg copies: MediaItem) = VersionChoices.of(copies.toList(), currentId = cut.id, allowed = null).rows

    private fun both(expected: Int, vararg copies: MediaItem) {
        assertEquals("card", expected, count(*copies))
        assertEquals("list", expected, rows(*copies).size)
    }

    @Test
    fun `the parts of one cut video are one version`() = both(2, cut, small)

    @Test
    fun `a part listed on its own beside its video is not another version`() {
        both(2, cut, small, two)
        both(2, cut, small, one)
        both(2, two, small, cut)
        // A shorter reading of the same set: only its last part was in the window.
        both(2, cut, small, SplitPieces.joined(listOf(two)))
    }

    @Test
    fun `the whole set leads over a lone part`() {
        assertEquals(2, rows(two, small, cut).first().lead.pieces.size)
    }

    @Test
    fun `the same facts posted again under another name is one version on card and list alike`() {
        val again = file(4, "Film 2026 720p.mkv", 2_000_000_000)
        both(2, cut, small, again)
    }

    @Test
    fun `parts of another chat or another video stay apart`() {
        both(3, cut, small, file(5, "Other.2026.1080p.HEVC.mkv.001", 1_000_000_000))
    }

    @Test
    fun `a television poster does not count parts, but says when some are missing`() {
        assertNull(Archives.tileBadge(cut, television = true))
        assertEquals(Archives.badge(cut), Archives.tileBadge(cut, television = false))
        val gap = SplitPieces.joined(listOf(one, file(6, "Film.2026.1080p.HEVC.mkv.003", 100)))
        assertEquals(Archives.badge(gap), Archives.tileBadge(gap, television = true))
        val discs = file(7, "Film Part 1 of 2 1080p.mkv", 1_000).let { it.copy(parts = listOf(it, file(8, "Film Part 2 of 2 1080p.mkv", 1_000))) }
        assertNull(Archives.tileBadge(discs, television = true))
        val zip = file(9, "Film.2026.zip", 1_000)
        assertEquals("ZIP", Archives.tileBadge(zip, television = true))
    }

    @Test
    fun `a name from Telegram is one safe line`() {
        assertEquals("Film 2026.mkv", MediaText.oneLine("  Film\n\r2026\u202E\u2066.mkv\u200F\u0000 ", 100))
        assertNull(MediaText.oneLine(" \u202E\u200B\n", 100))
        assertNull(MediaText.oneLine(null, 100))
        assertEquals(100, MediaText.oneLine("x".repeat(100_000), 100)!!.length)
        // A character of two halves is never cut through.
        assertEquals("ab", MediaText.oneLine("ab\uD83D\uDE00", 3))
    }
}
