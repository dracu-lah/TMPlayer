package com.tmplayer.data

/**
 * How a list of videos is drawn, one setting for every list that shows videos (a chat, a search,
 * Watch later): the poster grid, which is the default and scans fastest, or one detail row per
 * video (poster, title, year, score, genre, the story's first lines, badges and Play), like the
 * list view of Plex and Jellyfin. Stored by name, per device; a name this build does not know
 * (a newer version's, a damaged file) reads as [Posters].
 */
enum class VideoLayout {
    Posters,
    Details,
    ;

    companion object {
        val DEFAULT = Posters

        fun decode(stored: String?): VideoLayout = entries.firstOrNull { it.name == stored } ?: DEFAULT
    }
}
