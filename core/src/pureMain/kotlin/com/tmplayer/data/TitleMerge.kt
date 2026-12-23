package com.tmplayer.data

/** A film's online match as the year rule needs it: which title, and the year the provider gives. */
data class TitleMatch(val id: String, val year: Int?)

/**
 * One card per title when copies of one film differ in the year of their file names ("2017" on
 * three uploads, "2018" on a fourth, or none), and the viewer's own "Same video as...".
 *
 * A wrong merge hides a video, so the rules lean to two cards:
 * - Years one apart merge when both are matched online to one title. With a match missing on either
 *   side, only when the listing holds no third year of that title and every file is named as a
 *   release (a quality marker), so "Holiday 2019" and "Holiday 2020" stay two videos.
 * - A file with no year joins the one dated video of its title: by the same match, or, unmatched,
 *   only for a title of two words or more that no show in the listing goes by.
 * - Years further apart, two different matches, and files Telegram marks 18+ are never merged.
 *
 * Only keys change here. Lengths, sizes and parts are still weighed by [SameVideo], nothing is
 * stored on the result, and only answers already in memory are read, so nothing on screen moves
 * when a match arrives: it counts from the next time the listing is read.
 */
internal object TitleMerge {

    /** A file and the "title|year" key it would group by (a suffix after the year is kept); null for none. */
    class Claim(val item: MediaItem, val key: String?)

    /** What [merge] changes: the new key by item id, and the year to show where a file names another. */
    class Merged(val keys: Map<String, String>, val years: Map<String, Int>) {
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
        match: (MediaItem) -> TitleMatch? = SameTitle::matchOf,
    ): Merged {
        val keys = HashMap<String, String>()
        val years = HashMap<String, Int>()
        mergeYears(claims, corrections, match, keys, years)
        joinByHand(claims, corrections, keys)
        return if (keys.isEmpty() && years.isEmpty()) NONE else Merged(keys, years)
    }

    private fun mergeYears(
        claims: List<Claim>,
        corrections: Map<String, VideoCorrection>,
        match: (MediaItem) -> TitleMatch?,
        keys: HashMap<String, String>,
        years: HashMap<String, Int>,
    ) {
        // By title first, so no file is ever compared with every other one.
        val byTitle = HashMap<String, MutableList<Filed>>()
        val shows = HashSet<String>()
        for (claim in claims) {
            val key = claim.key ?: continue
            if (key.startsWith(EPISODE)) {
                shows += key.substring(EPISODE.length).substringBefore('|')
                continue
            }
            if (key.startsWith("date:")) continue
            val first = key.indexOf('|')
            if (first < 0) continue
            val second = key.indexOf('|', first + 1).let { if (it < 0) key.length else it }
            val title = key.substring(0, first)
            val suffix = key.substring(second)
            val year = key.substring(first + 1, second).toIntOrNull()
            byTitle.getOrPut(title) { ArrayList(2) } += Filed(claim, title, year, suffix)
        }
        for ((title, all) in byTitle) {
            val files = if (all.size < 2) continue else all.filter { !it.claim.item.sensitive }
            val first = files.firstOrNull() ?: continue
            if (files.all { it.year == first.year }) continue
            val matches = HashMap<String, TitleMatch?>(files.size * 2)
            fun ids(of: List<Filed>): Set<TitleMatch> = of.mapNotNullTo(HashSet()) { filed ->
                matches.getOrPut(filed.claim.item.id) { match(filed.claim.item) }
            }
            val byYear = files.filter { it.year != null }.groupBy { it.year!! }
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
                    val one = if (a.isNotEmpty() && b.isNotEmpty()) {
                        (a + b).map { it.id }.toSet().size == 1
                    } else {
                        // "No other title of that name": these two years are all the listing holds.
                        all.mapNotNullTo(HashSet()) { it.year }.size == 2 && (a + b).size <= 1 &&
                            (mine + next).all { it.claim.item.nameMarkers.isNotEmpty() }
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
            val undated = files.filter { it.year == null }
            if (undated.isNotEmpty() && videos.isNotEmpty()) {
                val own = ids(undated).mapTo(HashSet()) { it.id }
                if (videos.size > 1 || own.isNotEmpty()) videos.forEach { it.ids = ids(it.files) }
                val matched = videos.filter { video -> own.size == 1 && video.ids.any { it.id in own } }
                val home = matched.singleOrNull() ?: videos.singleOrNull()?.takeIf { video ->
                    (own.isEmpty() || video.ids.isEmpty()) && ' ' in spelt(first, corrections) && spelt(first, corrections) !in shows
                }
                home?.files?.addAll(undated)
            }
            for (video in videos) {
                val held = video.files.filter { it.year != null }
                val spread = video.files.map { it.year }.toSet()
                if (spread.size < 2) continue
                val counts = held.groupingBy { it.year!! }.eachCount()
                // The match's year, else the most files', else the older.
                val year = video.ids.firstNotNullOfOrNull { it.year }
                    ?: ids(video.files).firstNotNullOfOrNull { it.year }
                    ?: counts.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).firstOrNull()?.key
                    ?: continue
                for (filed in video.files) {
                    val id = filed.claim.item.id
                    keys[id] = "$title|$year${filed.suffix}"
                    if (filed.year != year) years[id] = year
                }
                // Every file of a merged video says one year, whichever of them leads the card.
                video.files.forEach { years[it.claim.item.id] = year }
            }
        }
    }

    /** The title as it is spelt: a key may run its words together (spelling twins). */
    private fun spelt(filed: Filed, corrections: Map<String, VideoCorrection>): String =
        SeriesShelf.foldAccents(SeriesShelf.episodeOf(filed.claim.item, corrections).titleKey)

    /** Files the viewer joined share one key, and so do the copies that went with any of them. */
    private fun joinByHand(claims: List<Claim>, corrections: Map<String, VideoCorrection>, keys: HashMap<String, String>) {
        if (corrections.isEmpty()) return
        val to = HashMap<String, String>()
        var joined = false
        for (claim in claims) {
            val token = corrections[claim.item.id]?.same ?: continue
            joined = true
            val auto = keys[claim.item.id] ?: claim.key
            if (auto != null) {
                val _ = to.getOrPut(auto) { "$HAND$token" }
            }
        }
        if (!joined) return
        for (claim in claims) {
            val auto = keys[claim.item.id] ?: claim.key
            val own = corrections[claim.item.id]?.same?.let { "$HAND$it" }
            val key = own ?: auto?.let { to[it] } ?: continue
            keys[claim.item.id] = key
        }
    }

    private const val EPISODE = "episode:"
    private const val HAND = "same:"
}
