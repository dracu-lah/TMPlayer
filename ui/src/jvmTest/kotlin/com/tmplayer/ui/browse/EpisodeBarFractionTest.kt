package com.tmplayer.ui.browse

import com.tmplayer.data.WatchPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeBarFractionTest {
    @Test
    fun `a watched episode is a full bar whatever place a copy holds`() {
        assertEquals(1f, episodeBarFraction(WatchPoint(400, 1000), finished = true), 0f)
        assertEquals(1f, episodeBarFraction(null, finished = true), 0f)
    }

    @Test
    fun `an unwatched episode shows its place or nothing`() {
        assertEquals(0.4f, episodeBarFraction(WatchPoint(400, 1000), finished = false), 0.001f)
        assertEquals(0f, episodeBarFraction(null, finished = false), 0f)
        assertEquals(0f, episodeBarFraction(WatchPoint(0, 1000), finished = false), 0f)
    }
}
