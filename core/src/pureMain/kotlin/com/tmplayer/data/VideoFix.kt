package com.tmplayer.data

/**
 * Which title a video is, as "Fix this video" asks it: worked out by the app ([Automatic]), the
 * TMDB title the viewer picked ([Picked]), or no title at all ([None], what "Wrong match" was).
 *
 * The three cannot overlap: [VideoFix.applyTo] writes them through [VideoCorrection.withPick] and
 * [VideoCorrection.withWrongMatch], so a saved correction never holds both a pick and "wrong".
 */
sealed interface MatchChoice {
    data object Automatic : MatchChoice
    data class Picked(val pick: PosterPick) : MatchChoice
    data object None : MatchChoice

    companion object {
        /**
         * What [correction] stands for, in the order the screens read it (`rememberMatchedState`):
         * "wrong" beats everything, a pick comes next, and a rename alone is still automatic (the
         * renamed title is only the question the lookup asks).
         */
        fun of(correction: VideoCorrection?): MatchChoice {
            val pick = correction?.pick
            return when {
                correction == null -> Automatic
                correction.wrongMatch -> None
                pick != null -> Picked(pick)
                else -> Automatic
            }
        }
    }
}

/**
 * "Fix this video" (2026-12-05): one sheet in place of Rename, Wrong match, Choose the right poster
 * and Wrong title?. Its three parts, as the viewer leaves them: the [name] field, the [match], and
 * whether to [report] the title to the developer (never on until the viewer turns it on).
 *
 * Pure and shared by every platform, so the rules that matter are tested once: a save that leaves a
 * part as it was leaves that part of the stored correction as it was (no silent change of match, no
 * rename written just because the field showed a name), and a save is written in the stored format
 * older devices read ([VideoCorrection.encode]).
 */
data class VideoFix(
    /** The field as the viewer typed it. */
    val name: String,
    val match: MatchChoice,
    /** "Tell the developer the right title": opt in, off when the sheet opens. */
    val report: Boolean = false,
    /** The field when the sheet opened: the rename, or [automaticName] when there was none. */
    val startName: String,
    /** The match when the sheet opened ([MatchChoice.of] the stored correction). */
    val startMatch: MatchChoice,
    /** What the app calls the video without a rename (`SeriesShelf.filmTitle` with no corrections). */
    val automaticName: String,
    /** "Choose your own picture": whether the video wears the viewer's own picture after Save. */
    val ownPoster: Boolean = false,
    /** [ownPoster] when the sheet opened (the stored correction's flag). */
    val startOwnPoster: Boolean = false,
    /** The viewer chose a picture in this sheet; Save writes it ([ownPoster] is then true). */
    val ownPosterNew: Boolean = false,
) {

    /** A picture was chosen in this sheet (a first one or a replacement). */
    fun withOwnPoster(): VideoFix = copy(ownPoster = true, ownPosterNew = true)

    /** "Remove your picture", or taking back one chosen in this sheet. */
    fun withoutOwnPoster(): VideoFix = copy(ownPoster = false, ownPosterNew = false)

    /** The field after typing [text]: one line, cut at [VideoCorrections.TITLE_MAX] at a whole character. */
    fun withName(text: String): VideoFix = copy(name = cut(text))

    /** "Use the file name": the field goes back to what the app reads, which saves as no rename. */
    fun useFileName(): VideoFix = copy(name = automaticName, report = false)

    /** "Use the caption": the field takes [captionTitle] of [caption], like a typed name. Blank captions change nothing. */
    fun useCaption(caption: String): VideoFix {
        val title = captionTitle(caption)
        return if (title.isEmpty()) this else copy(name = title)
    }

    fun withMatch(choice: MatchChoice): VideoFix = copy(match = choice)

    /** Ticks the report, which only a new title can carry ([canReport]). */
    fun withReport(on: Boolean): VideoFix = copy(report = on && canReport)

    private val nameChanged: Boolean get() = clean(name) != clean(startName)

    /** Whether the save writes anything at all: a part changed, or the report is asked for. */
    val changed: Boolean get() = nameChanged || match != startMatch || ownPoster != startOwnPoster || ownPosterNew

    /**
     * The title a save leaves on a file whose stored rename is [old]: [old] itself while the field
     * is as it opened (so each copy keeps its own), else the field, or null for an empty field or one
     * that reads as the app reads the file anyway (no rename, so the video groups as before).
     */
    fun titleFor(old: String?): String? {
        if (!nameChanged) return old
        val typed = clean(name)
        if (typed.isEmpty() || typed == clean(automaticName)) return null
        return typed
    }

    /** True when the field holds a title of the viewer's own, the only thing a report can send. */
    val canReport: Boolean get() = clean(name).let { it.isNotEmpty() && !it.equals(clean(automaticName), ignoreCase = true) }

    /**
     * [old] with this fix: the title by [titleFor], and the match only when the viewer changed it
     * ([MatchChoice.Automatic] is [VideoCorrection.resetMatch]). "Not the same video" is never touched.
     */
    fun applyTo(old: VideoCorrection): VideoCorrection {
        val matched = if (match == startMatch) {
            // As it was; only a stored pair that cannot be (a pick and "wrong" both, from an old or
            // damaged value) is written as the screens read it, "wrong" first.
            if (old.wrongMatch && old.pick != null) old.withWrongMatch(true) else old
        } else {
            when (val chosen = match) {
                MatchChoice.Automatic -> old.resetMatch()
                is MatchChoice.Picked -> old.withPick(chosen.pick)
                MatchChoice.None -> old.withWrongMatch(true)
            }
        }
        // The picture's flag moves only when the viewer chose or removed one here; as it was otherwise.
        val poster = if (ownPoster != startOwnPoster || ownPosterNew) ownPoster else old.ownPoster
        return matched.copy(title = titleFor(old.title), ownPoster = poster)
    }

    /**
     * The title to show the developer once saved, or null: only when [report] is on and the title
     * differs from what the app read (the same words say nothing about a wrong reading).
     */
    fun reportTitle(): String? {
        if (!report || !canReport) return null
        return clean(name)
    }

    companion object {
        /**
         * The title a post's [caption] gives: its first line that is not blank, cut at
         * [VideoCorrections.TITLE_MAX] at a whole character, or "" when the caption has none.
         */
        fun captionTitle(caption: String): String {
            val line = caption.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
            return clean(cut(line))
        }

        /** The sheet for a video whose stored correction is [correction], which the app names [automaticName]. */
        fun open(correction: VideoCorrection?, automaticName: String): VideoFix {
            val start = correction?.title?.let(::clean)?.takeIf { it.isNotEmpty() } ?: clean(automaticName)
            val match = MatchChoice.of(correction)
            val own = correction?.ownPoster == true
            return VideoFix(
                name = start, match = match, startName = start, startMatch = match, automaticName = clean(automaticName),
                ownPoster = own, startOwnPoster = own,
            )
        }

        /** One line, trimmed, at most [VideoCorrections.TITLE_MAX] characters, never half a character. */
        fun clean(text: String): String = cut(text).trim()

        private fun cut(text: String): String {
            val line = text.take(VideoCorrections.TITLE_MAX * 8).replace(BREAKS, " ")
            if (line.length <= VideoCorrections.TITLE_MAX) return line
            val end = if (line[VideoCorrections.TITLE_MAX - 1].isHighSurrogate()) VideoCorrections.TITLE_MAX - 1 else VideoCorrections.TITLE_MAX
            return line.substring(0, end)
        }

        private val BREAKS = Regex("[\\r\\n\\u2028\\u2029]+")
    }
}
