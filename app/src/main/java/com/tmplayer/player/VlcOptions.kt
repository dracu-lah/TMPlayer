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
        // The size the app's own subtitles start at (16 lines of text per height at Medium), the look on top, and the system's fonts for any script.
        it.addAll(styleArguments(subtitleStyle))
    }

    companion object {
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
