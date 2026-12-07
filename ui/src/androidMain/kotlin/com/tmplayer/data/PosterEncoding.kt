package com.tmplayer.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import java.io.ByteArrayOutputStream

/**
 * Android's half of "Choose your own picture": [bytes] (already checked by [CustomPoster.probe] as
 * [picture]) decoded sampled down, stood upright by its EXIF turn, cut to the poster's two by three
 * at the centre, scaled to at most [CustomPoster.WIDTH] wide (never up) and written as a JPEG at
 * [CustomPoster.QUALITY]. A clear ground is laid over [CustomPoster.GROUND_ARGB] first. Every piece of
 * metadata is gone, since a new file is written. Null when it cannot be decoded (a damaged picture,
 * or not enough memory): the caller says so plainly.
 */
internal fun encodeOwnPoster(bytes: ByteArray, picture: CustomPoster.Probe.Picture): ByteArray? = try {
    val crop = CustomPoster.cropFor(picture.width, picture.height)
    if (crop == null) {
        null
    } else {
        val turned = picture.orientation in 5..8
        val rawWidth = if (turned) picture.height else picture.width
        val rawHeight = if (turned) picture.width else picture.height
        // Sampling halves while the cut stays at least as wide as the result, and a long strip is
        // sampled further so the whole picture never decodes at 64 MB or more ([CustomPoster.sampleFor]).
        val sample = CustomPoster.sampleFor(rawWidth, rawHeight, crop)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (decoded == null) {
            null
        } else {
            val result = Bitmap.createBitmap(crop.outWidth, crop.outHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            canvas.drawColor(CustomPoster.GROUND_ARGB)
            val upright = CustomPoster.uprightMatrix(picture.orientation, rawWidth, rawHeight)
            val matrix = Matrix().apply {
                // The sampled copy back to the picture's own size, then upright, then the cut, then the result's size.
                postScale(rawWidth.toFloat() / decoded.width, rawHeight.toFloat() / decoded.height)
                postConcat(Matrix().apply { setValues(floatArrayOf(upright[0], upright[1], upright[2], upright[3], upright[4], upright[5], 0f, 0f, 1f)) })
                postTranslate(-crop.x.toFloat(), -crop.y.toFloat())
                postScale(crop.outWidth.toFloat() / crop.width, crop.outHeight.toFloat() / crop.height)
            }
            canvas.drawBitmap(decoded, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            decoded.recycle()
            val out = ByteArrayOutputStream()
            val ok = result.compress(Bitmap.CompressFormat.JPEG, CustomPoster.QUALITY, out)
            result.recycle()
            if (ok) out.toByteArray() else null
        }
    }
} catch (e: Exception) {
    null
} catch (e: OutOfMemoryError) {
    null
}
