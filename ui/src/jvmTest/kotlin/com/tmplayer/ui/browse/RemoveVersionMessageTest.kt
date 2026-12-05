package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deleting a download acts on the chosen version only (issue #43b), and the confirmation says so:
 * it names the version and that the episode's other versions and its watched mark stay. A film, an
 * episode with one version and garbage keep the usual line.
 */
class RemoveVersionMessageTest {

    private fun video(id: Long, name: String, size: Long = 900L shl 20) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = size, durationSec = 2_700,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    private val hd = video(1, "Harbour.Notes.S01E01.1080p.mkv")
    private val sd = video(2, "Harbour.Notes.S01E01.720p.mkv", 500L shl 20)

    @Test
    fun `one version of an episode with others says only it is deleted`() {
        val text = removeDownloadMessage(sd.copy(versions = listOf(hd, sd)), L.messages)
        assertTrue(text, text.contains("720p"))
        assertTrue(text, text.contains(sd.title))
        assertTrue(text, text.contains("Only this version"))
        assertTrue(text, text.contains("watched mark"))
        assertFalse(text.contains('\u2014') || text.contains('\u2013'))
    }

    @Test
    fun `an episode with one version, a film and a hostile name keep the usual line`() {
        val usual = { item: MediaItem -> L.messages.gridRemoveDownloadMessage(item.title) }
        assertEquals(usual(hd), removeDownloadMessage(hd, L.messages))
        val film = video(10, "Night.Train.2019.1080p.mkv")
        val filmCopy = video(11, "Night.Train.2019.720p.mkv")
        assertEquals(usual(film), removeDownloadMessage(film.copy(versions = listOf(film, filmCopy)), L.messages))
        val hostile = video(12, "{title} {version} \u0000 " + "ح".repeat(5_000) + ".S01E01.mkv")
        assertTrue(removeDownloadMessage(hostile.copy(versions = listOf(hostile, hd)), L.messages).isNotEmpty())
        // The same file posted twice is no other version.
        assertEquals(usual(hd), removeDownloadMessage(hd.copy(versions = listOf(hd, hd.copy(chatId = 9, messageId = 77))), L.messages))
    }
}
