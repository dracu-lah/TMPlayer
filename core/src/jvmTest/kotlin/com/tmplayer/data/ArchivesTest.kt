package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivesTest {

    @Test
    fun `archives are told by their names and their volumes`() {
        assertEquals(ArchiveKind.Zip, Archives.kindOf("Season 1.zip"))
        assertEquals(ArchiveKind.Rar, Archives.kindOf("Lectures.part2.rar"))
        assertEquals(ArchiveKind.Rar, Archives.kindOf("Lectures.r01"))
        assertEquals(ArchiveKind.SevenZip, Archives.kindOf("Course.7z.003"))
        assertEquals(ArchiveKind.Other, Archives.kindOf("backup.tar.gz"))
        assertEquals(ArchiveKind.Zip, Archives.kindOf("download", "application/zip"))
        assertTrue(Archives.isVolume("Course.7z.003"))
        assertTrue(Archives.isVolume("Lectures.part2.rar"))
        assertFalse(Archives.isVolume("Season 1.zip"))
    }

    @Test
    fun `videos and their pieces are never archives`() {
        assertNull(Archives.kindOf("Holiday.mkv"))
        assertNull(Archives.kindOf("Holiday.mkv.001"))
        assertNull(Archives.kindOf("Lesson 3.mp4", "video/mp4"))
    }

    @Test
    fun `raw pieces of a video typed application zip are not ZIPs (TMP-5XBU)`() {
        val name = "Avengers_Endgame_2019_2160p_4K_UHD_HDR10_BluRay_x265_10bit_HEVC.001"
        val whole = 3 * 4_194_304_000 + 3_464_435_788
        assertNull(Archives.kindOf(name, "application/zip"))
        assertNull(Archives.kindOf(name.replace(".001", ".004"), "application/zip"))
        assertNull(Archives.blockedOnOpen(name, "application/zip", whole))
        assertFalse(Archives.worthListing(name, 4_194_304_000, "application/zip"))
        // A video named as one is not a ZIP whatever its type says.
        assertNull(Archives.kindOf("Holiday.mkv", "application/zip"))
        // A name that says nothing of a video still goes by its type.
        assertEquals(ArchiveKind.Zip, Archives.kindOf("backup.001", "application/zip"))
        assertEquals(ArchiveKind.Zip, Archives.kindOf("download", "application/zip"))
    }

    @Test
    fun `a split ZIP named like a release is a ZIP only when its name says so`() {
        assertEquals(ArchiveKind.Zip, Archives.kindOf("Night.Train.2019.2160p.zip.001", "application/zip"))
        assertNull(Archives.blockedOnOpen("Night.Train.2019.2160p.zip.001", "application/zip"))
        // The cost Archives.kindOf takes knowingly: with the ".zip" dropped, the name reads as a cut video.
        assertNull(Archives.kindOf("Night.Train.2019.2160p.001", "application/zip"))
    }

    @Test
    fun `a page of archives is merged newest first, each once`() {
        fun a(id: Long) = ArchiveFile(1, id, id.toInt(), "f$id.zip", 10, 0, ArchiveKind.Zip)
        val merged = Archives.merge(listOf(a(5), a(3)), listOf(a(9), a(3)))
        assertEquals(listOf(9L, 5L, 3L), merged.map { it.messageId })
    }
}
