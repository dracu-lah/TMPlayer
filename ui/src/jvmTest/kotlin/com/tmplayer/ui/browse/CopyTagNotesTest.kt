package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.data.PlayPolicy
import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain line per tag under the player's Copies list (T5): each tag once, only tags the copies carry, nothing for garbage. */
class CopyTagNotesTest {

    private var nextId = 1L

    private fun copy(name: String) = MediaItem(
        chatId = 7, messageId = nextId++, fileId = 0, title = name, sizeBytes = 1_000_000_000, durationSec = 2600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = nextId.toInt(), fileName = name,
    )

    @Test
    fun `the tags of the list get one line each, source then format`() {
        val s = L.messages
        val notes = copyTagNotes(
            listOf(
                copy("Film.2026.1080p.NF.WEB-DL.DD+5.1.H.264.mkv"),
                copy("Film.2026.1080p.AV1.WEB-DL.mkv"),
                copy("Film.2026.1080p.HDRip.mkv"),
            ),
            s,
        )
        assertEquals(listOf(s.detailCopyTagWebDl, s.detailCopyTagHdrip, s.detailCopyTagH264, s.detailCopyTagAv1), notes)
        assertTrue(notes.all { it.contains(":") && !it.contains('\u2014') && !it.contains('\u2013') })
    }

    @Test
    fun `a tag that appears in several copies is explained once`() {
        val notes = copyTagNotes(listOf(copy("A.1080p.WEB-DL.mkv"), copy("B.720p.WEB-DL.mkv")), L.messages)
        assertEquals(listOf(L.messages.detailCopyTagWebDl), notes)
    }

    @Test
    fun `colour range lines carry the tag the file names`() {
        val notes = copyTagNotes(listOf(copy("Film.2160p.WEB-DL.HDR10+.HEVC.mkv"), copy("Film.2160p.DV.mkv")), L.messages)
        assertTrue(L.messages.detailCopyTagHdr("HDR10+") in notes)
        assertTrue(L.messages.detailCopyTagDolbyVision in notes)
        assertTrue(L.messages.detailCopyTagHevc in notes)
    }

    @Test
    fun `old formats name themselves`() {
        val notes = copyTagNotes(listOf(copy("Old.Film.DVDRip.XviD.avi")), L.messages)
        assertTrue(L.messages.detailCopyTagOldCodec("XviD") in notes)
        assertTrue(L.messages.detailCopyTagDvd in notes)
    }

    @Test
    fun `no copies, no tags and garbage names say nothing`() {
        assertEquals(emptyList<String>(), copyTagNotes(emptyList(), L.messages))
        val junk = listOf("", "   ", "\u0000\u0000", "x".repeat(100_000), "\uD83D\uDE00.mkv", "WEB-DL".repeat(5_000).take(200)).map(::copy)
        // Nothing throws; a name with no known tag adds no line.
        val notes = copyTagNotes(junk.take(5), L.messages)
        assertTrue(notes.isEmpty())
    }

    @Test
    fun `the Play build explains no release source, only the formats`() {
        val s = L.messages
        val copies = listOf(copy("Film.2026.1080p.WEB-DL.HEVC.HDR10.mkv"), copy("Film.2026.HDRip.Blu-ray.mkv"))
        PlayPolicy.storeBuild = true
        try {
            val notes = copyTagNotes(copies, s)
            assertEquals(listOf(s.detailCopyTagHevc, s.detailCopyTagHdr("HDR10")), notes)
        } finally {
            PlayPolicy.storeBuild = false
        }
        assertTrue(copyTagNotes(copies, s).contains(s.detailCopyTagWebDl))
    }
}
