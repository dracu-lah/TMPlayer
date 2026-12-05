package com.tmplayer.ui.settings

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.tmplayer.data.FeedbackShots
import com.tmplayer.data.Shot
import com.tmplayer.platform.Logger
import com.tmplayer.ui.components.ShotKit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Screenshots on a report (T3), on the phone: the system's own picker, and the re-encode that drops
 * everything but pixels. The picture is decoded by [BitmapFactory] and written again by
 * [Bitmap.compress], so EXIF, XMP, the location and the camera's own notes never reach the file that
 * is sent; [FeedbackShots.fit] then checks what was written (no metadata, 2 MB at most) before it is
 * kept. Nothing is read beyond what the viewer picked, and nothing is written to the gallery.
 */
object AndroidShotCodec {

    private const val TAG = "FeedbackShot"
    private const val PREVIEW_SIDE = 192

    /**
     * The picture [raw] holds as a [Shot] that is safe to send, or null when it is not a picture this
     * device can read, is too large to read, or still does not fit after shrinking. Never throws
     * except for cancellation; heavy, so call it off the main thread.
     */
    fun prepare(raw: ByteArray): Shot? {
        if (raw.isEmpty() || raw.size > FeedbackShots.MAX_SOURCE_BYTES) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            if (!FeedbackShots.decodable(bounds.outWidth, bounds.outHeight)) return null
            // A photo (JPEG, WebP, HEIC) skips the lossless try: a PNG of one is several megabytes.
            val photo = bounds.outMimeType?.let { it != "image/png" && it != "image/gif" && it != "image/bmp" } ?: false
            val decoded = decode(raw, bounds.outWidth, bounds.outHeight, FeedbackShots.MAX_SIDE) ?: return null
            val upright = turned(decoded, orientationOf(raw))
            try {
                FeedbackShots.fit(photo) { attempt -> encode(upright, attempt) }
            } finally {
                if (upright !== decoded) decoded.recycle()
                upright.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "A screenshot could not be prepared", e)
            null
        } catch (e: OutOfMemoryError) {
            Logger.w(TAG, "A screenshot was too big to prepare", e)
            null
        }
    }

    /** [raw] decoded no larger than needed for [side] (a power of two sample, so a big photo never takes its full memory). */
    private fun decode(raw: ByteArray, width: Int, height: Int, side: Int): Bitmap? {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= side) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
    }

    /** The EXIF orientation of [raw] (1 when it has none, or on Android 6 where the reader is not there); only the turn is read, nothing is kept. */
    private fun orientationOf(raw: ByteArray): Int {
        if (Build.VERSION.SDK_INT < 24) return 1
        return runCatching {
            android.media.ExifInterface(ByteArrayInputStream(raw)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
        }.getOrDefault(1)
    }

    private fun turned(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.preScale(-1f, 1f)
            3 -> matrix.postRotate(180f)
            4 -> matrix.preScale(1f, -1f)
            5 -> { matrix.postRotate(90f); matrix.preScale(-1f, 1f) }
            6 -> matrix.postRotate(90f)
            7 -> { matrix.postRotate(270f); matrix.preScale(-1f, 1f) }
            8 -> matrix.postRotate(270f)
            else -> return source
        }
        return runCatching { Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true) }.getOrDefault(source)
    }

    private fun encode(source: Bitmap, attempt: FeedbackShots.Attempt): ByteArray? {
        val (w, h) = FeedbackShots.scaled(source.width, source.height, attempt.maxSide)
        val sized = if (w == source.width && h == source.height) source else Bitmap.createScaledBitmap(source, w, h, true)
        // JPEG has no transparency: what was clear is drawn on white, never black.
        val flat = if (attempt.format == FeedbackShots.Type.Jpeg) {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(sized, 0f, 0f, null) } }
        } else {
            sized
        }
        return try {
            val out = ByteArrayOutputStream()
            val ok = when (attempt.format) {
                FeedbackShots.Type.Png -> flat.compress(Bitmap.CompressFormat.PNG, 100, out)
                FeedbackShots.Type.Jpeg -> flat.compress(Bitmap.CompressFormat.JPEG, attempt.quality, out)
                FeedbackShots.Type.Webp -> false
            }
            if (ok) out.toByteArray() else null
        } finally {
            if (flat !== sized) flat.recycle()
            if (sized !== source) sized.recycle()
        }
    }

    /** A small picture of [shot] for the form. */
    fun preview(shot: Shot): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(shot.bytes, 0, shot.bytes.size, bounds)
        return decode(shot.bytes, bounds.outWidth, bounds.outHeight, PREVIEW_SIDE)?.asImageBitmap()
    }

    /** The bytes at [uri], or null when it is more than [FeedbackShots.MAX_SOURCE_BYTES], or cannot be read. */
    fun read(resolver: ContentResolver, uri: Uri): ByteArray? = runCatching {
        resolver.openInputStream(uri)?.use { readCapped(it) }
    }.getOrNull()

    internal fun readCapped(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            out.write(chunk, 0, n)
            if (out.size() > FeedbackShots.MAX_SOURCE_BYTES) return null
        }
        return out.toByteArray()
    }
}

/**
 * The phone's [ShotKit]: the system's picker for images (Files or Photos, whichever the viewer's
 * phone offers, no storage permission needed) and [AndroidShotCodec]. The choice is read and
 * re-encoded one by one on a background thread, the extra picture over the cap included so the form
 * can say it is too many.
 */
@Composable
fun rememberShotKit(): ShotKit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending = remember { Pending() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val done = pending.onPicked
        pending.onPicked = null
        if (done != null) {
            scope.launch {
                val shots = withContext(Dispatchers.IO) {
                    uris.take(pending.max + 1).map { uri -> AndroidShotCodec.read(context.contentResolver, uri)?.let { AndroidShotCodec.prepare(it) } }
                }
                done(shots)
            }
        }
    }
    return remember(launcher) {
        object : ShotKit {
            override fun pick(max: Int, onPicked: (List<Shot?>) -> Unit) {
                pending.max = max
                pending.onPicked = onPicked
                // No picker on this phone (a stripped build): the form is told nothing was chosen.
                runCatching { launcher.launch("image/*") }.onFailure {
                    pending.onPicked = null
                    onPicked(emptyList())
                }
            }

            override fun preview(shot: Shot): ImageBitmap? = AndroidShotCodec.preview(shot)
        }
    }
}

private class Pending {
    var max: Int = FeedbackShots.MAX_COUNT
    var onPicked: ((List<Shot?>) -> Unit)? = null
}
