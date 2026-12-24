package com.tmplayer.player

import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.OfflineDownloads
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A closing player leaves a file alone only while a download is pulling it: a paused, failed or
 * waiting row ([OfflineDownloads.isDownloading] is true for those too) would otherwise load to its
 * end after the player has gone.
 */
@RunWith(RobolectricTestRunner::class)
class PlayerExitFetchTest {

    private val request = DownloadRequest(
        fileId = 41, title = "v", sizeBytes = 1, chatId = -1, messageId = 1, chatTitle = "c",
        durationSec = 1, mimeType = "video/mp4", fileName = "v.mp4",
    )

    private val source = File("src/main/java/com/tmplayer/player/PlayerActivity.kt").readText()

    @After
    fun tearDown() = OfflineDownloads.forget(request.fileId)

    /** Whether closing the player over a row at [stage] stops the file's fetch. */
    private fun stops(stage: OfflineDownloads.Stage): Boolean {
        OfflineDownloads.note(OfflineDownloads.Progress(request, 0, 1, stage))
        var stopped = false
        runBlocking { cancelUnlessFetching(request.fileId) { stopped = true } }
        return stopped
    }

    @Test
    fun `closing over a paused row or one held for Wi-Fi stops the fetch`() {
        assertTrue(stops(OfflineDownloads.Stage.Paused))
        assertTrue(stops(OfflineDownloads.Stage.NoWifi))
    }

    @Test
    fun `closing over a running download leaves it going`() {
        assertEquals(false, stops(OfflineDownloads.Stage.Running))
        assertEquals(false, stops(OfflineDownloads.Stage.Moving))
    }

    private fun body(name: String): String {
        val start = source.indexOf("fun $name(")
        assertTrue("no $name", start >= 0)
        return source.substring(start, source.indexOf("\n    }\n", start))
    }

    @Test
    fun `every exit of the player asks what is being fetched`() {
        for (name in listOf("stopDownload", "stopPieceDownloads", "tooLargeForSoftware")) {
            val body = body(name)
            assertTrue("$name does not ask", "cancelUnlessFetching(" in body)
            assertFalse("$name still asks isDownloading", "isDownloading(" in body)
        }
    }

    /** The queue is held right after, and its stop leaves a file the player holds alone. */
    @Test
    fun `the still watching card stops the fetch whatever the row says`() {
        val card = source.substringAfter("// Not [stopDownload], which leaves alone a file").substringBefore("OfflineDownloads.pauseAll(this)")
        assertTrue("Td.cancelDownload(id)" in card)
        assertFalse("isDownloading(" in card)
    }
}
