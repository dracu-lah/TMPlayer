package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleFileLinesTest {

    @Test
    fun `a phone has the picker alone, a television its browser with or without the picker`() {
        assertEquals(listOf(SUBTITLE_PICK), subtitleFileKeys(subtitles = true, browser = false, picker = true))
        assertEquals(listOf(SUBTITLE_BROWSE, SUBTITLE_PICK), subtitleFileKeys(subtitles = true, browser = true, picker = true))
        assertEquals(listOf(SUBTITLE_BROWSE), subtitleFileKeys(subtitles = true, browser = true, picker = false))
        assertEquals(emptyList<String>(), subtitleFileKeys(subtitles = true, browser = false, picker = false))
        assertEquals(emptyList<String>(), subtitleFileKeys(subtitles = false, browser = true, picker = true))
    }
}
