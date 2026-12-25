package com.tmplayer.data

import com.tmplayer.online.Genre

/** When the library offers its chips and genres, the same for the apps and the web page. */
object LibraryRules {
    /** Fewer known videos than this and there is nothing to browse: no chips and no pick. */
    const val MIN_KNOWN = 20
    private const val GENRE_MIN_VIDEOS = 20
    private const val GENRE_MIN_PERCENT = 30
    private const val GENRE_MIN_PER_CHOICE = 4
    private const val GENRE_MAX_CHOICES = 12

    /** Videos per genre bit among [masks]. */
    fun genreCounts(masks: Iterable<Long>): Map<Int, Int> {
        val counts = HashMap<Int, Int>()
        for (mask in masks) for (genre in Genre.entries) if (mask and (1L shl genre.bit) != 0L) counts[genre.bit] = (counts[genre.bit] ?: 0) + 1
        return counts
    }

    /**
     * The genres to offer over [known] videos of which [withGenre] have any, the most videos first
     * and then by [name]: none until enough have one, and never in the Google Play build.
     */
    fun genreChoices(known: Int, withGenre: Int, counts: Map<Int, Int>, name: (Genre) -> String): List<Genre> {
        if (!LibraryIndex.genresAllowed) return emptyList()
        if (withGenre < GENRE_MIN_VIDEOS || withGenre * 100L < known * GENRE_MIN_PERCENT.toLong()) return emptyList()
        return Genre.entries.filter { (counts[it.bit] ?: 0) >= GENRE_MIN_PER_CHOICE }
            .sortedWith(compareByDescending<Genre> { counts[it.bit] ?: 0 }.thenBy { name(it) })
            .take(GENRE_MAX_CHOICES)
    }
}
