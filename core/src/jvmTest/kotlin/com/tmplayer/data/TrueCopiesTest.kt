package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cut copies in the versions list, plain zips listed, and the picture a copy really is (TG-B). */
class TrueCopiesTest {

    private val mb = 1L shl 20

    private fun file(
        message: Long,
        name: String,
        size: Long = 2_000 * mb,
        width: Int = 0,
        height: Int = 0,
        caption: String = "",
    ) = MediaItem(
        chatId = 1, messageId = message, fileId = message.toInt(), title = name, sizeBytes = size,
        durationSec = 6_000, mimeType = "application/octet-stream", thumbnailFileId = 0, miniThumbnail = null,
        date = message.toInt(), fileName = name, caption = caption, width = width, height = height,
    )

    private val playing = file(1, "Night.Train.2019.1080p.mkv")

    // ---- cut copies -----------------------------------------------------------------------------

    @Test
    fun `a cut copy is found among a raw page of the chat`() {
        val zip = (1..3).map { file(10L + it, "Night.Train.2019.2160p.mkv.zip.00$it") }
        val rar = (1..2).map { file(20L + it, "Night.Train.2019.720p.part$it.rar") }
        val other = (1..2).map { file(30L + it, "Low.Tide.2022.2160p.mkv.00$it") }
        val found = VideoCopies.versionsAmong(playing, listOf(playing) + zip + rar + other)
        assertEquals(listOf(11L, 21L), found.map { it.messageId }.sorted())
        assertEquals(3, found.first { it.messageId == 11L }.pieces.size)
    }

    @Test
    fun `a video playing under the name of its first piece still finds the whole copy`() {
        val lead = file(11, "Night.Train.2019.2160p.mkv.001")
        assertEquals(listOf(1L), VideoCopies.versionsAmong(lead, listOf(playing)).map { it.messageId })
    }

    @Test
    fun `videos that only share a name are not one`() {
        val later = file(40, "Night.Train.2024.1080p.mkv")
        val bare = file(41, "Night Train.mkv")
        assertEquals(emptyList<MediaItem>(), VideoCopies.versionsAmong(playing, listOf(later, bare)))
    }

    @Test
    fun `the search reads on while a set is open and stops after three pages`() = runBlocking {
        fun piece(n: Int) = file(100L + n, "Night.Train.2019.2160p.mkv.%03d".format(n))
        suspend fun search(pages: List<List<MediaItem>>): Pair<List<MediaItem>, Int> {
            var asked = 0
            val found = VideoCopies.searchVersions(playing) {
                val items = pages.getOrElse(asked) { emptyList() }
                asked++
                MediaPage(items, MediaCursors(video = asked.toLong()), endReached = asked >= pages.size)
            }
            return found to asked
        }
        val (whole, two) = search(listOf(listOf(piece(3)), listOf(piece(2), piece(1)), listOf(playing)))
        assertEquals(2, two)
        assertEquals(3, whole.single().pieces.size)
        val (_, three) = search(List(9) { listOf(piece(20 - it)) })
        assertEquals(3, three)
    }

    @Test
    fun `a Continue watching record of a cut video folds with the whole copy`() {
        val record = ResumeRecord(
            chatId = 1, messageId = 11, fileId = 11, title = "Night.Train.2019.2160p.mkv.001", chatTitle = "Films",
            sizeBytes = 6_000 * mb, durationSec = 6_000, positionMs = 60_000, durationMs = 6_000_000, updatedAt = 1,
            fileName = "Night.Train.2019.2160p.mkv.001",
        )
        assertEquals(VideoCopies.keyOf(playing), VideoCopies.keyOf(record))
        assertTrue(VideoCopies.sameVideo(playing, record))
    }

    @Test
    fun `the last small piece of a set is not cut by the smallest size shown`() {
        val first = file(11, "Night.Train.2019.mkv.001", size = 2_000 * mb)
        val last = file(12, "Night.Train.2019.mkv.002", size = 10 * mb)
        val tiny = file(13, "clip.mp4", size = 10 * mb).copy(durationSec = 60)
        assertEquals(listOf(first, last), SizeFilter.keep(listOf(first, last, tiny), 50 * mb, SizeFilter.CEILING))
    }

    // ---- zips -----------------------------------------------------------------------------------

    @Test
    fun `large lone zips and rars with plain names are videos`() {
        listOf("Night Train (2019).zip", "d41d8cd98f00b204.zip", "Harbour Notes S01 Complete.zip", "Night Train.rar").forEach {
            assertTrue(it, MediaText.looksLikeVideoArchive(it, 3_000 * mb))
            assertFalse(it, MediaText.looksLikeVideoArchive(it, 600 * mb))
        }
    }

    @Test
    fun `packs, albums, backups, system updates and garbage stay out`() {
        listOf(
            "Holiday Photos.zip", "Greatest Hits Album.zip", "Backup 2026.zip", "Scanned Documents.zip",
            "lineage-22-20261201-UNOFFICIAL-phone-signed.zip", "Phone_OTA_Update.zip", "Module Magisk v2.zip",
            "Stock ROM Firmware.zip", "takeout-20261201.zip", ".zip", "",
        ).forEach { assertFalse(it, MediaText.looksLikeVideoArchive(it, 3_000 * mb)) }
    }

    @Test
    fun `a caption line with a quality or an episode names a lone zip, the suffix added`() {
        val name = MediaText.archiveName("d41d8cd98f00b204.zip", "Night Train 2019 1080p WEB-DL\njoin us")
        assertEquals("Night Train 2019 1080p WEB-DL.zip", name)
        assertEquals("Harbour Notes S01E02.rar", MediaText.archiveName("a.rar", "Harbour Notes S01E02"))
        assertEquals("d41d8cd98f00b204.zip", MediaText.archiveName("d41d8cd98f00b204.zip", "new files for you"))
        assertEquals("Backup.zip", MediaText.archiveName("Backup.zip", "Photos from the 720p camera"))
        // A piece is never renamed by a line without its suffix: pieces captioned apart would part.
        assertEquals("abc123def.zip.001", MediaText.archiveName("abc123def.zip.001", "Night Train 1080p part 1"))
    }

    @Test
    fun `plain pieces from 150 MB count, and one small piece alone is no video`() {
        assertTrue(MediaText.looksLikeVideoArchive("Night Train.zip.001", 200 * mb))
        assertFalse(MediaText.looksLikeVideoArchive("Night Train.zip.001", 149 * mb))
        val lone = file(11, "Night Train.zip.001", size = 200 * mb)
        assertEquals(emptyList<MediaItem>(), SplitPieces.join(listOf(lone)))
        val two = SplitPieces.join(listOf(lone, file(12, "Night Train.zip.002", size = 200 * mb)))
        assertEquals(2, two.single().pieces.size)
        assertEquals(1, SplitPieces.join(listOf(file(13, "Night Train.zip.001", size = 700 * mb))).size)
        assertEquals(1, SplitPieces.join(listOf(file(14, "Night.Train.1080p.zip.001", size = 200 * mb))).size)
    }

    @Test
    fun `a small piece stays an archive row only while it is alone`() {
        fun row(n: Int) = ArchiveFile(
            chatId = 1, messageId = n.toLong(), fileId = n, fileName = "Night Train.zip.00$n",
            sizeBytes = 400 * mb, date = n, kind = ArchiveKind.Zip, volume = true, videoPiece = true,
        )
        assertEquals(1, Archives.listed(listOf(row(1))).size)
        assertEquals(0, Archives.listed(listOf(row(1), row(2))).size)
    }

    // ---- the picture ----------------------------------------------------------------------------

    private fun labels(item: MediaItem) = listOf(
        // the detail page and every badge
        VideoCopies.qualityLabel(item),
        QualityRead.of(item),
        MediaFacts.of(item).resolution,
        FormatFacts.resolutionOf(item)?.text,
        // the versions list, and the player's chip and button
        VersionChoices.of(listOf(item)).rows.single().quality,
        item.copyQuality(),
    )

    @Test
    fun `name and caption saying 1080p beat a stated 720p, before and after it is opened`() {
        val item = file(
            501, "Night.Train.2019.1080p.10bit.x265.mkv", width = 1280, height = 720,
            caption = "Night Train 2019 1080p 10bit x265",
        )
        assertEquals(List(6) { "1080p" }, labels(item))
        QualityRead.noteDecoded(item.id, QualityRead.ofDecoded(1920, 800))
        assertEquals(List(6) { "1080p" }, labels(item))
    }

    @Test
    fun `the name alone does not beat the stated size, the decoded picture does`() {
        val item = file(502, "Night.Train.2019.1080p.mkv", width = 1280, height = 720)
        assertEquals(List(6) { "720p" }, labels(item))
        QualityRead.noteDecoded(item.id, QualityRead.ofDecoded(1920, 800))
        assertEquals(List(6) { "1080p" }, labels(item))
        // Nothing decoded keeps the old label.
        QualityRead.noteDecoded(item.id, QualityRead.ofDecoded(0, 0))
        assertEquals("1080p", VideoCopies.qualityLabel(item))
    }

    @Test
    fun `a 4K tag beside a lower one does not overrule the stated size`() {
        listOf(
            "Night.Train.2019.4K.Remastered.1080p.mkv", "Night.Train.2019.1080p.UHD.BluRay.mkv",
            "Night.Train.1080p.720p.mkv",
        ).forEachIndexed { i, name ->
            val stated = if (name.contains("720p")) 1280 to 720 else 1920 to 1080
            val item = file(600L + i, name, width = stated.first, height = stated.second, caption = name)
            assertEquals(name, if (stated.second == 720) "720p" else "1080p", QualityRead.of(item))
        }
    }

    @Test
    fun `a huge file stated 240p reads the higher picture its name or caption says`() {
        listOf(426 to 240, 320 to 240).forEachIndexed { i, (w, h) ->
            val byName = file(630L + i, "Night.Train.2019.1080p.mkv", size = 4_000 * mb, width = w, height = h)
            val byCaption = file(640L + i, "Night.Train.mkv", size = 4_000 * mb, width = w, height = h, caption = "Night Train 1080p")
            assertEquals(List(6) { "1080p" }, labels(byName))
            assertEquals(List(6) { "1080p" }, labels(byCaption))
            QualityRead.noteDecoded(byName.id, QualityRead.ofDecoded(w, h))
            assertEquals("SD", QualityRead.of(byName))
        }
    }

    @Test
    fun `a stated low size stands where the file could really be that small`() {
        listOf(
            // a real small 240p file: about 0.3 Mbps over 100 minutes
            file(650, "Night.Train.1080p.mkv", size = 250 * mb, width = 426, height = 240),
            // over 1 GB, but long enough that the bytes are those of a small picture
            file(651, "Night.Train.1080p.mkv", size = 1_100 * mb, width = 426, height = 240).copy(durationSec = 30_000),
            // no length to judge by
            file(652, "Night.Train.1080p.mkv", size = 4_000 * mb, width = 426, height = 240).copy(durationSec = 0),
            // nothing names a higher quality
            file(653, "Night.Train.mkv", size = 4_000 * mb, width = 426, height = 240),
            // a lower tag beside the higher one
            file(654, "Night.Train.240p.mkv", size = 4_000 * mb, width = 426, height = 240, caption = "1080p"),
            file(655, "Night.Train.360p.mkv", size = 4_000 * mb, width = 426, height = 240, caption = "1080p"),
            // the low mark after the higher one
            file(656, "Night.Train.1080p.240p.mkv", size = 4_000 * mb, width = 426, height = 240),
            file(657, "Night.Train.mkv", size = 4_000 * mb, width = 426, height = 240, caption = "1080p source, 240p"),
        ).forEach { assertEquals(it.fileName, "SD", QualityRead.of(it)) }
    }

    @Test
    fun `odd sizes and lengths never break the low size rule`() {
        val item = file(660, "Night.Train.1080p.mkv", width = 426, height = 240)
        listOf(
            item.copy(width = 0, height = 0),
            item.copy(width = -5, height = Int.MIN_VALUE),
            item.copy(width = Int.MAX_VALUE, height = 1),
            item.copy(sizeBytes = Long.MAX_VALUE, durationSec = 1),
            item.copy(sizeBytes = -1, durationSec = Int.MIN_VALUE),
            item.copy(sizeBytes = 4_000 * mb, durationSec = Int.MAX_VALUE),
            item.copy(fileName = "", title = "", caption = ""),
        ).forEach { QualityRead.of(it); VideoCopies.heightOf(it) }
        assertEquals("1080p", QualityRead.of(item.copy(width = 0, height = 0)))
    }

    @Test
    fun `numbers in a name that are no resolution tag change nothing`() {
        listOf("Night.Train.x1080.mkv", "Night.Train.2160.Nights.mkv", "Night.Train.1080.mkv", "Night.Train.2019.mkv").forEachIndexed { i, name ->
            assertEquals(name, "720p", QualityRead.of(file(610L + i, name, width = 1280, height = 720, caption = name)))
        }
        val smooth = file(620, "Night.Train.720p60.mkv", width = 854, height = 480, caption = "720p60")
        assertEquals("720p", QualityRead.of(smooth))
    }

    @Test
    fun `a decoded size reads by its width, a portrait clip too`() {
        assertEquals("1080p", QualityRead.ofDecoded(1920, 800))
        assertEquals("1080p", QualityRead.ofDecoded(1080, 1920))
        assertEquals("1080p", QualityRead.ofDecoded(1440, 1080, 4f / 3f))
        assertNull(QualityRead.ofDecoded(0, 0))
        assertEquals("4K", QualityRead.ofDecoded(3840, 1600, Float.NaN))
    }
}
