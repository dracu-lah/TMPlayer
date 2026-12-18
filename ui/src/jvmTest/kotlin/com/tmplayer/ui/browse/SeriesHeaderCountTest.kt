package com.tmplayer.ui.browse

import com.tmplayer.data.EpisodeGuide
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

/** T39: the show page's header counts the seasons and episodes of the tabs it draws. */
class SeriesHeaderCountTest {
    private fun season(n: Int, held: Int, total: Int?, state: EpisodeGuide.State = EpisodeGuide.State.InChat) =
        EpisodeGuide.Season(n, held, total, state)

    @Test
    fun `a complete guide counts every tab, not the chat's one season`() {
        val guide = listOf(
            season(1, 0, 8, EpisodeGuide.State.Missing),
            season(2, 4, 8),
            season(3, 0, 8, EpisodeGuide.State.Missing),
        )
        assertEquals(3 to 24, SeriesGuideRows.counts(guide))
    }

    @Test
    fun `a season the provider lists no episodes for counts what the chat holds, specials are left out`() {
        val guide = listOf(season(0, 2, null), season(1, 5, null), season(2, 0, null, EpisodeGuide.State.Missing))
        assertEquals(2 to 5, SeriesGuideRows.counts(guide))
    }

    @Test
    fun `no guide or an empty one leaves the chat count`() {
        assertNull(SeriesGuideRows.counts(null))
        assertNull(SeriesGuideRows.counts(emptyList()))
        assertNull(SeriesGuideRows.counts(listOf(season(0, 3, null))))
    }
}
