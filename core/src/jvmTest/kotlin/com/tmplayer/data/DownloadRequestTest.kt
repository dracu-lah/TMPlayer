package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stored form of a queued download.
 *
 * This is what a crash comes back to, so the encoding is worth pinning: a line that cannot be read
 * is a video the viewer asked for and never gets, and a title full of the punctuation release names
 * carry is the likeliest thing to break a delimiter.
 */
class DownloadRequestTest {

    private val request = DownloadRequest(
        fileId = 42,
        title = "Some.Film.2019.1080p.x265 [Malayalam] - Part 1",
        sizeBytes = 3_221_225_472,
        chatId = -100123456789,
        messageId = 987654321,
        chatTitle = "Films · HD",
        durationSec = 8340,
        mimeType = "video/x-matroska",
        fileName = "Some.Film.2019.mkv",
    )

    @Test
    fun `survives a round trip`() {
        assertEquals(request, DownloadRequest.decode(request.encode()))
    }

    @Test
    fun `a whole queue survives a round trip in order`() {
        val queue = listOf(request, request.copy(fileId = 7, title = "Another"))
        assertEquals(queue, DownloadRequest.decodeAll(DownloadRequest.encodeAll(queue)))
    }

    @Test
    fun `an empty store is an empty queue rather than one broken entry`() {
        assertTrue(DownloadRequest.decodeAll(null).isEmpty())
        assertTrue(DownloadRequest.decodeAll("").isEmpty())
    }

    /** Preferences outlive app versions, so a line from an older build has to be dropped. */
    @Test
    fun `a line that cannot be trusted is dropped rather than guessed at`() {
        assertNull(DownloadRequest.decode("not a request"))
        assertNull(DownloadRequest.decode(""))
        // A file id of zero is the id the notification's buttons use for "all of them".
        assertNull(DownloadRequest.decode(request.copy(fileId = 0).encode()))
    }

    @Test
    fun `a broken line does not take the rest of the queue with it`() {
        val stored = DownloadRequest.encodeAll(listOf(request)) + "" + "rubbish"
        assertEquals(listOf(request), DownloadRequest.decodeAll(stored))
    }

    /** The same video queued twice is one download, whatever the store happens to hold. */
    @Test
    fun `a repeated file id appears once`() {
        val stored = DownloadRequest.encodeAll(listOf(request, request))
        assertEquals(1, DownloadRequest.decodeAll(stored).size)
    }

    @Test
    fun `a row from before the upload mark reads as not known`() {
        val old = request.encode()
        assertEquals(9, old.split('\u001F').size)
        assertFalse(DownloadRequest.decode(old)!!.ofUpload)
    }

    @Test
    fun `the upload mark survives the store, and anything else in its place does not count`() {
        val marked = request.copy(ofUpload = true)
        assertEquals(marked, DownloadRequest.decode(marked.encode()))
        // Nine fields still, which is all an older build accepts.
        assertEquals(9, marked.encode().split('\u001F').size)
        assertEquals(8340, DownloadRequest.decode(marked.encode())!!.durationSec)
        assertNull(DownloadRequest.decode(marked.encode() + "\u001Fmore"))
    }

    @Test
    fun `only the upload's own number and size prove a row is of the upload`() {
        val fresh = request.item()
        assertTrue(TelegramQualities.isUpload(fresh, fresh.fileId, fresh.sizeBytes))
        assertFalse(TelegramQualities.isUpload(fresh, fresh.fileId + 1, fresh.sizeBytes))
        assertFalse(TelegramQualities.isUpload(fresh, fresh.fileId, fresh.sizeBytes + 1))
        assertFalse(TelegramQualities.isUpload(fresh.copy(sizeBytes = 0), fresh.fileId, 0))
    }

    /** The message after a restart: every file number new, and a copy it gives no size for. */
    private fun afterRestart() = request.item().copy(
        fileId = 900,
        qualities = listOf(TelegramQuality(height = 480, width = 854, fileId = 901, sizeBytes = 0, codec = "h264")),
    )

    @Test
    fun `a row marked before a restart resumes on the upload's new number`() {
        val first = request.item().copy(qualities = afterRestart().qualities)
        val marked = TelegramQualities.resumed(request, first)!!
        assertTrue(marked.ofUpload)
        val stored = DownloadRequest.decodeAll(DownloadRequest.encodeAll(listOf(marked))).single()
        val resumed = TelegramQualities.resumed(stored, afterRestart())!!
        assertEquals(900, resumed.fileId)
        assertEquals(request.sizeBytes, resumed.sizeBytes)
        assertTrue(resumed.ofUpload)
    }

    @Test
    fun `a row from before the mark stays unproven after a restart`() {
        assertNull(TelegramQualities.resumed(request, afterRestart()))
    }

    @Test
    fun `a row moved onto the upload is marked`() {
        val resumed = TelegramQualities.resumed(request, request.item().copy(fileId = 900))!!
        assertEquals(900, resumed.fileId)
        assertTrue(resumed.ofUpload)
    }
}
