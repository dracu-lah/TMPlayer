package com.tmplayer.data

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A card counts its versions on the main thread: names are read only where nothing else tells two
 * posts apart, once each, and the count is the one the list of versions draws.
 */
class VersionCountReadsTest {

    private fun file(id: Long, name: String, size: Long, date: Int = 1_700_000_000, length: Int = 7200) = MediaItem(
        chatId = 7, messageId = id, fileId = 500 + id.toInt(), title = name, sizeBytes = size, durationSec = length,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = date, fileName = name,
    )

    private fun reads(vararg copies: MediaItem): Pair<Int, Int> {
        var read = 0
        val count = VersionChoices.countRows(copies.toList(), allowed = null) { read++ }
        return count to read
    }

    @Test
    fun `no name is read when every size differs`() {
        assertEquals(
            3 to 0,
            reads(file(1, "Film.1080p.mkv", 4_000), file(2, "Film.720p.mkv", 2_000), file(3, "Film.480p.mkv", 1_000)),
        )
    }

    @Test
    fun `posts nothing else tells apart are read once, however often they are counted`() {
        val copies = arrayOf(file(1, "Film.1080p.mkv", 4_000), file(2, "Film.720p.mkv", 4_000), file(3, "Film.480p.mkv", 1_000))
        assertEquals(3 to 2, reads(*copies))
        assertEquals(3 to 0, reads(*copies))
    }

    @Test
    fun `the count is the list's for any set of posts`() {
        val names = listOf(
            "Film.2026.1080p.HEVC.mkv", "Film 2026 1080p x265.mkv", "Film.2026.720p.WEB-DL.Hindi.ESub.mkv",
            "Film.2026.720p.mkv", "Film.2026.2160p.HDR.mkv", "Film.mkv",
        )
        val random = Random(1)
        repeat(400) { round ->
            val copies = List(random.nextInt(0, 7)) { index ->
                file(
                    id = index + 1L,
                    name = names.random(random),
                    size = random.nextInt(1, 3) * 1_000L,
                    date = listOf(0, 1_700_000_000, 1_700_200_000).random(random),
                    length = random.nextInt(1, 3) * 3600,
                ).copy(
                    chatId = listOf(7L, 7L, 8L).random(random),
                    caption = listOf("", "", "Hindi ESub", "2160p HDR WEB-DL").random(random),
                    canBeSaved = random.nextInt(4) > 0,
                )
            }
            val listed = VersionChoices.of(copies, allowed = null).rows.size
            assertEquals("round $round: $copies", listed, VideoCopies.versionsIn(copies, allowed = null))
        }
    }
}
