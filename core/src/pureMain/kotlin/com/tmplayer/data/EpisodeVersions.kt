package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * The quality versions of one episode as ONE row with a picker (issue #43, "Combined Files").
 *
 * What makes files one episode is not decided here: [SeriesShelf] already puts the files of one
 * show, season and episode number (and split part) under one [SeriesEpisode], and [SameVideo]'s
 * evidence (matching lengths, the same file forwarded, "Not the same video") keeps a different cut
 * apart. A movie with another cut name, a file of another season or another episode is never in the
 * same [SeriesEpisode.copies], so it is never offered here. This object is the rest of the feature:
 *
 * - [ordered]: the versions best first (picture height, then bitrate, then size), each labelled
 *   from the file's own data and name ("1080p", "4K", "1080p  ·  HDR");
 * - [count]: the number the versions chip says, the same audio language as the lead only, since a
 *   dub is another video to the viewer and is listed under the versions, labelled with its language;
 * - [resolve]: the version a row plays, the viewer's remembered pick first ([VideoCopies] keeps it
 *   per video on this device), else the best one this device suits;
 * - [ungrouped]: the same episodes with every version a row of its own, for the setting "Group
 *   versions of an episode" turned off.
 *
 * Everything is one pass or one sort per episode, so a long chat stays n log n.
 */
object EpisodeVersions {

    /** One version of an episode, as the picker lists it. */
    data class Version(
        val item: MediaItem,
        /** "1080p", "4K  ·  HDR", "Tamil  ·  720p", or the size where nothing says the picture. */
        val label: String,
        /** Picture height, 2160 for 4K, or null when neither the name nor Telegram says. */
        val height: Int?,
        /** Whether it is in another audio language than the lead of the list. */
        val otherLanguage: Boolean,
    )

    /**
     * The distinct files among [copies] ([VideoCopies.distinctFiles], so a file forwarded twice is one
     * version), best first: the lead's audio language, then picture height, bitrate, size, newest. The
     * order is total (the id breaks the last tie), so the list never shuffles between draws.
     */
    fun ordered(copies: List<MediaItem>, allowed: Set<Long>? = ChatGate.browsing.value): List<Version> {
        if (copies.isEmpty()) return emptyList()
        val files = VideoCopies.distinctFiles(copies, allowed).map { it.first }
        if (files.size < 2) return files.map { Version(it, labelOf(it), VideoCopies.heightOf(it), false) }
        val facts = files.map { Read(it, VideoCopies.heightOf(it), VideoCopies.languagesOf(it)) }
        // The language the list is of: the commonest among the files (a tie goes to the first given).
        val own = facts.groupingBy { it.languages }.eachCount().entries.maxWith(compareBy<Map.Entry<Set<String>, Int>> { it.value }.thenBy { -facts.indexOfFirst { f -> f.languages == it.key } }).key
        val sorted = facts.sortedWith(
            compareBy<Read> { if (it.languages == own) 0 else 1 }
                .thenByDescending { it.height ?: -1 }
                .thenByDescending { it.bitrate }
                .thenByDescending { it.item.sizeBytes.coerceAtLeast(0) }
                .thenByDescending { it.item.date }
                .thenBy { it.item.messageId }
                .thenBy { it.item.id },
        )
        val plain = sorted.map { it.baseLabel() }
        val duplicated = plain.groupingBy { it }.eachCount()
        return sorted.mapIndexed { index, read ->
            // Two versions the name cannot tell apart (same picture, same tags): the size does.
            val label = if ((duplicated[plain[index]] ?: 0) > 1) {
                listOf(plain[index], MediaText.formatSize(read.item.sizeBytes).ifEmpty { null }).filterNotNull().distinct().joinToString("  ·  ")
            } else {
                plain[index]
            }
            Version(read.item, label, read.height, read.languages != own)
        }
    }

    /**
     * How many versions a row says it has: the distinct files in the lead's audio language. 1 means
     * no chip and no picker. A dub in another language is listed in the picker but never counted here.
     */
    fun count(copies: List<MediaItem>, allowed: Set<Long>? = ChatGate.browsing.value): Int =
        if (copies.size < 2) 1 else ordered(copies, allowed).count { !it.otherLanguage }.coerceAtLeast(1)

    /** The best version, the one a row plays when nothing else is said. */
    fun best(copies: List<MediaItem>, allowed: Set<Long>? = ChatGate.browsing.value): MediaItem? =
        ordered(copies, allowed).firstOrNull()?.item

    /** The label of one file on its own, as [ordered] words it before it tells two apart. */
    fun labelOf(item: MediaItem): String = Read(item, VideoCopies.heightOf(item), VideoCopies.languagesOf(item)).baseLabel()

    /**
     * The version a row plays: the one remembered for the episode ([picks] is
     * [SettingsStore.copyPicks]: video key to [MediaItem.id]) while it is still among the copies,
     * else [fallback] (the show's own choice: the partly watched copy, the one most like the last
     * watched, the best for this device). A remembered id that is gone (a deleted post) or
     * garbage falls through, never throws.
     */
    fun resolve(episode: SeriesEpisode, picks: Map<String, String>, fallback: MediaItem): MediaItem {
        if (episode.copies.size < 2 || picks.isEmpty()) return fallback
        val key = VideoCopies.keyOf(episode.item) ?: return fallback
        val id = picks[key.take(KEY_LENGTH)] ?: return fallback
        return episode.copies.firstOrNull { it.id == id } ?: fallback
    }

    /** The key length [SettingsStore] stores a pick under, so a lookup finds what was saved. */
    const val KEY_LENGTH = 160

    /**
     * [episodes] with every version of an episode as an episode of its own, newest first as
     * [SeriesShelf] orders copies, for the setting "Group versions of an episode" turned off. The
     * same list when no episode has two copies.
     */
    fun ungrouped(episodes: List<SeriesEpisode>): List<SeriesEpisode> {
        if (episodes.none { it.copies.size > 1 }) return episodes
        return episodes.flatMap { episode ->
            if (episode.copies.size < 2) {
                listOf(episode)
            } else {
                VideoCopies.distinctFiles(episode.copies, null).map { (lead, _) -> episode.copy(item = lead, copies = listOf(lead)) }
            }
        }
    }

    /** [ungrouped] over a whole show, its seasons kept; the same show when no episode has two copies. */
    fun ungrouped(series: Series): Series {
        if (series.episodes.none { it.copies.size > 1 }) return series
        return series.copy(seasons = series.seasons.map { it.copy(episodes = ungrouped(it.episodes)) })
    }

    /**
     * Where to resume a version: the place saved in another version of the same episode, carried
     * over only where the lengths agree ([VideoCopies.carryOver]: within 3%, scaled to 5%, else a
     * different cut and no carry). Null when there is nothing to carry.
     */
    fun carried(positionMs: Long, fromDurationSec: Int, toDurationSec: Int): Long? =
        if (positionMs <= 0) null else VideoCopies.carryOver(positionMs, fromDurationSec * 1000L, toDurationSec * 1000L)

    private class Read(val item: MediaItem, val height: Int?, val languages: Set<String>) {
        /** Bits per second, 0 where the length or the size is not known. */
        val bitrate: Long = if (item.durationSec > 0 && item.sizeBytes > 0) item.sizeBytes * 8 / item.durationSec else 0L

        fun baseLabel(): String {
            val facts = MediaFacts.read(item.fileName.ifBlank { item.title }, item.width, item.height)
            val quality = height?.let { if (it >= 2160) "4K" else "${it}p" }
            val language = languages.singleOrNull()?.let { L.messages.formatter.trackLanguage(it) }
            val range = facts.dynamicRange
            val picture = listOfNotNull(quality, range).joinToString("  ·  ")
            return listOfNotNull(language, picture.ifEmpty { null } ?: MediaText.formatSize(item.sizeBytes).ifEmpty { null })
                .joinToString("  ·  ")
                .ifEmpty { "?" }
        }
    }
}
