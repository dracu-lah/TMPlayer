package com.tmplayer.data

import com.tmplayer.platform.putIfMissing
import com.tmplayer.platform.sortedByKey
import com.tmplayer.platform.sortedDistinct
import com.tmplayer.i18n.L
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What a file name says about one piece of a file cut into raw byte pieces: the name the pieces
 * share ([base], the cut file's own name, "Night.Train.2019.mkv") and which piece this is.
 *
 * [certain] is false for a name that could also be an ordinary file ("Night.Train.part001.mkv",
 * "Night.Train.001"): such pieces count only when the set of them looks cut, see [SplitPieces].
 */
data class SplitPiece(
    val base: String,
    val number: Int,
    val certain: Boolean,
    /**
     * A volume of a RAR set (`Name.part2.rar`), not raw bytes: each volume has its own headers,
     * and the stored video is read across them ([RarArchive.inspectVolumes]), never their bytes end to end.
     */
    val rarVolume: Boolean = false,
    /**
     * Set when the file name was cut short by the splitter (64 characters), so its pieces do not
     * spell the base alike: "...MULTi.[HIN+KA.001" beside "...MULTi.[HI.zip.002". It is the part of
     * the base every piece of the set keeps, see [SplitPieces.CLIPPED_BASE].
     */
    val clipKey: String? = null,
) {
    /** What pieces of one file share, whatever separators or case each was written with. */
    val key: String get() = (clipKey ?: SplitPieces.keyOf(base)) + if (rarVolume) " rar" else ""
}

/**
 * Videos cut into raw byte pieces to get past Telegram's 4 GB limit: one MKV split into
 * "Name.part001" to "Name.part007", or "Name.mkv.001", "Name.mkv.002". Only the first piece holds
 * the container's header, so none of them plays alone: they are one video, played as one stream of
 * their bytes joined in order.
 *
 * Not to be confused with a film posted as "CD1" and "CD2" ([ParsedName.part], [MediaItem.parts]),
 * where every file is a whole video with its own header and they play one after another.
 *
 * The names recognised, as splitters write them:
 * - `Name.ext.001`, `.002` (HJSplit, 7-Zip's "Split file", Total Commander, GSplit set to number
 *   its pieces), and `Name.ext.00`, `.01` (`split -d`, `telegram-upload`), which may start at 0.
 * - `Name.part001`, `Name.part7`, `Name.mkv.part1`: the splitter bots that post a large video to
 *   Telegram in pieces, which often drop the extension.
 * - `Name.001` and `Name.part001.mkv`, which could also be an ordinary file, count only when the
 *   pieces are cut alike: every one the same size but the last, which is no larger.
 *
 * An archive's volumes (`.7z.001`, `.z01`, `.r00`) are never pieces of a video: unpacking them
 * needs the archive tool, not a player. Two kinds are, as the player reads a stored video out of
 * them: a ZIP or a RAR cut into raw pieces (`.zip.001`, `.rar.001`), and a RAR set's volumes
 * (`Name.part1.rar`, [SplitPiece.rarVolume]), which are joined as a set and walked one by one.
 */
object SplitPieces {

    /**
     * The piece [fileName] names, or null when it is not one. Pure and cheap enough to ask of every
     * file in a listing; [MediaItem.splitPiece] keeps the answer.
     */
    fun pieceOf(fileName: String): SplitPiece? {
        val piece = pieceOfExact(fileName) ?: return null
        // A splitter that cuts the name to 64 characters leaves less room for ".zip.002" than for
        // ".001", so the first piece and the rest spell the base differently (Mark's Ramayana set).
        // Such names share only the first characters of the base: that is their key. Only a name of
        // exactly 64 characters was cut; a longer one is whole, and keying it by its first characters
        // would join two videos whose names differ late (an episode tag past character 56).
        if (fileName.trim().length != CLIPPED_NAME) return piece
        val stem = piece.base.removeSuffix(".zip").removeSuffix(".rar").removeSuffix(".ZIP").removeSuffix(".RAR")
        return piece.copy(clipKey = keyOf(stem.take(CLIPPED_BASE)))
    }

    /** A piece of a cut video that is no video by itself. */
    fun neverPlaysAlone(fileName: String): Boolean {
        val piece = pieceOf(fileName) ?: return false
        return piece.certain || fileName.trim().substringAfterLast('.', "").lowercase() !in MediaText.VIDEO_EXTENSIONS
    }

    /** Characters of a name a splitter keeps when it cuts the name to [CLIPPED_NAME]. */
    const val CLIPPED_NAME = 64

    /** The base the pieces of a clipped name share: the name less its longest suffix (".zip.001"). */
    const val CLIPPED_BASE = CLIPPED_NAME - 8

    private fun pieceOfExact(fileName: String): SplitPiece? {
        val name = fileName.trim()
        if (name.isEmpty()) return null
        // Nearly every name ends in a media extension and holds no "part": no regex for those, as
        // this is asked of every name each time a chat's listing is arranged.
        val endsInDigit = name.last().isDigit()
        if (!endsInDigit && !name.contains("part", ignoreCase = true)) return null
        if (endsInDigit) PART_SUFFIX.matchEntire(name)?.let { match ->
            val base = match.groupValues[1]
            val separator = match.groupValues[2]
            val digits = match.groupValues[3]
            // "Night_Train_Part_2" is a title written with underscores; only a dot ("Name.part7")
            // is a splitter's own suffix whatever the number, any other separator needs it padded.
            if (separator != "." && !padded(digits)) return null
            return piece(base, digits, certain = true)
        }
        RAR_PART.matchEntire(name)?.let { match ->
            return piece(match.groupValues[1] + ".rar", match.groupValues[2], certain = true, rar = true)?.copy(rarVolume = true)
        }
        OLD_RAR.matchEntire(name)?.let { match ->
            // "Name.r00" is the set's second volume: "Name.rar" holds the first, so r00 is number 2.
            val number = (match.groupValues[2].toIntOrNull() ?: return null) + 2
            return piece(match.groupValues[1] + ".rar", number.toString(), certain = true, rar = true)?.copy(rarVolume = true)
        }
        PART_THEN_EXT.matchEntire(name)?.let { match ->
            val extension = match.groupValues[3].lowercase()
            if (extension !in MediaText.VIDEO_EXTENSIONS) return null
            return piece(match.groupValues[1] + "." + extension, match.groupValues[2], certain = false)
        }
        NUMBER_EXT.matchEntire(name)?.let { match ->
            val base = match.groupValues[1]
            val digits = match.groupValues[2]
            val inner = base.substringAfterLast('.', "").lowercase()
            // "Movie_zip.001", "Movie zip.001", "Movie-rar.002": the dot of the extension lost to a separator.
            ARCHIVE_WORD.matchEntire(base)?.let { word ->
                return piece(word.groupValues[1] + "." + word.groupValues[2].lowercase(), digits, certain = true, rar = word.groupValues[2].equals("rar", true))
            }
            return when {
                inner in MediaText.VIDEO_EXTENSIONS -> piece(base, digits, certain = true)
                // "Name.1080p.zip.001": a splitter's own suffix on a zip, whatever the digits.
                inner == "zip" -> piece(base, digits, certain = true)
                // "Name.1080p.rar.001": raw byte pieces of one RAR, which a stored video plays out of ([RarArchive]).
                inner == "rar" -> piece(base, digits, certain = true, rar = true)
                // "Night.Train.2019.001": a splitter that kept no extension pads to three digits;
                // "Night.Train.1080" or "Movie.720" is a height, not a piece.
                digits.length >= 3 && padded(digits) -> piece(base, digits, certain = false)
                else -> null
            }
        }
        return null
    }

    /** Whether [fileName] is a volume of an archive, which no player opens: never listed as a video. */
    fun isArchiveVolume(fileName: String): Boolean {
        val name = fileName.trim().lowercase()
        return ARCHIVE_VOLUME.containsMatchIn(name)
    }

    /** [fileName] without its piece suffix ("Name.mkv" for "Name.mkv.001"), or as it is. */
    fun baseOf(fileName: String): String = pieceOf(fileName)?.base ?: fileName

    /** What pieces of one file share: the base, lower-cased, its separators as spaces, no extension. */
    fun keyOf(base: String): String {
        val lower = base.trim().lowercase()
        val extension = lower.substringAfterLast('.', "")
        // ".zip" and ".rar" too: Telegram drops them off a long name, leaving "Name.001" beside "Name.zip.002".
        val stem = if (extension in MediaText.VIDEO_EXTENSIONS || extension == "zip" || extension == "rar") lower.substringBeforeLast('.') else lower
        return stem.replace(SEPARATORS, " ").trim()
    }

    /**
     * [items] with the pieces of each cut video folded into one item: the first piece, carrying
     * every piece in order as [MediaItem.pieces], its size the pieces' added up and its date the
     * newest piece's. It sits where its newest piece was, so the listing still reads newest first. Everything else is untouched.
     *
     * Pieces are grouped by the name they share within one chat, whoever sent them. A number
     * posted twice keeps its newest post. A set whose name could be an ordinary file's needs its
     * sizes to say it was cut ([cutAlike]), else its files are left as they are. A lone piece of a
     * set whose other pieces are not listed (yet) is still folded, as a set of one, so it never
     * reads as a copy of anything.
     */
    fun join(items: List<MediaItem>): List<MediaItem> = joinNumbered(joinNamed(items))

    /** Whether two readings can be one set by what stands inside their names: "Name.zip.001" is no part of "Name.mkv". */
    private fun innerAgrees(a: MediaItem, b: MediaItem): Boolean {
        val mine = inner(a)
        val theirs = inner(b)
        return mine == null || theirs == null || mine == theirs
    }

    private fun postsOf(item: MediaItem): List<MediaItem> = item.pieces.ifEmpty { listOf(item) }

    /** A piece as posted, whichever message: its number and size. */
    private fun postedAs(item: MediaItem): Pair<Int?, Long> = numberOf(item) to item.sizeBytes

    /**
     * Whether [a] and [b], each a joined video or a piece, are of one upload: one set by name, and
     * either a message of one is in the other or every part of one was posted in the other with the
     * same number and size. Versions of a video cut to one name share the name and full part sizes,
     * never all of their parts.
     */
    fun sameUpload(a: MediaItem, b: MediaItem): Boolean {
        val first = a.splitPiece ?: return false
        val second = b.splitPiece ?: return false
        if (a.chatId != b.chatId || first.key != second.key || !innerAgrees(a, b)) return false
        val mine = postsOf(a)
        val theirs = postsOf(b)
        val ids = theirs.mapTo(HashSet()) { it.id }
        if (mine.any { it.id in ids }) return true
        if ((mine + theirs).any { it.sizeBytes <= 0 }) return false
        val posted = mine.mapTo(HashSet()) { postedAs(it) }
        val others = theirs.mapTo(HashSet()) { postedAs(it) }
        return posted.containsAll(others) || others.containsAll(posted)
    }

    /**
     * [members], which share one [SplitPiece.key], as the uploads they are. Versions of one video
     * cut to one name come one after another in the chat, so a number that does not rise starts
     * the next one. They are taken apart only when every run is a set of its own: from the first
     * part, two or more, no gap, sizes known and cut alike, and ending in a part smaller than its
     * first. A run without that end is parts posted again over broken ones. Runs of one length are one video posted
     * again (at this or another part size). A leading run that starts in the middle, before runs
     * that each have their end, is a version a window of the chat cut: it stays on its own.
     * In every other case all of [members] are one set, as a part posted again is.
     */
    fun uploads(members: List<MediaItem>): List<List<MediaItem>> {
        if (members.size < 3) return listOf(members)
        val runs = ArrayList<MutableList<MediaItem>>()
        var last = 0
        for (member in members.sortedBy { it.messageId }) {
            val number = numberOf(member) ?: return listOf(members)
            if (runs.isEmpty() || number <= last) runs += mutableListOf(member) else runs.last() += member
            last = number
        }
        if (runs.size < 2) return listOf(members)
        val cut = runs.first().takeIf { head ->
            (numberOf(head.first()) ?: 0) > 1
        }
        val whole: List<List<MediaItem>> = if (cut == null) runs else runs.drop(1)
        if (!whole.all { isUpload(it) && it.last().sizeBytes < it.first().sizeBytes }) return listOf(members)
        val sets = whole.groupBy { run -> run.sumOf { it.sizeBytes } }.values.map { it.flatten() }
        return if (cut == null) sets else listOf<List<MediaItem>>(cut) + sets
    }

    private fun isUpload(run: List<MediaItem>): Boolean {
        val numbers = run.map { numberOf(it) ?: return false }
        return run.size >= 2 && numbers.first() <= 1 && numbers.zipWithNext().all { (a, b) -> b == a + 1 } &&
            run.all { it.sizeBytes > 0 } && cutAlike(run)
    }

    /**
     * Whether one of [videos] already holds [members], by their messages or as the same posts
     * again (number and size, every one of them).
     */
    private fun heldBy(videos: List<MediaItem>, members: List<MediaItem>): Boolean = videos.any { video ->
        if (members.any { !innerAgrees(video, it) }) return@any false
        val posted = postsOf(video).filter { it.sizeBytes > 0 }.mapTo(HashSet()) { postedAs(it) }
        members.all { postedAs(it) in posted }
    }

    private fun joinNamed(items: List<MediaItem>): List<MediaItem> {
        if (items.none { it.splitPiece != null }) return items
        // A list that holds the joined video already holds its pieces in it.
        val done = items.filter { it.isJoined }.mapNotNull { item -> item.splitPiece?.let { (item.chatId to it.key) to item } }
            .groupBy({ it.first }, { it.second })
        val doneIds = done.values.flatten().flatMapTo(HashSet()) { video -> video.pieces.map { it.id } }
        val replaced = HashMap<String, MediaItem?>()
        val sets = items.mapNotNull { item ->
            val set = item.splitPiece?.let { item.chatId to it.key }
            if (set == null || item.pieces.isNotEmpty()) return@mapNotNull null
            if (item.id in doneIds) {
                replaced[item.id] = null
                null
            } else set to item
        }.groupBy({ it.first }, { it.second })
        // An old style set's first volume is a plain "Name.rar", which is no piece by its name alone.
        val firstVolumes = items.withIndex().filter { it.value.splitPiece == null && it.value.fileName.endsWith(".rar", ignoreCase = true) }
            .associateBy { it.value.chatId to it.value.fileName.lowercase() }
        for (members in sets.values.flatMap { same -> byInner(same) { it } }.flatMap { uploads(it) }) {
            val videos = members.first().let { first -> first.splitPiece?.let { done[first.chatId to it.key] } }
            if (videos != null && heldBy(videos, members)) {
                members.forEach { replaced[it.id] = null }
                continue
            }
            val oldStyle = members.firstOrNull { OLD_RAR.matches(it.fileName.trim()) }
                ?.let { first -> first.splitPiece?.let { firstVolumes[first.chatId to it.base.lowercase()] } }
            val pieces = members + listOfNotNull(oldStyle?.value)
            val ordered = ordered(pieces)
            val certain = pieces.all { it.splitPiece?.certain != false }
            // "Name.001" naming no video is one only as a set cut alike and as large as a video.
            if (!certain && pieces.all { isNumberOnly(it) } &&
                (ordered.size < 2 || !cutAlike(ordered) || ordered.sumOf { it.sizeBytes } < MediaText.UNNAMED_SET_PIECE_BYTES)
            ) {
                pieces.forEach { replaced[it.id] = null }
                continue
            }
            if (!certain && (ordered.size < 2 || wholeVideos(ordered) || !cutAlike(ordered))) continue
            // One small piece with a plain name is a photo pack or a backup more often than a video.
            if (ordered.size == 1 && MediaText.isSmallUnnamedPiece(ordered[0].fileName, ordered[0].sizeBytes)) {
                pieces.forEach { replaced[it.id] = null }
                continue
            }
            // Small parts named like nothing are a video only where the set is as large as one.
            if (ordered.size > 1 && ordered.all { MediaText.isSmallSetPiece(it) } &&
                ordered.sumOf { it.sizeBytes.coerceAtLeast(0) } < Archives.UNNAMED_VIDEO_BYTES
            ) {
                pieces.forEach { replaced[it.id] = null }
                continue
            }
            val joined = joined(ordered)
            // The newest piece's place in the listing takes the joined video, the others go.
            val at = pieces.maxWith(compareBy<MediaItem> { it.date }.thenBy { it.messageId })
            pieces.forEach { replaced[it.id] = null }
            replaced[at.id] = joined
        }
        if (replaced.isEmpty()) return items
        // A joined video already listed carries its first piece's id and stays.
        return items.mapNotNull { item -> if (item.pieces.isEmpty() && item.id in replaced) replaced[item.id] else item }
    }

    /** A piece named by its number alone ("Name.001"): nothing in the name says it is a video. */
    private fun isNumberOnly(item: MediaItem): Boolean =
        item.fileName.trim().lastOrNull()?.isDigit() == true && item.splitPiece?.certain == false &&
            !MediaText.looksLikeVideo(item.fileName, "")

    /**
     * Whether [ordered] files named like ordinary ones are whole videos each: a later one states a
     * length of its own, which takes a header, or opens as a container itself
     * ([MediaItem.opensAsVideo]), and a raw byte piece after the first does neither. Such files play
     * one after another ([MediaItem.parts]), their bytes never joined. Where no later file's start
     * was read, a picture of its own on a later "Name.part002.mkv" sent as a document stands in:
     * Telegram draws none from bytes with no header. A start that was read overrules the picture.
     */
    fun wholeVideos(ordered: List<MediaItem>): Boolean {
        val later = ordered.drop(1)
        if (later.any { it.durationSec > 0 || it.opensAsVideo == true }) return true
        return later.none { it.opensAsVideo != null } && later.any { namedAsPartVideo(it) && hasOwnPicture(it) }
    }

    /** A "Name.part002.mkv": a splitter's byte piece, or a whole video that is one part of several. */
    private fun namedAsPartVideo(item: MediaItem): Boolean = item.splitPiece?.certain == false &&
        item.fileName.trim().substringAfterLast('.', "").lowercase() in MediaText.VIDEO_EXTENSIONS

    private fun hasOwnPicture(item: MediaItem): Boolean =
        item.thumbnailFileId != 0 && item.thumbnailFileId != item.albumPhotoFileId

    /**
     * [items] with [MediaItem.opensAsVideo] read for the later parts whose name leaves it open
     * whether they are byte pieces ("Name.part002.mkv"), through [head], a file's first bytes. At
     * most [HEAD_READS] files, all at once and within [HEAD_WAIT_MS], so a listing never waits long
     * on a slow connection: a read that fails or is late leaves null, for [wholeVideos] to judge.
     */
    suspend fun withHeads(items: List<MediaItem>, head: suspend (MediaItem) -> ByteArray?): List<MediaItem> {
        val asked = items.asSequence()
            .filter { it.durationSec <= 0 && (it.splitPiece?.number ?: 0) > 1 && namedAsPartVideo(it) }
            .take(HEAD_READS)
            .toList()
        if (asked.isEmpty()) return items
        val read = coroutineScope {
            asked.map { item ->
                async {
                    val bytes = withTimeoutOrNull(HEAD_WAIT_MS) { runCatchingCancellable { head(item) }.getOrNull() }
                    // Too few bytes to hold either mark say nothing.
                    item.id to bytes?.takeIf { it.size >= HEAD_MARK }?.let(ArchiveSniff::videoHead)
                }
            }.awaitAll()
        }.toMap()
        return items.map { item -> read[item.id]?.let { item.copy(opensAsVideo = it).keptReads(item) } ?: item }
    }

    private const val HEAD_READS = 8
    private const val HEAD_WAIT_MS = 3_000L
    private const val HEAD_MARK = 8

    /** The number of a file named by a number alone, "001.mkv", or null for any other name. */
    fun bareNumber(fileName: String): Int? {
        val name = fileName.trim()
        // Asked of every name in a listing: no regex unless it opens as such a name does.
        if (name.length < 5 || name[0] != '0' || name[3] != '.') return null
        val match = BARE_NUMBER.matchEntire(name) ?: return null
        if (match.groupValues[2].lowercase() !in MediaText.VIDEO_EXTENSIONS) return null
        return match.groupValues[1].toIntOrNull()
    }

    /** A file of a numbered run: what the run's names share ([stem], empty for a bare "001.mkv") and its number. */
    class Numbered(val stem: String, val number: Int)

    /**
     * The place [fileName] has in a run of files numbered "001.mkv" ([bareNumber]) or
     * "Name-001.mkv", "Name.001.mkv" (mkvmerge's split, and byte splitters that keep the extension last), or null.
     * Episodes and camera files are named so too: the number alone joins nothing, see [joinNumbered].
     */
    fun numbered(fileName: String): Numbered? {
        bareNumber(fileName)?.let { return Numbered("", it) }
        val name = fileName.trim()
        // Asked of every name in a listing: no regex unless "-0nn." or ".0nn." stands where the number would.
        val dot = name.lastIndexOf('.')
        if (dot < 5 || (name[dot - 4] != '-' && name[dot - 4] != '.') || name[dot - 3] != '0') return null
        val match = DASH_NUMBER.matchEntire(name) ?: return null
        if (match.groupValues[3].lowercase() !in MediaText.VIDEO_EXTENSIONS || pieceOf(name) != null) return null
        return Numbered(match.groupValues[1].lowercase(), match.groupValues[2].toIntOrNull() ?: return null)
    }

    /**
     * [items] with each run of numbered files ([numbered]) that is one video folded into its first file:
     * with [MediaItem.pieces] where the files are raw byte pieces, with [MediaItem.parts] where
     * each is a whole video ([wholeVideos]). A number says nothing about what it belongs to
     * (episodes are named so too), so only a run from 001, next to each other in the chat, counts,
     * and only with a sign that it is one video: [bareIsOneVideo], [dashedIsOneVideo].
     */
    private fun joinNumbered(items: List<MediaItem>): List<MediaItem> {
        if (items.none { numbered(it.fileName) != null }) return items
        val held = items.flatMapTo(HashSet()) { item -> (item.pieces + item.parts).map { it.id } }
        val replaced = HashMap<String, MediaItem?>()
        for (chat in items.groupBy { it.chatId }.values) {
            val inOrder = chat.sortedBy { it.messageId }
            var start = 0
            while (start < inOrder.size) {
                var end = start + 1
                if (runStart(inOrder[start])) {
                    while (end < inOrder.size && follows(inOrder[end - 1], inOrder[end])) end++
                    val run = inOrder.subList(start, end).toList()
                    if (run.size > 1 && run.none { it.id in held }) {
                        val whole = wholeVideos(run)
                        val stem = numbered(run.first().fileName)?.stem.orEmpty()
                        if (if (stem.isEmpty()) bareIsOneVideo(run, whole) else dashedIsOneVideo(stem, run, whole)) {
                            val joined = if (whole) run.first().copy(parts = run).keptReads(run.first()) else joined(run)
                            val at = run.maxWith(compareBy<MediaItem> { it.date }.thenBy { it.messageId })
                            run.forEach { replaced[it.id] = null }
                            replaced[at.id] = joined
                        }
                    }
                }
                start = end
            }
        }
        if (replaced.isEmpty() && held.isEmpty()) return items
        return items.mapNotNull { item ->
            when {
                item.id in replaced -> replaced[item.id]
                item.id in held && item.pieces.isEmpty() && item.parts.isEmpty() && numbered(item.fileName) != null -> null
                else -> item
            }
        }
    }

    /**
     * Cut at one of Telegram's upload limits by one known sender and not all of one length, or raw
     * pieces of one size to the byte ([sameSize]).
     */
    private fun bareIsOneVideo(run: List<MediaItem>, whole: Boolean): Boolean {
        val atLimit = run.first().senderId != 0L && cutAtLimit(run) && !episodeLong(run)
        return atLimit && (whole || cutAlike(run)) || !whole && sameSize(run)
    }

    /**
     * "Name-001.mkv" is also how episodes and lessons are numbered, so more is asked than of a bare
     * number: one known sender and an upload limit always. Raw pieces (no later file states a
     * length) must be equal to the byte before the last, and two alone a round size a splitter cuts
     * to. Whole videos (mkvmerge's split, played one after another, never joined as bytes) must
     * each state a length, not all alike, under a name that is a release's ([RELEASE_MARK]).
     */
    private fun dashedIsOneVideo(stem: String, run: List<MediaItem>, whole: Boolean): Boolean {
        if (run.first().senderId == 0L || !cutAtLimit(run)) return false
        if (whole) return run.all { it.durationSec > 0 } && !episodeLong(run) && RELEASE_MARK.containsMatchIn(stem)
        val full = run.first().sizeBytes
        return cutAlike(run) && (run.size > 2 || full % MIB == 0L || full % 1_000_000L == 0L)
    }

    /**
     * A RAR whose name Telegram may have cut the part number out of: a set of "Name.part1.rar",
     * "Name.part2.rar" past 64 characters all arrive as one "Name.rar". No regex: asked of every name.
     */
    fun maybeCutRar(fileName: String): Boolean =
        MediaText.looksCut(fileName) && fileName.trim().endsWith(".rar", ignoreCase = true) && pieceOf(fileName) == null

    /**
     * Whether [a] and [b] carry one cut name and are not surely one file: two parts of a set, or
     * two episodes whose numbers were cut off. They are never numbered by their place in the chat,
     * and never folded as copies.
     *
     * One cut name is also the usual shape of two releases of one video ("... 720p x264" and
     * "... 720p x265" cut alike), so the name and the sizes are not enough: something has to say
     * parts or episodes. The sizes of a raw cut ([rawCutSizes]), an archive's extension, a season
     * with no episode to read or two episodes, or a name with no year. Past [CLIPPED_NAME]
     * characters of stem a video's name cannot have been cut: it came whole from the caption.
     * A video already joined from its parts is a whole file, never a part.
     */
    fun cutTwins(a: MediaItem, b: MediaItem): Boolean {
        if (a.sizeBytes <= 0 || b.sizeBytes <= 0 || (a.durationSec > 0 && b.durationSec > 0)) return false
        if (a.pieces.isNotEmpty() || b.pieces.isNotEmpty()) return false
        // One size twice is one file uploaded twice, unless it is the round size a splitter cuts to.
        if (a.sizeBytes == b.sizeBytes && (a.sizeBytes % MIB != 0L || BARE_LIMITS.none { a.sizeBytes in it })) return false
        if (!MediaText.looksCut(a.fileName) || !a.fileName.equals(b.fileName, ignoreCase = true)) return false
        val name = a.fileName.trim()
        val video = name.substringAfterLast('.').lowercase() in MediaText.VIDEO_EXTENSIONS
        // Longer than a cut name: the caption's, which raw parts share and so do two uploads.
        val whole = video && name.lastIndexOf('.') > CLIPPED_NAME
        if (rawCutSizes(a, b, unlike = !whole)) return true
        if (!video) return true
        if (whole) return false
        val first = a.parsedName
        val second = b.parsedName
        if (first.isSeries || second.isSeries) return !oneEpisode(name, first, second)
        return first.year == null || second.year == null
    }

    /** Both read as one and the same episode, and the cut did not end in its number. */
    private fun oneEpisode(name: String, a: ParsedName, b: ParsedName): Boolean =
        (a.episode != null || a.airDate != null) && a.season == b.season && a.episode == b.episode &&
            a.airDate == b.airDate && a.seasonEnd == b.seasonEnd && a.lastEpisode == b.lastEpisode && a.episodePart == b.episodePart &&
            name.substringBeforeLast('.').trimEnd().lastOrNull()?.isDigit() != true

    /**
     * The older file is a full part of an upload limit: a whole number of MiB with the newer one no
     * larger, or, where [unlike] counts, both inside one limit and unlike.
     */
    private fun rawCutSizes(a: MediaItem, b: MediaItem, unlike: Boolean): Boolean {
        val older = if (a.messageId <= b.messageId) a else b
        val newer = if (older === a) b else a
        val limit = BARE_LIMITS.firstOrNull { older.sizeBytes in it } ?: return false
        return newer.sizeBytes <= older.sizeBytes && older.sizeBytes % MIB == 0L ||
            unlike && newer.sizeBytes != older.sizeBytes && newer.sizeBytes in limit
    }

    /** [lookUpCut] gives up, joining nothing, after this long. */
    private const val CUT_LOOKUP_MS = 30_000L

    /**
     * The RAR set of the cut name [name], in the order and under the part numbers each file's own
     * header states ([RarArchive.volumeNumber], read off its first bytes by [head]). The chat is
     * searched for every file of that name before the set is accepted: two sizes claiming one
     * number are two sets, and nothing is joined. A file that proves no number is left out. Null
     * unless [lead] and another are proven, and where the chat cannot be read or [CUT_LOOKUP_MS]
     * runs out: what was not read may say otherwise.
     */
    private suspend fun lookUpCut(
        lead: MediaItem,
        name: String,
        head: suspend (MediaItem) -> ByteArray?,
        fetch: suspend (query: String, cursors: MediaCursors) -> MediaPage?,
    ): List<MediaItem>? = withTimeoutOrNull(CUT_LOOKUP_MS) {
        // Each file's number by its own header, 0 for one that proved none: asked once, failures too.
        val numbers = HashMap<String, Int>()
        // A first file that is read and is no volume ends it before the chat is searched.
        head(lead)?.let { bytes -> numbers[lead.id] = RarArchive.volumeNumber(bytes) ?: return@withTimeoutOrNull null }
        val files = HashSet<String>()
        val byNumber = HashMap<Int, MediaItem>()
        for (search in listOf(MediaName.parse(name).title, "")) {
            var cursors = MediaCursors()
            for (turn in 0 until EpisodeNeighbours.MAX_PAGES) {
                val page = fetch(search, cursors) ?: return@withTimeoutOrNull null
                val same = page.items.filter { it.chatId == lead.chatId && it.fileName.equals(name, ignoreCase = true) && files.add(it.id) }
                if (files.size > RarArchive.MAX_VOLUMES) return@withTimeoutOrNull null
                // The lead first: with no number of its own there is nothing to look for.
                for (file in same.sortedWith(compareByDescending<MediaItem> { it.id == lead.id }.then(NEWEST.reversed()))) {
                    val number = numbers[file.id]
                        ?: (head(file)?.let { RarArchive.volumeNumber(it) } ?: 0).also { numbers[file.id] = it }
                    if (number == 0) {
                        if (file.id == lead.id) return@withTimeoutOrNull null
                        continue
                    }
                    val held = byNumber[number]
                    if (held == null) byNumber[number] = file
                    else if (held.sizeBytes != file.sizeBytes) return@withTimeoutOrNull null
                }
                if (page.endReached || page.cursors.allDone || page.cursors == cursors) break
                cursors = page.cursors
            }
            // The search that met the lead met its namesakes too; else the plain listing is read.
            if (lead.id in files) break
        }
        if (byNumber.size < 2 || byNumber.values.none { it.id == lead.id }) return@withTimeoutOrNull null
        val stem = name.trim().dropLast(4)
        byNumber.keys.toList().sortedDistinct().map { number -> byNumber.getValue(number).copy(fileName = "$stem.part$number.rar") }
    }

    /** What a number-only "Name.001" may join: the extension inside the piece's name, null where it names none. */
    private fun inner(item: MediaItem): String? =
        item.splitPiece?.base?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it == "zip" || it == "rar" || it in MediaText.VIDEO_EXTENSIONS }

    /**
     * [members], which share one [SplitPiece.key], as the sets they are: "Name.mkv.001",
     * "Name.zip.001" and "Name.rar.001" are three postings. A name with no inner extension joins
     * the one set there is, and stays apart where there are several.
     */
    private fun <T> byInner(members: List<T>, itemOf: (T) -> MediaItem): List<List<T>> =
        if (members.mapNotNullTo(HashSet()) { inner(itemOf(it)) }.size < 2) listOf(members)
        else members.groupBy { inner(itemOf(it)) }.values.toList()

    /** The set of [items] that holds [lead]. */
    private fun setWith(lead: MediaItem, items: Collection<MediaItem>): List<MediaItem> {
        val named = byInner(items.toList()) { it }.firstOrNull { set -> set.any { it.id == lead.id } } ?: items.toList()
        return uploads(named).firstOrNull { set -> set.any { it.id == lead.id } } ?: named
    }

    /**
     * The file [step] numbers from [current] in a run of bare numbered files that was not joined
     * (whole videos at no upload limit), so the player still rolls from "001.mkv" to "002.mkv".
     */
    fun bareNeighbour(current: MediaItem, items: List<MediaItem>, step: Int): MediaItem? {
        val number = bareNumber(current.fileName) ?: return null
        val others = items.filter { it.chatId == current.chatId && bareNumber(it.fileName) == number + step }
        return others.firstOrNull { if (step > 0) follows(current, it) else follows(it, current) }
    }

    private fun runStart(item: MediaItem): Boolean =
        item.pieces.isEmpty() && item.parts.isEmpty() && numbered(item.fileName)?.number == 1

    /** Whether [next] is the file after [last] of one numbered run. */
    private fun follows(last: MediaItem, next: MediaItem): Boolean {
        if (next.pieces.isNotEmpty() || next.parts.isNotEmpty() || next.senderId != last.senderId) return false
        val after = numbered(next.fileName) ?: return false
        val before = numbered(last.fileName) ?: return false
        if (after.number != before.number + 1 || after.stem != before.stem) return false
        if (next.fileName.substringAfterLast('.').lowercase() != last.fileName.substringAfterLast('.').lowercase()) return false
        return serverId(next.messageId) - serverId(last.messageId) in 1..BARE_GAP
    }

    /** TDLib's message ids are Telegram's own shifted by 20 bits; the web app's are Telegram's own. */
    private fun serverId(messageId: Long): Long =
        if (messageId and ((1L shl 20) - 1) == 0L) messageId shr 20 else messageId

    /** Every file but the last close under one of Telegram's upload limits, the same one, and none larger. */
    private fun cutAtLimit(run: List<MediaItem>): Boolean {
        val full = run.first().sizeBytes
        val limit = BARE_LIMITS.firstOrNull { full in it } ?: return false
        return run.dropLast(1).all { it.sizeBytes in limit && it.sizeBytes in full - full / 10..full + full / 10 } &&
            run.last().sizeBytes in 1..limit.last
    }

    /**
     * Two or more parts before the last of one size to the byte, and the last no larger: what a
     * splitter writes and episodes never do, so it holds at any size and with the sender unknown.
     */
    private fun sameSize(run: List<MediaItem>): Boolean {
        val full = run.first().sizeBytes
        return run.size > 2 && full > 0 && run.dropLast(1).all { it.sizeBytes == full } && run.last().sizeBytes in 1..full
    }

    /** Every file states a length and all are within a tenth: full episodes, not one video cut up. */
    private fun episodeLong(run: List<MediaItem>): Boolean {
        val lengths = run.map { it.durationSec }
        val longest = lengths.max()
        return lengths.all { it > 0 } && longest - lengths.min() <= longest / 10
    }

    /** Messages between two files of one run, at most: a chat's other posts, or Saved Messages' shared ids. */
    private const val BARE_GAP = 10L

    /** About 1.9 to 2.0 GB and 3.8 to 4.0 GB: what a splitter cuts to for an upload limit of 2000 or 4000 MiB. */
    private val BARE_LIMITS = listOf(1_900_000_000L..2000L * 1024 * 1024, 3_800_000_000L..4000L * 1024 * 1024)

    private const val MIB = 1024L * 1024

    private val BARE_NUMBER = Regex("""^(0\d{2})\.([A-Za-z0-9]{2,4})$""")

    /**
     * One item for [pieces] (one cut video's pieces, in order, see [ordered]): the first, with all
     * of them as its [MediaItem.pieces]. Its size is the sum, and it is on the device only when
     * every piece is, and downloaded only when every piece is.
     */
    fun joined(pieces: List<MediaItem>): MediaItem {
        val lead = pieces.first()
        val locality = when {
            pieces.all { it.locality == MediaItem.Locality.Downloaded } -> MediaItem.Locality.Downloaded
            pieces.all { it.onDevice } -> MediaItem.Locality.Cached
            else -> MediaItem.Locality.Remote
        }
        return lead.copy(
            pieces = pieces,
            // Posted when its last piece was: a list that sorts by date ("Recently added", a
            // feed merged from several chats) puts the video where its newest piece is. The first
            // piece's own date put a video posted today among last month's (issue 44).
            date = pieces.maxOf { it.date },
            sizeBytes = pieces.sumOf { it.sizeBytes.coerceAtLeast(0) },
            canBeSaved = pieces.all { it.canBeSaved },
        ).withLocality(locality)
    }

    /**
     * [pieces] of one cut video in order of their number, a number posted twice taking its newest
     * post. A set posted again with other part sizes is one cut per size of its first piece, and only
     * one cut is taken ([bestCut]). See [duplicates] for the posts left out.
     */
    fun ordered(pieces: List<MediaItem>): List<MediaItem> {
        val numbered = pieces.groupBy { numberOf(it) ?: 0 }.sortedByKey()
        bestCut(numbered)?.let { return it }
        return numbered.values.map { same -> same.maxWith(NEWEST) }
    }

    private val NEWEST = compareBy<MediaItem> { it.date }.thenBy { it.messageId }

    /**
     * Where the first piece of [numbered] was posted at more than one size (2 GB parts, later 4 GB
     * parts by a Premium account), the pieces of the best of those cuts: the whole one, then the one
     * that plays furthest, then the newest. A cut is the pieces of its first piece's size and one
     * smaller last piece; pieces of two cuts are never mixed, as their bytes would not meet. Null
     * where there is only one cut or a size is unknown.
     */
    private fun bestCut(numbered: Map<Int, List<MediaItem>>): List<MediaItem>? {
        if (numbered.values.all { it.size < 2 }) return null
        if (numbered.values.any { same -> same.any { it.sizeBytes <= 0 } }) return null
        val first = numbered.keys.firstOrNull { it == 0 || it == 1 } ?: return null
        val fulls = numbered.getValue(first).mapTo(HashSet()) { it.sizeBytes }
        val seen = HashMap<Long, Int>()
        for ((number, same) in numbered) same.forEach { if (seen.getOrPut(it.sizeBytes) { number } != number) fulls.add(it.sizeBytes) }
        if (fulls.size < 2 || numbered.getValue(first).none { it.sizeBytes in fulls }) return null
        class Cut(val pieces: List<MediaItem>, val whole: Boolean, val bytes: Long, val newest: MediaItem)
        // The highest number posted at each cut's size: a smaller piece below it is not the last.
        val highest = HashMap<Long, Int>()
        for ((number, same) in numbered) same.forEach { if (it.sizeBytes in fulls) highest[it.sizeBytes] = number }
        val cuts = fulls.map { full ->
            val taken = ArrayList<MediaItem>()
            var next = first
            var gap = false
            var bytes = 0L
            var ended = false
            for ((number, same) in numbered) {
                val exact = same.filter { it.sizeBytes == full }
                val piece = if (exact.isNotEmpty()) {
                    exact.maxWith(NEWEST)
                } else {
                    // A smaller piece past a gap cannot be told to be this cut's.
                    if (number < highest.getValue(full) || number != next) continue
                    // Its own cut's: posted after that cut's part before it and before the next first
                    // part. None there means the cut has no end; another posting's is never borrowed.
                    val after = taken.lastOrNull()?.messageId ?: Long.MIN_VALUE
                    val before = numbered.getValue(first).filter { it.messageId > after }.minOfOrNull { it.messageId }
                        ?: Long.MAX_VALUE
                    same.filter { it.sizeBytes < full && it.sizeBytes !in fulls && (taken.isEmpty() || it.messageId in after..<before) }
                        .maxWithOrNull(NEWEST) ?: continue
                }
                if (number != next) gap = true
                next = number + 1
                taken += piece
                if (!gap) bytes += piece.sizeBytes
                if (piece.sizeBytes < full) {
                    ended = true
                    break
                }
            }
            Cut(taken, ended && !gap, bytes, taken.maxWith(NEWEST))
        }
        return cuts.maxWith(compareBy<Cut> { it.whole }.thenBy { it.bytes }.then(Comparator { a, b -> NEWEST.compare(a.newest, b.newest) })).pieces
    }

    /** A piece's number; a plain "Name.rar" folded into an old style set is its volume 1. */
    private fun numberOf(item: MediaItem): Int? =
        item.splitPiece?.number ?: numbered(item.fileName)?.number ?: if (item.fileName.endsWith(".rar", ignoreCase = true)) 1 else null

    /** The posts of [pieces] [ordered] leaves out: a piece number posted more than once. */
    fun duplicates(pieces: List<MediaItem>): List<MediaItem> {
        val kept = ordered(pieces).mapTo(HashSet()) { it.id }
        return pieces.filter { it.id !in kept }
    }

    /**
     * Whether [ordered] pieces were cut by a splitter: every piece the same size but the last,
     * which is no larger. Unknown sizes say nothing either way.
     */
    fun cutAlike(ordered: List<MediaItem>): Boolean {
        if (ordered.size < 2) return true
        val sizes = ordered.map { it.sizeBytes }
        if (sizes.any { it <= 0 }) return true
        val full = sizes.first()
        return sizes.dropLast(1).all { it == full } && sizes.last() <= full
    }

    /**
     * Whether [ordered] pieces run from the first without a gap to a smaller one, which is a
     * splitter's last: nothing of the set is elsewhere.
     */
    fun ended(ordered: List<MediaItem>): Boolean {
        val numbers = ordered.map { numberOf(it) ?: return false }
        return ordered.size > 1 && numbers.first() <= 1 && numbers.zipWithNext().all { (a, b) -> b == a + 1 } &&
            ordered.all { it.sizeBytes > 0 } && ordered.last().sizeBytes < ordered.first().sizeBytes
    }

    /**
     * Whether pieces in hand, none missing below the highest, may still have more after them: the
     * last is as full as the first. A player searches the chat past it before taking them as all.
     */
    fun mayGoOn(pieces: List<MediaItem>): Boolean = pieces.size > 1 && report(pieces).complete &&
        pieces.first().sizeBytes > 0 && pieces.last().sizeBytes >= pieces.first().sizeBytes

    /** What is known about a cut video's pieces: how many there are, which are missing, how many play. */
    data class Report(
        /** The pieces the numbers say there are: the highest number seen, counted from the first. */
        val total: Int,
        /** The pieces missing below the highest, numbered from 1 as a viewer counts. */
        val missing: List<Int>,
        /** How many pieces from the first play on without a gap: 0 when the first is missing. */
        val playable: Int,
    ) {
        val complete: Boolean get() = missing.isEmpty()

        /** The first piece missing, numbered from 1, or null when none is. */
        val firstMissing: Int? get() = missing.firstOrNull()
    }

    /**
     * The [Report] for a joined video's [pieces] ([MediaItem.pieces]). A splitter that numbers from
     * 0 (`split -d`) is read as such when a piece 0 is among them; otherwise the first is 1.
     */
    fun report(pieces: List<MediaItem>): Report {
        val numbers = pieces.mapNotNull { numberOf(it) }.sortedDistinct()
        if (numbers.isEmpty()) return Report(total = pieces.size, missing = emptyList(), playable = pieces.size)
        val first = if (0 in numbers) 0 else 1
        val last = maxOf(numbers.last(), first)
        val missing = (first..last).filter { it !in numbers }.map { it - first + 1 }
        val playable = (first..last).takeWhile { it in numbers }.count()
        return Report(total = last - first + 1, missing = missing, playable = playable)
    }

    /** The report for a joined video, or null for an item that is not one. */
    fun report(item: MediaItem): Report? = if (item.pieces.isEmpty()) null else report(item.pieces)

    /**
     * The pieces that play as one stream: from the first, up to the first gap. Empty when the first
     * piece is missing, which leaves nothing to start from.
     */
    fun playablePieces(pieces: List<MediaItem>): List<MediaItem> = pieces.take(report(pieces).playable)

    /**
     * "7 parts", for a joined video's facts: how many pieces it was cut into, with no word on what
     * is missing, which [missingLine] says.
     */
    fun countLabel(item: MediaItem): String? = report(item)?.takeIf { it.total > 1 }?.let { L.gridPartsCount(it.total) }

    /**
     * "Part 4 of 7 is not in this chat", or null when every piece is. With the first piece missing
     * nothing can play, and that is what is said.
     */
    fun missingLine(item: MediaItem): String? {
        val report = report(item) ?: return null
        val gap = report.firstMissing ?: return null
        return if (gap == 1) L.gridPieceFirstMissing(total = report.total) else L.gridPieceMissing(number = gap, total = report.total)
    }

    /**
     * What the player says before a joined video starts, or null when every piece is here: the
     * first missing means nothing can play, a later gap means it plays up to there.
     */
    fun playerNotice(pieces: List<MediaItem>): String? {
        val report = report(pieces)
        val gap = report.firstMissing ?: return null
        return if (gap == 1) L.playerPiecesFirstMissing(total = report.total) else L.playerPiecesUpTo(number = gap, total = report.total)
    }

    /**
     * Why a video cannot go on when the player needed bytes past the last one it has (TMP-5XBU):
     * its container points further, at an index or a stretch in a part not in the chat. [missing]
     * when a part below the last is known to be missing (a gap, a RAR volume); [count] the parts
     * the video was joined from, 0 or 1 for a file played on its own, which then is cut short.
     */
    fun pastEndReason(count: Int, missing: Boolean): String = when {
        missing -> L.playerPartsNeeded
        count > 1 -> L.playerPartsPastLast
        else -> L.playerErrorCutShort
    }

    /** A joined video's size fact, "7 parts  ·  27 GB", for a card or a page that shows [size]. */
    fun sizeFact(item: MediaItem, size: String): String =
        countLabel(item)?.let { count -> if (size.isEmpty()) count else "$count  ·  $size" } ?: size

    /**
     * Every piece of [lead]'s video found by [fetch], which answers a page of the chat's videos and
     * documents for a search, a page at a time: for a player opened on one piece (Continue
     * watching, a link, a copy chosen elsewhere) or on a set a window of the chat cut short (Home
     * lists the newest messages only, so a set posted as 18 pieces can arrive as the last 17).
     * Null when [lead] is not a piece.
     *
     * [known] are the pieces already in hand (the set the grid or Home handed over): returned as
     * they are when nothing is missing from them, else searched for what is. The search by the
     * video's title goes first; one that does not bring every piece (Telegram matches a name by
     * its words, and a splitter's first piece can be named differently) is followed by the chat's
     * plain listing, unless [deep] is false: Home asks for the title search only, the player for
     * both. Stops once the first piece is met and the pieces from it run on without a gap.
     *
     * [beyondLast] for a set whose numbers run without a gap yet whose end is not in hand (a ZIP
     * needs its last piece): [known] are not taken for the whole set, and the search goes on through
     * the chat for numbers above the highest, stopping only at the end of the listing.
     */
    suspend fun lookUp(
        lead: MediaItem,
        known: List<MediaItem> = lead.pieces,
        deep: Boolean = true,
        beyondLast: Boolean = false,
        /** A file's first bytes, for a RAR whose name was cut; null where they cannot be read. */
        head: (suspend (MediaItem) -> ByteArray?)? = null,
        fetch: suspend (query: String, cursors: MediaCursors) -> MediaPage?,
    ): List<MediaItem>? {
        if (head != null && maybeCutRar(lead.fileName)) lookUpCut(lead, lead.fileName, head, fetch)?.let { return it }
        val wanted = lead.splitPiece
            ?: return if (known.isEmpty() && numbered(lead.fileName)?.number == 1) lookUpBare(lead, fetch) else null
        if (!beyondLast && known.size > 1 && report(known).complete) return ordered(known)
        val query = MediaName.parse(lead.fileName).title.ifBlank { wanted.key }
        val found = LinkedHashMap<String, MediaItem>()
        found[lead.id] = lead
        known.forEach { found[it.id] = it }
        // Not before the search has reached the lead: newest first, everything posted after it has
        // then been seen. Until then the set may be filled out with another version's parts.
        var metLead = false
        fun whole() = !beyondLast && metLead && found.size > 1 &&
            ordered(setWith(lead, found.values)).let { set -> set.any { it.id == lead.id } && report(set).complete }
        // Searches run newest first, so once the first piece is met every newer one was passed.
        var metFirst = false
        val searches = if (deep) listOf(query, "") else listOf(query)
        for (search in searches) {
            var cursors = MediaCursors()
            for (turn in 0 until EpisodeNeighbours.MAX_PAGES) {
                val page = fetch(search, cursors) ?: break
                // A lead numbered by its header before (Continue watching keeps that name): the
                // chat still calls it by the cut name, and its set is found by the headers again.
                if (head != null && wanted.rarVolume) {
                    val cut = page.items.firstOrNull { it.id == lead.id && maybeCutRar(it.fileName) }
                    if (cut != null) return lookUpCut(lead, cut.fileName, head, fetch)
                }
                val same = page.items.filter { it.chatId == lead.chatId && it.splitPiece?.key == wanted.key }
                // The lead keeps what it was handed with (its file, its type), but takes the chat's
                // size: a Continue watching record carries the whole joined video's, which
                // [forPlayer] would take for a piece not cut alike.
                same.forEach { piece ->
                    val handed = found[piece.id]
                    if (piece.id == lead.id && handed != null && piece.sizeBytes > 0) found[piece.id] = handed.copy(sizeBytes = piece.sizeBytes)
                    else found.putIfMissing(piece.id, piece)
                }
                if (same.any { (it.splitPiece?.number ?: 2) <= 1 }) metFirst = true
                if (same.any { it.id == lead.id }) metLead = true
                if ((metFirst && whole()) || page.endReached || page.cursors.allDone || page.cursors == cursors) break
                cursors = page.cursors
            }
            if (whole()) break
        }
        return ordered(setWith(lead, found.values))
    }

    /**
     * [lookUp] for a "001.mkv" or "Name-001.mkv" handed with no pieces: a saved record holds
     * neither them nor the sender, so the chat's plain listing is read back to [lead], and the
     * pieces it joins there are the answer. Parts are newer than the first, so they are met before it.
     */
    private suspend fun lookUpBare(lead: MediaItem, fetch: suspend (query: String, cursors: MediaCursors) -> MediaPage?): List<MediaItem>? {
        val found = LinkedHashMap<String, MediaItem>()
        var cursors = MediaCursors()
        for (read in 0 until EpisodeNeighbours.MAX_PAGES) {
            val page = fetch("", cursors) ?: break
            page.items.forEach { if (it.chatId == lead.chatId) found.putIfMissing(it.id, it) }
            if (lead.id in found || page.endReached || page.cursors.allDone || page.cursors == cursors) break
            cursors = page.cursors
        }
        return join(found.values.toList()).firstOrNull { it.pieces.firstOrNull()?.id == lead.id }?.pieces
    }

    /**
     * The sets among [items] (a window of one chat's newest messages) that are not whole there: a
     * first piece missing or a gap in the numbers, a window having cut the set where it ends. One
     * lead for each, the set's newest piece, newest set first. Only sets named by a splitter
     * beyond doubt ([SplitPiece.certain]) count, as a set that could be ordinary files is
     * judged by [join] on what it has.
     */
    fun openSets(items: List<MediaItem>): List<MediaItem> {
        if (items.none { it.splitPiece?.certain == true && it.pieces.isEmpty() }) return emptyList()
        val whole = items.filter { it.isJoined }.mapNotNull { item -> item.splitPiece?.let { (item.chatId to it.key) to item } }
            .groupBy({ it.first }, { it.second })
        return items.asSequence()
            .mapNotNull { item -> item.splitPiece?.takeIf { item.pieces.isEmpty() && it.certain }?.let { (item.chatId to it.key) to item } }
            .groupBy({ it.first }, { it.second })
            .flatMap { (set, same) ->
                byInner(same) { it }.flatMap { uploads(it) }.filterNot { members -> whole[set]?.let { heldBy(it, members) } == true }
            }
            .filter { members -> !report(ordered(members)).complete }
            .map { members -> members.maxWith(compareBy<MediaItem> { it.date }.thenBy { it.messageId }) }
            .sortedWith(compareByDescending<MediaItem> { it.date }.thenByDescending { it.messageId })
    }

    /**
     * The pieces [find] answers for the [openSets] of [items], that [items] does not hold: what a
     * window of a chat needs added so its sets are whole. At most [limit] sets are looked at, the
     * newest first; [find] gets the set's lead and the pieces [items] holds of it, and is where a
     * caller bounds the cost ([lookUp] with deep off, a memory of sets already searched). A set
     * whose search fails is left as it is.
     */
    suspend fun missingFrom(
        items: List<MediaItem>,
        limit: Int = 3,
        find: suspend (lead: MediaItem, known: List<MediaItem>) -> List<MediaItem>?,
    ): List<MediaItem> {
        val have = items.mapTo(HashSet()) { it.id }
        val extra = ArrayList<MediaItem>()
        for (lead in openSets(items).take(limit)) {
            val key = lead.splitPiece?.key
            val known = setWith(lead, items.filter { it.chatId == lead.chatId && it.splitPiece?.key == key })
            val found = try {
                find(lead, known).orEmpty()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                emptyList()
            }
            found.filter { have.add(it.id) }.forEach { extra += it }
        }
        return extra
    }

    /**
     * The best of several readings of one video's pieces: the one that plays furthest from the
     * first piece, then the one with most pieces; the earlier of two equal ones. Empty when none has any.
     */
    fun best(vararg candidates: List<MediaItem>?): List<MediaItem> =
        candidates.filterNotNull()
            .filter { it.isNotEmpty() }
            .maxWithOrNull(compareBy<List<MediaItem>> { report(it).playable }.thenBy { it.size })
            .orEmpty()

    /**
     * Whether a player opened on [fileName] looks for its pieces in the chat: any set [handed] over
     * (the grid's or Home's, maybe a window's worth), else a splitter's name beyond doubt, or a piece
     * with no video extension of its own ("Name.HEVC.001"), which never plays alone (Continue
     * watching, a link, a copy picked on a title's page). A lone "Name.part001.mkv" may be a whole
     * video, so it plays as one.
     */
    fun worthLookingUp(fileName: String, handed: List<MediaItem> = emptyList()): Boolean {
        if (handed.isNotEmpty() || numbered(fileName)?.number == 1 || maybeCutRar(fileName)) return true
        val piece = pieceOf(fileName) ?: return false
        return piece.certain || fileName.trim().substringAfterLast('.', "").lowercase() !in MediaText.VIDEO_EXTENSIONS
    }

    /**
     * What a player plays joined of the set it [found] ([best]), or empty when the video it was
     * opened on plays as the file it is. As [join] judges a listing, a set named like ordinary files
     * ([SplitPiece.certain] false) needs a second piece and its sizes known and cut alike:
     * "Name.001" alone, beside files of other sizes, or with a size unknown, is not a cut video.
     * One unsure name makes the whole set unsure.
     */
    fun forPlayer(found: List<MediaItem>): List<MediaItem> {
        val ordered = ordered(found)
        if (found.all { it.splitPiece?.certain == true }) return ordered
        return if (ordered.size >= 2 && ordered.all { it.sizeBytes > 0 } && !wholeVideos(ordered) && cutAlike(ordered)) found else emptyList()
    }

    /**
     * The pieces of [lead]'s video among [items] (the Downloads list, for a player with no
     * connection to search the chat), in order, [lead] among them; empty when [lead] is not a piece.
     */
    fun among(lead: MediaItem, items: List<MediaItem>): List<MediaItem> {
        val wanted = lead.splitPiece ?: return emptyList()
        val same = items.filter { it.chatId == lead.chatId && it.splitPiece?.key == wanted.key && it.id != lead.id }
        return ordered(setWith(lead, listOf(lead) + same))
    }

    private fun piece(base: String, digits: String, certain: Boolean, rar: Boolean = false): SplitPiece? {
        if (base.isBlank()) return null
        // 7z and the rest are never a video's pieces. A ZIP's are: its pieces join into the one
        // archive a stored video is played out of ([ZipArchive]). So are a RAR's ([rar]), cut as raw
        // bytes (`.rar.001`) or as a set's volumes (`.part1.rar`), but never old style volumes (`.r00`).
        val extension = base.substringAfterLast('.', "").lowercase()
        if (extension in ARCHIVES && extension != "zip" && !(rar && extension == "rar")) return null
        val number = digits.toIntOrNull() ?: return null
        return SplitPiece(base = base, number = number, certain = certain)
    }

    /** "001", "07": zero padded, the way splitters number so their pieces sort. */
    private fun padded(digits: String) = digits.length >= 2 && digits.first() == '0'

    /** "Name-001.mkv" or "Name.001.mkv": no space before the dash or dot, so "Show - 001.mkv", an episode's usual name, is not one. */
    private val DASH_NUMBER = Regex("""^(.*[^\s.-])[-.](0\d{2})\.([A-Za-z0-9]{2,4})$""")

    /** A year or a picture height standing on its own in a lower-cased name. */
    private val RELEASE_MARK = Regex("""(?<![a-z0-9])(19\d\d|20\d\d|480p|576p|720p|1080p|2160p|4k)(?![a-z0-9])""")

    /** "Name.part001", "Name.mkv.part7", "Name_part_03", "Name part001". */
    private val PART_SUFFIX = Regex("""^(.+?)([._\s-])part[._-]?(\d{1,4})$""", RegexOption.IGNORE_CASE)

    /** "Name.part1.rar", "Name.part01.rar": a volume of a RAR set. */
    private val RAR_PART = Regex("""^(.+?)[._\s-]part[._\s-]?(\d{1,4})\.rar$""", RegexOption.IGNORE_CASE)

    /** "Name.r00", "Name.r01": the later volumes of an old style set, whose first volume is "Name.rar". */
    private val OLD_RAR = Regex("""^(.+)\.r(\d{2})$""", RegexOption.IGNORE_CASE)

    /** "Movie_zip", "Movie zip", "Movie-rar": a ZIP or RAR whose dot became a separator. */
    private val ARCHIVE_WORD = Regex("""^(.+?)[_\s-](zip|rar)$""", RegexOption.IGNORE_CASE)

    /** "Name.part001.mkv". */
    private val PART_THEN_EXT = Regex("""^(.+?)[._\s-]part[._-]?(\d{3,4})\.([A-Za-z0-9]{2,4})$""", RegexOption.IGNORE_CASE)

    /** "Name.mkv.001", "Name.001", "Name.mkv.00". */
    private val NUMBER_EXT = Regex("""^(.+?)\.(\d{2,4})$""")

    private val ARCHIVES = setOf(
        "7z", "zip", "rar", "tar", "gz", "tgz", "bz2", "xz", "zst", "lz", "lzma", "cab", "arj", "lzh",
        "iso", "img", "exe", "apk",
    )

    /** ".7z.001", ".zip.002", ".part1.rar", ".r00", ".z01", ".rar". */
    private val ARCHIVE_VOLUME = Regex(
        """(\.|[_\s-])(7z|zip|rar|tar|gz|tgz|bz2|xz|zst)\.(part)?\d{1,4}$|[._\s-]part[._\s-]?\d{1,4}\.rar$|\.[rz]\d{2}$|\.(rar|7z|zip)$""",
    )

    private val SEPARATORS = Regex("""[._\s-]+""")
}
