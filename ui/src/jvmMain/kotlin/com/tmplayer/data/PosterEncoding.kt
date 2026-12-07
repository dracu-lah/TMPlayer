package com.tmplayer.data

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * The desktop's half of "Choose your own picture" (see the Android one): Skia decodes [bytes]
 * (already checked by [CustomPoster.probe] as [picture]) and stands it upright by its EXIF
 * turn itself, once, the canvas cuts the centre to two by three and scales it to at most [CustomPoster.WIDTH] wide with
 * mipmaps, over [CustomPoster.GROUND_ARGB], and a new JPEG is written at [CustomPoster.QUALITY] with
 * no metadata at all. Null when it cannot be decoded.
 */
internal fun encodeOwnPoster(bytes: ByteArray, picture: CustomPoster.Probe.Picture): ByteArray? = try {
    val crop = CustomPoster.cropFor(picture.width, picture.height)
    if (crop == null) {
        null
    } else {
        val image = Image.makeFromEncoded(bytes)
        // Skia's decoder already stands the picture upright by its EXIF turn and reports the upright
        // size (the same as [picture], which is as drawn), so [CustomPoster.uprightMatrix] is NOT
        // applied here: it would turn the picture a second time. The header and the decoder must
        // agree on the size, or the header lied.
        if (image.width != picture.width || image.height != picture.height) {
            image.close()
            null
        } else {
            val surface = Surface.makeRasterN32Premul(crop.outWidth, crop.outHeight)
            val canvas = surface.canvas
            canvas.clear(CustomPoster.GROUND_ARGB)
            canvas.scale(crop.outWidth.toFloat() / crop.width, crop.outHeight.toFloat() / crop.height)
            canvas.translate(-crop.x.toFloat(), -crop.y.toFloat())
            val whole = Rect.makeWH(picture.width.toFloat(), picture.height.toFloat())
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
