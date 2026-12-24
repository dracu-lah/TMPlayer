package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The "On device" badge of a video whose file number was kept from an earlier run. */
class WholeOnDeviceTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val telegram = FakeTelegram()

    @Before
    fun up() = telegram.install()

    @After
    fun down() = telegram.uninstall()

    private fun video(message: Long, fileId: Int, size: Long) = MediaItem(
        chatId = 7, messageId = message, fileId = fileId, title = "Clip", sizeBytes = size, durationSec = 60,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000,
        fileName = "Clip.mkv",
    )

    private fun onDisk(id: Int, bytes: Int) =
        telegram.whole(id, folder.newFile("f$id").apply { writeBytes(ByteArray(bytes)) })

    private fun whole(item: MediaItem) = runBlocking { Td.wholeOnDevice(item) }

    @Test
    fun `an old number that now names a finished picture is not the video`() {
        onDisk(12, 40_000)
        telegram.messages[1] = 90 to 2_000_000L
        assertFalse(whole(video(1, fileId = 12, size = 2_000_000)))
    }

    @Test
    fun `an old number that now names another video of the same size is not the video`() {
        onDisk(12, 200_000)
        telegram.messages[1] = 90 to 200_000L
        assertFalse(whole(video(1, fileId = 12, size = 200_000)))
    }

    @Test
    fun `the video's own whole file is on the device`() {
        onDisk(90, 200_000)
        telegram.messages[1] = 90 to 200_000L
        assertTrue(whole(video(1, fileId = 90, size = 200_000)))
    }

    @Test
    fun `an unknown size proves nothing`() {
        onDisk(90, 200_000)
        telegram.messages[1] = 90 to 200_000L
        assertFalse(whole(video(1, fileId = 90, size = 0)))
    }

    @Test
    fun `a cut video needs every piece`() {
        onDisk(90, 200_000)
        telegram.messages[1] = 90 to 200_000L
        telegram.messages[2] = 91 to 100_000L
        val first = video(1, fileId = 90, size = 200_000)
        val joined = first.copy(sizeBytes = 300_000, pieces = listOf(first, video(2, fileId = 91, size = 100_000)))
        assertFalse(whole(joined))
        onDisk(91, 100_000)
        assertTrue(whole(joined))
    }

    @Test
    fun `offline Home asks by message and size, so an old number does not play`() {
        onDisk(12, 200_000)
        telegram.messages[1] = 90 to 200_000L
        val kept = ResumeRecord(7, 1, 12, "Clip", "Films", 200_000, 60, 1_000, 60_000, 1)
        val asked = OfflineHomeRows.cacheCandidates(listOf(HomeRow.Continue(listOf(kept))), emptyList()).single().second
        assertFalse(whole(asked))
    }
}
