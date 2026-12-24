package com.tmplayer.online

import com.tmplayer.data.LibraryIndex

/**
 * The app's own short list of genres, one bit each in [com.tmplayer.data.LibraryEntry.genres].
 * The order is kept on disk: add at the end only. Ids and names a provider sends that are not here
 * are skipped.
 */
enum class Genre(val key: String, internal val tmdb: List<Int>, internal val names: List<String>) {
    Action("action", listOf(28, 10759), listOf("action")),
    Adventure("adventure", listOf(12, 10759), listOf("adventure")),
    Animation("animation", listOf(16), listOf("animation", "anime")),
    Comedy("comedy", listOf(35), listOf("comedy")),
    Crime("crime", listOf(80), listOf("crime")),
    Documentary("documentary", listOf(99), listOf("documentary")),
    Drama("drama", listOf(18), listOf("drama")),
    Family("family", listOf(10751, 10762), listOf("family", "children")),
    Fantasy("fantasy", listOf(14, 10765), listOf("fantasy")),
    History("history", listOf(36), listOf("history")),
    Horror("horror", listOf(27), listOf("horror")),
    Music("music", listOf(10402), listOf("music")),
    Mystery("mystery", listOf(9648), listOf("mystery")),
    Romance("romance", listOf(10749), listOf("romance")),
    ScienceFiction("sci_fi", listOf(878, 10765), listOf("science fiction", "science-fiction", "sci-fi")),
    Thriller("thriller", listOf(53), listOf("thriller", "espionage")),
    War("war", listOf(10752, 10768), listOf("war")),
    Western("western", listOf(37), listOf("western")),
    Reality("reality", listOf(10764), listOf("reality"));

    val bit: Int get() = ordinal
}

object GenreBook {
    private val byTmdb: Map<Int, Long> = HashMap<Int, Long>().also { map ->
        for (g in Genre.entries) for (id in g.tmdb) map[id] = (map[id] ?: 0L) or (1L shl g.bit)
    }
    private val byName: Map<String, Long> = Genre.entries.flatMap { g -> g.names.map { it to (1L shl g.bit) } }.toMap()

    private val all: Long = (1L shl Genre.entries.size) - 1

    fun ofTmdb(ids: Iterable<Int>): Long = clean(ids.fold(0L) { mask, id -> mask or (byTmdb[id] ?: 0L) })

    fun ofNames(names: Iterable<String>): Long = clean(names.fold(0L) { mask, name -> mask or (byName[name.trim().lowercase()] ?: 0L) })

    /** A kept mask with the bits no genre has dropped, and nothing at all in the Google Play build. */
    fun clean(mask: Long): Long = if (LibraryIndex.genresAllowed) mask and all else 0L

    /** The provider's own genre words, none in the Google Play build: no page of it shows or keeps one. */
    fun words(names: List<String>): List<String> = if (LibraryIndex.genresAllowed) names else emptyList()
}
