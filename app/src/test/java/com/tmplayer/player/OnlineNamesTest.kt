package com.tmplayer.player

import com.tmplayer.online.OnlineSubtitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineNamesTest {

    @Test
    fun `a bare episode file is searched as the show its caption names`() {
        val target = onlineSubtitleTarget("E05.mkv", "E05", "Harbour Notes S01E05", 1000)
        assertEquals("Harbour Notes S01E05", OnlineSubtitles.defaultQuery(target))
    }

    @Test
    fun `a release name asks what it asked before, and no caption is sent empty`() {
        val target = onlineSubtitleTarget("Night.Sky.S01E02.1080p.mkv", "Night Sky", "", 1000)
        assertEquals("Night Sky S01E02", OnlineSubtitles.defaultQuery(target))
        assertNull(target.caption)
        assertEquals("Night Sky", onlineSubtitleTarget("", "Night Sky", "", 1000).fileName)
    }
}
