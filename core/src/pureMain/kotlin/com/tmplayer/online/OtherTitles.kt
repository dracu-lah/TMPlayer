package com.tmplayer.online

import com.tmplayer.data.CaptionFacts
import com.tmplayer.data.MediaName
import com.tmplayer.data.MediaText

/** A second name a video can be asked by ([MetaQuery.others]). */
data class OtherTitle(val title: String, val year: Int? = null)

/**
 * Where a video's other names come from: the post's caption, and the file name without the number a
 * collection puts in front of it. A wrong poster is worse than none, so whatever reads as an advert
 * or a sentence gives nothing.
 */
internal object OtherTitles {

    private const val MAX_WORDS = 8

    private val LINK = Regex("""(?:https?://|www\.|t\.me/|telegram\.me/)\S*""", RegexOption.IGNORE_CASE)
    private val TAG = Regex("""(?<![\p{L}\p{N}])[#@][\p{L}\p{M}\p{N}_]+""")

    /** A line that asks the reader for something, or speaks of the channel itself. */
    private val ADVERT = Regex(
        """^(?:join|follow|subscribe|download|watch|siga|entre|inscreva|compartilhe|baixe|assista)(?![\p{L}])|(?<![\p{L}])(?:canal|channel|canale|kanal)(?![\p{L}])|[!?]\s+\p{L}""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The number a list puts before a title: "01 - ", "01-05 ", "1. ", "#1 ", "[2] ", "07 ". A bare
     * number with no leading zero and no mark ("12 Lanterns") is the title's own.
     */
    private val LIST_NUMBER = Regex(
        """^\s*(?:#\s?\d{1,3}[.):_-]?|\[\d{1,3}\]|\d{1,3}\s?[-\u2013]\s?\d{1,3}(?![\p{L}\p{N}])[.):_-]?|\d{1,3}[\s_]*[-\u2013](?=[\s_])|\d{1,3}[.)](?=[\s_])|0\d{1,2}[.):_-]?(?=[\s_.)-]))[\s_.-]*(?=\p{L})""",
    )

    /** The title the caption gives: a title label's, or the first line that reads as one. */
    fun ofCaption(caption: String?): OtherTitle? {
        if (caption.isNullOrBlank()) return null
        val read = CaptionFacts.of(caption)
        val line = read.titleLine ?: return null
        // A line with a link is an advert unless a label says it is the title.
        if (!read.labelled && LINK.containsMatchIn(line)) return null
        val words = line.replace(LINK, " ").replace(TAG, " ")
            .trim { !it.isLetterOrDigit() && it !in "()[]!?" }
            .replace(LIST_NUMBER, "")
        if (!read.labelled && (ADVERT.containsMatchIn(words) || words.split(' ').count { it.isNotBlank() } > MAX_WORDS)) return null
        return named("$words.mkv", read.year)
    }

    /** [fileName]'s title without its list number, or null where it has none. */
    fun withoutNumber(fileName: String): OtherTitle? {
        val name = fileName.trim()
        val number = LIST_NUMBER.find(name) ?: return null
        val rest = name.substring(number.range.last + 1)
        val extension = rest.substringAfterLast('.', "").lowercase()
        return named(if (extension in MediaText.VIDEO_EXTENSIONS) rest else "$rest.mkv", null)
    }

    private fun named(fileName: String, year: Int?): OtherTitle? {
        val parsed = MediaName.parse(fileName)
        if (parsed.isSeries || parsed.extra != null) return null
        val title = parsed.title.trim()
        if (title.isEmpty()) return null
        return OtherTitle(title, parsed.year ?: year)
    }
}
