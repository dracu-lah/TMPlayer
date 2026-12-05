package com.tmplayer.data

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * The desktop's half of "Choose your own picture" (see the Android one): Skia decodes [bytes]
 * (already checked by [CustomPoster.probe] as [picture]), the canvas stands it upright by its EXIF
 * turn, cuts the centre to two by three and scales it to at most [CustomPoster.WIDTH] wide with
 * mipmaps, over [CustomPoster.GROUND_ARGB], and a new JPEG is written at [CustomPoster.QUALITY] with
 * no metadata at all. Null when it cannot be decoded.
 */
internal fun encodeOwnPoster(bytes: ByteArray, picture: CustomPoster.Probe.Picture): ByteArray? = try {
    val crop = CustomPoster.cropFor(picture.width, picture.height)
    if (crop == null) {
        null
    } else {
        val image = Image.makeFromEncoded(bytes)
        val turned = picture.orientation in 5..8
        val rawWidth = if (turned) picture.height else picture.width
        val rawHeight = if (turned) picture.width else picture.height
        // The header and the decoder must agree on the size, or the header lied.
        if (image.width != rawWidth || image.height != rawHeight) {
            image.close()
            null
        } else {
            val surface = Surface.makeRasterN32Premul(crop.outWidth, crop.outHeight)
            val canvas = surface.canvas
            canvas.clear(CustomPoster.GROUND_ARGB)
            canvas.scale(crop.outWidth.toFloat() / crop.width, crop.outHeight.toFloat() / crop.height)
            canvas.translate(-crop.x.toFloat(), -crop.y.toFloat())
            val u = CustomPoster.uprightMatrix(picture.orientation, rawWidth, rawHeight)
            canvas.concat(Matrix33(u[0], u[1], u[2], u[3], u[4], u[5], 0f, 0f, 1f))
            val whole = Rect.makeWH(rawWidth.toFloat(), rawHeight.toFloat())
            canvas.drawImageRect(image, whole, whole, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
            val data = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, CustomPoster.QUALITY)
            image.close()
            surface.close()
            data?.bytes
        }
    }
} catch (e: Exception) {
    null
} catch (e: OutOfMemoryError) {
    null
}
