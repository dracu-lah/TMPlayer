package com.tmplayer.player

import kotlin.math.roundToInt

/**
 * How the VLC engine is started (PR2): the arguments libVLC is created with. Only options VLC 3
 * has had for years, because an option libVLC does not know makes it refuse to start at all. A
 * boolean option is a bare flag (or its "no" form), never "=1".
 */
data class VlcOptions(
    /** MediaCodec first, as ExoPlayer does; off sends the picture to VLC's FFmpeg. */
    val hardwareDecoding: Boolean = true,
    /** A low RAM device or a small heap (the 1 GB sticks): a shorter read ahead. */
    val lowMemory: Boolean = false,
    /**
     * The subtitle look (T15), put into libVLC's text renderer when the library starts: libVLC 3 has no
     * way to change it while a video plays, so a change made while VLC is the engine shows from the next
     * start in VLC (a switch of engine or the next video). The line's height is not carried over: VLC's
     * margin is in pixels of a picture whose size is not known yet.
     */
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    /**
     * The audio output libVLC opens. [VlcAudioOutput.Auto] leaves the choice to libVLC; the others name
     * their module first and the other one after it, so a failed output falls to the next one inside
     * the library (Mi TV, 2026-12-06: "failed to create audio output", video 28 s late).
     */
    val audioOutput: VlcAudioOutput = VlcAudioOutput.Auto,
    /**
     * Every text subtitle laid out right to left, for a track inside the video in a right to left
     * language ([opensRightToLeft]): libVLC lays a line out by itself, so one that opens with a Latin
     * word came out left to right, and its track cannot be read out to be marked as a file's lines are
     * ([SubtitleDirection]) without reading the whole video. It holds for the whole library instance,
     * another track picked later included. Picture and SubStation tracks are drawn by others.
     */
    val rightToLeft: Boolean = false,
) {
    fun arguments(): ArrayList<String> = arrayListOf(
        // Speed changes keep the pitch, as ExoPlayer's do.
        "--audio-time-stretch",
        // The stream is on 127.0.0.1, so the cache is for the TDLib download behind it, not for
        // the line: the low memory figure is what a 1 GB stick can hold beside the picture.
        "--network-caching=${if (lowMemory) LOW_CACHE_MS else CACHE_MS}",
        "--file-caching=$FILE_CACHE_MS",
        // Only the subtitle files the player hands over: never a search of the download folder.
        "--no-sub-autodetect-file",
    ).also {
        audioOutput.argument?.let(it::add)
        // The size the app's own subtitles start at (16 lines of text per height at Medium), the look on top, and the system's fonts for any script.
        it.addAll(styleArguments(subtitleStyle))
        if (rightToLeft) it.add("--freetype-text-direction=1")
    }

    companion object {
        private val RIGHT_TO_LEFT = listOf("ar", "he", "fa", "ur")

        /**
         * Whether the subtitle track selected as VLC opens is in a right to left language: the one
         * [carry] brings from the engine before. A fresh start selects its track inside libVLC, once
         * open, so nothing is forced there.
         */
        fun opensRightToLeft(carry: EngineCarry?): Boolean =
            carry != null && !carry.subtitlesOff && RIGHT_TO_LEFT.any { EngineCarry.sameLanguage(it, carry.subtitleLanguage) }

        /**
         * [style] as libVLC 3's freetype options (each of which that version has had for years): the size
         * as lines of text per picture height (a larger figure is smaller text), the colour as a decimal
         * RGB, the box as the background's opacity in 0 to 255 and the edge as the outline's or the
         * shadow's. With a box there is no edge, as everywhere else.
         */
        fun styleArguments(style: SubtitleStyle): List<String> {
            fun alpha(percent: Int) = (percent.coerceIn(0, 100) * 255 + 50) / 100
            val edge = if (style.box) SubtitleEdge.None else style.edge
            val edgeAlpha = if (style.edgeOpacity == 0) 0 else alpha(style.edgeOpacity)
            return listOf(
                "--freetype-rel-fontsize=${(BASE_LINES / style.sizeScale).roundToInt().coerceIn(MIN_LINES, MAX_LINES)}",
                "--freetype-color=${style.colourArgb and 0xFFFFFF}",
                if (style.bold) "--freetype-bold" else "--no-freetype-bold",
                "--freetype-background-color=0",
                "--freetype-background-opacity=${if (style.box) alpha(style.boxOpacity) else 0}",
                "--freetype-outline-color=0",
                "--freetype-outline-opacity=$edgeAlpha",
                "--freetype-outline-thickness=${if (edge == SubtitleEdge.Outline && edgeAlpha > 0) 2 else 0}",
                "--freetype-shadow-color=0",
                "--freetype-shadow-opacity=${if (edge == SubtitleEdge.Shadow) edgeAlpha else 0}",
            )
        }

        /** Lines of text per picture height at Medium: what the arguments always started with. */
        private const val BASE_LINES = 16f
        private const val MIN_LINES = 4
        private const val MAX_LINES = 48

        const val CACHE_MS = 3_000
        const val LOW_CACHE_MS = 1_500
        const val FILE_CACHE_MS = 600
    }
}

/**
 * Which libVLC audio output opens ([VlcOptions.audioOutput]). The module names are libVLC 3's own
 * for Android (`android_audiotrack`, `opensles_android`); [Auto] is what libVLC picks by itself,
 * AudioTrack in practice, so the retry after a start that never got Ready ([EngineStartWatch]) goes
 * to [OpenSles] first and back to [AudioTrack] after that.
 */
enum class VlcAudioOutput(val key: String, val argument: String?) {
    Auto("auto", null),
    AudioTrack("audiotrack", "--aout=android_audiotrack,opensles_android"),
    OpenSles("opensles", "--aout=opensles_android,android_audiotrack"),
    ;

    /** The one to try when this one did not get the video going. */
    fun other(): VlcAudioOutput = if (this == OpenSles) AudioTrack else OpenSles

    companion object {
        /** The stored key; anything unknown or missing is [Auto]. */
        fun from(stored: String?): VlcAudioOutput = entries.firstOrNull { it.key == stored?.trim() } ?: Auto
    }
}

/**
 * The audio output that got VLC going on this device, kept for the next start so the retry is paid
 * once. Nothing is stored until a retried output reached Ready.
 */
object VlcAudioOutputStore {
    private const val FILE = "engine"
    private const val KEY = "vlc_aout"

    @Volatile
    private var current: VlcAudioOutput? = null

    fun get(context: android.content.Context): VlcAudioOutput = current ?: run {
        val stored = runCatching { context.applicationContext.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getString(KEY, null) }.getOrNull()
        VlcAudioOutput.from(stored).also { current = it }
    }

    fun set(context: android.content.Context, output: VlcAudioOutput) {
        current = output
        val _ = runCatching {
            context.applicationContext.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString(KEY, output.key).apply()
        }
    }
}
