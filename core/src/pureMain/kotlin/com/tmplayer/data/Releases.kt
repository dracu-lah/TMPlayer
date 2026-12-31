package com.tmplayer.data

import com.tmplayer.online.validDay

/** When a video came out, as far as is known: a [day] (days since 1970), or the [year] alone. */
data class ReleaseDate(val year: Int, val day: Int? = null) : Comparable<ReleaseDate> {
    /** Older is smaller. A year alone stands before every dated video of that year. */
    override fun compareTo(other: ReleaseDate): Int =
        if (year != other.year) year.compareTo(other.year) else (day ?: Int.MIN_VALUE).compareTo(other.day ?: Int.MIN_VALUE)
}

/** A card of the New releases row. */
data class NewRelease(
    /** One video with its copies in [MediaItem.versions], or one show with every episode held. */
    val entry: ShelfEntry,
    /** When it reached the chats, in epoch seconds: what the row is ordered by. */
    val arrived: Int,
    /** A show's is that of the newest episode held. */
    val date: ReleaseDate,
)

/**
 * The rules of "New releases in your chats": what each video's release date is, which titles came
 * out in the past 12 months, one card a title, the one that reached the chats last first. Pure, and
 * it asks nothing of the network: a date is one the index already holds ([LibraryEntry.released],
 * [LibraryEntry.aired]) or the year in the name. The gates (kids lock, added chats, profile) are
 * [LibraryIndex]'s, which hands this only what may be shown.
 */
object Releases {

    /** Cards in the row at most. */
    const val LIMIT = 10

    /** A date this far past the first copy's upload is read as that day: it was out when it was here. */
    private const val EARLY_DAYS = 120

    /** A year alone, last year's, counts until the end of this month: the year's middle. */
    private const val LAST_YEAR_UNTIL_MONTH = 6

    private const val DAY_SEC = 86_400

    /**
     * The row's cards from [entries].
     *
     * @param today days since 1970 by the device's clock; a newer upload moves it on.
     * @param chatIds the chats Recently added reads.
     * @param done [ProgressKeys] of what was watched to the end or stands in Continue watching.
     * @param passes the size floor, asked of candidates only.
     */
    fun cards(
        entries: List<LibraryEntry>,
        today: Int,
        chatIds: Set<Long>,
        done: Set<String> = emptySet(),
        corrections: Map<String, VideoCorrection> = emptyMap(),
        passes: (MediaItem) -> Boolean = { true },
        limit: Int = LIMIT,
    ): List<NewRelease> {
        if (limit <= 0) return emptyList()
        val held = entries.filter { !it.sensitive && it.chatId in chatIds }
        if (held.isEmpty()) return emptyList()
        val clock = Clock(maxOf(today, held.maxOf { it.date } / DAY_SEC), corrections)
        val singles = ArrayList<LibraryEntry>()
        val shows = HashMap<String, ArrayList<LibraryEntry>>()
        for (entry in held) {
            if (entry.showKey.isEmpty()) singles.add(entry) else shows.getOrPut(entry.showKey) { ArrayList() }.add(entry)
        }
        val found = ArrayList<Found>()
        for (files in shows.values) show(files, clock, done, passes)?.let(found::add)
        singles(singles, clock, done, passes, found)
        found.sortWith(compareByDescending<Found> { it.arrived }.thenByDescending { it.messageId })
        // A show's tile is built for the cards that may be drawn only: arranging reads every name.
        val cards = ArrayList<NewRelease>()
        var next = 0
        while (cards.size < limit && next < found.size) {
            val some = found.subList(next, minOf(found.size, next + limit - cards.size))
            next += some.size
            some.forEach { cards.add(NewRelease(it.build(), it.arrived, it.date)) }
            val kept = SameTitle.dedupe(cards.map { it.entry })
            if (kept.size < cards.size) {
                // Two spellings or a match made one title of two cards: the first to arrive keeps its place.
                val keys = kept.mapTo(HashSet()) { it.key }
                val once = cards.filter { keys.remove(it.entry.key) }
                cards.clear()
                cards.addAll(once)
            }
        }
        return cards
    }

    /** The release date of each of [entries] that has one, by [LibraryEntry.id], for [VideoSort.Released]. */
    fun dates(
        entries: List<LibraryEntry>,
        today: Int,
        corrections: Map<String, VideoCorrection> = emptyMap(),
    ): Map<String, ReleaseDate> {
        if (entries.isEmpty()) return emptyMap()
        val clock = Clock(maxOf(today, entries.maxOf { it.date } / DAY_SEC), corrections)
        val out = HashMap<String, ReleaseDate>(entries.size)
        val shows = HashMap<String, ArrayList<LibraryEntry>>()
        for (entry in entries) {
            if (entry.showKey.isEmpty()) {
                clock.resolve(clock.titleDay(entry), entry.date / DAY_SEC, entry.year, checkName = true)?.let { out[entry.id] = it }
            } else {
                shows.getOrPut(entry.showKey) { ArrayList() }.add(entry)
            }
        }
        for (files in shows.values) {
            for (episode in episodes(files, clock)) {
                val date = episode.date ?: continue
                episode.files.forEach { out[it.id] = date }
            }
        }
        return out
    }

    private class Found(
        val arrived: Int,
        val messageId: Long,
        val date: ReleaseDate,
        val build: () -> ShelfEntry,
    )

    private class Episode(val files: List<LibraryEntry>, val date: ReleaseDate?) {
        /** The first copy to reach the chats. */
        val first: LibraryEntry = files.minWith(compareBy<LibraryEntry> { it.date }.thenBy { it.messageId })
    }

    /** One show's episodes, each with its date: its own day, else its season's, else (season 1) the name's year. */
    private fun episodes(files: List<LibraryEntry>, clock: Clock): List<Episode> {
        val seasonDay = HashMap<Int, Int>()
        val seasonFirst = HashMap<Int, Int>()
        val seasonYear = HashMap<Int, Int>()
        for (file in files) {
            val day = file.date / DAY_SEC
            seasonFirst[file.season] = minOf(day, seasonFirst[file.season] ?: day)
            clock.titleDay(file)?.let { seasonDay[file.season] = minOf(it, seasonDay[file.season] ?: it) }
            if (file.year > 0) seasonYear[file.season] = maxOf(file.year, seasonYear[file.season] ?: 0)
        }
        return files.groupBy { it.season to it.episode }.map { (number, copies) ->
            val season = number.first
            // A later season's name says the premiere's year, which dates neither it nor its match.
            val year = if (season <= 1) seasonYear[season] ?: 0 else 0
            val own = copies.mapNotNull(clock::ownDay).minOrNull()
            val date = if (own != null) {
                clock.resolve(own, copies.minOf { it.date } / DAY_SEC, year, checkName = false)
            } else {
                clock.resolve(seasonDay[season], seasonFirst.getValue(season), year, checkName = season <= 1)
            }
            Episode(copies, date)
        }
    }

    private fun show(files: List<LibraryEntry>, clock: Clock, done: Set<String>, passes: (MediaItem) -> Boolean): Found? {
        // Numbers first: most shows are old, and their names are never read.
        if (files.none { clock.mayBeNew(it) }) return null
        val episodes = episodes(files, clock)
        var fresh = episodes.filter { it.date != null && clock.isNew(it.date) }
        if (fresh.isEmpty()) return null
        fresh = fresh.filter { episode -> episode.files.any { whole(it) && it.asItem().let { item -> passes(item) && !isExtra(item) } } }
        // A show leaves once its new episodes are watched.
        if (fresh.none { episode -> episode.files.none { it.key in done } }) return null
        val newest = fresh.maxWith(compareBy<Episode> { it.first.date }.thenBy { it.first.messageId })
        if (files.none(clock::matched)) {
            val face = newest.first.asItem()
            if (files.none { it.sizeBytes >= HomeFeatured.MIN_BYTES } || !HomeFeatured.filmWorthy(face, face.parsedName.title)) return null
        }
        val date = episodes.mapNotNull { it.date }.max()
        return Found(newest.first.date, newest.first.messageId, date) {
            val items = files.filter(::whole).map { it.asItem() }.filter { passes(it) && !isExtra(it) }.sortedWith(FeedMerge.newestFirst)
            val arranged = SeriesShelf.arrange(items)
            arranged.firstOrNull { it is ShelfEntry.Show } ?: arranged.first()
        }
    }

    private fun singles(
        entries: List<LibraryEntry>,
        clock: Clock,
        done: Set<String>,
        passes: (MediaItem) -> Boolean,
        out: MutableList<Found>,
    ) {
        val byId = HashMap<String, LibraryEntry>()
        val names = HashSet<String>()
        for (entry in entries) {
            if (clock.mayBeNew(entry)) {
                byId[entry.id] = entry
                if (entry.name.isNotEmpty()) names.add(entry.name)
            }
        }
        if (byId.isEmpty()) return
        // A copy under the same name that nothing dates may still be the first one here.
        for (entry in entries) if (entry.name in names) byId[entry.id] = entry
        val items = byId.values.filter(::whole).map { it.asItem() }.filter { passes(it) && !isExtra(it) }.sortedWith(FeedMerge.newestFirst)
        for (tile in SameTitle.dedupe(SeriesShelf.arrange(items))) {
            val members = VideoSorting.items(tile).flatMap { copy -> copy.parts.ifEmpty { listOf(copy) } }.mapNotNull { byId[it.id] }
            if (members.isEmpty()) continue
            val first = members.minWith(compareBy<LibraryEntry> { it.date }.thenBy { it.messageId })
            val online = members.mapNotNull(clock::titleDay).minOrNull()
            val date = clock.resolve(online, first.date / DAY_SEC, members.maxOf { it.year }, checkName = true)
            if (date == null || !clock.isNew(date) || members.any { it.key in done }) continue
            if (members.none(clock::matched)) {
                // Nothing but the name says so: it has to look like a title.
                if (members.none { it.sizeBytes >= HomeFeatured.MIN_BYTES }) continue
                val face = VideoSorting.items(tile).first()
                if (!HomeFeatured.filmWorthy(face, SeriesShelf.episodeOf(face, clock.corrections).title)) continue
            }
            out.add(Found(first.date, first.messageId, date) { tile })
        }
    }

    private val LibraryEntry.key: String get() = ProgressKeys.of(chatId, messageId)

    /** False for the first part of a cut video: alone it would not be the video. */
    private fun whole(entry: LibraryEntry): Boolean = entry.name.isEmpty() || !SplitPieces.neverPlaysAlone(entry.name)

    private fun isExtra(item: MediaItem): Boolean = item.extra != null || item.parsedName.extra != null

    /** Today, and the 12 months that end with it. */
    private class Clock(val today: Int, val corrections: Map<String, VideoCorrection>) {
        private val year: Int
        private val month: Int
        /** The same date a year ago, the first day that is still new. */
        private val from: Int

        init {
            val (y, m, d) = civil(today)
            year = y
            month = m
            val leapDay = m == 2 && d == 29
            from = days(y - 1, m, if (leapDay) 28 else d)
        }

        private fun wrong(entry: LibraryEntry) = corrections.isNotEmpty() && corrections[entry.id]?.wrongMatch == true

        /** The title's or season's day; none where the viewer called the match wrong. */
        fun titleDay(entry: LibraryEntry): Int? = if (wrong(entry)) null else entry.released?.let(::validDay)

        /** The episode's own day. */
        fun ownDay(entry: LibraryEntry): Int? = if (wrong(entry)) null else entry.aired?.let(::validDay)

        fun matched(entry: LibraryEntry): Boolean = !wrong(entry) && (entry.releasedAt != 0 || entry.genresAt != 0)

        /** A cheap first look: whether anything about [entry] could put it in the window. */
        fun mayBeNew(entry: LibraryEntry): Boolean =
            entry.year >= year - 1 || (titleDay(entry) ?: Int.MIN_VALUE) >= from || (ownDay(entry) ?: Int.MIN_VALUE) >= from

        fun resolve(online: Int?, firstUpload: Int, nameYear: Int, checkName: Boolean): ReleaseDate? {
            if (online != null) {
                val onlineYear = civil(online).first
                // More than a year apart is a wrong match, and the name wins.
                val agrees = !checkName || nameYear <= 0 || onlineYear - nameYear in -1..1
                if (agrees) {
                    if (online <= firstUpload) return ReleaseDate(onlineYear, online)
                    if (online - firstUpload <= EARLY_DAYS) return ReleaseDate(civil(firstUpload).first, firstUpload)
                }
            }
            val believed = nameYear > 0 && (nameYear <= year || nameYear == year + 1 && month == 12)
            return if (believed) ReleaseDate(nameYear) else null
        }

        fun isNew(date: ReleaseDate): Boolean = when {
            date.day != null -> date.day >= from
            date.year >= year -> true
            else -> date.year == year - 1 && month <= LAST_YEAR_UNTIL_MONTH
        }
    }

    /** Howard Hinnant's civil_from_days: year, month, day. */
    private fun civil(days: Int): Triple<Int, Int, Int> {
        val z = days + 719_468
        val era = z.floorDiv(146_097)
        val dayOfEra = z - era * 146_097
        val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val shifted = (5 * dayOfYear + 2) / 153
        val day = dayOfYear - (153 * shifted + 2) / 5 + 1
        val month = if (shifted < 10) shifted + 3 else shifted - 9
        return Triple(yearOfEra + era * 400 + if (month <= 2) 1 else 0, month, day)
    }

    private fun days(year: Int, month: Int, day: Int): Int {
        val y = if (month <= 2) year - 1 else year
        val era = y.floorDiv(400)
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
        return era * 146_097 + yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear - 719_468
    }
}
