package com.tmplayer.player

/**
 * Settings, Playback, Advanced: HDR tone mapping (HX114, GitHub issue #40).
 *
 * The report: every video "too dark, with excessive contrast, shadows almost black", on a
 * television and on the desktop, with no file, device or log. Nothing in the code darkens the
 * picture by default (no video effect, filter, scrim or saved brightness reaches it; see the
 * HX114 commit), so the two usual causes outside the app are what these settings answer: an HDR
 * video shown on a screen without HDR (a tone mapping that crushes the shadows), and a video whose
 * black level is read wrongly ([RangeChoice]).
 *
 * [Auto] is how every build before this one played, on both engines.
 */
enum class ToneMapChoice(val key: String) {
    /** The engine's own: on Android the system and the screen decide; mpv uses its default curve. */
    Auto("auto"),

    /** The app converts HDR to SDR itself: Android asks the decoder for SDR, mpv uses its default curve. */
    On("on"),

    /** No curve: Android leaves the HDR picture to the screen, mpv clips it (brighter, highlights lost). */
    Off("off"),
    ;

    companion object {
        /** The stored choice; anything unknown, blank or missing is [Auto]. */
        fun from(stored: String?): ToneMapChoice {
            val clean = stored?.trim()?.lowercase() ?: return Auto
            return entries.firstOrNull { it.key == clean } ?: Auto
        }
    }
}

/**
 * Settings, Playback, Advanced: Video range (HX114). A video's black is at 16 of 255 (limited, TV
 * range) or at 0 (full, PC range). Full range read as limited is the textbook "everything too dark
 * with too much contrast": every shade below 16 becomes black. [Auto] follows what the video says.
 */
enum class RangeChoice(val key: String) {
    Auto("auto"),
    Limited("limited"),
    Full("full"),
    ;

    companion object {
        /** The stored choice; anything unknown, blank or missing is [Auto]. */
        fun from(stored: String?): RangeChoice {
            val clean = stored?.trim()?.lowercase() ?: return Auto
            return entries.firstOrNull { it.key == clean } ?: Auto
        }
    }
}

/** What the two choices mean to each engine, and the log line that says what a video's picture is. */
object PictureColour {

    /** The log tag; kept in a stable build's log too (`AppLogPolicy.SUMMARY_TAGS`), so a report carries it. */
    const val LOG_TAG = "tm-picture"

    /** `MediaFormat.COLOR_RANGE_FULL` and `COLOR_RANGE_LIMITED`, here so the rules need no Android. */
    const val MEDIA_RANGE_FULL = 1
    const val MEDIA_RANGE_LIMITED = 2

    /** `MediaFormat.KEY_COLOR_TRANSFER_REQUEST` came with Android 12 (API 31). */
    const val TRANSFER_REQUEST_SDK = 31

    /**
     * mpv's `tone-mapping`. `auto` is mpv's default (bt.2390 on this mpv), so [ToneMapChoice.On]
     * names that curve rather than leaving a later mpv to change it; `clip` applies none.
     */
    fun mpvToneMapping(choice: ToneMapChoice): String = when (choice) {
        ToneMapChoice.Auto -> "auto"
        ToneMapChoice.On -> "bt.2390"
        ToneMapChoice.Off -> "clip"
    }

    /**
     * mpv's `vf`: the `format` filter's `colorlevels` says what the decoded picture's range is,
     * whatever the file said. Empty clears it. Checked with mpv 0.40: `video-out-params/colorlevels`
     * follows it while `video-params/colorlevels` keeps the file's.
     */
    fun mpvVideoFilter(choice: RangeChoice): String = when (choice) {
        RangeChoice.Auto -> ""
        RangeChoice.Limited -> "format=colorlevels=limited"
        RangeChoice.Full -> "format=colorlevels=full"
    }

    /**
     * The range handed to an Android decoder in its configuration, or null to leave Media3's
     * (from the container). A decoder takes it where the stream itself does not say.
     */
    fun mediaCodecRange(choice: RangeChoice): Int? = when (choice) {
        RangeChoice.Auto -> null
        RangeChoice.Limited -> MEDIA_RANGE_LIMITED
        RangeChoice.Full -> MEDIA_RANGE_FULL
    }

    /** Whether an Android decoder is asked to tone map to SDR: [ToneMapChoice.On], on Android 12 and later. */
    fun requestsSdr(choice: ToneMapChoice, sdk: Int): Boolean = choice == ToneMapChoice.On && sdk >= TRANSFER_REQUEST_SDK

    /** What the engine does about HDR under [choice], in the log's words. */
    fun androidToneMapping(choice: ToneMapChoice, sdk: Int): String = when {
        requestsSdr(choice, sdk) -> "decoder asked for sdr"
        choice == ToneMapChoice.On -> "system (sdr request needs android 12)"
        else -> "system"
    }

    /**
     * A video's colour as the engine reports it, each value in the engine's own short words
     * (`bt.709`, `pq`, `limited`), or null when it does not say.
     */
    data class Facts(
        val primaries: String? = null,
        val transfer: String? = null,
        val matrix: String? = null,
        val range: String? = null,
        val bitDepth: Int = 0,
        val dolbyVision: Boolean = false,
        val hdr10Plus: Boolean = false,
    )

    /** The HDR format: Dolby Vision, HDR10+, HDR10, HLG, none (SDR), or unknown when the transfer is not known. */
    fun hdrFormat(facts: Facts): String {
        val transfer = word(facts.transfer)
        return when {
            facts.dolbyVision -> "dolby-vision"
            facts.hdr10Plus -> "hdr10+"
            transfer == "pq" || transfer == "st2084" -> "hdr10"
            transfer == "hlg" -> "hlg"
            transfer == UNKNOWN -> UNKNOWN
            else -> "none"
        }
    }

    /**
     * The line: what the picture is, what was chosen and what the engine does. No file name or
     * title, so it can stay in a stable build's log. [extra] adds engine details (the screen's
     * HDR types, the range mpv draws with) as name and value pairs.
     */
    fun line(
        engine: String,
        facts: Facts,
        tone: ToneMapChoice,
        range: RangeChoice,
        toneMapping: String,
        extra: List<Pair<String, String>> = emptyList(),
    ): String = buildString {
        append("Picture (").append(word(engine)).append("):")
        append(" primaries=").append(word(facts.primaries))
        append(" transfer=").append(word(facts.transfer))
        append(" matrix=").append(word(facts.matrix))
        append(" range=").append(word(facts.range))
        append(" depth=").append(if (facts.bitDepth in 1..MAX_DEPTH) facts.bitDepth.toString() else UNKNOWN)
        append(" hdr=").append(hdrFormat(facts))
        append("; tone mapping setting=").append(tone.key)
        append(" engine=").append(phrase(toneMapping))
        append("; range setting=").append(range.key)
        for ((name, value) in extra.take(MAX_EXTRA)) append("; ").append(word(name)).append('=').append(phrase(value))
    }

    private const val UNKNOWN = "unknown"
    private const val MAX_WORD = 32
    private const val MAX_PHRASE = 64
    private const val MAX_DEPTH = 16
    private const val MAX_EXTRA = 8

    /** An engine's word, kept to letters, digits, `.`, `-`, `+` and `,`: what it says is outside data. */
    private fun word(value: String?): String {
        val clean = value.orEmpty().trim().lowercase().filter { it.isLetterOrDigit() || it in ".-+,_" }.take(MAX_WORD)
        return clean.ifEmpty { UNKNOWN }
    }

    /** As [word], with single spaces, brackets, `@` and `:` kept, for a description or a display mode. */
    private fun phrase(value: String?): String {
        val clean = value.orEmpty().trim().lowercase()
            .filter { it.isLetterOrDigit() || it in ".-+,_ ()@:" }
            .replace(Regex(" +"), " ")
            .take(MAX_PHRASE)
            .trim()
        return clean.ifEmpty { UNKNOWN }
    }
}
