package com.tmplayer.data

import com.tmplayer.platform.concurrentMap
import kotlin.concurrent.Volatile

import kotlin.math.abs

/**
 * What says two videos are one, for [VideoCopies]: a key shared by every copy of a video, or null
 * for a video that is only ever a copy of itself. A seam, so the grouping the browse pages use
 * (titles, years, lengths, and the viewer's own "Not the same video") decides here as well.
 */
fun interface VideoGrouping {
    fun keyOf(item: MediaItem): String?
}

/**
 * One video posted more than once, in one chat or several: which copy to play, and whose place
 * counts.
 *
 * A film in 720p, 1080p and 4K is one film to the viewer. What is stored stays per message (a
 * place, a tick, a bookmark belong to the file they were written for), and "the same video" is
 * worked out when it is read: opening the 1080p after watching half the 720p carries on at the
 * same moment, Continue watching holds one card, and finishing or starting over in one copy
 * clears the others' places. Nothing is rewritten under another key, so a wrong grouping costs a
 * wrong suggestion, never somebody's place.
 */
object VideoCopies {

    /**
     * How copies are recognised. [SeriesShelf.sameVideoKey] (the title read off the name and the
     * year, or the show and episode) until the browse pages' grouping is plugged in here.
     */
    @Volatile
    var grouping: VideoGrouping = VideoGrouping { SeriesShelf.sameVideoKey(it) }

    fun keyOf(item: MediaItem): String? = grouping.keyOf(item)

    /**
     * [copies] with the very same file posted more than once (forwarded, or uploaded again: the
     * same Telegram file, or the same name and size) as one entry, the first of them leading, in
     * the order given. A list of copies to choose from offers a file once, however often it was
     * posted; the rest are the entry's second half, for "posted twice" or "in 2 chats".
     *
     * Copies in a chat the gate hides ([allowed], see [visible]) are never offered.
     */
    fun distinctFiles(
        copies: List<MediaItem>,
        allowed: Set<Long>? = ChatGate.browsing.value,
    ): List<Pair<MediaItem, List<MediaItem>>> {
        // One pass with a lookup per way two posts can be one file ([sameFile]), not every copy against every group.
        val groups = mutableListOf<MutableList<MediaItem>>()
        val byId = HashMap<String, MutableList<Int>>()
        val byFile = HashMap<Int, MutableList<Int>>()
        val byName = HashMap<String, MutableList<Int>>()
        val shown = visible(copies, allowed)
        // The videos put together from parts, by chat and name, and every part's message.
        val sets = shown.mapNotNullTo(HashSet()) { copy -> copy.splitPiece?.takeIf { copy.isJoined }?.let { copy.chatId to it.key } }
        // Every reading of a set met so far, with its group: one name may hold several uploads.
        val bySet = HashMap<Pair<Long, String>, MutableList<Pair<MediaItem, Int>>>()
        for (copy in shown) {
            val nameKey = if (copy.fileName.isNotBlank() && copy.sizeBytes > 0) "${copy.sizeBytes}:${copy.fileName}" else null
            // A part is its video: on its own, or in a shorter reading of the same set.
            val setKey = copy.splitPiece?.let { copy.chatId to it.key }?.takeIf { it in sets }
            val parts = (copy.pieces + copy.parts).map { it.id }
            val found = (
                listOfNotNull(
                    byId[copy.id],
                    if (copy.fileId > 0) byFile[copy.fileId] else null,
                    nameKey?.let { byName[it] },
                ).flatten() + parts.flatMap { byId[it].orEmpty() } +
                listOfNotNull(setKey?.let { key -> bySet[key]?.firstOrNull { SplitPieces.sameUpload(copy, it.first) }?.second })
                ).minOrNull()
            val index = if (found != null) {
                groups[found] += copy
                found
            } else {
                groups += mutableListOf(copy)
                groups.size - 1
            }
            byId.getOrPut(copy.id) { mutableListOf() } += index
            parts.forEach { byId.getOrPut(it) { mutableListOf() } += index }
            if (copy.fileId > 0) byFile.getOrPut(copy.fileId) { mutableListOf() } += index
            nameKey?.let { byName.getOrPut(it) { mutableListOf() } += index }
            setKey?.let { bySet.getOrPut(it) { mutableListOf() } += copy to index }
        }
        // The video with the most parts leads its group; with no parts, the first.
        return groups.map { same -> (same.maxByOrNull { it.pieces.size } ?: same.first()) to same.toList() }
    }

    /**
     * How many versions a card or a page says a video has: the rows its list of versions draws
     * ([VersionChoices.of]), so the two can never differ. The same file posted twice counts once, so
     * do the parts of one cut video, and posts whose every fact matches. 1 for a video with no
     * folded copies. [allowed] as for [distinctFiles]; the web player, which has no kids lock,
     * passes null and so never starts the gate's flows.
     */
    fun versionCount(item: MediaItem, allowed: Set<Long>? = ChatGate.browsing.value): Int =
        if (item.versions.size < 2) 1 else versionsIn(item.versions, allowed).coerceAtLeast(1)

    /** [versionCount] for [copies] on their own: 0 for none the gate shows. */
    fun versionsIn(copies: List<MediaItem>, allowed: Set<Long>? = ChatGate.browsing.value): Int =
        VersionChoices.countRows(copies, allowed)

    /** [distinctFiles], one item per file: the one [playing] where it is among a file's posts. */
    fun oneOfEachFile(
        copies: List<MediaItem>,
        playing: String,
        allowed: Set<Long>? = ChatGate.browsing.value,
    ): List<MediaItem> {
        val shown = distinctFiles(copies, allowed).map { (lead, same) -> same.firstOrNull { it.id == playing } ?: lead }
        // The video playing stays listed, ticked, whatever chat it came from.
        return if (shown.any { it.id == playing }) shown else copies.filter { it.id == playing } + shown
    }

    /**
     * [copies] without those in chats the gate hides: [allowed] is [ChatGate.browsing], null when
     * neither the kids lock nor a choice of chats narrows anything. A copy of the same video in a
     * chat the viewer never added is not offered, so Play opens one of their own chats.
     */
    fun visible(copies: List<MediaItem>, allowed: Set<Long>? = ChatGate.browsing.value): List<MediaItem> =
        if (allowed == null) copies else copies.filter { it.chatId in allowed }

    /** One file posted twice: the same Telegram file, or the same file name and size. */
    fun sameFile(a: MediaItem, b: MediaItem): Boolean = when {
        a.id == b.id -> true
        a.fileId > 0 && a.fileId == b.fileId -> true
        else -> a.fileName.isNotBlank() && a.fileName == b.fileName && a.sizeBytes > 0 && a.sizeBytes == b.sizeBytes
    }

    /**
     * [item] read as the video it is a piece of, for keying: a player and a Continue watching record
     * keep the name of a cut video's first piece, which on its own is a copy of nothing.
     */
    fun whole(item: MediaItem): MediaItem =
        if (item.pieces.isEmpty() && item.splitPiece?.certain == true) SplitPieces.joined(listOf(item)) else item

    /**
     * The other copies of [here] among a raw page of its chat's listing: cut videos are joined
     * first, as their pieces alone are copies of nothing. A set that could not start is left out.
     */
    fun versionsAmong(here: MediaItem, found: List<MediaItem>): List<MediaItem> {
        val key = keyOf(whole(here)) ?: return emptyList()
        val pool = SplitPieces.join(found)
        // The set being played, as the listing holds it: a lone piece says less about its upload.
        val playing = pool.firstOrNull { item -> item.pieces.any { it.id == here.id } } ?: whole(here)
        val self = whole(here)
        val claims = (pool + self).map { TitleMerge.Claim(it, keyOf(whole(it))) }
        val merged = TitleMerge.merge(claims)
        val wanted = merged.keys[self.id] ?: key
        return pool.filter { item ->
            item.id != here.id && item.pieces.none { it.id == here.id } && !SplitPieces.cutTwins(here, item) &&
                // The other files of the cut name a proven RAR set came from.
                !(here.splitPiece?.rarVolume == true && MediaText.looksCut(item.fileName) && item.fileName.equals(here.splitPiece?.base, ignoreCase = true)) &&
                !SplitPieces.sameUpload(playing, item) &&
                (item.pieces.isEmpty() || SplitPieces.report(item.pieces).playable > 0) &&
                (merged.keys[item.id] ?: keyOf(whole(item))) == wanted &&
                // Joined by an online match: another cut or a song under it is no copy.
                (wanted !in merged.joined || keyOf(whole(item)) == keyOf(self) || SameTitle.sameLength(self, item))
        }
    }

    /**
     * [versionsAmong] the pages [fetch] answers for a search of the chat: read on while a set of this
     * video is still short of pieces, [SEARCH_PAGES] at most.
     */
    suspend fun searchVersions(here: MediaItem, fetch: suspend (MediaCursors) -> MediaPage?): List<MediaItem> {
        val key = keyOf(whole(here)) ?: return emptyList()
        val found = ArrayList<MediaItem>()
        var cursors = MediaCursors()
        for (read in 0 until SEARCH_PAGES) {
            val page = fetch(cursors) ?: break
            found += page.items
            if (page.endReached || page.cursors.allDone || page.cursors == cursors) break
            if (SplitPieces.openSets(found).none { keyOf(whole(it)) == key }) break
            cursors = page.cursors
        }
        return versionsAmong(here, found)
    }

    private const val SEARCH_PAGES = 3

    /**
     * Which video a stored record names. A record that kept its file name ([ResumeRecord.fileName])
     * is read like the live video. One written before records kept it has only its title, so it
     * counts only when that title names a year or an episode: a quality marker alone ("Lecture
     * 1080p") is too little to call two old records one video.
     */
    fun keyOf(record: ResumeRecord): String? = when {
        // "Not the same video" on it: a copy of nothing, however its title reads.
        VideoCorrections.current["${record.chatId}:${record.messageId}"]?.separate == true -> null
        record.fileName != null -> keyOf(whole(record.toMediaItem()))
        else -> keyOfTitle(record.title)
    }

    /** The cautious key of a bare title, as [keyOf] reads an old record. */
    fun keyOfTitle(title: String): String? {
        if (title.isBlank()) return null
        val item = MediaItem(
            chatId = 0, messageId = 0, fileId = 0, title = title, sizeBytes = 0, durationSec = 0,
            mimeType = "", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = title,
        )
        val name = SeriesShelf.episodeOf(item)
        if (name.year == null && name.episode == null) return null
        // A caption's bare "S02E04" reads as a show called "S02E04": no show at all.
        val show = SeriesShelf.keyOf(name.title)
        if (show.isEmpty() || show == SeriesShelf.keyOf(name.episodeCode.orEmpty())) return null
        return SeriesShelf.sameVideoKey(item)
    }

    /**
     * Whether [record] was written for a copy of [item]: the same message, the same file (a
     * forward keeps its name and size), or the same video by [keyOf].
     *
     * Never by TDLib file id: the record keeps the id of the run that wrote it, and a later run
     * gives that number to another file ([FileIdScope]). Matched by it, another video's newer
     * place opened this one at the wrong moment, the next heartbeat saved over its own place, and
     * finishing this one cleared the other's (2026-12-12).
     */
    fun sameVideo(item: MediaItem, record: ResumeRecord): Boolean {
        if (record.chatId == item.chatId && record.messageId == item.messageId) return true
        // A copy the card already holds, whatever its name says (years apart, joined by hand).
        if (item.versions.any { it.chatId == record.chatId && it.messageId == record.messageId }) return true
        val corrections = VideoCorrections.current
        val joined = corrections[item.id]?.same
        if (joined != null && corrections["${record.chatId}:${record.messageId}"]?.same == joined) return true
        val name = record.fileName
        // A length on both sides must agree too: two phones' "video.mp4" can share a size.
        val sameLength = item.durationSec <= 0 || record.durationSec <= 0 || item.durationSec == record.durationSec
        if (!name.isNullOrBlank() && name == item.fileName && item.sizeBytes > 0 && record.sizeBytes == item.sizeBytes && sameLength) return true
        val key = keyOf(whole(item))
        if (key != null && key == keyOf(record)) return true
        // An old record against a live video: both read the cautious way.
        return record.fileName == null && keyOfTitle(item.title)?.let { it == keyOfTitle(record.title) } == true
    }

    /**
     * The record [item] resumes from: its own, or the newest among the copies of the same video,
     * whichever was written last, with its place carried over to [item]'s length ([carryOver]).
     * Null when none was started, or the newest was started in a different cut.
     */
    fun resumeOf(item: MediaItem, records: List<ResumeRecord>): ResumeRecord? {
        val newestFirst = records
            .filter { sameVideo(item, it) }
            .sortedWith(compareByDescending<ResumeRecord> { it.updatedAt }.thenByDescending { it.chatId == item.chatId && it.messageId == item.messageId })
        val newest = newestFirst.firstOrNull() ?: return null
        if (newest.chatId == item.chatId && newest.messageId == item.messageId) return newest
        carryFor(item, newest.positionMs, newest.durationMs, item.durationSec * 1000L)?.let { return newest.copy(positionMs = it) }
        // The newest place was in a version of another length (a different cut): this one starts
        // from its own progress when it has some, else from nothing.
        return newestFirst.firstOrNull { it.chatId == item.chatId && it.messageId == item.messageId }
    }

    /**
     * [carryOver], except for an episode of a show: its versions are the same cut at another quality,
     * so a place carries only where the lengths match closely ([EpisodeVersions.carriedMs]: 1.5% or
     * 20 seconds, whichever is larger), unscaled, and a longer or shorter version starts from its
     * own progress. A film keeps [carryOver]'s allowance for a copy at another frame rate.
     */
    fun carryFor(item: MediaItem, positionMs: Long, fromMs: Long, toMs: Long): Long? =
        if (SeriesShelf.episodeOf(item).episode != null) EpisodeVersions.carriedMs(positionMs, fromMs, toMs) else carryOver(positionMs, fromMs, toMs)

    /**
     * A place in one copy, in another: the same moment where the lengths agree within
     * [SAME_LENGTH]; scaled by the lengths where they differ by up to [SCALED_LENGTH] (a 25 fps
     * copy of a 23.976 fps film runs 4% short); null past that, since a copy that much longer or
     * shorter is a different cut and the same timestamp is a different scene. Taken as it is where
     * either length is unknown.
     */
    fun carryOver(positionMs: Long, fromMs: Long, toMs: Long): Long? {
        if (fromMs <= 0 || toMs <= 0) return positionMs
        val ratio = toMs.toDouble() / fromMs
        val gap = abs(1 - ratio)
        return when {
            gap <= SAME_LENGTH -> positionMs
            gap <= SCALED_LENGTH -> (positionMs * ratio).toLong()
            else -> null
        }
    }

    /** Lengths this close are the same cut, the difference being the container or the credits. */
    const val SAME_LENGTH = 0.03

    /** Lengths this close are the same cut at another frame rate. */
    const val SCALED_LENGTH = 0.05

    /**
     * The languages a copy's name (else its caption or title) announces, as track codes ("ta", "hi"):
     * the audio its uploader named. Empty when none is named, which is most of them.
     */
    fun languagesOf(item: MediaItem): Set<String> =
        languagesIn(item.fileName)
            .ifEmpty { languagesIn(item.caption) }
            .ifEmpty { languagesIn(item.title) }

    /** [languagesOf] for a bare name. */
    fun languagesIn(name: String): Set<String> =
        if (name.isBlank()) emptySet() else name.lowercase().split(NOT_WORD).mapNotNullTo(LinkedHashSet()) { LANGUAGES[it] }

    /**
     * The picture a copy is, as a badge names it ("4K", "1080p"), read as the copies list reads it
     * ([heightOf]: the name's marker first, then the size Telegram states), so a video's facts line
     * and the copy named under Play never give one file two qualities (a "720p" badge over
     * "1080p  ·  HEVC" on a TV, 2026-10-23). Null when neither says.
     */
    fun qualityLabel(item: MediaItem): String? = heightOf(item)?.let { if (it >= 2160) "4K" else "${it}p" }

    /**
     * The picture's height a copy was made at, 2160 for 4K: from the name where it says ("1080p",
     * "4K"), else from the size Telegram states, else from the caption. Null when none says.
     */
    fun heightOf(item: MediaItem): Int? {
        val name = item.fileName.ifBlank { item.title }
        val marked = markedHeightIn(name) ?: item.caption.takeIf { it.isNotBlank() }?.let(::markedHeightIn)
        // The size Telegram states decides the picture ([QualityRead], HX38): a name that says
        // 720p over a file 1920 wide is a 1080p. The name's own height stands where it agrees
        // with the size (1440 stays 1440), and the size's where it does not.
        val stated = QualityRead.pictureOf(item)
        if (stated != null) {
            if (marked != null && QualityRead.labelOfHeight(marked) == stated) return marked
            return when (stated) {
                "4K" -> 2160
                "1080p" -> 1080
                "720p" -> 720
                else -> snap(minOf(item.width, item.height).takeIf { it > 0 } ?: SD_USUAL).coerceAtMost(SD_TOP)
            }
        }
        if (marked != null) return marked
        // "HDRip - 1080.mkv": the height with its "p" left off, which the release reader allows
        // where the rest of the name is release words.
        return tagHeightIn(name) ?: item.caption.takeIf { it.isNotBlank() }?.let(::tagHeightIn)
    }

    private fun markedHeightIn(text: String): Int? =
        EpisodeCopies.markers(text).firstNotNullOfOrNull { it.toIntOrNull()?.takeIf { h -> h in 120..8640 } }

    private fun tagHeightIn(text: String): Int? = when (MediaText.qualityTags(text).firstOrNull()) {
        "4K" -> 2160
        "1080p" -> 1080
        "720p" -> 720
        else -> null
    }

    /**
     * Which of [copies] to play without asking, in this order:
     * 1. the one the viewer chose for this video before ([chosen], an [MediaItem.id]);
     * 2. one already on this device, a download before a cached copy, so nothing is fetched;
     * 3. the one the viewer started ([started]), so a resume lands in the same file;
     * 4. among the rest, those in the viewer's audio [language], where any copy names one;
     * 5. the one nearest the quality the viewer usually plays ([habit]), lower before higher on a
     *    tie, so someone who watches 1080p is not handed a 4K file;
     * 6. the newest.
     *
     * Steps 2 to 6 leave out the copies [tooSlow] says this device would decode too slowly to
     * watch ([DecodeJudge]: AV1 on a TV stick with no AV1 silicon), as long as one copy is left:
     * a smooth copy is the one played without asking. The viewer's own pick (1) is kept whatever
     * it is.
     */
    fun pick(
        copies: List<MediaItem>,
        chosen: String? = null,
        started: (MediaItem) -> Boolean = { false },
        habit: QualityHabit = QualityHabit(),
        language: String? = null,
        tooSlow: (MediaItem) -> Boolean = { false },
    ): MediaItem? {
        if (copies.size <= 1) return copies.firstOrNull()
        chosen?.let { id -> copies.firstOrNull { it.id == id } }?.let { return it }
        val smooth = copies.filterNot(tooSlow).ifEmpty { copies }
        return pickAmong(smooth, started, habit, language)
    }

    /**
     * The copy [pick] would have played if no copy were too slow here, when that is not the one it
     * plays: what the player names when it says it played a smoother copy instead. Null otherwise.
     */
    fun passedOver(
        copies: List<MediaItem>,
        chosen: String? = null,
        started: (MediaItem) -> Boolean = { false },
        habit: QualityHabit = QualityHabit(),
        language: String? = null,
        tooSlow: (MediaItem) -> Boolean = { false },
    ): MediaItem? {
        if (copies.size <= 1) return null
        if (chosen != null && copies.any { it.id == chosen }) return null
        val plain = pickAmong(copies, started, habit, language) ?: return null
        val picked = pick(copies, chosen, started, habit, language, tooSlow) ?: return null
        return plain.takeIf { it.id != picked.id && tooSlow(it) }
    }

    /**
     * The test the app sets for [pick]: whether this device would decode a copy too slowly to
     * watch, as far as its name and size say ([DecodeJudge.pictureOfName]). False until set.
     */
    @Volatile
    var tooSlowHere: (MediaItem) -> Boolean = { false }

    /**
     * Whether this device plays a copy smoothly as far as its name says: true, false (it may
     * stutter), or null when not known, for the copies lists' "Smooth on this TV" line. Null for
     * every copy until the app sets it.
     */
    @Volatile
    var playsSmoothlyHere: (MediaItem) -> Boolean? = { null }

    /** The device word those lines use: `tv`, `phone` or `computer`. */
    @Volatile
    var deviceWord: String = "phone"

    /**
     * The tallest picture that suits this device, for the one choice nothing else settles (no
     * pick, no download, nothing started, no habit): the highest copy at or under [cap] (1080 on a
     * phone, 2160 elsewhere), else the lowest above it; the newest of equals. Copies that [tooSlow]
     * says this device decodes too slowly are left out while any other remains. Null when no copy
     * says its height, so a caller keeps its own default (the newest).
     */
    fun bestForDevice(
        copies: List<MediaItem>,
        tooSlow: (MediaItem) -> Boolean = tooSlowHere,
        cap: Int = heightCap(deviceWord),
    ): MediaItem? {
        if (copies.size <= 1) return copies.firstOrNull()
        return bestOf(copies.filterNot(tooSlow).ifEmpty { copies }, cap)
    }

    /** The tallest picture a device of this kind is offered first: a phone's screen shows 1080p in full. */
    fun heightCap(device: String): Int = if (device == "phone") PHONE_CAP else Int.MAX_VALUE

    private const val PHONE_CAP = 1080

    private const val SD_TOP = 576
    private const val SD_USUAL = 480

    private fun bestOf(copies: List<MediaItem>, cap: Int): MediaItem? {
        val known = copies.mapNotNull { copy -> heightOf(copy)?.let { copy to it } }
        if (known.isEmpty()) return null
        val within = known.filter { it.second <= cap }
        val newest = compareBy<Pair<MediaItem, Int>> { it.first.date }.thenBy { it.first.messageId }
        return if (within.isNotEmpty()) {
            within.maxWithOrNull(compareBy<Pair<MediaItem, Int>> { it.second }.thenBy { it.first.sizeBytes }.then(newest))?.first
        } else {
            known.minWithOrNull(compareBy<Pair<MediaItem, Int>> { it.second }.thenByDescending { it.first.date })?.first
        }
    }

    private fun pickAmong(
        copies: List<MediaItem>,
        started: (MediaItem) -> Boolean,
        habit: QualityHabit,
        language: String?,
    ): MediaItem? {
        if (copies.size <= 1) return copies.firstOrNull()
        copies.firstOrNull { it.locality == MediaItem.Locality.Downloaded }?.let { return it }
        copies.firstOrNull { it.onDevice }?.let { return it }
        copies.firstOrNull(started)?.let { return it }
        val pool = language?.let { code -> copies.filter { code in languagesOf(it) }.ifEmpty { null } } ?: copies
        val newest = pool.maxWith(compareBy<MediaItem> { it.date }.thenBy { it.messageId })
        // With nothing to go on, the best picture this device suits, not simply the newest post.
        val usual = habit.usual ?: return bestOf(pool, heightCap(deviceWord)) ?: newest
        return pool
            .mapNotNull { copy -> heightOf(copy)?.let { copy to it } }
            .minWithOrNull(
                compareBy<Pair<MediaItem, Int>> { abs(it.second - usual) }
                    .thenBy { it.second }
                    .thenByDescending { it.first.date },
            )?.first ?: newest
    }

    /** Whether [copies] come from more than one chat, which is when each names its chat. */
    fun spansChats(copies: List<MediaItem>): Boolean = copies.distinctBy { it.chatId }.size > 1

    /** Telegram's stated sizes are rarely the round figure: 1920x800 is a 1080p release cropped wide. */
    private fun snap(shortSide: Int): Int = STEPS.firstOrNull { shortSide <= it * 1.05 } ?: shortSide

    private val STEPS = listOf(240, 360, 480, 576, 720, 1080, 1440, 2160, 4320)

    private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")

    /** The audio languages release names spell out, as [MediaName] strips them from titles. */
    private val LANGUAGES = mapOf(
        "tamil" to "ta", "tam" to "ta", "telugu" to "te", "tel" to "te", "hindi" to "hi", "hin" to "hi",
        "malayalam" to "ml", "mal" to "ml", "kannada" to "kn", "kan" to "kn", "marathi" to "mr",
        "bengali" to "bn", "punjabi" to "pa", "english" to "en", "eng" to "en", "korean" to "ko",
        "japanese" to "ja", "chinese" to "zh", "spanish" to "es", "french" to "fr", "russian" to "ru",
        "german" to "de", "italian" to "it", "turkish" to "tr", "arabic" to "ar",
    )
}

/**
 * The qualities the viewer has played, counted, for [VideoCopies.pick]: "1080 twelve times, 720
 * three times". Kept small and plain, a line of `height:count` pairs, since one setting is all it is.
 */
data class QualityHabit(val counts: Map<Int, Int> = emptyMap()) {

    /** The quality played most, the higher on a tie, or null before anything was played. */
    val usual: Int?
        get() = counts.entries.maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })?.key

    /**
     * One more play at [height]. Counts are halved once one passes [CAP], so a habit that changes
     * (a new television) wins within a few weeks rather than never.
     */
    fun noted(height: Int?): QualityHabit {
        if (height == null || height <= 0) return this
        val next = counts + (height to (counts[height] ?: 0) + 1)
        val trimmed = if (next.values.any { it > CAP }) next.mapValues { it.value / 2 }.filterValues { it > 0 } else next
        return QualityHabit(trimmed)
    }

    fun encode(): String = counts.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }

    companion object {
        const val CAP = 40

        fun decode(text: String?): QualityHabit = QualityHabit(
            text.orEmpty().split(',').mapNotNull { pair ->
                val (height, count) = pair.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                val h = height.trim().toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                val c = count.trim().toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                h to c
            }.toMap(),
        )
    }
}

/** The short name a copy goes by on a button: "1080p", "4K", else its size. */
fun MediaItem.copyQuality(): String = VideoCopies.qualityLabel(this) ?: MediaText.formatSize(sizeBytes)

/**
 * What to call [here] and [heavy] in "Playing the {here} copy: the {heavy} copy is too heavy": their
 * qualities where those differ, else the quality with the codec ("1080p HEVC"), else the two sizes.
 * Null when nothing the app knows tells them apart, and then there is no comparison to make: the
 * player said "the 1080p copy: the 1080p copy" (2026-12-25). [hereCodec] and [heavyCodec] are the
 * decoders' own words where both have been read; the names' words stand in where either is missing.
 */
fun copyNamesApart(here: MediaItem, heavy: MediaItem, hereCodec: String? = null, heavyCodec: String? = null): Pair<String, String>? {
    val a = here.copyQuality()
    val b = heavy.copyQuality()
    if (a != b) return a to b
    val decoded = hereCodec != null && heavyCodec != null
    val x = if (decoded) hereCodec else MediaFacts.of(here).videoCodec
    val y = if (decoded) heavyCodec else MediaFacts.of(heavy).videoCodec
    if (x != null && y != null && x != y) return "$a $x" to "$b $y"
    val m = MediaText.formatSize(here.sizeBytes)
    val n = MediaText.formatSize(heavy.sizeBytes)
    return if (here.sizeBytes > 0 && heavy.sizeBytes > 0 && m != n) m to n else null
}

/**
 * Distinct version choices built from a video's [MediaItem.versions] (T3.41):
 * - [tiles]: one quality tile per distinct known resolution (highest first), carrying the best
 *   copy at that quality and its [QualityTile.sizeBytes];
 * - [languages]: distinct ISO 639-1 audio-language codes read from each copy's file name, else its
 *   caption or title;
 * - [rows]: deduplicated version rows ordered best quality first, reading codec, source, audio and
 *   subtitle hints from the file name first and falling back to the caption, with [VersionRow.postedDay]
 *   populated only when [datesDiffer].
 */
data class VersionChoices(
    val tiles: List<QualityTile>,
    val languages: List<String>,
    val rows: List<VersionRow>,
    val datesDiffer: Boolean,
) {
    data class QualityTile(
        val height: Int,
        val label: String,
        val best: MediaItem,
        val sizeBytes: Long,
        val count: Int,
    )

    data class VersionRow(
        val lead: MediaItem,
        val same: List<MediaItem>,
        val height: Int?,
        val quality: String?,
        val videoCodec: String?,
        val dynamicRange: String?,
        val source: String?,
        val languages: List<String>,
        val audio: String?,
        val hasSubtitles: Boolean,
        val sizeBytes: Long,
        val postedDay: Int?,
    )

    /** Picks the best copy at [height], preferring [language] (else [current]'s language) when present. */
    fun pickQuality(height: Int, current: MediaItem? = null, language: String? = null): MediaItem? {
        val matching = rows.filter { it.height == height }
        if (matching.isEmpty()) return null
        val wantLang = language ?: current?.let { cur -> VideoCopies.languagesOf(cur).firstOrNull() }
        if (wantLang != null) {
            matching.firstOrNull { wantLang in it.languages }?.let { return it.lead }
        }
        return matching.firstOrNull()?.lead
    }

    /** Picks the best copy carrying [language], preferring [current]'s quality height when present. */
    fun pickLanguage(language: String, current: MediaItem? = null): MediaItem? {
        val matching = rows.filter { language in it.languages }
        if (matching.isEmpty()) return null
        val wantHeight = current?.let(VideoCopies::heightOf)
        if (wantHeight != null) {
            matching.firstOrNull { it.height == wantHeight }?.let { return it.lead }
        }
        return matching.firstOrNull()?.lead
    }

    companion object {
        fun of(
            copies: List<MediaItem>,
            currentId: String? = null,
            allowed: Set<Long>? = ChatGate.browsing.value,
        ): VersionChoices {
            if (copies.isEmpty()) {
                return VersionChoices(emptyList(), emptyList(), emptyList(), datesDiffer = false)
            }
            val files = VideoCopies.distinctFiles(copies, allowed)
            if (files.isEmpty()) {
                return VersionChoices(emptyList(), emptyList(), emptyList(), datesDiffer = false)
            }
            val sorted = files
                .map { (lead, same) ->
                    // The one playing stands for its file, unless it is only a part of it.
                    val chosen = if (currentId != null) same.firstOrNull { it.id == currentId && it.pieces.size >= lead.pieces.size } ?: lead else lead
                    Triple(chosen, same, lead)
                }
                .sortedWith { a, b -> EpisodeVersions.byQuality.compare(a.first, b.first) }

            val datesDiffer = differingDays(sorted.map { it.first })

            val merged = LinkedHashMap<RowKey, VersionRow>()
            for ((copy, same, first) in sorted) {
                val parsed = factsOf(copy)
                val day = if (datesDiffer && copy.date > 0) copy.date / 86_400 else null
                // Keyed by the file's first post: which copy is playing never changes the count.
                val key = rowKey(postKey(first, datesDiffer), parsed)
                val existing = merged[key]
                if (existing == null) {
                    merged[key] = VersionRow(
                        lead = copy,
                        same = same,
                        height = parsed.height,
                        quality = parsed.quality,
                        videoCodec = parsed.videoCodec,
                        dynamicRange = parsed.dynamicRange,
                        source = parsed.source,
                        languages = parsed.languages,
                        audio = parsed.audio,
                        hasSubtitles = parsed.hasSubtitles,
                        sizeBytes = copy.sizeBytes.coerceAtLeast(0L),
                        postedDay = day,
                    )
                } else {
                    val combined = (existing.same + same).distinctBy { it.id }
                    val nextLead = if (currentId != null && combined.any { it.id == currentId }) {
                        combined.firstOrNull { it.id == currentId && it.pieces.size >= existing.lead.pieces.size } ?: existing.lead
                    } else {
                        existing.lead
                    }
                    merged[key] = existing.copy(lead = nextLead, same = combined)
                }
            }

            val rows = merged.values.toList()
            val finalDatesDiffer = rows.mapNotNull { (it.lead.date / 86_400).takeIf { _ -> it.lead.date > 0 } }.distinct().size > 1
            val finalRows = if (finalDatesDiffer == datesDiffer) {
                rows
            } else {
                rows.map { it.copy(postedDay = null) }
            }

            val byHeight = LinkedHashMap<Int, MutableList<VersionRow>>()
            val languageSet = LinkedHashSet<String>()
            for (row in finalRows) {
                row.height?.let { h -> byHeight.getOrPut(h) { mutableListOf() } += row }
                languageSet.addAll(row.languages)
            }
            val tiles = byHeight.entries
                .sortedByDescending { it.key }
                .mapNotNull { (height, bucket) ->
                    val bestRow = bucket.firstOrNull { !QualityRead.lowGrade(it.lead) } ?: bucket.firstOrNull() ?: return@mapNotNull null
                    val label = if (height >= 2160) "4K" else "${height}p"
                    QualityTile(
                        height = height,
                        label = label,
                        best = bestRow.lead,
                        sizeBytes = bestRow.sizeBytes,
                        count = bucket.size,
                    )
                }

            return VersionChoices(
                tiles = tiles,
                languages = languageSet.toList(),
                rows = finalRows,
                datesDiffer = finalDatesDiffer,
            )
        }

        /**
         * [of]'s row count without building the list: a card asks on the main thread for every
         * video, so names are read only for posts that nothing else tells apart.
         */
        internal fun countRows(copies: List<MediaItem>, allowed: Set<Long>?, onRead: (MediaItem) -> Unit = {}): Int {
            if (copies.isEmpty()) return 0
            val files = VideoCopies.distinctFiles(copies, allowed)
            val datesDiffer = differingDays(files.map { it.first })
            return files.map { it.first }.groupBy { postKey(it, datesDiffer) }.entries.sumOf { (post, alike) ->
                if (alike.size == 1) 1 else alike.mapTo(HashSet()) { rowKey(post, factsOf(it, onRead)) }.size
            }
        }

        private fun differingDays(files: List<MediaItem>): Boolean =
            files.mapNotNull { file -> (file.date / 86_400).takeIf { file.date > 0 } }.distinct().size > 1

        private fun postKey(first: MediaItem, datesDiffer: Boolean) = PostKey(
            chatId = first.chatId,
            sizeBytes = first.sizeBytes.coerceAtLeast(0L),
            durationSec = first.durationSec.coerceAtLeast(0),
            postedDay = if (datesDiffer && first.date > 0) first.date / 86_400 else null,
            locality = first.locality,
            canBeSaved = first.canBeSaved,
        )

        private fun rowKey(post: PostKey, parsed: ParsedFacts) = RowKey(
            post = post,
            height = parsed.height,
            videoCodec = parsed.videoCodec,
            dynamicRange = parsed.dynamicRange,
            source = parsed.source,
            languages = parsed.languages,
            audio = parsed.audio,
            hasSubtitles = parsed.hasSubtitles,
        )

        /** The names' part is read once per item; the height is asked each time, as playing it can settle it. */
        private fun factsOf(item: MediaItem, onRead: (MediaItem) -> Unit = {}): ParsedFacts {
            val named = item.rowFactsRead as? NameFacts ?: readNameFacts(item).also {
                item.rowFactsRead = it
                onRead(item)
            }
            return ParsedFacts(VideoCopies.heightOf(item), named)
        }

        private fun readNameFacts(item: MediaItem): NameFacts {
            val primaryText = item.fileName.ifBlank { item.title }
            val fromName = MediaFacts.read(primaryText, item.width, item.height)
            val fromCaption = item.caption.takeIf { it.isNotBlank() }?.let { MediaFacts.read(it, item.width, item.height) }
            val langs = LinkedHashSet<String>().apply {
                addAll(fromName.languages)
                addAll(VideoCopies.languagesIn(item.fileName))
                if (isEmpty() && item.caption.isNotBlank()) {
                    fromCaption?.languages?.let(::addAll)
                    addAll(VideoCopies.languagesIn(item.caption))
                }
                if (isEmpty()) {
                    addAll(VideoCopies.languagesIn(item.title))
                }
            }.toList()
            val tracks = if (fromName.tracks.isNotEmpty()) fromName.tracks else fromCaption?.tracks.orEmpty()
            return NameFacts(
                videoCodec = fromName.videoCodec ?: fromCaption?.videoCodec,
                dynamicRange = fromName.dynamicRange ?: fromCaption?.dynamicRange,
                source = fromName.source ?: fromCaption?.source,
                languages = langs,
                audio = fromName.audio ?: fromCaption?.audio,
                hasSubtitles = MediaFacts.Track.Subtitles in tracks || SUBTITLE_HINT.containsMatchIn(primaryText) ||
                    (item.caption.isNotBlank() && SUBTITLE_HINT.containsMatchIn(item.caption)),
            )
        }

        private val SUBTITLE_HINT = Regex("""(?<![a-z0-9])(?:esub|esubs|msub|msubs|subs?|subtitled)(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    }

    private class ParsedFacts(val height: Int?, named: NameFacts) {
        val quality = height?.let { if (it >= 2160) "4K" else "${it}p" }
        val videoCodec = named.videoCodec
        val dynamicRange = named.dynamicRange
        val source = named.source
        val languages = named.languages
        val audio = named.audio
        val hasSubtitles = named.hasSubtitles
    }

    private class NameFacts(
        val videoCodec: String?,
        val dynamicRange: String?,
        val source: String?,
        val languages: List<String>,
        val audio: String?,
        val hasSubtitles: Boolean,
    )

    /** What tells two posts apart without reading a name. */
    private data class PostKey(
        val chatId: Long,
        val sizeBytes: Long,
        val durationSec: Int,
        val postedDay: Int?,
        val locality: MediaItem.Locality,
        val canBeSaved: Boolean,
    )

    private data class RowKey(
        val post: PostKey,
        val height: Int?,
        val videoCodec: String?,
        val dynamicRange: String?,
        val source: String?,
        val languages: List<String>,
        val audio: String?,
        val hasSubtitles: Boolean,
    )
}

/**
 * The copies a page knew of, handed to the player it opens: a film's [MediaItem.versions], which
 * may span chats when they came from a search across them. The player only gets the one copy it
 * plays through its start arguments, and asking the chat again would miss the other chats.
 * Kept by every copy's [MediaItem.id], so a switch to another copy finds the same list.
 */
object CopyHandoff {
    private class Offer(val copies: List<MediaItem>, val chatTitles: Map<Long, String>)

    private val offers = concurrentMap<String, Offer>()

    /**
     * Remembers [copies], with the name of each chat they are in where known. Names offered for
     * these copies before are kept: the player re-offers what a search across chats handed it with
     * only its own chat's name.
     */
    fun offer(copies: List<MediaItem>, chatTitles: Map<Long, String> = emptyMap()) {
        if (copies.size <= 1) return
        // This lives as long as the process does: a long session starts over rather than grows.
        if (offers.size > MAX) offers.clear()
        val known = copies.mapNotNull { offers[it.id]?.chatTitles }.fold(emptyMap<Long, String>()) { all, more -> all + more }
        val offer = Offer(copies, known + chatTitles)
        copies.forEach { offers[it.id] = offer }
    }

    /** The copies offered for [item], itself included, or just [item] when none were. */
    fun copiesOf(item: MediaItem): List<MediaItem> = offers[item.id]?.copies ?: listOf(item)

    /** The chat a copy is in, by name, where the page that offered it said. */
    fun chatTitleOf(item: MediaItem): String? = offers[item.id]?.chatTitles?.get(item.chatId)

    private const val MAX = 400
}
