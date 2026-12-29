package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * What a file name, a MIME type and a caption say about a video, with no TDLib in it: which files
 * are videos, how sharp a name says one is, which names a camera made up, and the caption with a
 * channel's boilerplate taken off. [MediaMapper] reads TDLib's messages with these on Android and
 * the desktop; the web player runs the same rules as a compiled module.
 */
object MediaText {

    /**
     * Text from outside as one safe line: line breaks and runs of space as one, control characters,
     * zero width marks and the characters that turn the reading direction around dropped, cut to
     * [max] at a whole character. Null when nothing is left.
     */
    fun oneLine(raw: String?, max: Int): String? {
        if (raw.isNullOrEmpty()) return null
        val out = StringBuilder()
        var space = false
        for (c in raw.take(max * 4)) {
            when {
                c.isWhitespace() -> space = out.isNotEmpty()
                c.isISOControl() || c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' ||
                    c in '\u2060'..'\u2069' || c == '\u061C' || c == '\uFEFF' -> Unit
                else -> {
                    if (space) out.append(' ')
                    space = false
                    out.append(c)
                }
            }
            if (out.length > max) break
        }
        var end = minOf(out.length, max)
        if (end > 0 && out[end - 1].isHighSurrogate()) end--
        return out.substring(0, end).trimEnd().ifEmpty { null }
    }

    /** Container formats Media3 can demux, plus the ones NextLib's decoders cover. */
    val VIDEO_EXTENSIONS = setOf(
        "mkv", "mp4", "m4v", "avi", "mov", "webm", "ts", "m2ts", "mts",
        "flv", "wmv", "mpg", "mpeg", "3gp", "ogv", "divx", "vob", "asf", "rmvb",
        "m2v", "mpe", "f4v", "3g2", "ogm", "rm", "mk3d", "tp", "trp", "wtv", "mxf",
    )

    /** Whether [item] is a round video message, which lists draw in a circle. */
    fun isRound(item: MediaItem): Boolean = item.width > 0 && item.width == item.height && item.fileName.isEmpty() && item.title == L.mediaRoundVideo

    /**
     * An album's caption is written under one of its videos, usually the first, and the others
     * arrive with none. Each video of [items] without a caption takes its album's, so a member
     * named only "video.mp4" still reads as the show the caption names.
     */
    fun shareAlbumCaptions(items: List<MediaItem>): List<MediaItem> {
        if (items.none { it.albumId != 0L && it.caption.isBlank() }) return items
        val captions = items.filter { it.albumId != 0L && it.caption.isNotBlank() }
            .groupBy { it.albumId }
            .mapValues { (_, members) -> members.minBy { it.messageId }.caption }
        return items.map { item ->
            val shared = captions[item.albumId]
            if (item.albumId != 0L && item.caption.isBlank() && shared != null) item.copy(caption = shared) else item
        }
    }

    /** [sizeBytes] is the file's, 0 when unknown: what a name with no extension, or a tiny `.ts`, is judged by. */
    fun looksLikeVideo(fileName: String, mimeType: String, sizeBytes: Long = 0): Boolean {
        // A space or an invisible mark after the name hides its extension.
        val name = if (fileName.any { isInvisible(it) }) fileName.filterNot { isInvisible(it) }.trim() else fileName.trim()
        // An archive's volumes are never a video, whatever a sender's client called them.
        if (SplitPieces.isArchiveVolume(name)) return false
        val extension = name.substringAfterLast('.', "").lowercase()
        // TypeScript code is ".ts" too, and a transport stream is never this small.
        if (extension == "ts" && sizeBytes in 1 until MIN_TS_BYTES) return false
        if (mimeType.startsWith("video/", ignoreCase = true)) return true
        // Plenty of uploads arrive as application/octet-stream; fall back to the extension.
        if (extension in VIDEO_EXTENSIONS) return true
        if (sizeBytes >= MIN_BARE_VIDEO_BYTES && (mimeType.isEmpty() || mimeType.equals("application/octet-stream", ignoreCase = true)) &&
            hasNoExtension(name, extension) &&
            // Read with an extension on, or "S01E05" at the end is taken for the extension.
            (qualityTags(name).isNotEmpty() || MediaName.parse("$name.mkv").episode != null)
        ) {
            return true
        }
        // A piece of a video cut into byte pieces, which carries no media extension of its own:
        // "Name.mkv.001", or "Name.part001" where the name says it is a release (2160p, HEVC).
        val piece = SplitPieces.pieceOf(name) ?: return false
        val inner = piece.base.substringAfterLast('.', "").lowercase()
        return inner in VIDEO_EXTENSIONS || EpisodeCopies.markers(piece.base).isNotEmpty() || qualityTags(piece.base).isNotEmpty()
    }

    private fun isInvisible(c: Char): Boolean = c.isISOControl() || c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' ||
        c in '\u2060'..'\u2069' || c == '\u061C' || c == '\uFEFF' || c == '\u00AD' || c == '\u180E' || c == '\u3164' || c == '\u2800'

    /**
     * Whether what follows the last dot is no file extension at all but the end of the name: nothing,
     * words, a sign, "1" of "DDP5.1", or a release's own word ("...1080p.WEB"). Anything that could be
     * an extension (".apk", ".pdf", ".zip") is taken for one.
     */
    private fun hasNoExtension(name: String, extension: String): Boolean =
        '.' !in name || extension.length > 5 || extension.any { !it.isLetterOrDigit() } ||
            (extension.length <= 2 && extension.all { it.isDigit() }) || extension in NAME_ENDINGS

    private val NAME_ENDINGS = setOf("2160p", "1080p", "720p", "480p", "4k", "uhd", "x264", "x265", "hevc", "h264", "h265", "web", "hdr", "aac")

    /** Under this a ".ts" file that states no length is source code. */
    const val MIN_TS_BYTES = 256L * 1024

    /** A file with no extension has to be this large, and named like an episode or a quality. */
    const val MIN_BARE_VIDEO_BYTES = 100L * 1024 * 1024

    /** The smallest plain `.zip` that is a video in a box: phone backups and mod zips are smaller or unnamed like a release. */
    const val MIN_ZIP_VIDEO_BYTES = 100L * 1024 * 1024
    const val UNNAMED_SET_PIECE_BYTES = 700L * 1024 * 1024
    const val UNNAMED_LATER_PIECE_BYTES = 150L * 1024 * 1024

    /**
     * Whether a document is a video kept in a ZIP or a RAR, to be played out of it ([ZipArchive],
     * [RarArchive]): the pieces of a split archive (`Name.1080p.zip.001`, `.002`, which join like
     * any cut video), or one `.zip` or `.rar` as large as a video whose name reads like a release (a resolution, an episode
     * mark, a video extension inside). Anything else in a chat (a backup, a Magisk module, an OTA
     * zip, a photo pack) stays out of the grid, as it always did.
     *
     * Whether the video inside can play is not known from the name: a stored (uncompressed) one
     * streams, a compressed one is told so when opened.
     */
    fun looksLikeVideoArchive(fileName: String, sizeBytes: Long): Boolean = looksLikeVideoArchive(fileName, sizeBytes, byNameOnly = false)

    /** [byNameOnly]: only a name that reads like a release counts, as for choosing between a file name and its caption. */
    private fun looksLikeVideoArchive(fileName: String, sizeBytes: Long, byNameOnly: Boolean): Boolean {
        val name = fileName.trim()
        if (name.isEmpty()) return false
        // An old style volume (`.r00`) is a row of its own among the archives, as before.
        if (name.length > 4 && name[name.length - 3] in "rR" && name[name.length - 4] == '.' && name.takeLast(2).all { it.isDigit() }) return false
        val piece = SplitPieces.pieceOf(name)
        // "Name.001": Telegram drops ".zip" off a long name, so the number alone lists it, and the
        // first bytes say what it is. [SplitPieces.join] leaves out what turns out to be no set.
        if (piece != null && !piece.certain && !byNameOnly && name.last().isDigit()) {
            return piece.base.isNotBlank() && !isAudioPack(piece.base) && !hasNonVideoWord(piece.base)
        }
        // A volume of a release-named RAR set (`.part1.rar`) is a piece of one video, listed through its piece branch; a lone volume of any other name is no archive of one video.
        val whole = name.endsWith(".zip", ignoreCase = true) || (name.endsWith(".rar", ignoreCase = true) && !RAR_VOLUME.containsMatchIn(name))
        val base = when {
            piece != null && (piece.base.endsWith(".zip", ignoreCase = true) || piece.base.endsWith(".rar", ignoreCase = true)) -> piece.base
            whole -> name
            else -> return false
        }
        val stem = base.dropLast(4)
        if (stem.isBlank()) return false
        // An album or a soundtrack in a ZIP ("..._Original_Motion_Picture_Soundtrack_AMAZON_UHD.zip") reads like a
        // release by its source and quality words and has no video in it. A release name that carries a real
        // resolution or a video extension is kept even when it has one of these words.
        if (isAudioPack(stem)) return false
        val release = isReleaseName(stem)
        if (!release) {
            if (byNameOnly) return false
            // A name like nothing ("Family Trip (2025).part1.rar", a hash, a bare title) is taken by size: a whole
            // archive of UNNAMED_SET_PIECE_BYTES or more, a piece of UNNAMED_LATER_PIECE_BYTES or more (a lone
            // small one is left out again by [SplitPieces.join]). A photo, document, audio or system update word
            // keeps it out. Whether the video inside is stored is read from its headers when it is opened.
            if (hasNonVideoWord(stem)) return false
            return sizeBytes >= if (piece == null) UNNAMED_SET_PIECE_BYTES else UNNAMED_LATER_PIECE_BYTES
        }
        // A piece of a numbered set is one whatever its size (the last is the remainder); a lone
        // archive has to be as large as a video to be taken for one.
        return piece != null || sizeBytes >= MIN_ZIP_VIDEO_BYTES
    }

    private fun isReleaseName(stem: String): Boolean =
        stem.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS ||
            qualityTags(stem).isNotEmpty() || EpisodeCopies.markers(stem).isNotEmpty()

    /**
     * A piece of a ZIP or RAR whose name says nothing (a hash, a bare title) and no word of which
     * says photos, audio or a backup. Of any size: the set's total says whether it is a video
     * ([SplitPieces.join]), so a small last part is never lost.
     */
    fun isUnnamedPiece(fileName: String, sizeBytes: Long): Boolean {
        val piece = SplitPieces.pieceOf(fileName.trim()) ?: return false
        val boxed = piece.base.endsWith(".zip", ignoreCase = true) || piece.base.endsWith(".rar", ignoreCase = true)
        if (!boxed || sizeBytes < 0) return false
        val stem = piece.base.dropLast(4)
        return stem.isNotBlank() && !isReleaseName(stem) && !isAudioPack(stem) && !hasNonVideoWord(stem)
    }

    /** What a chat lists as a video out of an archive: [looksLikeVideoArchive], or a part its set speaks for. */
    fun listsAsVideoArchive(fileName: String, sizeBytes: Long): Boolean =
        looksLikeVideoArchive(fileName, sizeBytes) || isUnnamedPiece(fileName, sizeBytes)

    /** An unnamed piece under the size that is taken for a video's on its own, not yet joined: never a card by itself. */
    fun isSmallSetPiece(item: MediaItem): Boolean = item.pieces.isEmpty() && item.sizeBytes < UNNAMED_LATER_PIECE_BYTES &&
        isUnnamedPiece(item.fileName, item.sizeBytes)

    /** An [isUnnamedPiece] too small to be a video where it is the only one of its set. */
    fun isSmallUnnamedPiece(fileName: String, sizeBytes: Long): Boolean =
        sizeBytes < UNNAMED_SET_PIECE_BYTES && isUnnamedPiece(fileName, sizeBytes)

    /**
     * The name a ZIP or RAR (or one piece of a split one) goes by in the listing.
     *
     * File hosts and re-uploaders rename the file to a hash or a site tag
     * (`GDFlix.com cc7d3ef76033c94781e11.zip.003`) and keep the release name in the caption
     * (`Hope 2026 1080p AMZN WEB-DL [Hindi AAC 2.0] H.265 (KyoGo-Mack).zip.003`). Read by the file
     * name alone these pieces look like a backup and are listed as archives that cannot be played.
     * So when the file name reads like no release, and the caption's first line ends in the very
     * same archive suffix and does read like one, that line is the name. Anything else keeps the
     * file name: a caption is somebody's text, so it is only believed for a shape this exact.
     */
    fun archiveName(fileName: String, caption: String?): String {
        val full = fullName(fileName, caption)
        if (full != fileName) return full
        val name = fileName.trim()
        if (name.isEmpty() || caption.isNullOrBlank()) return fileName
        val suffix = ARCHIVE_SUFFIX.find(name)?.value ?: return fileName
        if (looksLikeVideoArchive(name, Long.MAX_VALUE, byNameOnly = true)) return fileName
        val line = captionOf(caption).lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return fileName
        if (line.length > MediaName.MAX_NAME_CHARS) return fileName
        if (line.endsWith(suffix, ignoreCase = true)) {
            return if (looksLikeVideoArchive(line, Long.MAX_VALUE, byNameOnly = true)) line else fileName
        }
        // A whole zip or rar also takes a line with no suffix that says a quality or an episode. Never
        // a piece: pieces captioned apart would no longer be one set.
        if (SplitPieces.pieceOf(name) != null) return fileName
        val names = qualityTags(line).isNotEmpty() || MediaName.parse(line).episode != null
        if (!names || hasNonVideoWord(line) || hasNonVideoWord(name.dropLast(suffix.length))) return fileName
        return line + suffix
    }

    /** A name with a stem this long was likely cut: Telegram keeps about 60 to 64 characters. */
    const val CUT_STEM_CHARS = 56

    /** Letters and digits a cut stem has to keep before a caption's line can be compared with it. */
    private const val CUT_STEM_LETTERS = 24

    /** Whether [fileName]'s stem is long enough to have been cut. No regex: asked of every name. */
    fun looksCut(fileName: String): Boolean = fileName.trim().lastIndexOf('.') >= CUT_STEM_CHARS

    /**
     * The whole name of a file Telegram cut, taken from the caption, or [fileName] as it is. Upload
     * bots write the full old name there, so it gives back the part number, the episode, the
     * languages and the quality.
     *
     * A caption is somebody's text, so the rule is narrow. The name without its endings (".mkv",
     * ".zip", ".003") has to be cut length and hold [CUT_STEM_LETTERS] letters and digits. One of the
     * first [CUT_CAPTION_LINES] lines, with or without a sign or a label in front, has to start with
     * those letters and go on; the last two may differ, since a cut puts "9." where "9.1" was. Its
     * extension may be missing. The endings are always the file's own.
     */
    fun fullName(fileName: String, caption: String?): String {
        if (caption.isNullOrBlank() || !looksCut(fileName)) return fileName
        val name = fileName.trim()
        val bare = withoutEndings(name)
        val endings = name.substring(bare.length)
        val stem = folded(bare)
        if (endings.isEmpty() || stem.length < CUT_STEM_LETTERS) return fileName
        for (raw in captionOf(caption).lineSequence().filter { it.isNotBlank() }.take(CUT_CAPTION_LINES)) {
            val line = oneLine(raw, MediaName.MAX_NAME_CHARS + 1) ?: continue
            if (line.length > MediaName.MAX_NAME_CHARS) continue
            for (candidate in candidates(line)) {
                // A file that names no piece keeps the line's own ("X.part001.mkv").
                val whole = if (SplitPieces.pieceOf(name) != null) withoutEndings(candidate) else withoutExtension(candidate)
                if ('/' in whole || '\\' in whole) continue
                // A line of bars with no extension lists a cast, it does not name a file.
                if ('|' in whole && !candidate.endsWith(endings, ignoreCase = true)) continue
                // An archive's line says nothing of a video of another kind.
                if (ARCHIVE_SUFFIX.containsMatchIn(candidate) && !candidate.endsWith(endings, ignoreCase = true)) continue
                // Cheap first: a line that opens on another letter is not this name.
                val opening = whole.firstOrNull { it.isLetterOrDigit() } ?: continue
                if (opening.lowercaseChar() != stem[0]) continue
                val letters = folded(whole)
                if (letters.length < stem.length || (letters.length == stem.length && candidate.length <= name.length)) continue
                if (!letters.regionMatches(0, stem, 0, stem.length - CUT_SLACK)) continue
                val full = whole.trimEnd() + endings
                // The letters that may differ never make it another episode.
                if (!letters.startsWith(stem) && otherNumbers(name, full)) continue
                // A line that ends the way the file does is whole, with its inner ".zip" too.
                return if (candidate.endsWith(endings, ignoreCase = true)) candidate else full
            }
        }
        return fileName
    }

    /** [line] as it is, without the sign in front, and without a label ("File name :", in any language). */
    private fun candidates(line: String): List<String> {
        var start = 0
        while (start < line.length && !line[start].isLetterOrDigit() && line[start] != '[' && line[start] != '(') {
            start++
        }
        val unsigned = line.substring(start)
        val colon = unsigned.indexOfFirst { it == ':' || it == '：' }
        return if (colon in 1..LABEL_CHARS) listOf(unsigned, unsigned.substring(colon + 1).trim()) else listOf(unsigned)
    }

    private fun otherNumbers(name: String, full: String): Boolean {
        val cut = MediaName.parse(name)
        if (cut.episode == null) return false
        val whole = MediaName.parse(full)
        return whole.episode != cut.episode || whole.season != cut.season
    }

    /** [name] without every ending at its end: video extensions, ".zip", ".rar", ".7z", ".003", ".part01". */
    private fun withoutEndings(name: String): String {
        var end = name.length
        while (true) {
            val dot = name.lastIndexOf('.', end - 1)
            if (dot <= 0) break
            val ending = name.substring(dot + 1, end).lowercase()
            val known = ending in VIDEO_EXTENSIONS || ending == "zip" || ending == "rar" || ending == "7z" ||
                (ending.length in 2..4 && ending.all { it in '0'..'9' } && ending.startsWith('0')) ||
                (ending.startsWith("part") && ending.length in 5..8 && ending.drop(4).all { it in '0'..'9' })
            if (!known) break
            end = dot
        }
        return name.substring(0, end)
    }

    private fun withoutExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return name
        val ending = name.substring(dot + 1).lowercase()
        return if (ending in VIDEO_EXTENSIONS || ending == "zip" || ending == "rar" || ending == "7z") name.substring(0, dot) else name
    }

    private fun folded(text: String): String = buildString {
        for (c in text) if (c.isLetterOrDigit()) append(c.lowercaseChar())
    }

    private const val CUT_CAPTION_LINES = 8
    private const val CUT_SLACK = 2
    private const val LABEL_CHARS = 30

    /** Words that make an archive name an album, not a video: the whole word between separators, `_` and `.` included. */
    private val AUDIO_WORDS = setOf(
        "soundtrack", "ost", "album", "albums", "discography", "songs", "flac", "mp3", "wav", "alac", "dsd",
        "lossless", "kbps", "playlist",
    )

    /** An archive name that is an album: an audio word, and nothing that says video (a resolution in pixels, a video extension). UHD alone does not: albums carry it too. */
    private fun isAudioPack(stem: String): Boolean {
        val words = stem.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        if (words.none { it in AUDIO_WORDS }) return false
        if (words.any { it in VIDEO_EXTENSIONS }) return false
        return !Regex("""\b(2160p|1080p|720p|480p)\b""", RegexOption.IGNORE_CASE).containsMatchIn(separated(stem))
    }

    /** Words that say an unnamed archive holds photos, documents or audio, whatever its size. */
    private val NON_VIDEO_WORDS = setOf(
        "photo", "photos", "picture", "pictures", "pics", "images", "image", "wallpapers", "scans", "scan",
        "document", "documents", "docs", "doc", "pdf", "ebook", "ebooks", "books", "backup", "backups",
        "music", "audio", "audiobook", "mp3", "flac", "soundtrack", "ost", "album", "songs",
        // Phone updates and mods, which are large and named like nothing too.
        "ota", "rom", "roms", "firmware", "flashable", "signed", "unofficial", "magisk", "installer", "setup",
        "takeout", "gapps", "recovery", "obb",
    )

    private fun hasNonVideoWord(stem: String): Boolean {
        val lower = stem.lowercase()
        // Apps write their backups' names without a separator ("NotesBackup_20260930").
        return "backup" in lower || lower.split(Regex("[^a-z0-9]+")).any { it in NON_VIDEO_WORDS || it in AUDIO_WORDS }
    }

    private val ARCHIVE_SUFFIX = Regex("""\.(zip|rar)(\.\d{1,4})?$""", RegexOption.IGNORE_CASE)

    private val RAR_VOLUME = Regex("""[._\s-]part[._\s-]?\d{1,4}\.rar$""", RegexOption.IGNORE_CASE)

    /**
     * The one marker worth a badge: how sharp the file is.
     *
     * Descriptive file names put this in the name and nowhere else; the container would have to be
     * opened to learn it otherwise, which is not worth a download per tile. Deliberately only
     * resolution: codec and dynamic range tell somebody choosing what to watch nothing they can
     * act on, and a tile wearing three badges is harder to read than one wearing the badge that
     * decides anything.
     */
    fun qualityTags(fileName: String?): List<String> = everyQualityTag(fileName).take(1)

    /** Every resolution the name carries, the highest first: "4K.Remastered.1080p" has two. */
    fun everyQualityTag(fileName: String?): List<String> {
        val name = separated(fileName?.lowercase() ?: return emptyList())
        return listOfNotNull(
            "4K".takeIf { RESOLUTION_4K.containsMatchIn(name) },
            "1080p".takeIf { name.contains("1080p") || name.contains("1080i") || (BARE_1080.containsMatchIn(name) && RELEASE_WORDS.containsMatchIn(name)) },
            "720p".takeIf { name.contains("720p") || (BARE_720.containsMatchIn(name) && RELEASE_WORDS.containsMatchIn(name)) },
            "SD".takeIf { name.contains("480p") || name.contains("360p") },
        )
    }

    /**
     * [text] with "_" as the gap between words that it is in a file name. `\b` and `\w` count it
     * as a letter, so a whole word pattern is run over this and not over the name as written.
     */
    internal fun separated(text: String): String = text.replace('_', ' ')

    private val RESOLUTION_4K = Regex("""\b(2160p|4k|uhd)\b""")

    /**
     * "HDRip - 1080.mkv": the height with its "p" left off, which some uploaders do. Only as a
     * word of its own, so a 1920x1080 or a bitrate with digits round it is not read as one.
     */
    private val BARE_1080 = Regex("""(?<![\w])1080(?![\w])""")
    private val BARE_720 = Regex("""(?<![\w])720(?![\w])""")

    /**
     * Only a release names its height bare, "HDRip - 1080". Without one of these beside it the
     * number is an episode: anime run to four figures, and "One Piece - 1080" is not a 1080p file.
     */
    private val RELEASE_WORDS = Regex("""(rip|web|blu-?ray|x26[45]|h\.?26[45]|hevc|avc|aac|hq)""")

    /** A name a person chose beats a caption, a caption beats a made-up name, and either beats nothing. */
    fun displayTitle(fileName: String?, caption: String?, fallback: String): String {
        val name = fileName?.trim().orEmpty()
        val firstCaptionLine = captionOf(caption).lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        // A name a phone or Telegram made up says nothing a viewer can choose by, and the caption
        // the poster wrote under it usually does: "Episode 5, The Storm" over VID_20241013_1200.
        if (name.isNotEmpty() && !(isGenericName(name) && firstCaptionLine.isNotEmpty())) return name
        if (firstCaptionLine.isNotEmpty()) return firstCaptionLine.take(TITLE_MAX)
        return fallback
    }

    /**
     * Whether [fileName] is one a camera, a messenger or a screen recorder chose rather than a
     * person: `VID_20241013_120000.mp4`, `video_2024-10-13_12-00-00.mp4`, `IMG_1234.MOV`,
     * `PXL_20240101_093000.mp4`, `VID-20240101-WA0001.mp4`, `video.mp4`, a bare number or a hash.
     * A release name such as `1917.2019.1080p.mkv` carries words or tags and is never one.
     */
    fun isGenericName(fileName: String): Boolean {
        val shown = fileName.trim().substringBeforeLast('.').trim()
        val base = shown.lowercase()
        if (base.isEmpty()) return true
        // A story saved from Instagram is named by its media id: "AQN" or "AQO" and sixty random characters.
        if (INSTAGRAM_ID.matches(shown) || (shown.length >= 16 && looksLikeAnId(shown))) return true
        // "Th.mp4": a Latin name of one or two letters and nothing else says nothing a viewer can choose by
        // (a two character title in another script, "鬼滅", is a real one and stays).
        if (base.length <= 2 && base.all { it in 'a'..'z' }) return true
        if (hashName(shown) != null) return true
        return GENERIC_NAMES.any { it.matches(base) }
    }

    /**
     * A name that is a short hash, with an episode number before it or not ("52 356d77", "49_19d1d2",
     * "f16e1c"): what a bot or a file host leaves when it renames a file. Gives the episode number
     * (0 when the name has none) or null when the name is anything else. [stem] has no extension.
     */
    internal fun hashName(stem: String): Int? {
        val match = HASH_NAME.matchEntire(stem.trim()) ?: return null
        if (!isHashToken(match.groupValues[2])) return null
        return match.groupValues[1].toIntOrNull() ?: 0
    }

    /** The episode a file named by a number and a hash carries (52 for "52 356d77.mp4"), or null for any other name. */
    fun hashEpisode(fileName: String): Int? = hashName(fileName.trim().substringBeforeLast('.'))?.takeIf { it > 0 }

    /**
     * One word of 6 to 15 hexadecimal characters with at least a digit and a letter, which is no
     * episode mark ("e01e02", "s01e02") and no codec or size tag: "356d77", "19d1d2", "f16e1c".
     */
    fun isHashToken(word: String): Boolean {
        if (word.length !in 6..15 || !word.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return false
        if (word.none { it.isDigit() } || word.none { it.isLetter() }) return false
        // At least 2 digits (a real hash may hold a single letter: "356d77"), so "Dec2023" and "Feb2024" (a month and a year) are no hash.
        if (word.count { it.isDigit() } < 2) return false
        if (MONTH_YEAR.matches(word)) return false
        return !EPISODE_TOKEN.matches(word)
    }

    private val MONTH_YEAR = Regex("""(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)\d{2,4}""", RegexOption.IGNORE_CASE)

    private val HASH_NAME = Regex("""(?:(\d{1,4})[ _.-]+)?([0-9a-fA-F]{6,15})""")
    private val EPISODE_TOKEN = Regex("""(s\d+)?(e\d+){1,3}""", RegexOption.IGNORE_CASE)

    /**
     * One word that is a random id and no word of any language: [MIN_ID_LENGTH] or more letters, digits
     * and "+", with both a digit and a letter, and the kind of character (capital, small, digit,
     * sign) changing at least every second character ("Kbojw2D5PqBTOgAZ", a YouTube id, a post's id).
     * "WhatsAppVideo2024" and "Lantara2025" change far less often and are not ids.
     */
    fun looksLikeAnId(word: String): Boolean {
        if (word.length < MIN_ID_LENGTH || !word.all { it.isLetterOrDigit() || it == '+' }) return false
        if (word.none { it.isDigit() } || word.none { it.isLetter() }) return false
        fun kind(char: Char) = when {
            char.isDigit() -> 0
            char.isUpperCase() -> 1
            char.isLetter() -> 2
            else -> 3
        }
        // A hash: sixteen or more hexadecimal digits, which change case and kind too seldom to show.
        if (word.length >= 16 && word.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return true
        val changes = word.zipWithNext().count { (a, b) -> kind(a) != kind(b) }
        return changes * 2 >= word.length
    }

    private const val MIN_ID_LENGTH = 11

    /**
     * Whether [title] is one of the words a phone, a messenger or a downloader names a file by
     * ("video.mp4", "clip", "recording"): a name of no video, so no poster is asked for it. Only
     * such a bare word, and only with no year: "Clip (2019)" still names a film.
     */
    fun isGenericTitleWord(title: String, year: Int?): Boolean =
        year == null && title.trim().lowercase() in GENERIC_TITLE_WORDS

    private val GENERIC_TITLE_WORDS = setOf("video", "videos", "vid", "clip", "clips", "file", "files", "recording", "recordings", "download", "downloads", "media")

    /**
     * The first line of the caption that is not the title already, for a second line under it.
     * Null when the caption has nothing more to say.
     */
    fun captionLine(item: MediaItem, repeated: Set<String> = emptySet()): String? =
        item.caption.lineSequence().map { it.trim() }
            .firstOrNull {
                it.isNotEmpty() && !it.equals(item.title.trim(), ignoreCase = true) && it.lowercase() !in repeated
            }

    /**
     * Caption lines a chat puts under most of its posts, lowercased: a channel's signature, a
     * "New every Friday", a quality note. Shown under every row they would read as part of each
     * video and tell none of them apart, so [captionLine] skips them. A line counts once it is on
     * at least three posts and on at least [REPEAT_SHARE] of the ones listed.
     */
    fun repeatedCaptionLines(items: List<MediaItem>): Set<String> {
        if (items.size < MIN_REPEATS) return emptySet()
        val counts = HashMap<String, Int>()
        for (item in items) {
            // Read once per item ([MediaItem.captionLines]): every listing and build of Home counts them.
            item.captionLines.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        }
        val needed = maxOf(MIN_REPEATS, (items.size * REPEAT_SHARE).toInt())
        return counts.filterValues { it >= needed }.keys
    }

    private const val MIN_REPEATS = 3
    private const val REPEAT_SHARE = 0.4

    /**
     * The caption with the channel's boilerplate taken off and kept short: it is read for an
     * episode and shown as a synopsis, never as a whole post.
     *
     * A line that is nothing but links, @mentions and #hashtags, or one of those behind "Join" or
     * "Subscribe", is the channel advertising itself under every post. It says nothing about the
     * video, and as a synopsis or a title it would be the same line on every tile.
     */
    fun captionOf(text: String?): String {
        if (text.isNullOrBlank()) return ""
        return text.lineSequence()
            .map { it.trimEnd() }
            .filterNot { isBoilerplate(it) }
            .joinToString("\n")
            .replace(BLANK_RUN, "\n\n")
            .trim()
            .take(CAPTION_MAX)
    }

    /**
     * The caption as a detail page's overview, or null when it says nothing the page does not.
     *
     * Channels often post a file's own facts as its caption: "FILE NAME : Pulimada 1080P ...",
     * "Size: 1.4 GB", "Quality - 1080p". The page lists those facts in its details block, and the
     * same words a second time where an overview goes read as clutter. So a line that is one of
     * those facts ("key: value" with a key from [FACT_KEYS], an emoji or bullet in front allowed),
     * a line that is only the file name or the title again, and the channel's links and hashtags
     * ([captionOf]) are taken off. Anything else is the poster's own words and stays.
     */
    fun overviewOf(caption: String?, fileName: String?, title: String?): String? {
        val text = captionOf(caption)
        if (text.isEmpty()) return null
        val repeats = buildSet {
            fileName?.let { name ->
                add(plainWords(name))
                add(plainWords(stripVideoExtension(name)))
                add(plainWords(name.substringBeforeLast('.', name)))
            }
            title?.let { add(plainWords(it)) }
        }.filterTo(HashSet()) { it.isNotEmpty() }
        val knownTitleKey = listOfNotNull(
            fileName?.takeIf { it.isNotBlank() }?.let { MediaName.parse(it).title },
            title?.takeIf { it.isNotBlank() },
        ).mapTo(HashSet()) { plainWords(it) }.apply { remove("") }
        val fileEpisodeWords = fileName?.takeIf { it.isNotBlank() }?.let { MediaName.episodeName(it.take(RELEASE_LINE_CAP)) }?.let(::plainWords)
        val out = ArrayList<String>()
        for (line in text.lineSequence()) {
            if (isFactLine(line)) continue
            if (line.isBlank()) {
                out += ""
                continue
            }
            val words = plainWords(line)
            val withoutExtWords = plainWords(stripVideoExtension(line))
            if (words in repeats || withoutExtWords in repeats) continue
            if (isReleaseNameLine(line, knownTitleKey)) {
                val ep = MediaName.episodeName(line.trim().take(RELEASE_LINE_CAP))
                if (ep != null) {
                    val epWords = plainWords(ep)
                    if (epWords.isNotEmpty() && epWords !in repeats && epWords != fileEpisodeWords) {
                        out += ep
                    }
                }
                continue
            }
            out += line
        }
        return out.joinToString("\n")
            .replace(BLANK_RUN, "\n\n")
            .trim()
            .takeIf { it.any(Char::isLetterOrDigit) }
    }

    /** Overload for a video as it is listed. */
    fun overviewOf(item: MediaItem): String? = overviewOf(item.caption, item.fileName, item.title)

    private fun stripVideoExtension(text: String): String = text.trim().replace(VIDEO_EXT, "")

    /**
     * Whether [line] reads as a release file name rather than a human overview: a single dotted
     * token (or a line carrying release tags like 1080p/WEB-DL/x264) that matches the known title,
     * carries an episode code, ends in a video extension, or is an unbroken dotted string.
     */
    private fun isReleaseNameLine(line: String, knownTitleKeys: Set<String>): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        val sample = trimmed.take(RELEASE_LINE_CAP)
        val hasVideoExt = VIDEO_EXT.containsMatchIn(sample)
        val hasReleaseTag = RELEASE_LINE_TAGS.containsMatchIn(sample)
        val dottedToken = sample.none(Char::isWhitespace) && (sample.count { it == '.' || it == '_' } >= 2 || hasVideoExt)
        if (dottedToken && (trimmed.length > 80 || hasVideoExt || hasReleaseTag)) return true
        if (!dottedToken && !hasReleaseTag && !hasVideoExt) return false
        val parsed = MediaName.parse(sample)
        if (parsed.isEpisode) return true
        if (hasVideoExt && (parsed.year != null || hasReleaseTag)) return true
        val parsedKey = plainWords(parsed.title)
        if (parsedKey.isNotEmpty() && parsedKey in knownTitleKeys) return true
        return false
    }

    private const val RELEASE_LINE_CAP = 400
    private val VIDEO_EXT = Regex("""\.(mkv|mp4|avi|mov|m4v|webm|ts|flv|wmv|mpg|mpeg|m2ts)$""", RegexOption.IGNORE_CASE)
    private val RELEASE_LINE_TAGS = Regex(
        """(?<![A-Za-z0-9])(2160p|1080p|720p|480p|360p|4k|uhd|web[-.\s]?dl|web[-.\s]?rip|bluray|blu-ray|bdrip|brrip|hdrip|hdtv|dvdrip|x264|x265|h\.?264|h\.?265|hevc|av1|10bit|8bit|hdr10|ddp5|aac|ac3|eac3|esubs?|msubs?)(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    private fun isFactLine(line: String): Boolean = factOf(line)?.first in FACT_KEYS

    /** The keys that name the video itself, for a caption's title. */
    private val NAME_KEYS = setOf("file name", "filename", "name", "title", "movie name", "video name")

    /**
     * A caption line "key: value" as (key, value), the key folded to plain lowercase letters (so
     * small capitals and styled letters read as plain ones), or null for a line that is no fact.
     */
    private fun factOf(line: String): Pair<String, String>? {
        val folded = MediaName.foldedLetters(line)
        val match = FACT_LINE.find(folded) ?: return null
        val key = match.groupValues[1].lowercase().replace(SPACES, " ").trim()
        return key to folded.substring(match.range.last + 1).trim()
    }

    /** A letter, a digit or a symbol outside the basic plane (an emoji): a line of bullets and colons has none. */
    private fun hasWords(text: String): Boolean = text.any { it.isLetterOrDigit() || it.isSurrogate() }

    /**
     * The title a caption gives: the first line that is no fact about the file (size, quality,
     * links) as it is, or the value of a name line ("File name: ...", "Title - ..."), a file name
     * read down to its title. "" when the caption has none.
     */
    fun captionTitleOf(caption: String): String {
        for (raw in caption.lineSequence()) {
            val line = raw.trim()
            if (!hasWords(line)) continue
            val fact = factOf(line)
            val text = when {
                fact == null || fact.first !in FACT_KEYS -> line
                fact.first in NAME_KEYS -> fact.second
                else -> continue
            }
            if (!hasWords(text)) continue
            return if (isReleaseNameLine(text, emptySet())) MediaName.parse(text.take(RELEASE_LINE_CAP)).title else text
        }
        return ""
    }

    /** Lowercase letters and digits with one space between runs, so "A.B_C" and "a b c" match. */
    private fun plainWords(text: String): String =
        text.lowercase().replace(NOT_A_LETTER_OR_SPACE, " ").replace(SPACES, " ").trim()

    /** A key at the start of a line (after any emoji, bullet or symbol), then ":", "=", "-", "|" or ">". */
    private val FACT_LINE = Regex("""^[^\p{L}\p{N}]*([\p{L}][\p{L} ]{0,24}?)\s*[:=|>\-]""")
    private val SPACES = Regex("""\s+""")
    private val NOT_A_LETTER_OR_SPACE = Regex("""[^\p{L}\p{N}]+""")

    /** Facts a detail page already shows from the file itself, as channels label them. */
    private val FACT_KEYS = setOf(
        "file name", "filename", "file", "name", "title",
        "size", "file size", "filesize", "total size",
        "quality", "resolution", "res", "video quality", "print",
        "codec", "video codec", "audio codec", "video", "audio", "audio track", "audio tracks", "format",
        "extension", "ext", "container", "type", "file type",
        "duration", "runtime", "run time", "length",
        "uploaded by", "upload by", "uploader", "encoded by", "encoder", "ripped by", "posted by", "shared by",
        "source",
    )

    private fun isBoilerplate(line: String): Boolean {
        if (line.isBlank() || !LINKISH.containsMatchIn(line)) return false
        val rest = line.replace(LINKISH, " ").replace(NOT_A_LETTER, " ").trim().lowercase()
        if (rest.isEmpty()) return true
        return rest.split(' ').filter { it.isNotEmpty() }.all { it in CALL_WORDS }
    }

    private const val TITLE_MAX = 120

    private val INSTAGRAM_ID = Regex("""AQ[MNOP][A-Za-z0-9_-]{40,}""")

    private val GENERIC_NAMES = listOf(
        // Camera rolls, Telegram's own saves and screen recorders: a prefix, then the date and time
        // ("Screen Recording 2024-03-05 at 12.14.50 PM", as macOS and iOS write it).
        Regex("""(vid|img|mov|pxl|mvimg|video|movie|film|clip|file|document|telegram|tg|record|recording|screen[ _-]?record(ing)?|screenrecorder|wa)[ _-]*\d[\d _.:-]*([ _]at[ _]\d[\d _.:-]*( ?[ap]m)?)?(wa\d+)?([ _-]?\(\d+\))?"""),
        // "video", "video (2)", "untitled".
        Regex("""(video|vid|movie|film|clip|file|untitled|new video)([ _-]*\(?\d+\)?)?"""),
        // A number and nothing else, or a date and time and nothing else.
        Regex("""[\d _.:-]+"""),
        // A hash or a UUID.
        Regex("""[0-9a-f]{16,}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"""),
    )

    private val LINKISH = Regex("""(https?://\S+|www\.\S+|t\.me/\S+|telegram\.me/\S+|@[A-Za-z0-9_]{4,}|#\S+)""")
    private val NOT_A_LETTER = Regex("""[^\p{L}\p{N} ]+""")
    private val BLANK_RUN = Regex("""\n{3,}""")

    /** The words a channel puts in front of its own link; a line of only these and a link is an ad. */
    private val CALL_WORDS = setOf(
        "join", "us", "subscribe", "follow", "share", "channel", "our", "for", "more", "via", "by",
        "from", "on", "telegram", "main", "backup", "group", "updates", "official", "here", "click",
        "visit", "and", "to", "the", "now", "link", "links",
    )

    private const val CAPTION_MAX = 600

    /** TDLib reports 0 for a file it has never touched, but usually knows the expected size. */
    fun fileSize(size: Long, expectedSize: Long) = if (size > 0) size else expectedSize

    fun formatSize(bytes: Long): String = L.messages.formatter.size(bytes)

    fun formatDuration(seconds: Int): String = L.messages.formatter.duration(seconds.toLong())
}
