package com.tmplayer.data

import com.tmplayer.player.TdByteWindow
import com.tmplayer.player.TdCallResult
import com.tmplayer.player.TdFileCalls
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.UpdateFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineDownloadsStopFetchTest {
    private val request = DownloadRequest(
        fileId = 41, title = "v", sizeBytes = 1, chatId = -1, messageId = 1, chatTitle = "c",
        durationSec = 1, mimeType = "video/mp4", fileName = "v.mp4",
    )

    @After
    fun tearDown() = OfflineDownloads.resetForTest()

    @Test fun `a pause or cancel leaves the player's fetch alone until it closes`() = runBlocking {
        val sent = Channel<Int>(Channel.UNLIMITED)
        OfflineDownloads.cancelFetch = { sent.send(it) }
        val window = TdByteWindow(SilentCalls, Any())
        window.watch(request.fileId)
        try {
            OfflineDownloads.stopFetch(request.fileId)
            // Another file is stopped, so the silence above is not a slow coroutine.
            OfflineDownloads.stopFetch(42)
            assertEquals(42, withTimeout(5_000) { sent.receive() })
            assertNull(sent.tryReceive().getOrNull())
        } finally {
            window.close()
        }
        OfflineDownloads.stopFetch(request.fileId)
        assertEquals(request.fileId, withTimeout(5_000) { sent.receive() })
    }

    @Test fun `a player that opens no window keeps its fetch too`() = runBlocking {
        val sent = Channel<Int>(Channel.UNLIMITED)
        OfflineDownloads.cancelFetch = { sent.send(it) }
        OfflineDownloads.playerHas = { it == request.fileId }
        OfflineDownloads.stopFetch(request.fileId)
        OfflineDownloads.stopFetch(42)
        assertEquals(42, withTimeout(5_000) { sent.receive() })
        assertNull(sent.tryReceive().getOrNull())
    }

    @Test fun `a player fetching the whole video first keeps its fetch`() = runBlocking {
        val sent = Channel<Int>(Channel.UNLIMITED)
        OfflineDownloads.cancelFetch = { sent.send(it) }
        OfflineDownloads.playerFetching(request.fileId) {
            assertEquals(true, OfflineDownloads.hasPlayer(request.fileId))
            OfflineDownloads.stopFetch(request.fileId)
            OfflineDownloads.stopFetch(42)
            assertEquals(42, withTimeout(5_000) { sent.receive() })
            assertNull(sent.tryReceive().getOrNull())
        }
        assertEquals(false, OfflineDownloads.hasPlayer(request.fileId))
        OfflineDownloads.stopFetch(request.fileId)
        assertEquals(request.fileId, withTimeout(5_000) { sent.receive() })
    }

    @Test fun `only a running or moving row is fetching`() {
        val fetching = OfflineDownloads.Stage.entries.filter { stage ->
            OfflineDownloads.note(OfflineDownloads.Progress(request, 0, 1, stage))
            OfflineDownloads.isFetching(request.fileId)
        }
        assertEquals(listOf(OfflineDownloads.Stage.Running, OfflineDownloads.Stage.Moving), fetching)
        OfflineDownloads.forget(request.fileId)
        assertEquals(false, OfflineDownloads.isFetching(request.fileId))
    }
}

/** A player's calls that answer nothing: a window only has to be open. */
internal object SilentCalls : TdFileCalls {
    override val fileUpdates: Flow<UpdateFile> = emptyFlow()
    override suspend fun getFile(fileId: Int): TdCallResult<TdFile> = TdCallResult.Failure(404, "no")
    override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long) = 0L
    override suspend fun downloadFile(
        fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean,
    ): TdCallResult<TdFile> = TdCallResult.Failure(404, "no")
    override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) = Unit
    override suspend fun deleteFile(fileId: Int) = Unit
}
