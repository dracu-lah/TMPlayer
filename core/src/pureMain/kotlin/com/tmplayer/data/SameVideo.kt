package com.tmplayer.data

import com.tmplayer.platform.sortedByKey
import kotlin.math.abs

/**
 * Which files of a listing are one video: the one place that decides it, for the chat's grid
 * ([SeriesShelf]), the copy picker, progress kept per video and search.
 *
 * A caption is weaker still. Two files with no name of their own (none, or "video.mp4") read as
 * whatever their captions say, and a chat often puts one caption under different videos, so they are
 * one video only at the same size, or at the same length to within [SAME_UPLOAD_SEC] with a
 * different picture height (one video in two qualities). A year or an episode code in the shared
 * caption does not lower that bar.
 *
 * A file name is a guess, so a name alone never makes two files one video. Something has to back
 * it up:
 * - **The same file.** One Telegram file forwarded into two posts ([MediaItem.fileId]), or the
 *   same name at the same size posted twice.
 * - **Matching lengths.** Within [SAME_LENGTH_SEC], and on the same side of [SHORT_SEC], so a
 *   clip is never a copy of a feature. The length the player learned on an earlier play counts as
 *   much as the one Telegram states (see [group]'s `durationOf`). A length nobody knows is no
 *   evidence either way: never taken for equal.
 * - **A year or an episode code** in the name, with no length to contradict it: "Night Train
 *   (2019) 720p" and "Night Train 2019 1080p" sent as documents (which state no length) are one
 *   film. A tiny file beside a large one, or a short one beside a feature sized one, is still not.
 *
 * What the viewer said by hand wins: a file set apart ([VideoCorrection.separate]) is a video of
 * its own whatever the evidence. Saved data (positions, Watched, corrections) stays keyed per
 * message; this is worked out again whenever a listing is read, so nothing stored depends on it.
 */
object SameVideo {

    /** Two copies whose lengths are further apart than this are two videos: three minutes. */
    const val SAME_LENGTH_SEC = 180

    /** Lengths this close are one video encoded twice: two seconds. */
    const val SAME_UPLOAD_SEC = 2

    /** Under ten minutes is a clip, a trailer or a sample, and never one video with a feature. */
    const val SHORT_SEC = 600

    /** With no length to go on, a file this size or larger is taken for a feature. */
    const val FEATURE_BYTES = 300L * 1024 * 1024

    /** With no lengths to go on, a file under this size beside one ten times larger is no copy of it. */
    const val TINY_BYTES = 100L * 1024 * 1024

    /** The length Telegram states, the one this app reads for a file when nothing better is known. */
    val statedLength: (MediaItem) -> Int = { it.durationSec }

    /**
     * [items] in groups of one video each, every file in exactly one group, the groups in the order
     * of their newest file and each group newest first. Episodes of a show and films alike: the
     * candidate key ([SeriesShelf.sameVideoKey]) says which files may be one video, and the evidence
     * above says which are.
     *
     * @param durationOf a file's length in seconds, 0 when unknown: the stated one by default; a
     *   caller with the player's learned lengths (`duration_<chat>_<message>`) passes those first.
     */
    fun group(
        items: List<MediaItem>,
        corrections: Map<String, VideoCorrection> = VideoCorrections.current,
        durationOf: (MediaItem) -> Int = statedLength,
    ): List<List<MediaItem>> = videos(items, corrections, durationOf).map { it.members.sortedWith(NEWEST_FIRST) }

    /**
     * [group] with each video as the one tile that stands for it ([Video.lead]): the recommended
     * copy with the others behind it, the pieces of a split one joined to play through.
     */
    fun cards(
        items: List<MediaItem>,
        corrections: Map<String, VideoCorrection> = VideoCorrections.current,
        durationOf: (MediaItem) -> Int = statedLength,
    ): List<MediaItem> = videos(items, corrections, durationOf).map { it.lead }

    private fun videos(
        items: List<MediaItem>,
        corrections: Map<String, VideoCorrection>,
        durationOf: (MediaItem) -> Int,
    ): List<Video> {
        val joined = SplitPieces.join(items)
        // A name Telegram cut before its year is the video its full-named sibling in the chat is.
        val cutSiblings = SeriesShelf.cutSiblingKeys(
            joined,
            eligible = { corrections[it.id]?.separate != true },
            keyOf = { SeriesShelf.candidateKey(it, corrections) },
        )
        val claims = joined.map { TitleMerge.Claim(it, cutSiblings[it.id] ?: SeriesShelf.candidateKey(it, corrections)) }
        val merged = TitleMerge.merge(claims, corrections)
        val keyed = claims.map { it.item to merged.key(it) }
        val byKey = keyed.mapNotNull { (item, key) -> key?.let { it to item } }.groupBy({ it.first }, { it.second })
        val videoOf = HashMap<String, Video>()
        for ((key, files) in byKey) {
            val dated = key.startsWith("episode:") || key.startsWith("date:") || !key.endsWith("|")
            videosOf(files.map { it to SeriesShelf.episodeOf(it, corrections) }, dated, durationOf, corrections).forEach { video ->
                video.members.forEach { videoOf[it.id] = video }
            }
        }
        val seen = HashSet<String>()
        return keyed.map { it.first }.mapNotNull { item ->
            val video = videoOf[item.id] ?: Video(listOf(item), item)
            if (seen.add(video.members.first().id)) video else null
        }
    }

    /** [a] and [b] as one video, by the rules above, for a caller holding two files. */
    fun same(
        a: MediaItem,
        b: MediaItem,
        corrections: Map<String, VideoCorrection> = VideoCorrections.current,
        durationOf: (MediaItem) -> Int = statedLength,
    ): Boolean {
        if (a.id == b.id) return true
        return group(listOf(a, b), corrections, durationOf).size == 1
    }

    // The chat breaks the last tie, so files of several chats (search) never depend on the order they came in.
    internal val NEWEST_FIRST = compareByDescending<MediaItem> { it.date }.thenBy { it.messageId }.thenBy { it.chatId }

    /**
     * What may be one video: a whole file, or the pieces of a split one ([members], in order, the
     * first leading), with their length added up (0 when any piece's is unknown) and their size.
     */
    internal class Candidate(val members: List<MediaItem>, val split: Boolean, durationOf: (MediaItem) -> Int) {
        val lead: MediaItem get() = members.first()
        val durationSec: Int = members.map(durationOf).let { lengths -> if (lengths.any { it <= 0 }) 0 else lengths.sum() }
        val sizeBytes: Long = members.sumOf { it.sizeBytes.coerceAtLeast(0) }

        /**
         * The lead's [partMark], read once however many others this is weighed against. A candidate
         * lives inside one [videosOf] call, on one thread.
         */
        val part: Int? by lazy(LazyThreadSafetyMode.NONE) {
            partReads++
            partMark(lead)
        }
    }

    /** How often a candidate has read its [Candidate.part] from a name: for tests. */
    internal var partReads = 0
        private set

    /** One video once the evidence is weighed: every file in it, and the tile that stands for it. */
    internal class Video(val members: List<MediaItem>, val lead: MediaItem)

    /**
     * [files], which share one candidate key, sorted into the videos they are. The pieces of a split
     * film come together first, one set per way of making them (a 720p CD1 and CD2, a 1080p CD1 and
     * CD2), and only when they are alike in size; then whole files and sets fold as copies of each
     * other where [sameVideo] finds the evidence. [dated] is whether a year or an episode code names
     * the video.
     */
    internal fun videosOf(
        files: List<Pair<MediaItem, ParsedName>>,
        dated: Boolean,
        durationOf: (MediaItem) -> Int = statedLength,
        corrections: Map<String, VideoCorrection> = VideoCorrections.current,
    ): List<Video> {
        // A file alone is the one video, whatever it is: most keys in a chat have one file.
        if (files.size == 1) return files.first().first.let { listOf(Video(listOf(it), it)) }
        val newestFirst = files.sortedWith(compareBy(NEWEST_FIRST) { it.first })
        val (pieces, wholes) = newestFirst.partition { it.second.part != null }
        val pieceIds = pieces.mapTo(HashSet()) { it.first.id }
        val sets = pieces.groupBy { it.first.nameMarkers }.values.flatMap { set ->
            // The newest file of each number, in order; pieces far apart in size are not one cut.
            val numbered = set.mapNotNull { candidate -> candidate.second.part?.let { it to candidate.first } }
            val ordered = numbered.groupBy({ it.first }, { it.second }).sortedByKey().values.map { it.first() }
            if (ordered.size > 1 && (alikeInSize(ordered) || timeCut(ordered))) {
                listOf(Candidate(ordered, split = true, durationOf))
            } else {
                ordered.map { Candidate(listOf(it), split = false, durationOf) }
            }
        }
        val candidates = (wholes.map { Candidate(listOf(it.first), split = false, durationOf) } + sets)
            .sortedWith(compareByDescending<Candidate> { c -> c.members.maxOf { it.date } }.thenBy { it.lead.messageId }.thenBy { it.lead.chatId })
        // Being one video is not transitive: a file with no part mark matches "Part 1" and "Part 2",
        // which do not match each other. A cluster takes a candidate only when it matches every
        // member already in it, so no cluster ever holds two files the rules keep apart, and the
        // candidates are met newest first by a total order (date, message, chat), so the outcome
        // depends on the files alone, never on the order a caller listed them in. Which part an
        // unmarked copy joins is decided by that order (the newest one it matches); joining every
        // file linked by a chain of matches instead would fold the two parts back into one card.
        // Files the viewer joined by hand are one unit, met and placed together whatever they weigh.
        val units = if (corrections.isEmpty()) {
            candidates.map { listOf(it) }
        } else {
            candidates.groupBy { c -> c.members.firstNotNullOfOrNull { corrections[it.id]?.same } ?: c.lead.id }.values.toList()
        }
        val joinedUnits = ArrayList<MutableList<List<Candidate>>>()
        for (unit in units) {
            // One piece on its own is not the film, so it is never a copy of the film either.
            val home = if (lonePiece(unit, pieceIds)) {
                null
            } else {
                joinedUnits.firstOrNull { cluster ->
                    cluster.none { lonePiece(it, pieceIds) } &&
                        cluster.all { held -> held.any { a -> unit.any { b -> sameVideo(a, b, dated) } } }
                }
            }
            if (home != null) home += unit else joinedUnits += mutableListOf(unit)
        }
        val clusters = joinedUnits.map { it.flatten() }
        return clusters.map { cluster ->
            // The recommended copy first, not the newest: the card's badge, its count and the copy Play opens are its (HX38).
            val leads = GlobalSearch.copyOrder(cluster.map { if (it.split) it.lead.copy(parts = it.members).keptReads(it.lead) else it.lead })
            val lead = if (leads.size > 1) leads.first().copy(versions = leads).keptReads(leads.first()) else leads.first()
            Video(cluster.flatMap { it.members }, lead)
        }
    }

    private fun lonePiece(unit: List<Candidate>, pieceIds: Set<String>): Boolean =
        unit.size == 1 && unit.any { !it.split && it.lead.id in pieceIds }

    /** Whether [item]'s own file name says what it is, rather than only its (possibly borrowed) caption. */
    private fun namedByFile(item: MediaItem): Boolean =
        item.fileName.isNotBlank() && !item.genericFileName

    /**
     * The part of a whole [item] says it is, from its name or the first line of its caption that
     * says anything: "Part 2", "Pt.2", "CD2", "Disc 2", "(2 of 3)". Null when neither says one; the
     * name wins when both do. Only told apart by it: a part number never joins two files.
     */
    internal fun partMark(item: MediaItem): Int? {
        partIn(item.nameForParsing)?.let { return it }
        val line = item.caption.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        return partIn(line)
    }

    private fun partIn(text: String): Int? {
        if (text.isBlank()) return null
        // Read at most a caption's worth: a pasted wall of text is no file name.
        val head = text.take(PART_SCAN)
        PART_WORD.find(head)?.let { match -> match.groupValues[1].toIntOrNull()?.takeIf { it in 1..MAX_PART }?.let { return it } }
        val of = PART_OF.find(head) ?: return null
        val number = of.groupValues[1].toIntOrNull() ?: return null
        val total = of.groupValues[2].toIntOrNull() ?: return null
        return number.takeIf { total in 2..MAX_PART && it in 1..total }
    }

    private const val MAX_PART = 20
    private const val PART_SCAN = 300
    // Case folded by the option, not an inline (?i): the web app runs these rules as JavaScript.
    // No "1/2": a date ("3/12") would read as a part.
    private val PART_WORD = Regex("""(?<![\p{L}\p{N}])(?:part|pt|cd|dis[ck])[\s._-]*0*(\d{1,2})(?!\p{N})""", RegexOption.IGNORE_CASE)

    // "N of M" only in brackets, "(2 of 3)" or "[2 of 3]", or as the whole line: loose in a sentence
    // it is a rating ("Rated 4 of 5") or a ranking ("Top 5 of 10"), never a part (HX96 review).
    // "Part 2 of 3" is read by PART_WORD.
    private val PART_OF = Regex("""(?:[(\[]\s*|^\s*)(\d{1,2})\s+of\s+(\d{1,2})(?:\s*[)\]]|\s*$)""", RegexOption.IGNORE_CASE)

    /** "Name.part001.mkv" files that are each a whole video: one upload cut by time, of any sizes. */
    private fun timeCut(pieces: List<MediaItem>): Boolean =
        pieces.all { it.splitPiece?.certain == false } && SplitPieces.wholeVideos(pieces)

    /** Pieces of one cut are about the same size: none more than twice another. Unknown sizes pass. */
    private fun alikeInSize(pieces: List<MediaItem>): Boolean {
        val sizes = pieces.map { it.sizeBytes }.filter { it > 0 }
        if (sizes.size < 2) return true
        return sizes.max() <= sizes.min() * 2
    }

    /** Whether two candidates are one video: see [SameVideo] for the rules. */
    private fun sameVideo(a: Candidate, b: Candidate, dated: Boolean): Boolean {
        // Channels send a film's 720p, 1080p and 4K together as one album, so an album is no
        // reason to keep files apart. What is: a file named only by the caption it borrowed from
        // the album's first post ([MediaMapper.shareAlbumCaptions]), since every such file reads
        // as the same title and episode whatever it holds.
        // Most files were posted on their own: no set of albums made for them on every comparison.
        if (a.members.any { it.albumId != 0L } && b.members.any { it.albumId != 0L }) {
            val albums = a.members.mapNotNullTo(HashSet()) { it.albumId.takeIf { id -> id != 0L } }
            if (b.members.any { it.albumId != 0L && it.albumId in albums } &&
                (a.members + b.members).any { !namedByFile(it) }
            ) {
                return false
            }
        }
        if (!a.split && !b.split && a.lead.fileId != 0 && a.lead.fileId == b.lead.fileId) return true
        // One name Telegram cut, two sizes: maybe two episodes that lost their numbers.
        if (!a.split && !b.split && SplitPieces.cutTwins(a.lead, b.lead)) return false
        // Two parts of one video are two files to watch, never copies (HX99): "S01E05 Part 1" and
        // "Part 2", "(1 of 2)" and "(2 of 2)", or one file name under the captions "Part 1" and
        // "Part 2". Their lengths agree and their names otherwise match, so without this the second
        // part was folded under the first as a copy and never shown. A set of pieces is weighed as one.
        if (!a.split && !b.split) {
            val partA = a.part
            val partB = b.part
            if (partA != null && partB != null && partA != partB) return false
        }
        val x = a.durationSec
        val y = b.durationSec
        if (a.members.none(::namedByFile) && b.members.none(::namedByFile)) return sameNameless(a, b)
        if (x > 0 && y > 0) {
            if ((x < SHORT_SEC) != (y < SHORT_SEC)) return false
            return abs(x - y) <= SAME_LENGTH_SEC
        }
        // The same name at the same size is the same file posted twice.
        if (!a.split && !b.split && a.sizeBytes > 0 && a.sizeBytes == b.sizeBytes &&
            a.lead.nameForParsing.equals(b.lead.nameForParsing, ignoreCase = true)
        ) {
            return true
        }
        if (!dated) return false
        val known = if (x > 0) x else y
        val other = if (x > 0) b else a
        if (known in 1 until SHORT_SEC && other.sizeBytes >= FEATURE_BYTES) return false
        val small = minOf(a.sizeBytes, b.sizeBytes)
        val large = maxOf(a.sizeBytes, b.sizeBytes)
        return !(small in 1 until TINY_BYTES && large >= small * 10)
    }

    /** [sameVideo] where only captions name the two: what the files themselves say has to agree. */
    private fun sameNameless(a: Candidate, b: Candidate): Boolean {
        if (a.sizeBytes > 0 && a.sizeBytes == b.sizeBytes) return true
        if (a.durationSec <= 0 || b.durationSec <= 0 || abs(a.durationSec - b.durationSec) > SAME_UPLOAD_SEC) return false
        return a.lead.height > 0 && b.lead.height > 0 && a.lead.height != b.lead.height
    }
}
