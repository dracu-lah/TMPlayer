package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMapperTest {

    @Test
    fun `a video mime type is enough on its own`() {
        assertTrue(MediaMapper.looksLikeVideo("whatever", "video/mp4"))
        assertTrue(MediaMapper.looksLikeVideo("", "VIDEO/X-MATROSKA"))
    }

    @Test
    fun `videos uploaded as generic binaries are recognised by extension`() {
        // How most video remuxes actually arrive in a Telegram channel.
        assertTrue(MediaMapper.looksLikeVideo("Harbour.Notes.2021.2160p.mkv", "application/octet-stream"))
        assertTrue(MediaMapper.looksLikeVideo("clip.AVI", ""))
    }

    @Test
    fun `subtitles archives and other junk are kept out of the grid`() {
        assertFalse(MediaMapper.looksLikeVideo("Harbour.Notes.2021.srt", "application/x-subrip"))
        assertFalse(MediaMapper.looksLikeVideo("pack.rar", "application/x-rar"))
        assertFalse(MediaMapper.looksLikeVideo("cover.jpg", "image/jpeg"))
        assertFalse(MediaMapper.looksLikeVideo("no-extension", ""))
    }

    @Test
    fun `a file name wins over a caption`() {
        assertEquals(
            "Forest.Walk.2016.mkv",
            MediaMapper.displayTitle("Forest.Walk.2016.mkv", "Forest Walk, a personal clip", "Video"),
        )
    }

    @Test
    fun `a caption is used when the upload has no file name`() {
        assertEquals(
            "Forest Walk (2016)",
            MediaMapper.displayTitle("", "Forest Walk (2016)\n1080p recording", "Video"),
        )
    }

    @Test
    fun `blank leading caption lines are skipped`() {
        assertEquals("Real title", MediaMapper.displayTitle(null, "\n   \nReal title\nmore", "Video"))
    }

    @Test
    fun `the fallback is used when there is nothing else`() {
        assertEquals("Video", MediaMapper.displayTitle(null, null, "Video"))
        assertEquals("Video", MediaMapper.displayTitle("   ", "  ", "Video"))
    }

    @Test
    fun `sizes read the way a person would say them`() {
        assertEquals("1.5 GB", MediaMapper.formatSize(1_610_612_736))
        assertEquals("700 MB", MediaMapper.formatSize(734_003_200))
        assertEquals("", MediaMapper.formatSize(0))
    }

    @Test
    fun `durations read the way a person would say them`() {
        assertEquals("2h 22m", MediaMapper.formatDuration(8_520))
        assertEquals("47m", MediaMapper.formatDuration(2_820))
        assertEquals("1m", MediaMapper.formatDuration(20))
        assertEquals("", MediaMapper.formatDuration(0))
    }

    @Test
    fun `a tile is badged with its resolution and nothing else`() {
        // Codec and dynamic range are in the name and are deliberately not shown: they change
        // nothing about what a viewer picks.
        assertEquals(
            listOf("1080p"),
            MediaMapper.qualityTags("Creative.Course.S02E04.1080p.10bit.WEBRip.x265.HEVC-PS.mkv"),
        )
        assertEquals(listOf("4K"), MediaMapper.qualityTags("Harbour.Notes.2021.2160p.UHD.HDR.DV.mkv"))
        assertEquals(listOf("720p"), MediaMapper.qualityTags("Kitchen.Journal.720p.WEB-DL.mkv"))
        assertEquals(listOf("SD"), MediaMapper.qualityTags("Old.Video.480p.mkv"))
    }

    @Test
    fun `a name with no resolution earns no badge`() {
        assertEquals(emptyList<String>(), MediaMapper.qualityTags("Birthday Wishes.mkv"))
        assertEquals(emptyList<String>(), MediaMapper.qualityTags(null))
    }

    @Test
    fun `onDevice short-circuits without stat calls for partial or blank-path files`() {
        val dir = java.nio.file.Files.createTempDirectory("tm-mapper-on-device").toFile()
        try {
            val existing = java.io.File(dir, "partial.mkv").apply { writeBytes(ByteArray(1_024)) }
            var opens = 0
            val countingOpen: (String) -> java.io.File = { path ->
                opens++
                java.io.File(path)
            }

            // Partial file with a real existing path on disk: must return false with 0 disk checks.
            val partial = tdFile(path = existing.path, completed = false, size = 1_024L)
            assertFalse(MediaMapper.onDevice(partial, countingOpen))
            assertEquals("partial file must not stat the disk", 0, opens)

            // Blank path even if completed flag is true: must return false with 0 disk checks.
            val blankPath = tdFile(path = "   ", completed = true, size = 1_024L)
            assertFalse(MediaMapper.onDevice(blankPath, countingOpen))
            assertEquals("blank path must not stat the disk", 0, opens)

            // Completed file with matching size on disk: stats once and returns true.
            val complete = tdFile(path = existing.path, completed = true, size = 1_024L)
            assertTrue(MediaMapper.onDevice(complete, countingOpen))
            assertEquals(1, opens)

            // Completed flag but truncated file on disk: stats and returns false.
            val truncated = tdFile(path = existing.path, completed = true, size = 2_048L)
            assertFalse(MediaMapper.onDevice(truncated, countingOpen))
            assertEquals(2, opens)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun tdFile(path: String, completed: Boolean, size: Long): dev.g000sha256.tdl.dto.File =
        dev.g000sha256.tdl.dto.File(
            id = 1,
            size = size,
            expectedSize = size,
            local = dev.g000sha256.tdl.dto.LocalFile(
                path = path,
                canBeDownloaded = true,
                canBeDeleted = true,
                isDownloadingActive = false,
                isDownloadingCompleted = completed,
                downloadOffset = 0L,
                downloadedPrefixSize = if (completed) size else 0L,
                downloadedSize = if (completed) size else 0L,
            ),
            remote = dev.g000sha256.tdl.dto.RemoteFile(
                id = "r1",
                uniqueId = "u1",
                isUploadingActive = false,
                isUploadingCompleted = true,
                uploadedSize = size,
            ),
        )
}
