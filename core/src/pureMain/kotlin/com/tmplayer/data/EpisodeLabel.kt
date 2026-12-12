package com.tmplayer.data

import com.tmplayer.i18n.Messages

/** The label of a season and episode code: "S5 E4", or "S5 E4 to E6" for one file that holds several. */
object EpisodeLabel {
    /** A file naming more episodes than this after its first is not read as a range (the same bound the list uses). */
    private const val MAX_SPAN = 100

    /** [last] is [ParsedName.lastEpisode]: null, not above [episode], or a huge span all read as the one episode. */
    fun of(s: Messages, season: Int, episode: Int, last: Int?, half: String = ""): String =
        // A range holds whole episodes, so the half letter of a split one ("E6b") has no place after it.
        if (last != null && last > episode && last - episode <= MAX_SPAN) s.seriesEpisodeRange(season, episode, last)
        else s.seriesEpisodeShort(season, episode) + half
}
