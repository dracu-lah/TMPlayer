package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** HX109: a Continue card names its show and keeps the episode on its line; a film is as it was. */
class ContinueLinesTest {

    private fun video(fileName: String) = MediaItem(
        chatId = 7, messageId = 1, fileId = 1, title = fileName, sizeBytes = 1, durationSec = 60, mimeType = "video/mp4",
        thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = fileName,
    )

    @Test
    fun `an episode is its show's name with S2 E4 on the line`() {
        val lines = continueLines(video("Harbour.Notes.S02E04.1080p.mkv"), L.messages)
        assertEquals("Harbour Notes", lines.title)
        assertEquals("S2 E4", lines.line)
        assertEquals("S2 E4  ·  Shows  ·  1080p", continueFactsLine(lines, "Shows  ·  1080p"))
    }

    @Test
    fun `a film has no line and keeps its name`() {
        val lines = continueLines(video("Quiet.Harbour.2021.1080p.mkv"), L.messages)
        assertNull(lines.line)
        assertEquals(continueCardTitle(video("Quiet.Harbour.2021.1080p.mkv"), L.messages), lines.title)
        assertEquals("Shows", continueFactsLine(lines, "Shows"))
    }

    @Test
    fun `an episode with no show in its name keeps its code as the title and has no line`() {
        val lines = continueLines(video("Episode.5.mkv"), L.messages)
        assertNull(lines.line)
        assertEquals(true, lines.title.isNotBlank())
    }
}
