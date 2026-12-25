package com.tmplayer.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform

/*
 * A picture with round corners, painted rather than cut. A canvas path clip is not anti-aliased by
 * Android's hardware renderer, so a picture cut that way has stair steps on its edge (seen on an
 * Android 9 television). A rounded rectangle filled with the picture as its shader has a smooth
 * edge, in the same draw pass and with no layer.
 */

/** The picture as a brush. Build it once per picture, in `drawWithCache`. */
fun imageBrush(image: ImageBitmap) = ShaderBrush(ImageShader(image, TileMode.Clamp, TileMode.Clamp))

/**
 * The part of [brush]'s picture from [srcOffset] of [srcSize] pixels, over the rectangle at
 * [topLeft] of [size], with corners of [radius] pixels. A radius of half the side is a circle.
 */
fun DrawScope.drawRoundedImage(
    brush: ShaderBrush,
    srcOffset: Offset,
    srcSize: Size,
    topLeft: Offset,
    size: Size,
    radius: Float,
    alpha: Float = 1f,
) {
    if (srcSize.width <= 0f || srcSize.height <= 0f || size.width <= 0f || size.height <= 0f) return
    val sx = size.width / srcSize.width
    val sy = size.height / srcSize.height
    // The shader stands at the picture's own origin, so the drawing is done in the picture's pixels.
    withTransform({
        translate(topLeft.x, topLeft.y)
        scale(sx, sy, Offset.Zero)
        translate(-srcOffset.x, -srcOffset.y)
    }) {
        drawRoundRect(brush, srcOffset, srcSize, CornerRadius(radius / sx, radius / sy), alpha)
    }
}
