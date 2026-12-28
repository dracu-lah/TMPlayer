package com.tmplayer.data

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.io.File

// The desktop's half of [Thumbnails]: Skia decodes and downsamples pictures via [Codec].

/** An opaque picture from [argb], one Int per pixel, row by row ([MiniBlur]). */
internal fun imageFromPixels(argb: IntArray, width: Int, height: Int): ImageBitmap {
    val bytes = ByteArray(argb.size * 4)
    for (i in argb.indices) {
        val p = argb[i]
        bytes[i * 4] = (p shr 16).toByte()
        bytes[i * 4 + 1] = (p shr 8).toByte()
        bytes[i * 4 + 2] = p.toByte()
        bytes[i * 4 + 3] = 0xFF.toByte()
    }
    val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)
    return Image.makeRaster(info, bytes, width * 4).toComposeImageBitmap()
}

internal fun decodeImage(data: ByteArray): ImageBitmap? =
    runCatching { Image.makeFromEncoded(data).toComposeImageBitmap() }.getOrNull()

/** Largest file read into memory for decoding; guards against non-image files. */
private const val MAX_DECODE_FILE_BYTES = 64L * 1024 * 1024

/**
 * Decodes [path] via Skia [Codec], downsampling to [maxWidth] when wider. Uses codec-level scaled
 * dimensions when the format supports it (JPEG DCT scaling, WebP), and scales cleanly via Skia
 * [Canvas] when the codec decodes larger than [maxWidth] (such as PNG).
 */
@Suppress("UNUSED_PARAMETER")
internal fun decodeImageFile(
    path: String,
    maxWidth: Int,
    alpha: Boolean = false,
    softwarePixelsNeeded: Boolean = false,
    highQuality: Boolean = false,
): ImageBitmap? {
    val file = File(path)
    val size = file.length()
    if (!file.isFile || size <= 0L || size > MAX_DECODE_FILE_BYTES) return null
    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
    return decodeScaled(bytes, maxWidth, alpha)
}

internal fun decodeScaled(bytes: ByteArray, maxWidth: Int, alpha: Boolean = false): ImageBitmap? = runCatching {
    Data.makeFromBytes(bytes).use { data ->
        Codec.makeFromData(data).use { codec ->
            if (codec.encodedOrigin != EncodedOrigin.TOP_LEFT) {
                return decodeOriented(bytes, maxWidth, alpha)
            }
            val srcW = codec.width
            val srcH = codec.height
            if (srcW <= 0 || srcH <= 0) return null
            val needsDownscale = maxWidth > 0 && srcW > maxWidth
            val targetW = if (needsDownscale) maxWidth else srcW
            val targetH = if (needsDownscale) {
                ((srcH.toLong() * targetW + srcW / 2) / srcW).toInt().coerceAtLeast(1)
            } else {
                srcH
            }
            // By what the file holds, not by [alpha]: Skia refuses to read a picture with an alpha
            // channel (a PNG poster) as an opaque one, which drew nothing at all.
            val alphaType = if (codec.imageInfo.isOpaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL
            val decoded = decodeWithCodec(codec, targetW, targetH, srcW, srcH, alphaType) ?: return null
            if (decoded.width <= targetW) {
                decoded.setImmutable()
                return decoded.asComposeImageBitmap()
            }
            try {
                decoded.setImmutable()
                Image.makeFromBitmap(decoded).use { img -> scaleImage(img, targetW, targetH, alphaType) }
            } finally {
                decoded.close()
            }
        }
    }
}.getOrNull()

/**
 * Fallback for EXIF-rotated images: [Image.makeFromEncoded] applies [EncodedOrigin] automatically,
 * and we scale down to [maxWidth] if the oriented image is wider.
 */
private fun decodeOriented(bytes: ByteArray, maxWidth: Int, alpha: Boolean): ImageBitmap? =
    Image.makeFromEncoded(bytes).use { img ->
        val srcW = img.width
        val srcH = img.height
        if (srcW <= 0 || srcH <= 0) return null
        if (maxWidth <= 0 || srcW <= maxWidth) return img.toComposeImageBitmap()
        val targetH = ((srcH.toLong() * maxWidth + srcW / 2) / srcW).toInt().coerceAtLeast(1)
        val alphaType = if (alpha && !img.isOpaque) ColorAlphaType.PREMUL else ColorAlphaType.OPAQUE
        scaleImage(img, maxWidth, targetH, alphaType)
    }

private fun scaleImage(img: Image, targetW: Int, targetH: Int, alphaType: ColorAlphaType): ImageBitmap? {
    val target = Bitmap()
    if (!target.allocPixels(ImageInfo.makeN32(targetW, targetH, alphaType))) {
        target.close()
        return null
    }
    try {
        Canvas(target).use { canvas ->
            canvas.drawImageRect(
                img,
                Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
                Rect.makeWH(targetW.toFloat(), targetH.toFloat()),
                SamplingMode.LINEAR,
                null,
                true,
            )
        }
    } catch (t: Throwable) {
        target.close()
        throw t
    }
    target.setImmutable()
    return target.asComposeImageBitmap()
}

private fun decodeWithCodec(
    codec: Codec,
    targetW: Int,
    targetH: Int,
    srcW: Int,
    srcH: Int,
    alphaType: ColorAlphaType,
): Bitmap? {
    if (targetW in 1 until srcW) {
        tryReadScaled(codec, targetW, targetH, alphaType)?.let { return it }
        // JPEG codecs decode directly at 1/2, 1/4 or 1/8 DCT steps when exact target size is rejected.
        for (divisor in intArrayOf(8, 4, 2)) {
            val scaledW = (srcW + divisor - 1) / divisor
            val scaledH = (srcH + divisor - 1) / divisor
            if (scaledW in targetW until srcW && scaledH > 0) {
                tryReadScaled(codec, scaledW, scaledH, alphaType)?.let { return it }
            }
        }
    }
    return tryReadScaled(codec, srcW, srcH, alphaType)
}

private fun tryReadScaled(codec: Codec, width: Int, height: Int, alphaType: ColorAlphaType): Bitmap? {
    val bitmap = Bitmap()
    if (!bitmap.allocPixels(ImageInfo.makeN32(width, height, alphaType))) {
        bitmap.close()
        return null
    }
    val ok = runCatching { codec.readPixels(bitmap) }.isSuccess
    if (!ok) {
        bitmap.close()
        return null
    }
    return bitmap
}

internal fun ImageBitmap.asSoftware(): ImageBitmap = this

internal fun ImageBitmap.byteCount(): Int = width * height * 4

/**
 * The desktop decodes every picture at its full size ([decodeImageFile]), so one decode serves
 * every width it is drawn at and the cache keys an online picture by its address alone.
 */
internal const val decodesFullSize: Boolean = true

/**
 * A provider's larger copy of [url] for a picture drawn [pixels] wide: a desktop window draws
 * posters and the Home carousel far wider than the copies the metadata names.
 */
internal fun sharperUrl(url: String, pixels: Int): String = com.tmplayer.online.MetaImageSize.atLeast(url, pixels)

/**
 * How a picture is sampled when it is drawn at another size: with mipmaps, so a large poster
 * drawn smaller stays smooth instead of shimmering, and bilinear when it is drawn larger.
 */
internal val artFilter: androidx.compose.ui.graphics.FilterQuality = androidx.compose.ui.graphics.FilterQuality.Medium

/** TDLib's file [fileId], downloaded to [path], decoded as [decodeImageFile] does. */
@Suppress("UNUSED_PARAMETER")
internal suspend fun decodeTdImage(
    fileId: Int,
    path: String,
    maxWidth: Int,
    softwarePixelsNeeded: Boolean = false,
): ImageBitmap? = decodeImageFile(path, maxWidth, softwarePixelsNeeded = softwarePixelsNeeded)
