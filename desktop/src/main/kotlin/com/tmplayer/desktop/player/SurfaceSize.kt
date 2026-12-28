package com.tmplayer.desktop.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.tmplayer.player.VideoScale
import kotlin.math.ceil

/** The open video's own size as mpv decoded it, the size its shape asks for, and its file's turn. */
data class SourceSize(val width: Int, val height: Int, val displayWidth: Int, val displayHeight: Int, val rotate: Int = 0)

/**
 * Where mediamp copies video frames through memory at the area's size, the surface is laid out
 * no larger than the video has pixels to fill it and scaled up as it is drawn. Every frame costs
 * four crossings of its size, so a 1080p video in a 4K window goes from 133 to 33 MB a frame.
 */
internal object SurfaceSize {
    /** Subtitles are drawn at the surface's size, so it never goes under this many lines. */
    const val FLOOR_HEIGHT = 720

    private val noted = LinkedHashSet<String>()

    /** The log's line for a video's surface, or null when it was said already or enough were. */
    @Synchronized
    fun note(surface: String?, video: SourceSize, boxWidth: Int, boxHeight: Int, share: Float): String? {
        if (noted.size >= MOST_LINES || boxWidth <= 0 || boxHeight <= 0) return null
        val line = "Video surface: ${surface ?: "unknown"}, video ${video.width}x${video.height}, area ${boxWidth}x$boxHeight, " +
            "drawn at ${(boxWidth * share).toInt()}x${(boxHeight * share).toInt()}"
        return line.takeIf(noted::add)
    }

    private const val MOST_LINES = 6

    /**
     * Whether frames are copied and worth shrinking here: only the Direct3D 11 readback. The OpenGL
     * one already keeps its target no larger than the video (mediamp's `compute_target_size`) and
     * fits the video into what is asked, so asking for less would cost a cropped picture detail.
     */
    fun copies(windows: Boolean, surface: String?): Boolean = windows && surface == "D3D11 readback"

    /** The part of a [boxWidth] by [boxHeight] px area, each way, the surface needs; 1 when in doubt. */
    fun share(
        boxWidth: Int,
        boxHeight: Int,
        source: SourceSize?,
        copies: Boolean,
        scale: VideoScale = VideoScale.Fit,
        turn: Int = 0,
        stereo: Boolean = false,
        floorHeight: Int = FLOOR_HEIGHT,
    ): Float {
        if (!copies || stereo || source == null || boxWidth <= 0 || boxHeight <= 0) return 1f
        if (source.width <= 0 || source.height <= 0 || source.displayWidth <= 0 || source.displayHeight <= 0) return 1f
        val turned = (source.rotate % 360 + turn % 360 + 720) % 360
        if (turned % 90 != 0) return 1f
        val sideways = turned % 180 != 0
        // Whether a fixed shape turns with the picture is mpv's business: not worth guessing.
        if (sideways && scale.ratio != null) return 1f
        val width = if (sideways) source.height else source.width
        val height = if (sideways) source.width else source.height
        val aspect = source.displayWidth.toDouble() / source.displayHeight
        val (shownWidth, shownHeight) = scale.pictureSize(boxWidth, boxHeight, if (sideways) 1 / aspect else aspect)
        if (shownWidth <= 0 || shownHeight <= 0) return 1f
        // Each way, a pixel of the video keeps a pixel of its own, or all the screen has for it.
        val need = maxOf(width.toDouble() / shownWidth, height.toDouble() / shownHeight)
        val floor = floorHeight.toDouble() / boxHeight
        return maxOf(need, floor).coerceAtMost(1.0).toFloat()
    }
}

/** The content measured at [share] of the area, centred, and scaled up to fill it again. */
internal fun Modifier.copiedAt(share: Float): Modifier = layout { measurable, constraints ->
    if (share >= 1f || !constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
        val whole = measurable.measure(constraints)
        layout(whole.width, whole.height) { whole.place(0, 0) }
    } else {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        // Rounded up, a hair under a whole number aside, so never a pixel short.
        fun part(of: Int) = ceil(of * share - 0.001f).toInt().coerceIn(1, maxOf(1, of))
        val part = measurable.measure(Constraints.fixed(part(width), part(height)))
        layout(width, height) {
            val x = (width - part.width) / 2
            val y = (height - part.height) / 2
            part.placeWithLayer(x, y) {
                // Around the middle of the part, which an odd difference leaves half a pixel off the area's.
                scaleX = width / part.width.toFloat()
                scaleY = height / part.height.toFloat()
                translationX = width / 2f - (x + part.width / 2f)
                translationY = height / 2f - (y + part.height / 2f)
            }
        }
    }
}
