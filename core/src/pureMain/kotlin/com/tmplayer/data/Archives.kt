package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * A compressed file posted in a chat: a ZIP, a RAR, a 7z or one of their volumes. Listed under a
 * chat's videos as something that cannot be played here, with the reason, so a chat that posts its
 * videos packed in archives does not read as a chat with nothing in it.
 */
@androidx.compose.runtime.Immutable
data class ArchiveFile(
    val chatId: Long,
    val messageId: Long,
    val fileId: Int,
    val fileName: String,
    val sizeBytes: Long,
    val date: Int,
    val kind: ArchiveKind,
    /** One volume of several (`name.part2.rar`, `name.7z.003`), which is never a whole archive. */
    val volume: Boolean = false,
    /** The name or the caption says a password is needed ("password: 1234"). */
    val locked: Boolean = false,
    /**
     * A volume not worth a row by itself (small, and its name says nothing of a video), kept so its set can
     * be judged as one ([Archives.listed]): the last part of a split RAR is often a fraction of the others.
     */
    val candidate: Boolean = false,
    /** A plain-named piece listed as a video too ([MediaText.isUnnamedPiece]): a row only while its set is one small piece. */
    val videoPiece: Boolean = false,
) {
    /** Why it is not played, in a sentence. */
    val reason: String get() = Archives.reason(this)

    /** The same reason as a value a test or a badge can switch on. */
    val why: ArchiveWhy get() = Archives.why(this)
}

/** What makes an archive a dead end for a player, in the order the row names it. */
enum class ArchiveWhy { Volume, Password, Huge, Compressed }

/** Which kind of archive, as far as the name says. */
enum class ArchiveKind(val label: String) {
    Zip("ZIP"),
    Rar("RAR"),
    SevenZip("7z"),
    /** A tarball or a single compressed stream: `.tar`, `.gz`, `.tgz`, `.bz2`, `.xz`, `.zst`. */
    Other("archive"),
}

object Archives {

    /**
     * The kind [fileName] (or, without a telling name, [mimeType]) is, or null for no archive. A
     * name that reads as a video ([MediaText.looksLikeVideo]) is never one, whatever its type says:
     * a sender's client types a raw piece of an MKV ("Name.HEVC.001") application/zip (TMP-5XBU).
     *
     * The cost, taken knowingly: a ZIP cut into pieces that drop the ".zip" ("Name.2160p.001") is
     * taken for a cut video, and its joined stream fails to open as one, where it was listed as a
     * ZIP that cannot be played. A ZIP's own signature would tell them apart, but it is in the
     * first piece's bytes, which a listing never reads. A name with ".zip" in it is a ZIP as before.
     */
    fun kindOf(fileName: String, mimeType: String = ""): ArchiveKind? {
        val name = fileName.trim().lowercase()
        return when {
            ZIP.containsMatchIn(name) -> ArchiveKind.Zip
            RAR.containsMatchIn(name) -> ArchiveKind.Rar
            SEVEN_ZIP.containsMatchIn(name) -> ArchiveKind.SevenZip
            OTHER.containsMatchIn(name) -> ArchiveKind.Other
            // A name that reads as a video or a piece of one is believed over the type (see above).
            MediaText.looksLikeVideo(fileName.trim(), "") -> null
            mimeType.lowercase() in ZIP_TYPES -> ArchiveKind.Zip
            mimeType.lowercase() in RAR_TYPES -> ArchiveKind.Rar
            mimeType.lowercase() == "application/x-7z-compressed" -> ArchiveKind.SevenZip
            else -> null
        }
    }

    /** One numbered volume of a split archive rather than a whole one. */
    fun isVolume(fileName: String): Boolean = VOLUME.containsMatchIn(fileName.trim().lowercase())

    /**
     * The short mark a row, a card or a selection wears for [fileName], one word or two on every
     * platform: "RAR", "ZIP", "7z", "Archive" (a tarball or one compressed stream), or, for one
     * piece of a video cut into parts, "Part 2 of 5" (the total from [total], else from the name when it
     * says "of 5", else just "Part 2"). Null for an ordinary file. Pure, and the one place the
     * words are chosen, so the phone, the television, the desktop and the web agree.
     */
    fun badge(fileName: String, total: Int? = null): String? {
        val name = fileName.trim()
        if (name.isEmpty()) return null
        // A RAR set's volume is named by its kind, as any archive is: its set is what the grid counts.
        SplitPieces.pieceOf(name)?.takeUnless { it.rarVolume }?.let { return partMark(it.number, total ?: ofTotal(name)) }
        kindOf(name)?.let { return label(it) }
        // "Name.Part 2 of 5.mkv": a film posted in parts, each a whole video with its own header.
        OF_TOTAL.find(MediaText.separated(name))?.let { match ->
            val number = match.groupValues[1].toIntOrNull()
            val of = match.groupValues[2].toIntOrNull()
            if (number != null && of != null) return partMark(number, of)
        }
        return null
    }

    /**
     * What a tile of [item] wears: a video cut into parts says how many ("5 parts", or "3 of 5
     * parts" when some are not in the chat), a lone ZIP its kind, a named part its place. Null for
     * an ordinary video. A piece the grid leaves as an ordinary file ([SplitPiece.certain] false) wears nothing.
     */
    fun badge(item: MediaItem): String? {
        if (item.pieces.isNotEmpty()) {
            val report = SplitPieces.report(item.pieces)
            return when {
                report.total < 2 -> null
                report.complete -> L.gridPartsCount(report.total)
                else -> L.gridBadgePartsHave(have = report.total - report.missing.size, total = report.total)
            }
        }
        if (item.splitPiece?.certain == false) return null
        return badge(item.fileName)
    }

    /**
     * [badge] for a tile. A [poster] card does not say how many parts a whole video came in, on
     * any platform: its corner is the quality's (the versions card and the version say the parts).
     * What stops it playing, a missing part or an archive, is still said, but a lone ZIP or RAR
     * that plays gives the corner to its quality where one is known.
     */
    fun tileBadge(item: MediaItem, poster: Boolean): String? {
        if (poster) {
            if (item.parts.size > 1) return null
            if (item.pieces.isNotEmpty() && SplitPieces.report(item.pieces).complete) return null
            if (item.pieces.isEmpty() && isLonePlayable(item.fileName) && FormatFacts.tileTag(item) != null) return null
        }
        return badge(item)
    }

    /** A whole ZIP or RAR, which a video plays out of: no volume or part of anything. */
    private fun isLonePlayable(fileName: String): Boolean =
        SplitPieces.pieceOf(fileName.trim()) == null && kindOf(fileName.trim()).let { it == ArchiveKind.Zip || it == ArchiveKind.Rar }

    /** The word for a kind of archive. */
    fun label(kind: ArchiveKind): String = if (kind == ArchiveKind.Other) L.gridBadgeArchive else kind.label

    private fun partMark(number: Int, total: Int?): String =
        if (total != null && total >= number && total in 2..MAX_PARTS) L.gridBadgePartOf(number = number, total = total) else L.gridPartNumber(number)

    private fun ofTotal(name: String): Int? = OF_TOTAL.find(MediaText.separated(name))?.groupValues?.get(2)?.toIntOrNull()

    /** More parts than this in a name is a number that means something else (a year, a size). */
    private const val MAX_PARTS = 999

    private val OF_TOTAL = Regex("""\bpart[\s._-]*(\d{1,3})[\s._-]*(?:of|/)[\s._-]*(\d{1,3})\b""", RegexOption.IGNORE_CASE)

    /**
     * The sentence a row carries. A volume needs all of its fellows, and every archive needs
     * unpacking before what is inside it can be played: TMPlayer streams a video straight from
     * Telegram, and a compressed file has to be read whole and unpacked first.
     */
    fun reason(file: ArchiveFile): String = when (why(file)) {
        ArchiveWhy.Volume -> L.gridArchiveVolumeReason(file.kind.label)
        ArchiveWhy.Password -> L.gridArchivePasswordReason(file.kind.label)
        ArchiveWhy.Huge -> L.gridArchiveHugeReason(file.kind.label)
        ArchiveWhy.Compressed -> L.gridArchiveReason(file.kind.label)
    }

    /** A volume is named first (it is never whole), then a password, then a size nobody opens in place. */
    fun why(file: ArchiveFile): ArchiveWhy = when {
        file.volume && !isFirstVolume(file.fileName) -> ArchiveWhy.Volume
        file.locked -> ArchiveWhy.Password
        file.sizeBytes >= HUGE_BYTES -> ArchiveWhy.Huge
        else -> ArchiveWhy.Compressed
    }

    /** The first piece of a numbered set (`.part1.rar`, `.zip.001`): told to open as it is, not to "open the first part". */
    private fun isFirstVolume(fileName: String): Boolean = SplitPieces.pieceOf(fileName)?.number == 1

    /** From here an archive is named as very large: TMPlayer never opens it, whatever kind it is. */
    const val HUGE_BYTES = 2L * 1024 * 1024 * 1024

    /** Without a release name, an archive this large is still taken for a video's box (a backup is smaller). */
    const val UNNAMED_VIDEO_BYTES = 500L * 1024 * 1024

    /**
     * Whether [fileName] is worth a row under a chat's videos: an archive named like a video
     * release (a resolution, an episode mark, a video extension inside) or as large as a video
     * could be. A phone backup, a mod pack or a photo archive stays out, and so does a ZIP the
     * chat already lists as a video ([MediaText.looksLikeVideoArchive]), which plays or says why
     * when opened.
     */
    fun worthListing(fileName: String, sizeBytes: Long, mimeType: String = ""): Boolean {
        val kind = kindOf(fileName, mimeType) ?: return false
        if ((kind == ArchiveKind.Zip || kind == ArchiveKind.Rar) && MediaText.looksLikeVideoArchive(fileName, sizeBytes)) return false
        if (sizeBytes >= UNNAMED_VIDEO_BYTES) return true
        val stem = fileName.trim().replace(SUFFIX, "")
        if (stem.isEmpty()) return false
        return stem.substringAfterLast('.', "").lowercase() in MediaText.VIDEO_EXTENSIONS ||
            MediaText.qualityTags(stem).isNotEmpty() || EpisodeCopies.markers(stem).isNotEmpty() ||
            MediaName.parse(stem).let { it.episode != null || it.season != null }
    }

    /**
     * Why a file handed to the player (a link, Continue watching, another app) is an archive it
     * cannot play, in the same sentence the listing carries ([reason]), or null when there is
     * nothing to say: not an archive, or a ZIP or a RAR the player opens and inspects itself
     * ([ZipArchive.inspect], a RAR set's volume with its set, [RarArchive.inspectVolumes]). An old
     * style RAR volume (`.r00`), a 7z, a tarball and a ZIP volume (`.z01`) are told apart from a
     * video by name, so the player says what the file is rather than failing to decode it.
     */
    fun blockedOnOpen(fileName: String, mimeType: String = "", sizeBytes: Long = 0, caption: String? = null): String? {
        val kind = kindOf(fileName, mimeType) ?: return null
        // A ZIP, or a RAR whole, cut as raw bytes (`.rar.001`) or one of a set (`.part1.rar`), opens in the player.
        if ((kind == ArchiveKind.Zip || kind == ArchiveKind.Rar) && opensAsContainer(fileName)) return null
        return reason(ArchiveFile(0, 0, 0, fileName, sizeBytes, 0, kind, volume = isVolume(fileName), locked = looksLocked(fileName, caption)))
    }

    /**
     * Whether [fileName] is a ZIP or a RAR the player opens to find a stored video in it: whole, cut
     * into raw byte pieces (`.zip.001`, `.rar.001`), or one volume of a RAR set (`.part1.rar`), which
     * plays with its set. Old style RAR volumes (`.r00`) and every other archive are not. One rule
     * for the phone, the television and the desktop.
     */
    fun opensAsContainer(fileName: String): Boolean {
        // "Name.r00" is the second volume: opened alone it starts elsewhere. The set opens by its "Name.rar".
        if (fileName.trim().matches(OLD_VOLUME)) return false
        val base = SplitPieces.baseOf(fileName.trim())
        return base.endsWith(".zip", ignoreCase = true) || base.endsWith(".rar", ignoreCase = true)
    }

    /** Whether a name or a caption says a password is needed. */
    fun looksLocked(vararg texts: String?): Boolean = texts.any { it != null && PASSWORD.containsMatchIn(MediaText.separated(it)) }

    /**
     * What a listing shows of the archives it has gathered: every one worth a row alone, and the volumes
     * kept as candidates ([ArchiveFile.candidate]) whose set is worth one together. A split archive is one
     * thing: `Name.part1.rar` to `Name.part4.rar` are judged by the set's total size ([UNNAMED_VIDEO_BYTES])
     * or by any part that is named like a video, so a small last part (a 187 MB part 4 beside three of a
     * gigabyte) is never lost to the size a single part is held to. A candidate alone is not listed.
     */
    fun listed(all: List<ArchiveFile>): List<ArchiveFile> {
        if (all.none { it.candidate || it.videoPiece }) return all
        val sets = all.groupBy { setKey(it.fileName) }
        return all.filter { file ->
            if (!file.candidate && !file.videoPiece) return@filter true
            val set = sets.getValue(setKey(file.fileName))
            // Two such pieces, or one as large as a video, are a video in the list above.
            if (file.videoPiece &&
                (file.sizeBytes >= MediaText.UNNAMED_SET_PIECE_BYTES || set.count { it.videoPiece } > 1)
            ) {
                return@filter false
            }
            if (!file.candidate) return@filter true
            set.any { !it.candidate } || set.sumOf { it.sizeBytes.coerceAtLeast(0) } >= UNNAMED_VIDEO_BYTES
        }
    }

    /** The name the parts of one split archive share: the volume's own suffix taken off, case folded. */
    fun setKey(fileName: String): String = fileName.trim().replace(SUFFIX, "").lowercase()

    /** Newest first and each message once, as a listing gathers pages of them. */
    fun merge(listed: List<ArchiveFile>, more: List<ArchiveFile>): List<ArchiveFile> =
        if (more.isEmpty()) listed
        else (listed + more).distinctBy { it.chatId to it.messageId }.sortedWith(ChatTimeline.ARCHIVES_NEWEST_FIRST)

    /** The archive's own suffixes, volumes included, taken off to read the name of what is inside. */
    private val SUFFIX = Regex(
        """(\.(7z|zip|rar|tar|gz|tgz|bz2|xz|zst)(\.\d{1,4})?|[_\s-](zip|rar)\.\d{1,4}|[._\s-]part[._\s-]?\d{1,4}\.rar|\.[rz]\d{2})$""",
        RegexOption.IGNORE_CASE,
    )
    private val OLD_VOLUME = Regex(""".+\.r\d{2}""", RegexOption.IGNORE_CASE)
    private val PASSWORD = Regex("""\b(password|passwd|pwd|pass\s*[:=])""", RegexOption.IGNORE_CASE)

    private val ZIP = Regex("""\.zip$|[._\s-]zip\.\d{1,4}$|\.z\d{2}$""")
    private val RAR = Regex("""\.rar$|[._\s-]rar\.\d{1,4}$|[._\s-]part[._\s-]?\d{1,4}\.rar$|\.r\d{2}$""")
    private val SEVEN_ZIP = Regex("""\.7z$|\.7z\.\d{1,4}$""")
    private val OTHER = Regex("""\.(tar|gz|tgz|bz2|xz|zst)$|\.(tar|gz|tgz|bz2|xz|zst)\.\d{1,4}$""")
    private val VOLUME = Regex("""\.(7z|zip|rar|tar|gz|tgz|bz2|xz|zst)\.\d{1,4}$|[_\s-](zip|rar)\.\d{1,4}$|[._\s-]part[._\s-]?\d{1,4}\.rar$|\.[rz]\d{2}$""")
    private val ZIP_TYPES = setOf("application/zip", "application/x-zip-compressed")
    private val RAR_TYPES = setOf("application/x-rar-compressed", "application/vnd.rar", "application/x-rar")
}
