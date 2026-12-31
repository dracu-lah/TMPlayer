package com.tmplayer.ui.components

import com.tmplayer.ui.theme.rememberMotion
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.padding
import com.tmplayer.data.MediaItem
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.data.PerfLog
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.tmplayer.data.Thumbnails
import com.tmplayer.data.decodesFullSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import com.tmplayer.online.MetaImageSize
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A large picture behind a hero or a page, from the best art a video has.
 *
 * The chain, best first: the online wide picture ([wideUrl], a backdrop or an episode's still,
 * fetched at the provider's size of at least [ONLINE_WIDTH] on every platform, since the metadata
 * names a w780 backdrop that a television stretches soft across its width); the full Telegram thumbnail; the inline preview, which
 * stretched this far is already a blur; and last the video's [GeneratedCover]. Each step fades
 * into the next over [Motion.Role.FadeLarge], so a better picture arriving never pops.
 *
 * Telegram's thumbnails are 320 pixels wide at best, and one stretched across a television is a
 * smear of blocks. So a picture under [SHARP_MIN_WIDTH] is not stretched sharp: the frame gets
 * [Thumbnails.backdrop], a 32 pixel shrink of it drawn across the whole frame with bilinear
 * filtering, blurred too, so the whole frame reads as a soft loading placeholder rather than a
 * small sharp picture sitting oddly on a blurred field (user, 2026-10-31).
 *
 * [alignment] places a picture cropped to a frame wider than its own shape: a frame much wider
 * than tall keeps the picture's top, where the people usually are, with [Alignment.TopCenter].
 *
 * A device short of memory draws the same chain: the online picture is a w780 backdrop, about
 * 0.7 MB decoded, and drawing the field alone there left the carousel a blur of colour on a 1 GB
 * television stick. The scrims that text needs over all of this are the caller's ([com.tmplayer.ui.theme.Scrims]).
 */
@Composable
fun ArtBackdrop(
    source: BackdropSource,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    onArt: ((BackdropArt?) -> Unit)? = null,
) {
    var drawn by remember { mutableIntStateOf(0) }
    val art = rememberBackdropArt(source, drawn)
    LaunchedEffect(art, onArt) { onArt?.invoke(art) }

    Box(modifier.onSizeChanged { drawn = it.width }) {
        // From nothing too, so the first picture fades in rather than popping.
        Crossfade(targetState = art, animationSpec = Motion.enter(Motion.Role.FadeLarge, rememberMotion()), label = "artBackdrop") { step ->
            when {
                step == null -> Unit
                step.picture != null && step.field == null -> Image(
                    painter = remember(step) { step.painter!! },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = alignment,
                    modifier = Modifier.fillMaxSize(),
                )
                // A picture too small to fill the frame: shown at its own size, never upscaled,
                // over a blurred copy of itself that fills the rest.
                step.picture != null && step.field != null -> Box(Modifier.fillMaxSize()) {
                    StandInField(step.field, step.privacy)
                    Image(
                        painter = remember(step) { step.painter!! },
                        contentDescription = null,
                        contentScale = ContentScale.Inside,
                        alignment = alignment,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // The field alone, full size: a low-res picture reads as a loading placeholder
                // blurred whole, not as a small sharp inset over a blurred field (user, 2026-10-31:
                // the inset read as its own, oddly small picture rather than part of the backdrop).
                step.field != null -> StandInField(step.field, step.privacy)
                // The colours alone: the cover's big number and chat initial sit in its top
                // corners, where a page's Close or Back floats, and the page already says both.
                else -> GeneratedCover(
                    remember(source.cover) { source.cover.copy(number = null, chatInitial = null) },
                    Modifier.fillMaxSize(),
                    showTitle = false,
                )
            }
        }
        source.gated?.takeIf { SensitiveGate.hidden(it) }?.let {
            SensitiveBackdropChip(it, Modifier.align(Alignment.TopEnd).padding(12.dp))
        }
    }
}

/**
 * The small stand-in across the whole frame, blurred, or stretched as it is on a television and
 * with "Reduce blur", unless it stands for an 18+ picture ([privacy]).
 */
@Composable
private fun StandInField(field: ImageBitmap, privacy: Boolean) {
    if (com.tmplayer.ui.theme.Motion.television || (!privacy && !com.tmplayer.ui.theme.Frost.softPictures)) {
        Image(
            bitmap = field,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        BlurredPicture(field, STAND_IN_BLUR, Modifier.fillMaxSize())
    }
}

/**
 * Where an [ArtBackdrop]'s picture comes from: a video's own art, its [cover] for when it has
 * none, and the online [wideUrl] when metadata is on and matched.
 */
@Immutable
data class BackdropSource(
    val miniThumbnail: ByteArray?,
    val thumbnailFileId: Int,
    val cover: Cover,
    val wideUrl: String? = null,
    /**
     * The online poster, for a title the providers have no wide picture of: drawn over its own
     * blurred field ([EdgeBackdrop]) rather than Telegram's 320 pixel thumbnail blown up.
     */
    val posterUrl: String? = null,
    /**
     * The video this backdrop is of, when it can be 18+ (LG7): while [SensitiveGate] hides it the
     * backdrop is its minithumbnail alone, softened, with the "18+" label, and nothing sharp is
     * fetched. A caller that has the video passes it; null draws as given.
     */
    val gated: MediaItem? = null,
    /** [MediaItem.largeCoverFileId]: the cover drawn over the card's once it is fetched. */
    val largeFileId: Int = 0,
) {
    override fun equals(other: Any?): Boolean =
        other is BackdropSource &&
            other.gated?.id == gated?.id &&
            other.thumbnailFileId == thumbnailFileId &&
            other.largeFileId == largeFileId &&
            other.cover == cover &&
            other.wideUrl == wideUrl &&
            other.posterUrl == posterUrl &&
            (other.miniThumbnail?.contentEquals(miniThumbnail) ?: (miniThumbnail == null))

    override fun hashCode(): Int =
        ((((thumbnailFileId * 31 + cover.hashCode()) * 31 + wideUrl.hashCode()) * 31 + posterUrl.hashCode()) * 31 + (miniThumbnail?.contentHashCode() ?: 0)) * 31 + gated?.id.hashCode() + largeFileId * 961
}


/**
 * The chain [ArtBackdrop] and [EdgeBackdrop] draw, best first, as it arrives: each step replaces
 * the one before. [drawn] is the frame's measured width in pixels, which the desktop fetches for.
 */
@Composable
fun rememberBackdropArt(source: BackdropSource, drawn: Int): BackdropArt? {
    val hidden = source.gated?.let { SensitiveGate.hidden(it) } == true
    // An uploader's logo is no backdrop: with the Telegram picture left out, the online art or
    // the generated cover stands (T37).
    val advert = rememberIsPromoCover(source.miniThumbnail, source.thumbnailFileId, source.gated?.thumbnailKey.orEmpty())
    val shown = if (advert && source.thumbnailFileId != 0) remember(source) { BackdropSource(null, 0, source.cover, source.wideUrl, source.posterUrl, gated = source.gated) } else source
    return if (hidden) rememberHiddenBackdropArt(shown) else rememberOpenBackdropArt(shown, drawn)
}

/** The backdrop of a video [SensitiveGate] hides: its minithumbnail, softened, and nothing fetched. */
@Composable
private fun rememberHiddenBackdropArt(source: BackdropSource): BackdropArt? {
    val art by produceState<BackdropArt?>(null, source.miniThumbnail) {
        value = BackdropArt(field = Thumbnails.backdrop(0, source.miniThumbnail), privacy = true)
    }
    return art
}

@Composable
private fun rememberOpenBackdropArt(source: BackdropSource, drawn: Int): BackdropArt? {
    val online = OnlineMetadata.current
    // Where the platform decodes at full size (the desktop), the online picture is fetched at the
    // width the frame is drawn, in steps, and only ever larger: a window being resized does not
    // fetch at every pixel, and a smaller window keeps the sharper copy it has.
    val wanted = backdropWidth(drawn)
    val peak = remember { intArrayOf(0) }
    peak[0] = maxOf(peak[0], wanted)
    val widest = peak[0]
    var art by remember(source) { mutableStateOf(peek(source, widest)) }
    // Keyed on the frame being measured too: a frame narrow enough that its width still asks for
    // [ONLINE_WIDTH] (the details pane) left widest as it was once measured, so the effect that
    // returned early below never ran again and the frame stayed an empty box.
    val measured = (!decodesFullSize && !com.tmplayer.ui.theme.Motion.television) || drawn > 0
    LaunchedEffect(source, widest, measured) {
        // Not until the frame has been measured, so the first fetch is the size that is drawn.
        if (!measured) return@LaunchedEffect
        val started = System.nanoTime()
        // A picture already there from an earlier look (the first frame's) gets its bars cut now:
        // the online fetch below is not asked for when the cached copy is as sharp as can be.
        art?.takeIf { it.picture != null && it.field == null && it.cropTop == 0 && it.cropFoot == 0 }?.let { shown ->
            val (top, foot) = withContext(Dispatchers.Default) { LetterboxTrim.bars(shown.picture!!) }
            if (top > 0 || foot > 0) art = BackdropArt(picture = shown.picture, cropTop = top, cropFoot = foot)
        }
        val wide = source.wideUrl?.let { url ->
            Thumbnails.peekSharp(url, widest, backdropDecode(widest), MetaImageSize::atLeast, full = com.tmplayer.ui.theme.Motion.television)
                ?.takeIf { it.width >= widest || MetaImageSize.atLeast(url, widest) == url }
                ?: online?.let { provider ->
                    kotlinx.coroutines.coroutineScope {
                        // While the sharp copy comes, something of the same picture: the inline
                        // preview at once, then TMDB's small copy blurred (a few kilobytes, one
                        // round trip), which the sharp one fades in over. Not when the sharp copy
                        // is on the disk already: it is decoded before the small one could land.
                        val early = launch {
                            if (art == null) {
                                Thumbnails.backdrop(0, source.miniThumbnail)?.let { if (art == null) art = BackdropArt(field = it) }
                            }
                            // Not on a television: one download and decode less per page.
                            if (com.tmplayer.ui.theme.Motion.television) return@launch
                            val tiny = MetaImageSize.tiny(url) ?: return@launch
                            val onDisk = withContext(Dispatchers.IO) {
                                provider.hasImage(url) || provider.hasImage(MetaImageSize.atLeast(url, Thumbnails.lighter(widest, full = com.tmplayer.ui.theme.Motion.television)))
                            }
                            if (onDisk) return@launch
                            Thumbnails.online(tiny, TINY_WIDTH) { provider.image(tiny) }?.let {
                                art = BackdropArt(field = it)
                                PerfLog.mark("backdrop small", started)
                            }
                        }
                        Thumbnails.sharp(url, widest, backdropDecode(widest), MetaImageSize::atLeast, full = com.tmplayer.ui.theme.Motion.television) { provider.image(it) }
                            .also { early.cancel() }
                    }
                }
        }
        if (wide != null && wide.width >= SHARP_MIN_WIDTH) {
            if (art != null) PerfLog.mark("backdrop sharp", started)
            // Shown at once with the bars already known; the crop follows when the scan is done.
            art = LetterboxTrim.known(wide).let { (top, foot) -> BackdropArt(picture = wide, cropTop = top, cropFoot = foot) }
            val (top, foot) = withContext(Dispatchers.Default) { LetterboxTrim.bars(wide) }
            if (top > 0 || foot > 0) art = BackdropArt(picture = wide, cropTop = top, cropFoot = foot)
            return@LaunchedEffect
        }
        // Until the thumbnail is in, the inline preview stretched is the backdrop.
        if (art == null) {
            Thumbnails.backdrop(0, source.miniThumbnail)?.let { art = BackdropArt(field = it) }
        }
        // Telegram's picture without the black bars a widescreen frame carries inside it, which
        // cropped to a hero stood as a hard black band at the top (user, 2026-12-18).
        val full = Thumbnails.full(source.thumbnailFileId) ?: wide
        val fullBars = full?.let { withContext(Dispatchers.Default) { LetterboxTrim.bars(it) } } ?: (0 to 0)
        if (source.largeFileId != 0) {
            // The card's picture first, while the large one comes.
            if (full != null) {
                val soft = if (full.width >= SHARP_MIN_WIDTH) null else Thumbnails.backdrop(source.thumbnailFileId, source.miniThumbnail)
                art = BackdropArt(picture = full, field = soft, cropTop = fullBars.first, cropFoot = fullBars.second)
            }
            val large = Thumbnails.online(largeCoverKey(source.largeFileId), widest, full = com.tmplayer.ui.theme.Motion.television) {
                Thumbnails.file(source.largeFileId)?.let { java.io.File(it) }
            }
            if (large != null && large.width >= SHARP_MIN_WIDTH) {
                val (top, foot) = withContext(Dispatchers.Default) { LetterboxTrim.bars(large) }
                art = BackdropArt(picture = large, cropTop = top, cropFoot = foot)
                return@LaunchedEffect
            }
        }
        // No wide picture and Telegram's own too small to stand: the online poster, sharp.
        if (full == null || full.width < SHARP_MIN_WIDTH) {
            val poster = source.posterUrl?.let { url ->
                // The viewer's own picture is a file on this device, not the provider's.
                if (com.tmplayer.data.CustomPoster.isCustom(url)) {
                    return@let Thumbnails.online(url, POSTER_WIDTH) { com.tmplayer.data.CustomPosters.fileOf(url) }
                }
                online?.let { provider -> Thumbnails.sharp(url, POSTER_WIDTH, POSTER_WIDTH, MetaImageSize::atLeast) { provider.image(it) } }
            }
            if (poster != null && poster.width >= SHARP_MIN_WIDTH) {
                art = BackdropArt(picture = poster)
                return@LaunchedEffect
            }
        }
        val field = Thumbnails.backdrop(source.thumbnailFileId, source.miniThumbnail)
        art = when {
            full != null && full.width >= SHARP_MIN_WIDTH -> BackdropArt(picture = full, cropTop = fullBars.first, cropFoot = fullBars.second)
            full != null -> BackdropArt(picture = full, field = field)
            field != null -> BackdropArt(field = field)
            else -> art ?: BackdropArt()
        }
    }

    return art
}

/** What the backdrop draws at one step of the chain. Neither set means the generated cover. */
class BackdropArt(
    val picture: ImageBitmap? = null,
    val field: ImageBitmap? = null,
    /** Rows of black bar at the top and the foot of [picture] that are not drawn ([LetterboxTrim]). */
    val cropTop: Int = 0,
    val cropFoot: Int = 0,
    /** [field] stands for an 18+ picture: its blur stays whatever "Reduce blur" says. */
    val privacy: Boolean = false,
) {
    /** The part of [picture] that is drawn, as a painter; null with no picture. */
    val painter: androidx.compose.ui.graphics.painter.Painter?
        get() = picture?.let {
            androidx.compose.ui.graphics.painter.BitmapPainter(
                it,
                androidx.compose.ui.unit.IntOffset(0, cropTop),
                androidx.compose.ui.unit.IntSize(it.width, (it.height - cropTop - cropFoot).coerceAtLeast(1)),
                Thumbnails.drawFilter,
            )
        }

    /** The height of the part of [picture] that is drawn. */
    val pictureHeight: Int get() = (picture?.height ?: 0) - cropTop - cropFoot
}

/** The blur on a small stand-in ([BlurredPicture]). */
internal val STAND_IN_BLUR = 18.dp

/** The width TMDB's small stand-in copies are decoded at: `w92` posters whole, `w300` backdrops halved. */
internal const val TINY_WIDTH = 160

/** The online picture's width for a frame [drawn] pixels wide: see [rememberBackdropArt]. */
internal fun backdropWidth(drawn: Int, television: Boolean = com.tmplayer.ui.theme.Motion.television): Int = when {
    // A television draws the picture across its whole screen: the measured width, in steps, from
    // TMDB's w1280 up to a 1080p screen's 1920 (the original), not a phone's fixed 1280.
    television -> ((drawn + WIDTH_STEP - 1) / WIDTH_STEP * WIDTH_STEP).coerceIn(ONLINE_WIDTH, TV_BACKDROP_MAX)
    decodesFullSize -> maxOf(ONLINE_WIDTH, (drawn + WIDTH_STEP - 1) / WIDTH_STEP * WIDTH_STEP)
    else -> ONLINE_WIDTH
}

/** The width the hero backdrop of [wanted] pixels is decoded at: what is drawn on a television, else [ONLINE_WIDTH]. */
internal fun backdropDecode(wanted: Int, television: Boolean = com.tmplayer.ui.theme.Motion.television): Int =
    if (television) wanted else ONLINE_WIDTH

/** The widest backdrop a television decodes: a 1080p screen, 1920 x 1080 x 4 = 8 MB. */
private const val TV_BACKDROP_MAX = 1920

/** How wide the Home carousel's picture was last drawn, in pixels: what [prefetchBackdrop] decodes for. Set by [EdgeBackdrop]. */
@Volatile
var edgeDrawnWidth = 0

/**
 * Fetches and decodes ahead the picture [EdgeBackdrop] would draw first for a video, at the width
 * the carousel's picture was last drawn: the online [wideUrl] where there is one, else Telegram's
 * own thumbnail. A carousel page turned to then has its picture on the first frame ([peek])
 * rather than starting the download and the decode as it slides in. Everything lands in
 * [Thumbnails]' bounded cache, so a page never visited only costs its place there.
 */
suspend fun prefetchBackdrop(wideUrl: String?, thumbnailFileId: Int) {
    val wanted = backdropWidth(edgeDrawnWidth)
    val online = OnlineMetadata.current
    if (wideUrl != null && online != null) {
        val have = Thumbnails.peekSharp(wideUrl, wanted, backdropDecode(wanted), MetaImageSize::atLeast, full = com.tmplayer.ui.theme.Motion.television)
        if (have != null && (have.width >= wanted || MetaImageSize.atLeast(wideUrl, wanted) == wideUrl)) { notePicture(have); return }
        val sharp = Thumbnails.sharp(wideUrl, wanted, backdropDecode(wanted), MetaImageSize::atLeast, full = com.tmplayer.ui.theme.Motion.television) { online.image(it) }
        if (sharp != null && sharp.width >= SHARP_MIN_WIDTH) { notePicture(sharp); return }
    }
    if (Thumbnails.peekFull(thumbnailFileId) == null) Thumbnails.full(thumbnailFileId)
    Thumbnails.peekFull(thumbnailFileId)?.let { notePicture(it) }
}

/** Looks for black bars in a picture ahead of its page ([LetterboxTrim]), so it is first drawn without them. */
private suspend fun notePicture(picture: ImageBitmap) {
    withContext(Dispatchers.Default) { LetterboxTrim.bars(picture) }
}

/** The memory cache's key for a large cover: a file id means nothing to another client or profile. */
private fun largeCoverKey(fileId: Int): String = "tdcover:${com.tmplayer.data.Accounts.stamp}:${com.tmplayer.data.FileIdScope.generation}:$fileId"

/** What is already decoded for [source], so a backdrop seen before is there on the first frame. */
private fun peek(source: BackdropSource, pixels: Int): BackdropArt? {
    source.wideUrl?.let { url -> Thumbnails.peekSharp(url, pixels, backdropDecode(pixels), MetaImageSize::atLeast, full = com.tmplayer.ui.theme.Motion.television)?.let { return LetterboxTrim.known(it).let { (top, foot) -> BackdropArt(picture = it, cropTop = top, cropFoot = foot) } } }
    val large = if (source.largeFileId == 0) null else Thumbnails.peekOnline(largeCoverKey(source.largeFileId), pixels, full = com.tmplayer.ui.theme.Motion.television)
    val full = large ?: Thumbnails.peekFull(source.thumbnailFileId) ?: return null
    return if (full.width >= SHARP_MIN_WIDTH) LetterboxTrim.known(full).let { (top, foot) -> BackdropArt(picture = full, cropTop = top, cropFoot = foot) } else null
}

/**
 * How wide the online picture is decoded for a backdrop on Android, a hero's width on a 1080p
 * screen, and the least the desktop fetches.
 */
private const val ONLINE_WIDTH = 1280

/** The online poster's width when it stands in for a wide picture: TMDB's `w780`, sharp at a carousel's height. */
private const val POSTER_WIDTH = 780

/** The steps the desktop's measured width is rounded up to before it picks a picture. */
private const val WIDTH_STEP = 320

/**
 * Below this many pixels across, a picture is too small to stretch over a backdrop sharp and
 * sits over its own soft field instead.
 */
internal const val SHARP_MIN_WIDTH = 480
