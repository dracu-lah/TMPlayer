package com.tmplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.Log
import com.tmplayer.promo.LargeLibrary
import java.io.File
import kotlin.random.Random

/**
 * The large library's pictures, drawn here so that decoding and caching cost what they would with
 * real ones: each name its own picture at a real backdrop's or poster's size. Kept in this build's
 * cache (`large-art`, some tens of MB): `adb shell pm clear com.tmplayer.promo` removes them.
 */
internal object PromoLargeArt {

    /** Null for a name that is not one of the large library's. */
    fun bytes(context: Context, name: String): ByteArray? {
        val tall = name.startsWith(LargeLibrary.TALL)
        if (!tall && !name.startsWith(LargeLibrary.WIDE)) return null
        val number = name.substringAfterLast('_').toIntOrNull() ?: return null
        val dir = File(context.cacheDir, "large-art").apply { mkdirs() }
        val file = File(dir, "$name.jpg")
        if (!file.isFile) {
            Log.i("TMPlayerPromo", "drawing $file")
            val bitmap = if (tall) draw(500, 750, number + 1_000, number) else draw(1280, 720, number, number)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
        }
        return file.readBytes()
    }

    private fun draw(width: Int, height: Int, seed: Int, number: Int): Bitmap {
        val random = Random(seed)
        fun colour(alpha: Int = 255) = Color.argb(alpha, random.nextInt(256), random.nextInt(256), random.nextInt(256))
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colour(), colour(), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        // Plenty of detail: a flat picture would decode and compress far faster than a photo.
        repeat(600) {
            paint.color = colour(120)
            canvas.drawCircle(random.nextInt(width).toFloat(), random.nextInt(height).toFloat(), 2f + random.nextInt(height / 10), paint)
        }
        paint.color = Color.WHITE
        paint.textSize = height / 4f
        canvas.drawText(number.toString(), width / 12f, height / 2f, paint)
        return bitmap
    }
}
