package com.tmplayer.data

/** A film's online match as the year rule needs it: which title, and the year the provider gives. */
data class TitleMatch(val id: String, val year: Int?)

/**
 * A film's online match that may join two spellings ([SameTitle.sureFilmOf]): which title, how the
 * file reads, whether that name is really the title ([named]), and whether the provider's title is
 * translated, so two file names have to be alike among themselves ([byNames]).
 */
data class SureFilm(val id: String, val title: String, val named: Boolean, val byNames: Boolean = false)

/**
 * One card per title when copies of one film differ in the year of their file names ("2017" on
 * three uploads, "2018" on a fourth, or none), and the viewer's own "Same video as...".
 *
 * A wrong merge hides a video, so the rules lean to two cards:
 * - Years one apart merge when both are matched online to one title. With a match missing on either
 *   side, only for a title of two words or more (so "Holiday 2019" and "Holiday 2020" stay two
 *   videos), when the listing holds no third year of it and every file is named as a release.
 * - Two spellings of one year are one card when both are surely matched to one title ([joinByMatch]).
 * - A file with no year joins the one dated video of its title: by the same match, or, unmatched,
 *   only for a title of two words or more that no show in the listing goes by.
 * - A cut name with no year ([SeriesShelf.maybeCut]) joins by its own match alone, since what was
 *   cut off may name another video; its full name in the same chat is found before this
 *   ([SeriesShelf.cutSiblingKeys]). One that begins files of two years keeps those years apart
 *   unless both are matched.
 * - Years further apart, two different matches, numbered parts and files Telegram marks 18+ are
 *   never merged, nor what "Not the same video" took apart ([VideoCorrection.unmerged]).
 * - Saved records know no third year and no chat, so without a match they also need one known length.
 *
 * Only keys change here. Lengths, sizes and parts are still weighed by [SameVideo], nothing is
 * stored on the result, and only answers already in memory are read, so nothing on screen moves
 * when a match arrives: it counts from the next time the listing is read.
 */
internal object TitleMerge {

    /**
     * A file and the "title|year" key it would group by (a suffix after the year is kept); null for
     * none. [title] is the name as it is spelt, for a key that runs words together (spelling twins).
     */
    class Claim(val item: MediaItem, val key: String?, val title: String? = null)

    /** What [merge] changes: the new key by item id, and the year to show where a file names another. */
    class Merged(
        val keys: Map<String, String>,
        val years: Map<String, Int>,
        /** The keys two spellings took by their match: what folds under one of them still weighs lengths. */
        val joined: Set<String> = emptySet(),
    ) {
        fun key(claim: Claim): String? = keys[claim.item.id] ?: claim.key

        /** [item] saying the merged year, where it has one; its copies too, whichever plays. */
        fun dated(item: MediaItem): MediaItem {
            val year = years[item.id] ?: item.versions.firstNotNullOfOrNull { years[it.id] } ?: return item
            val versions = item.versions.map { if (it.titleYear == year) it else it.copy(titleYear = year).keptReads(it) }
            return item.copy(titleYear = year, versions = versions).keptReads(item)
        }
    }

    private val NONE = Merged(emptyMap(), emptyMap())

    private class Filed(val claim: Claim, val title: String, val year: Int?, val suffix: String)

    /** One dated video of a title: the files of one year, or of two years merged. */
    private class Dated(val files: MutableList<Filed>, var ids: Set<TitleMatch>)

    fun merge(
        claims: List<Claim>,
        corrections: Map<String, VideoCorrection> = VideoCorrections.current,
        /** For saved records: without a match, only equal known lengths merge. */
        records: Boolean = false,
        sure: (MediaItem) -> SureFilm? = SameTitle::sureFilmOf,
        match: (MediaItem) -> TitleMatch? = SameTitle::matchOf,
    ): Merged {
        val keys = HashMap<String, String>()
        val years = HashMap<String, Int>()
        val joined = HashSet<String>()
        mergeYears(claims, corrections, match, records, keys, years)
        joinByMatch(claims, corrections, sure, records, keys, joined)
        joinByHand(claims, corrections, keys)
        return if (keys.isEmpty() && years.isEmpty()) NONE else Merged(keys, years, joined)
    }

    /** One "title|year" key of a listing and the match its files give it. */
    private class Named(val key: String, val files: List<Claim>, val film: SureFilm, val unmerged: Boolean)

    /**
     * Two spellings of one film: whole keys of one year whose files are surely matched to one title
     * take one key, the one with the most files. [SameVideo] still weighs lengths, sizes and parts.
     */
    private fun joinByMatch(
        claims: List<Claim>,
        corrections: Map<String, VideoCorrection>,
        sure: (MediaItem) -> SureFilm?,
        records: Boolean,
        keys: HashMap<String, String>,
        joined: HashSet<String>,
    ) {
        val files = LinkedHashMap<String, MutableList<Claim>>()
        for (claim in claims) {
            val key = keys[claim.item.id] ?: claim.key ?: continue
            if (datedTitle(key)) files.getOrPut(key) { ArrayList(1) } += claim
        }
        if (files.size < 2) return
        for (sameYear in files.keys.groupBy { it.substring(it.indexOf('|')) }.values) {
            if (sameYear.size < 2) continue
            val named = sameYear.mapNotNull { named(it, files.getValue(it), corrections, sure) }
            for (one in named.groupBy { it.film.id }.values) {
                if (one.size > 1) join(one, records, keys, joined)
            }
        }
    }

    /** A title and a year and nothing after them: no episode, date or numbered part. */
    private fun datedTitle(key: String): Boolean {
        val bar = key.indexOf('|')
        if (bar <= 0 || key.startsWith(EPISODE) || key.startsWith("date:")) return false
        return key.substring(bar + 1).toIntOrNull() != null
    }

    /** [key]'s sure match, asking [ASKED] of its files at most; null for none, or for two titles. */
    private fun named(
        key: String,
        files: List<Claim>,
        corrections: Map<String, VideoCorrection>,
        sure: (MediaItem) -> SureFilm?,
    ): Named? {
        // One file the viewer called a wrong match and the key's match is not believed at all.
        if (files.any { corrections[it.item.id]?.wrongMatch == true }) return null
        var found: SureFilm? = null
        var asked = 0
        for (claim in files) {
            if (!movable(claim.item, corrections)) continue
            val film = sure(claim.item)
            if (film != null) {
                if (found != null && found.id != film.id) return null
                if (found == null || film.named) found = film
            }
            if (++asked == ASKED) break
        }
        // The rest of the files are only read once there is something to join.
        val film = found ?: return null
        return Named(key, files.filter { movable(it.item, corrections) }, film, files.any { corrections[it.item.id]?.unmerged == true })
    }

    /** Never moved by a match: 18+, set apart, an extra, a numbered part. */
    private fun movable(item: MediaItem, corrections: Map<String, VideoCorrection>): Boolean {
        if (item.sensitive || item.extra != null || corrections[item.id]?.separate == true) return false
        val name = SeriesShelf.episodeOf(item, corrections)
        return name.extra == null && (name.part == null || item.parts.size > 1)
    }

    /** Keys matched to one title take one key, where their names allow it. */
    private fun join(one: List<Named>, records: Boolean, keys: HashMap<String, String>, joined: HashSet<String>) {
        val sorted = one.filter { it.film.named || it.film.byNames }.sortedWith(compareByDescending<Named> { it.files.size }.thenBy { it.key })
        val lead = sorted.firstOrNull() ?: return
        var unmerged = lead.unmerged
        val held = lead.files.toMutableList()
        for (other in sorted.drop(1)) {
            val alike = other.film.named || SameTitle.sameTitleName(other.film.title, lead.film.title, yearAgrees = true, provided = false)
            // Two keys taken apart by "Not the same video" stay apart.
            if (!alike || (unmerged && other.unmerged)) continue
            // Saved records are folded by the key alone, so two cuts are told apart here.
            if (records && !sameCut(held + other.files)) continue
            unmerged = unmerged || other.unmerged
            held += other.files
            other.files.forEach { keys[it.item.id] = lead.key }
            joined += lead.key
        }
    }

    /** Every known length within a sixth of the longest, as [SameTitle.sameLength] reads two. */
    private fun sameCut(files: List<Claim>): Boolean {
        val lengths = files.map { it.item.durationSec }.filter { it > 0 }
        val longest = lengths.maxOrNull() ?: return true
        return (longest - lengths.minOf { it }) * 6 <= longest
    }

    private fun mergeYears(
        claims: List<Claim>,
        corrections: Map<String, VideoCorrection>,
        match: (MediaItem) -> TitleMatch?,
        records: Boolean,
        keys: HashMap<String, String>,
        years: HashMap<String, Int>,
    ) {
        // By title first, so no file is ever compared with every other one; and only the titles whose
        // files name different years are looked at further.
        val firstYear = HashMap<String, Int>(claims.size * 2)
        val mixed = HashSet<String>()
        val titles = arrayOfNulls<String>(claims.size)
        claims.forEachIndexed { index, claim ->
            val key = claim.key ?: return@forEachIndexed
            if (key.startsWith(EPISODE) || key.startsWith("date:")) return@forEachIndexed
            val first = key.indexOf('|')
            if (first < 0) return@forEachIndexed
            val title = claim.title ?: key.substring(0, first)
            titles[index] = title
            val year = yearIn(key, first) ?: NO_YEAR
            if (firstYear.getOrPut(title) { year } != year) mixed += title
        }
        if (mixed.isEmpty()) return
        val byTitle = HashMap<String, MutableList<Filed>>()
        val shows = HashSet<String>()
        claims.forEachIndexed { index, claim ->
            val key = claim.key ?: return@forEachIndexed
            if (key.startsWith(EPISODE)) {
                shows += key.substring(EPISODE.length).substringBefore('|')
                return@forEachIndexed
            }
            val title = titles[index]?.takeIf { it in mixed } ?: return@forEachIndexed
            val first = key.indexOf('|')
            val second = key.indexOf('|', first + 1).let { if (it < 0) key.length else it }
            byTitle.getOrPut(title) { ArrayList(4) } += Filed(claim, key.substring(0, first), yearIn(key, first), key.substring(second))
        }
        val moved = HashMap<String, String>()
        for (all in byTitle.values) {
            // A numbered part keeps its own year: "Part 1" and "Part 2" a year apart must not become one cut.
            val files = all.filter { !it.claim.item.sensitive && SeriesShelf.episodeOf(it.claim.item, corrections).part == null }
            val first = files.firstOrNull() ?: continue
            if (files.all { it.year == first.year }) continue
            val matches = HashMap<String, TitleMatch?>(files.size * 2)
            fun ids(of: List<Filed>): Set<TitleMatch> = of.mapNotNullTo(HashSet()) { filed ->
                matches.getOrPut(filed.claim.item.id) { match(filed.claim.item) }
            }
            fun takenApart(of: List<Filed>) = of.any { corrections[it.claim.item.id]?.unmerged == true }
            fun alike(of: List<Filed>) = !records || sameLength(of)
            val cuts = files.filter { cutName(it) }
            // The chat posts both years under names one cut name fits: two videos, as the cut sibling rule reads it.
            fun toldApart(a: List<Filed>, b: List<Filed>) = cuts.any { cut -> begins(cut, a) && begins(cut, b) }
            val byYear = files.mapNotNull { file -> file.year?.let { it to file } }.groupBy({ it.first }, { it.second })
            val dated = byYear.keys.sorted()
            val videos = ArrayList<Dated>(dated.size)
            var at = 0
            while (at < dated.size) {
                val year = dated[at]
                val mine = byYear.getValue(year)
                val next = dated.getOrNull(at + 1)?.takeIf { it == year + 1 }?.let { byYear.getValue(it) }
                if (next != null) {
                    val a = ids(mine)
                    val b = ids(next)
                    val one = if (takenApart(mine) && takenApart(next)) {
                        false
                    } else if (a.isNotEmpty() && b.isNotEmpty()) {
                        (a + b).map { it.id }.toSet().size == 1
                    } else {
                        // "No other title of that name": these two years are all the listing holds.
                        all.mapNotNullTo(HashSet()) { it.year }.size == 2 && (a + b).size <= 1 &&
                            ' ' in spelt(first, corrections) && !toldApart(mine, next) &&
                            (mine + next).all { it.claim.item.nameMarkers.isNotEmpty() } && alike(mine + next)
                    }
                    if (one) {
                        videos += Dated((mine + next).toMutableList(), a + b)
                        at += 2
                        continue
                    }
                }
                videos += Dated(mine.toMutableList(), emptySet())
                at++
            }
            val (cut, undated) = files.filter { it.year == null }.partition { cutName(it) }
            if (cut.isNotEmpty() && videos.isNotEmpty()) {
                videos.forEach { it.ids = ids(it.files) }
                for (filed in cut) {
                    val own = ids(listOf(filed)).singleOrNull()?.id ?: continue
                    val home = videos.singleOrNull { video -> video.ids.any { it.id == own } } ?: continue
                    if (!(takenApart(home.files) && takenApart(listOf(filed)))) home.files += filed
                }
            }
            if (undated.isNotEmpty() && videos.isNotEmpty()) {
                val own = ids(undated).mapTo(HashSet()) { it.id }
                if (videos.size > 1 || own.isNotEmpty()) videos.forEach { it.ids = ids(it.files) }
                val matched = videos.filter { video -> own.size == 1 && video.ids.any { it.id in own } }
                val home = matched.singleOrNull() ?: videos.singleOrNull()?.takeIf { video ->
                    (own.isEmpty() || own.size == 1 && video.ids.isEmpty()) &&
                        ' ' in spelt(first, corrections) && spelt(first, corrections) !in shows && alike(video.files + undated)
                }
                home?.takeUnless { takenApart(it.files) && takenApart(undated) }?.files?.addAll(undated)
            }
            for (video in videos) {
                val held = video.files.mapNotNull { it.year }
                val spread = video.files.map { it.year }.toSet()
                if (spread.size < 2) continue
                val counts = held.groupingBy { it }.eachCount()
                // The match's year, else the most files', else the older.
                val year = video.ids.firstNotNullOfOrNull { it.year }
                    ?: ids(video.files).firstNotNullOfOrNull { it.year }
                    ?: counts.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).firstOrNull()?.key
                    ?: continue
                // Never past the years of these files: a third year's key belongs to another video.
                val shown = year.coerceIn(counts.keys.minOrNull() ?: continue, counts.keys.maxOrNull() ?: continue)
                // The dated files' own spelling of the title, which their other copies are keyed by.
                val title = video.files.first { it.year != null }.title
                for (filed in video.files) {
                    val id = filed.claim.item.id
                    keys[id] = "$title|$shown${filed.suffix}"
                }
                // Copies keyed with a rewritten file (a cut name, another spelling) go with it.
                // Never through a cut name: what shares its yearless key has not joined for it.
                video.files.filterNot { cutName(it) }.forEach { filed -> filed.claim.key?.let { old -> keys[filed.claim.item.id]?.let { moved[old] = it } } }
                // Every file of a merged video says one year, whichever of them leads the card.
                video.files.forEach { years[it.claim.item.id] = shown }
            }
        }
        if (moved.isEmpty()) return
        for (claim in claims) {
            val to = moved[claim.key] ?: continue
            if (claim.item.sensitive || claim.item.id in keys) continue
            // A cut name does not follow others of its yearless key: it joins by its own match only.
            if (SeriesShelf.maybeCut(claim.item) && claim.key?.let { yearIn(it, it.indexOf('|')) } == null) continue
            if (SeriesShelf.episodeOf(claim.item, corrections).part != null) continue
            val _ = keys.getOrPut(claim.item.id) { to }
        }
    }

    private fun cutName(filed: Filed): Boolean = filed.year == null && SeriesShelf.maybeCut(filed.claim.item)

    /** Whether [cut]'s name begins a longer name of [files], in its own chat. */
    private fun begins(cut: Filed, files: List<Filed>): Boolean {
        val name = cut.claim.item.fileName
        return files.any {
            it.claim.item.chatId == cut.claim.item.chatId && it.claim.item.fileName.length > name.length &&
                it.claim.item.fileName.startsWith(name, ignoreCase = true)
        }
    }

    private fun yearIn(key: String, bar: Int): Int? =
        key.substring(bar + 1, key.indexOf('|', bar + 1).let { if (it < 0) key.length else it }).toIntOrNull()

    /** The title as it is spelt: a key may run its words together (spelling twins). */
    private fun spelt(filed: Filed, corrections: Map<String, VideoCorrection>): String =
        SeriesShelf.foldAccents(SeriesShelf.episodeOf(filed.claim.item, corrections).titleKey)

    /** Every length known, and the same to the rounding of two uploads. */
    private fun sameLength(files: List<Filed>): Boolean {
        val lengths = files.map { it.claim.item.durationSec }
        val shortest = lengths.minOrNull() ?: return false
        return shortest > 0 && lengths.all { it - shortest <= EQUAL_SEC }
    }

    /**
     * Files the viewer joined share their token's key: those files and no others, since a key built
     * from a name ("Lecture 1") may hold videos nobody picked.
     */
    private fun joinByHand(claims: List<Claim>, corrections: Map<String, VideoCorrection>, keys: HashMap<String, String>) {
        if (corrections.isEmpty()) return
        for (claim in claims) {
            corrections[claim.item.id]?.same?.let { keys[claim.item.id] = "$HAND$it" }
        }
    }

    private const val EPISODE = "episode:"
    private const val NO_YEAR = -1
    private const val HAND = "same:"
    private const val EQUAL_SEC = 2
    private const val ASKED = 3
}
