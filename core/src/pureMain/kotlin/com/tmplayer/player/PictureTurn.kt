package com.tmplayer.player

/**
 * Whether a picture is tall once it is drawn, for the phone player's own turn of the window (HX101).
 *
 * The size a decoder first reports is not always the shape on screen: a software decoder leaves a
 * 90 or 270 degree turn to the view ([rotationDegrees]), and a stretched pixel ([pixelRatio]) makes
 * a 720 by 576 frame wide. Judging by the raw width and height turned a wide episode of a landscape
 * series to portrait for a moment, until the next report corrected it.
 */
object PictureTurn {
    /** True when the picture, as the viewer sees it, is taller than it is wide. Unknown sizes are not tall. */
    fun isTall(width: Int, height: Int, rotationDegrees: Int = 0, pixelRatio: Float = 1f): Boolean {
        if (width <= 0 || height <= 0) return false
        val ratio = pixelRatio.takeIf { it.isFinite() && it > 0f } ?: 1f
        val turned = ((rotationDegrees % 180) + 180) % 180 == 90
        val seenWidth = if (turned) height.toDouble() else width * ratio.toDouble()
        val seenHeight = if (turned) width * ratio.toDouble() else height.toDouble()
        return seenWidth < seenHeight
    }
}
