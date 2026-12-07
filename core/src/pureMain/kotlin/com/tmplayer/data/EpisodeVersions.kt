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
            compareBy<Read> { if (it.languages == own) 0 else 1 }.then { a, b -> byQuality.compare(a.item, b.item) },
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
    fun resolve(episode: SeriesEpisode, picks: Map<String, String>, fallback: MediaItem, allowed: Set<Long>? = ChatGate.browsing.value): MediaItem {
        if (episode.copies.size < 2 || picks.isEmpty()) return fallback
        val key = VideoCopies.keyOf(episode.item) ?: return fallback
        val id = picks[key.take(KEY_LENGTH)] ?: return fallback
        // A remembered pick in a chat the profile now hides is gone, as it is from [ordered].
        return VideoCopies.visible(episode.copies, allowed).firstOrNull { it.id == id } ?: fallback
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

    /** Bits per second of [item], 0 where its length or its size is not known. */
    fun bitrateOf(item: MediaItem): Long =
        if (item.durationSec > 0 && item.sizeBytes > 0) item.sizeBytes * 8 / item.durationSec else 0L

    /**
     * The one rule that puts versions of a video best first: picture height (unknown last), then
     * bitrate, then size, then the newest, then the message and id so the order is total and never
     * shuffles between draws. The picker's list ([ordered]) and the copies list a film's page and the
     * episode picker share ([com.tmplayer.ui.browse] CopyChooser) both sort by it.
     */
    val byQuality: Comparator<MediaItem> = compareByDescending<MediaItem> { VideoCopies.heightOf(it) ?: -1 }
        .thenByDescending { bitrateOf(it) }
        .thenByDescending { it.sizeBytes.coerceAtLeast(0) }
        .thenByDescending { it.date }
        .thenBy { it.messageId }
        .thenBy { it.id }

    /** Two lengths are the same cut when they differ by at most this share of the longer one... */
    const val CARRY_SHARE = 0.015

    /** ...or by this many seconds, whichever allowance is larger. */
    const val CARRY_SECONDS = 20

    /**
     * Where to resume a version of an episode from the place saved in another version: the same
     * moment, and ONLY where the two lengths match within [CARRY_SHARE] of the longer or
     * [CARRY_SECONDS], whichever allowance is larger. No scaling and no guessing: a longer or
     * shorter version is another cut, where the same timestamp is another scene, so the version
     * starts from its own progress instead. Null too where either length is unknown (nothing says
     * they match: the caller then uses the version's own progress, never 0 when it has some), the
     * place is not past the start, or a length is garbage. The place never lies past the end of the
     * version it is carried to: a place within [END_MARGIN_MS] of its end (a version a few seconds
     * shorter) is brought back to that margin, so the player does not end at once.
     */
    fun carriedMs(positionMs: Long, fromMs: Long, toMs: Long): Long? {
        if (positionMs <= 0 || fromMs <= 0 || toMs <= 0) return null
        val allowance = maxOf(CARRY_SECONDS * 1000.0, CARRY_SHARE * maxOf(fromMs, toMs))
        if (kotlin.math.abs(fromMs - toMs) > allowance) return null
        return positionMs.coerceAtMost(toMs - END_MARGIN_MS).takeIf { it > 0 }
    }

    /** A carried place stops this far before the end of the version it is carried to. */
    const val END_MARGIN_MS = 5_000L

    /** [carriedMs] for lengths in seconds, as a [MediaItem] states them. */
    fun carried(positionMs: Long, fromDurationSec: Int, toDurationSec: Int): Long? =
        carriedMs(positionMs, fromDurationSec * 1000L, toDurationSec * 1000L)

    /**
     * The marks to write along with [record] when an episode is marked watched, by hand or by the
     * player reaching its end: the same mark, at the same time, for every OTHER version in [copies],
     * so each version of the episode shows watched, on this device and on one that plays another
     * version. Only for an episode of a show (a film's copies keep the one mark and are read as one
     * card); empty for a video that is no episode, for no copies, and for [copies] that are only the
     * record itself. Never throws on garbage: a copy with no ids is skipped.
     *
     * Only the marking and showing act on the group. Deleting a download, and "Remove after watching"
     * (which hears of [record] alone, never of these), act on the one version.
     */
    fun markedAlong(record: WatchedRecord, copies: List<MediaItem>, allowed: Set<Long>? = ChatGate.browsing.value): List<WatchedRecord> {
        if (copies.size < 2 || SeriesShelf.episodeOf(record.toMediaItem()).episode == null) return emptyList()
        // Only the copies the viewer can see, the newest [MAX_ALONG] of them: a channel that reposts one
        // episode a thousand times must not write a thousand marks and push the real history off the end.
        return VideoCopies.visible(copies, allowed)
            .filter { it.messageId != 0L && !(it.chatId == record.chatId && it.messageId == record.messageId) }
            .distinctBy { it.chatId to it.messageId }
            .sortedByDescending { it.date }
            .take(MAX_ALONG)
            // Each copy under its own chat's name, not the record's; a copy in a chat whose name is not known has none.
            .map { WatchedRecord.of(it, if (it.chatId == record.chatId) record.chatTitle else CopyHandoff.chatTitleOf(it).orEmpty(), record.watchedAt, record.manual) }
    }

    /** The most marks one "watched" writes along with the one itself: the same cap as the web's [MAX_VERSIONS] list. */
    const val MAX_ALONG = 60

    /**
     * Whether [item] is one version of an episode that has others: deleting it, or removing it from
     * this device, takes only this file, which the confirmation says ([labelOf] names it).
     */
    fun hasOtherVersions(item: MediaItem): Boolean =
        item.versions.size > 1 && SeriesShelf.episodeOf(item).episode != null && VideoCopies.distinctFiles(item.versions, null).size > 1

    /** Whether any of [copies] is marked: an episode with one version watched is watched in every version. */
    fun watchedAny(copies: List<MediaItem>, watched: (MediaItem) -> Boolean): Boolean = copies.any(watched)

    private class Read(val item: MediaItem, val height: Int?, val languages: Set<String>) {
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
