package com.tmplayer.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.tmplayer.data.FeedbackShots
import com.tmplayer.data.Shot
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.desktop.os.FilePicker
import com.tmplayer.platform.Logger
import com.tmplayer.ui.components.ShotKit
import com.tmplayer.ui.i18n.LocalStrings
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * Screenshots on a report (T3), on the desktop: the OS's own file dialog, and the re-encode that
 * drops everything but pixels. The picture is decoded by Skia (the decoder the app already draws
 * with, PNG, JPEG and WebP) and drawn onto a new surface that is encoded again, so EXIF, XMP and the
 * location of a photo never reach the file that is sent. [FeedbackShots.fit] checks what was written
 * (no metadata, 2 MB at most) before it is kept.
 */
object DesktopShotCodec {

    private const val TAG = "FeedbackShot"
    private const val PREVIEW_SIDE = 192

    /**
     * The picture [raw] holds as a [Shot] that is safe to send, or null when it is not a picture, is too
     * large to read, or still does not fit after shrinking. Never throws except for cancellation;
     * heavy, so call it off the main thread.
     */
    fun prepare(raw: ByteArray): Shot? {
        if (raw.isEmpty() || raw.size > FeedbackShots.MAX_SOURCE_BYTES) return null
        return try {
            val format = Codec.makeFromData(Data.makeFromBytes(raw)).use { it.encodedImageFormat }
            val image = Image.makeFromEncoded(raw)
            try {
                if (!FeedbackShots.decodable(image.width, image.height)) return null
                // A photo (JPEG, WebP) skips the lossless try: a PNG of one is several megabytes.
                val photo = format == EncodedImageFormat.JPEG || format == EncodedImageFormat.WEBP
                FeedbackShots.fit(photo) { attempt -> encode(image, attempt) }
            } finally {
                image.close()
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

    private fun encode(image: Image, attempt: FeedbackShots.Attempt): ByteArray? {
        val (w, h) = FeedbackShots.scaled(image.width, image.height, attempt.maxSide)
        Surface.makeRasterN32Premul(w, h).use { surface ->
            val canvas: Canvas = surface.canvas
            // JPEG has no transparency: what was clear is drawn on white, never black.
            canvas.clear(if (attempt.format == FeedbackShots.Type.Jpeg) Color.WHITE else Color.TRANSPARENT)
            canvas.drawImageRect(
                image,
                Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                Rect.makeWH(w.toFloat(), h.toFloat()),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                null,
                true,
            )
            surface.makeImageSnapshot().use { snapshot ->
                val encoded = when (attempt.format) {
                    FeedbackShots.Type.Png -> snapshot.encodeToData(EncodedImageFormat.PNG)
                    FeedbackShots.Type.Jpeg -> snapshot.encodeToData(EncodedImageFormat.JPEG, attempt.quality)
                    FeedbackShots.Type.Webp -> null
                }
                return encoded?.use { it.bytes }
            }
        }
    }

    /** A small picture of [shot] for the form. */
    fun preview(shot: Shot): ImageBitmap? = runCatching {
        Image.makeFromEncoded(shot.bytes).use { image ->
            val (w, h) = FeedbackShots.scaled(image.width, image.height, PREVIEW_SIDE)
            Surface.makeRasterN32Premul(w, h).use { surface ->
                surface.canvas.drawImageRect(
                    image,
                    Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                    Rect.makeWH(w.toFloat(), h.toFloat()),
                    FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                    null,
                    true,
                )
                surface.makeImageSnapshot().toComposeImageBitmap()
            }
        }
    }.getOrNull()

    /** The bytes of [file], or null when it is more than [FeedbackShots.MAX_SOURCE_BYTES] or cannot be read. */
    fun read(file: File): ByteArray? = runCatching {
        if (!file.isFile || file.length() > FeedbackShots.MAX_SOURCE_BYTES) null else file.readBytes()
    }.getOrNull()
}

/**
 * The desktop's [ShotKit]: the OS's file dialog for pictures ([FilePicker.openImages]) and
 * [DesktopShotCodec]. The choice is read and re-encoded one by one off the main thread, the extra
 * picture over the cap included so the form can say it is too many.
 */
@Composable
fun rememberShotKit(): ShotKit {
    val scope = rememberCoroutineScope()
    val title = LocalStrings.current.feedbackShotsAdd
    return remember(title) {
        object : ShotKit {
            override fun pick(max: Int, onPicked: (List<Shot?>) -> Unit) {
                scope.launch {
                    val files = runCatchingCancellable { FilePicker.openImages(title, max + 1) }.getOrDefault(emptyList())
                    val shots = withContext(Dispatchers.IO) {
                        files.take(max + 1).map { file -> DesktopShotCodec.read(file)?.let { DesktopShotCodec.prepare(it) } }
                    }
                    onPicked(shots)
                }
            }

            override fun preview(shot: Shot): ImageBitmap? = DesktopShotCodec.preview(shot)
        }
    }
}
