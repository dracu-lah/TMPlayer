package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which archives a chat lists under its videos (greyed), and the reason each one carries (U10). */
class ArchiveListingTest {

    private val gb = 1024L * 1024 * 1024

    private fun file(name: String, size: Long = 300L * 1024 * 1024, locked: Boolean = false) =
        ArchiveFile(1, 1, 1, name, size, 0, Archives.kindOf(name) ?: ArchiveKind.Other, Archives.isVolume(name), locked)

    @Test
    fun `an archive named like a video is listed, a backup is not`() {
        assertTrue(Archives.worthListing("Night.Train.2019.1080p.rar", 80_000_000))
        assertTrue(Archives.worthListing("Show.S01E02.7z", 5_000_000))
        assertTrue(Archives.worthListing("Movie.mkv.rar", 1_000))
        // A large piece of an unnamed set is a video now (MediaText.looksLikeVideoArchive), so no row for it.
        assertFalse(Archives.worthListing("Course.part2.rar", 600L * 1024 * 1024))
        assertFalse(Archives.worthListing("Phone backup 2026.zip", 80_000_000))
        assertFalse(Archives.worthListing("Magisk-module.zip", 3_000_000))
        assertFalse(Archives.worthListing("photos.tar.gz", 200_000_000))
        assertFalse(Archives.worthListing("Holiday.mkv", 3 * gb))
    }

    @Test
    fun `a large archive with any name is a video box`() {
        assertTrue(Archives.worthListing("stuff.rar", Archives.UNNAMED_VIDEO_BYTES))
        assertFalse(Archives.worthListing("stuff.rar", Archives.UNNAMED_VIDEO_BYTES - 1))
    }

    @Test
    fun `a zip the chat already lists as a video is not listed twice`() {
        assertFalse(Archives.worthListing("Night.Train.2019.1080p.zip", 900L * 1024 * 1024))
        assertFalse(Archives.worthListing("Night.Train.2019.1080p.zip.001", 900L * 1024 * 1024))
        // A small release named zip is not listed as a video, so it is named here.
        assertTrue(Archives.worthListing("Trailer.1080p.zip", 5_000_000))
    }

    @Test
    fun `the reason is the first thing wrong, a piece before a password before size`() {
        assertEquals(ArchiveWhy.Volume, file("Show.S01.1080p.part2.rar", locked = true).why)
        assertEquals(ArchiveWhy.Password, file("Show.S01.1080p.rar", locked = true).why)
        assertEquals(ArchiveWhy.Huge, file("Show.S01.1080p.7z", size = 3 * gb).why)
        assertEquals(ArchiveWhy.Compressed, file("Show.S01.1080p.rar").why)
        assertEquals(ArchiveWhy.Volume, file("Show.S01.1080p.r00").why)
        assertEquals(ArchiveWhy.Volume, file("Show.S01.1080p.7z.003").why)
    }

    @Test
    fun `every reason says the file cannot be played and what to do`() {
        for (name in listOf("A.1080p.rar", "A.1080p.part1.rar", "A.1080p.7z")) {
            val reason = file(name).reason
            assertTrue(reason.length < 130, reason)
            assertTrue("file manager" in reason || "first part" in reason, reason)
        }
        assertTrue("can't stream" in file("A.1080p.rar").reason)
        assertTrue("password" in file("A.1080p.rar", locked = true).reason)
        assertTrue("too big" in file("A.1080p.rar", size = 3 * gb).reason)
    }

    @Test
    fun `a password is read from the name or the caption`() {
        assertTrue(Archives.looksLocked("Season 1 (password 1234).rar", null))
        assertTrue(Archives.looksLocked("Show.rar", "pass: abc"))
        assertTrue(Archives.looksLocked("Show.rar", "PWD=x"))
        assertFalse(Archives.looksLocked("Bypass.2019.1080p.rar", "Season finale"))
        assertFalse(Archives.looksLocked("Show.rar", null, ""))
    }

    @Test
    fun `a handed over archive says why it cannot play, except a zip the player inspects itself`() {
        val l = com.tmplayer.i18n.L
        // A whole RAR opens in the player (a stored video plays, anything else is named there); only real volumes are blocked.
        assertNull(Archives.blockedOnOpen("Season 1.rar"))
        assertEquals(l.gridArchiveReason("7z"), Archives.blockedOnOpen("Course.7z"))
        assertEquals(l.gridArchiveReason("archive"), Archives.blockedOnOpen("backup.tar.gz"))
        assertNull(Archives.blockedOnOpen("Lectures.part2.rar")) // a RAR set's volume plays with its set (Q8)
        assertEquals(l.gridArchiveVolumeReason("RAR"), Archives.blockedOnOpen("Lectures.r00"))
        assertEquals(l.gridArchiveVolumeReason("ZIP"), Archives.blockedOnOpen("Season.z01"))
        assertNull(Archives.blockedOnOpen("Show.rar", caption = "password: 1234")) // the player inspects it and says so
        assertEquals(l.gridArchiveHugeReason("7z"), Archives.blockedOnOpen("Box.7z", sizeBytes = 3 * gb))
        assertEquals(l.gridArchiveReason("RAR"), Archives.blockedOnOpen("download", "application/vnd.rar"))
        // A ZIP, or the pieces of a split one, is the player's to open and inspect.
        assertNull(Archives.blockedOnOpen("Season 1.zip"))
        assertNull(Archives.blockedOnOpen("Season 1.zip.002"))
        // Videos, audio and nothing at all are left alone, and absurd names do not throw.
        assertNull(Archives.blockedOnOpen("Holiday.mkv", "video/x-matroska"))
        assertNull(Archives.blockedOnOpen("Lecture 3.mp3", "audio/mpeg"))
        assertNull(Archives.blockedOnOpen(""))
        assertNull(Archives.blockedOnOpen("a".repeat(100_000)))
        assertNull(Archives.blockedOnOpen("é".repeat(5_000) + ".RAR"))
    }

    @Test
    fun `a huge pile of names is cheap to judge`() {
        val started = System.nanoTime()
        repeat(100_000) { Archives.worthListing("Some.Show.S01E${it % 99}.1080p.WEB.rar", it.toLong()) }
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000)
    }

    private fun part(name: String, size: Long, id: Long, candidate: Boolean) =
        ArchiveFile(1, id, id.toInt(), name, size, 0, ArchiveKind.Rar, volume = true, candidate = candidate)

    @Test
    fun `a split rar is judged as one set, so a small last part is listed with the others`() {
        val mb = 1024L * 1024
        // Parts 1 to 3 are a gigabyte each; part 4 is 187 MB and its name says nothing of a video, so alone it is no row.
        assertFalse(Archives.worthListing("Holiday.part4.rar", 187 * mb))
        val parts = listOf(
            part("Holiday.part1.rar", gb, 1, candidate = false),
            part("Holiday.part2.rar", gb, 2, candidate = false),
            part("Holiday.part3.rar", gb, 3, candidate = false),
            part("Holiday.part4.rar", 187 * mb, 4, candidate = true),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), Archives.listed(parts).map { it.messageId })
        // Whatever the order the pages brought them in, and with part 4 read first.
        assertEquals(setOf(1L, 2L, 3L, 4L), Archives.listed(parts.reversed()).map { it.messageId }.toSet())
        // The set's total decides when no part is big alone: four 150 MB parts are 600 MB.
        val small = (1L..4L).map { part("Trip.part$it.rar", 150 * mb, it, candidate = true) }
        assertEquals(4, Archives.listed(small).size)
        // Three of them (450 MB) are not a video's box, and nothing is listed for them.
        assertEquals(emptyList<ArchiveFile>(), Archives.listed(small.take(3)))
        // Another set's parts and a lone part do not borrow from it.
        val other = part("Backup.part1.rar", 20 * mb, 9, candidate = true)
        assertEquals(listOf(1L, 2L, 3L, 4L), Archives.listed(parts + other).map { it.messageId }.sorted())
        // Old style volumes (.r00) and 7z volumes share their set's name too.
        assertEquals(Archives.setKey("Holiday.rar"), Archives.setKey("Holiday.R00"))
        assertEquals(Archives.setKey("Film.7z.001"), Archives.setKey("film.7z.002"))
        // Nothing to judge: the same list comes back.
        val whole = listOf(file("Night.Train.2019.1080p.rar"))
        assertEquals(whole, Archives.listed(whole))
    }
}
