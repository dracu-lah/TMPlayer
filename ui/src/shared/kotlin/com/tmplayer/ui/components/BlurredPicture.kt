package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.tmplayer.data.MiniBlur
import com.tmplayer.data.Thumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * [source] cropped to fill this frame and blurred by [radius], as `Modifier.blur` over a cropped
 * picture looks. The blur is made once, off the main thread, into a small copy kept with the
 * pictures ([Thumbnails]) and drawn as a plain image: `Modifier.blur` ran its passes again on every
 * frame, which was about 20 render passes a frame in Search. It also blurs below Android 12, where
 * the modifier draws nothing.
 *
 * Nothing is drawn until the blurred copy is there, or when it cannot be made: never [source]
 * itself, which an 18+ cover depends on ([SensitiveCover]).
 */
@Composable
fun BlurredPicture(
    source: ImageBitmap,
    radius: Dp,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    alignment: BiasAlignment = BiasAlignment(0f, 0f),
    /** Rows of [source] at the top and the foot that are not drawn ([LetterboxTrim]). */
    cropTop: Int = 0,
    cropFoot: Int = 0,
) {
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    var frame by remember { mutableStateOf(IntSize.Zero) }
    var shown by remember(source) { mutableStateOf<ImageBitmap?>(null) }
    fun plan(size: IntSize) = BlurPlan.of(source, size, radiusPx, alignment, cropTop, cropFoot)
    // The size is read in the effect, not in composition: a new one composes nothing again.
    LaunchedEffect(source, radiusPx, alignment, cropTop, cropFoot) {
        snapshotFlow { frame }.collectLatest { size ->
            val wanted = plan(size) ?: return@collectLatest
            shown = Thumbnails.peekBlurred(wanted.key)
                ?: withContext(Dispatchers.Default) { runCatching { BlurPlan.make(source, wanted) }.getOrNull() }
                    ?.also { Thumbnails.keepBlurred(wanted.key, it) }
        }
    }
    Spacer(
        modifier
            // A copy already made is drawn on the first frame: layout comes before draw.
            .onSizeChanged { size ->
                frame = size
                plan(size)?.let { Thumbnails.peekBlurred(it.key) }?.let { shown = it }
            }
            .drawBehind {
                val picture = shown ?: return@drawBehind
                drawImage(
                    picture,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    alpha = alpha,
                    filterQuality = FilterQuality.Low,
                )
            },
    )
}

/** What one blurred copy is made from: the part of the source, the copy's size and its box radius. */
internal data class BlurPlan(
    val key: String,
    val srcX: Int,
    val srcY: Int,
    val srcW: Int,
    val srcH: Int,
    val outW: Int,
    val outH: Int,
    val radius: Int,
) {
    companion object {
        /** Makes the copy; a variable so a test can hold it back or fail it. */
        @Volatile
        var make: (ImageBitmap, BlurPlan) -> ImageBitmap = ::frost

        fun frost(source: ImageBitmap, plan: BlurPlan): ImageBitmap =
            MiniBlur.frosted(source, plan.srcX, plan.srcY, plan.srcW, plan.srcH, plan.outW, plan.outH, plan.radius)

        /** A number for each source, which holds no reference to it: the cache key stays no heavier than its picture. */
        private val ids = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ImageBitmap, Long>())
        private var lastId = 0L

        /** The copy [source] needs in a frame of [frame] pixels blurred by [radiusPx]; null before the frame has a size. */
        fun of(source: ImageBitmap, frame: IntSize, radiusPx: Float, alignment: BiasAlignment, cropTop: Int, cropFoot: Int): BlurPlan? {
            val width = source.width
            val height = source.height - cropTop - cropFoot
            if (frame.width <= 0 || frame.height <= 0 || width <= 0 || height <= 0) return null
            // The crop that fills the frame, as ContentScale.Crop takes it.
            val scale = maxOf(frame.width.toFloat() / width, frame.height.toFloat() / height)
            val srcW = (frame.width / scale).roundToInt().coerceIn(1, width)
            val srcH = (frame.height / scale).roundToInt().coerceIn(1, height)
            val srcX = ((width - srcW) * (alignment.horizontalBias + 1f) / 2f).roundToInt()
            val srcY = cropTop + ((height - srcH) * (alignment.verticalBias + 1f) / 2f).roundToInt()
            // Skia's sigma for a blur radius, then a copy small enough that the blur left to do is
            // a few pixels: what is thrown away in the shrink the blur would have thrown away too.
            val sigma = radiusPx * BLUR_SIGMA_SCALE + 0.5f
            val shrink = maxOf(1f, sigma / COPY_SIGMA, maxOf(frame.width, frame.height) / MAX_SIDE.toFloat())
            val outW = ceil(frame.width / shrink).toInt().coerceAtLeast(1)
            val outH = ceil(frame.height / shrink).toInt().coerceAtLeast(1)
            // Three box passes of radius r spread as far as a Gaussian of sigma sqrt(r (r + 1)).
            val small = sigma * outW / frame.width
            val radius = ((sqrt(1f + 4f * small * small) - 1f) / 2f).roundToInt().coerceAtLeast(1)
            val id = ids[source] ?: (++lastId).also { ids[source] = it }
            return BlurPlan("blur:$id:$srcX,$srcY,$srcW,$srcH:${outW}x$outH:$radius", srcX, srcY, srcW, srcH, outW, outH, radius)
        }

        private const val BLUR_SIGMA_SCALE = 0.57735f
        private const val COPY_SIGMA = 4.5f
        private const val MAX_SIDE = 320
    }
}
