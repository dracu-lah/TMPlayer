package com.tmplayer.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.tmplayer.ui.theme.Motion
import java.io.File

// Android's half of [Thumbnails]: ImageDecoder with hardware bitmaps on Android 9+ non-low-RAM
// devices, falling back to software BitmapFactory (RGB_565 / ARGB_8888) on low-RAM devices,
// API < 28, alpha/software-pixel-read paths, or environments where hardware allocation fails.

/** An opaque picture from [argb], one Int per pixel, row by row ([MiniBlur]). */
internal fun imageFromPixels(argb: IntArray, width: Int, height: Int): ImageBitmap =
    Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

internal fun decodeImage(data: ByteArray): ImageBitmap? =
    runCatching { BitmapFactory.decodeByteArray(data, 0, data.size) }.getOrNull()?.asImageBitmap()

/**
 * Whether a file decode may use [ImageDecoder.ALLOCATOR_HARDWARE]: Android 9+ (API 28+), not a
 * low-RAM device ([Motion.lowEnd]), and no caller needs CPU pixel access ([softwarePixelsNeeded]
 * or [alpha], which title logos read pixels from for tone detection).
 */
internal fun shouldUseHardwareBitmap(
    sdkInt: Int = Build.VERSION.SDK_INT,
    lowRam: Boolean = Motion.lowEnd,
    alpha: Boolean = false,
    softwarePixelsNeeded: Boolean = false,
): Boolean = sdkInt >= Build.VERSION_CODES.P && !lowRam && !alpha && !softwarePixelsNeeded

/**
 * Decodes [path] downsampled to [maxWidth]. Uses [ImageDecoder] with [ImageDecoder.ALLOCATOR_HARDWARE]
 * when [shouldUseHardwareBitmap] allows it, and software [BitmapFactory] (`RGB_565` for opaque,
 * `ARGB_8888` for [alpha] or [highQuality], the hero backdrop, whose dark fades band in 565) otherwise or if hardware decoding fails.
 */
internal fun decodeImageFile(
    path: String,
    maxWidth: Int,
    alpha: Boolean = false,
    softwarePixelsNeeded: Boolean = false,
    highQuality: Boolean = false,
): ImageBitmap? {
    if (shouldUseHardwareBitmap(alpha = alpha, softwarePixelsNeeded = softwarePixelsNeeded) &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    ) {
        val hw = runCatching { decodeHardware(path, maxWidth) }
        if (hw.isSuccess) return hw.getOrNull()
    }
    return decodeSoftware(path, maxWidth, alpha || highQuality)
}

@RequiresApi(Build.VERSION_CODES.P)
private fun decodeHardware(path: String, maxWidth: Int): ImageBitmap? {
    val file = File(path)
    if (!file.isFile || file.length() <= 0L) return null
    val source = ImageDecoder.createSource(file)
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
        decoder.isMutableRequired = false
        val srcW = info.size.width
        val srcH = info.size.height
        if (maxWidth > 0 && srcW > maxWidth && srcH > 0) {
            val targetH = ((srcH.toLong() * maxWidth + srcW / 2) / srcW).toInt().coerceAtLeast(1)
            decoder.setTargetSize(maxWidth, targetH)
        }
    }
    return bitmap.asImageBitmap()
}

private fun decodeSoftware(path: String, maxWidth: Int, alpha: Boolean): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    if (maxWidth > 0) {
        while (bounds.outWidth / sample > maxWidth * 2) sample *= 2
    }
    val sampled = bounds.outWidth / sample
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = if (alpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        // Sampling only halves, so a picture up to twice [maxWidth] would keep its full size: an
        // original still 1920 wide is 4 MB. Scaled to [maxWidth] as it is decoded instead.
        if (sampled > maxWidth && maxWidth > 0) {
            inScaled = true
            inDensity = sampled
            inTargetDensity = maxWidth
        }
    }
    // prepareToDraw lets the render thread upload the texture while it is idle, ahead of the frame
    // that first shows the tile, rather than inside it: Coil and Glide do the same.
    return BitmapFactory.decodeFile(path, options)?.also { it.prepareToDraw() }?.asImageBitmap()
}

/**
 * Ensures [this] is backed by a software bitmap so CPU pixel reads and software [Canvas] draws
 * (such as [shrink] for backdrops) never fail on [Bitmap.Config.HARDWARE].
 */
internal fun ImageBitmap.asSoftware(): ImageBitmap {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return this
    val android = asAndroidBitmap()
    if (android.config != Bitmap.Config.HARDWARE) return this
    return android.copy(Bitmap.Config.ARGB_8888, false)?.asImageBitmap() ?: this
}

internal fun ImageBitmap.byteCount(): Int = asAndroidBitmap().byteCount

/**
 * Hands the pictures back when the system says it needs the memory: all of them when it is
 * critical, in front (the player playing over Home on a 1 GB stick) or behind (about to be
 * killed), half of them otherwise. Only TRIM_MEMORY_COMPLETE emptied the cache before, so a
 * stick playing a video kept Home's whole poster cache while the system was already
 * killing other apps to feed the player. On a low-end device all of them from
 * TRIM_MEMORY_RUNNING_LOW up ([MemoryTrim]).
 */
fun Thumbnails.trim(level: Int, lowEnd: Boolean = false) = trim(
    everything = MemoryTrim.of(level, lowEnd).pictures == MemoryTrim.Pictures.All,
)

/** Android samples a picture down to the width asked for, so the cache keys it by that width. */
internal const val decodesFullSize: Boolean = false

/** The copy the metadata names: a phone and a television already draw it at about its size. */
@Suppress("UNUSED_PARAMETER")
internal fun sharperUrl(url: String, pixels: Int): String = url

/** Bilinear, as always on Android: cheap enough for a television stick. */
internal val artFilter: androidx.compose.ui.graphics.FilterQuality = androidx.compose.ui.graphics.FilterQuality.Low

/** TDLib's file [fileId], downloaded to [path], decoded as [decodeImageFile] does. */
@Suppress("UNUSED_PARAMETER")
internal suspend fun decodeTdImage(
    fileId: Int,
    path: String,
    maxWidth: Int,
    softwarePixelsNeeded: Boolean = false,
): ImageBitmap? = decodeImageFile(path, maxWidth, softwarePixelsNeeded = softwarePixelsNeeded)
