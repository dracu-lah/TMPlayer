package com.tmplayer.desktop.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.PreviewFrames
import com.tmplayer.data.PreviewStore
import com.tmplayer.data.StoryboardFiles
import com.tmplayer.data.StoryboardMap
import com.tmplayer.data.StoryboardMaps
import com.tmplayer.data.StoryboardTile
import com.tmplayer.data.Thumbnails
import com.tmplayer.data.Trickplay
import com.tmplayer.platform.Logger
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.rememberShimmer
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Telegram's storyboard for the video playing (CP80), for the timebar's hover: the sprite is
 * fetched through TDLib and decoded once, and each tile is drawn straight out of it.
 *
 * The player warms it as the video opens ([warm]), in the player's own lifetime. It used to be
 * fetched only from inside the hover, whose request was cancelled each time the pointer crossed a
 * second of the video, and a cancelled thumbnail fetch withdraws TDLib's download: the sprite
 * rarely landed at all, and the hover showed only the time.
 */
class DesktopStoryboard(
    private val files: StoryboardFiles,
    private val durationMs: () -> Long,
    /** Puts a file of TDLib's on the disk and says where; the thumbnails' fetch unless a test hands another. */
    private val fetch: suspend (Int) -> String? = { Thumbnails.file(it) },
) {

    private val gate = Mutex()
    private val loaded = MutableStateFlow<Pair<ImageBitmap, StoryboardMap>?>(null)
    private var failed = false

    /** Whether the sprite and map are in, for the hover to ask again the moment they land. */
    val ready: StateFlow<Pair<ImageBitmap, StoryboardMap>?> get() = loaded

    /**
     * Fetches the sprite and the map, trying a few times while TDLib cannot say yet (offline, a
     * slow line, a grid map waiting for the length), then stops by itself.
     */
    suspend fun warm() {
        repeat(WARM_TRIES) { attempt ->
            if (load() != null || failed) return
            delay(WARM_RETRY_MS * (attempt + 1))
        }
    }

    /** The sprite and the tile for [positionMs], or the nearest tile where the map does not reach it; null while it cannot be had. */
    suspend fun tileAt(positionMs: Long): Pair<ImageBitmap, StoryboardTile>? = shotAt(positionMs)?.let { shot -> shot.tile?.let { shot.image to it } }

    /** [tileAt] as the hover's picture, marked as the moment's own or only the nearest tile (TP1). */
    internal suspend fun shotAt(positionMs: Long): SeekShot? {
        // Never waits on a fetch already under way: the hover asks again when [ready] changes.
        val (image, tiles) = loaded.value ?: (if (gate.isLocked) null else load()) ?: return null
        val at = PreviewFrames.clamp(positionMs, durationMs())
        val tile = tiles.tileAt(at) ?: return null
        if (tile.width <= 0 || tile.height <= 0) return null
        if (tile.x + tile.width > image.width || tile.y + tile.height > image.height) return null
        return SeekShot(image, tile, tile.atMs, exact = tiles.covers(at))
    }

    private suspend fun load(): Pair<ImageBitmap, StoryboardMap>? = gate.withLock {
        loaded.value?.let { return it }
        if (failed) return null
        // Not fetched this time (offline, slow): asked again later.
        val imagePath = fetch(files.imageFileId) ?: return null
        val mapPath = fetch(files.mapFileId)
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = File(imagePath).readBytes()
                val image = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                val text = mapPath?.let { runCatching { File(it).readText() }.getOrNull() }.orEmpty()
                // Only the tiles inside the sprite: a map from the wrong grid, a sprite cut short (TP1).
                image to StoryboardMaps.parse(text, files.tileWidth, files.tileHeight, image.width, image.height, durationMs()).fit(image.width, image.height)
            }.onFailure { Logger.w(TAG, "Storyboard could not be read", it) }.getOrNull()
        }
        if (decoded == null || decoded.second.isEmpty) {
            // A map that needs the video's length (the grid) cannot be read before mpv has it: that
            // is asked again, not given up on for the whole video.
            if (durationMs() > 0 || decoded == null) failed = true
            return null
        }
        loaded.value = decoded
        decoded
    }

    private companion object {
        const val TAG = "Storyboard"
        const val WARM_TRIES = 4
        const val WARM_RETRY_MS = 3_000L
    }
}

/** The storyboard of the video playing, for [SeekPreview]; null where it has none. */
internal val LocalStoryboard = staticCompositionLocalOf<DesktopStoryboard?> { null }

/**
 * One real picture for the hover: [image], the part of it to draw where it is a storyboard's
 * tile, the moment it is of ([atMs]), and whether that is the moment asked for ([exact]) or only
 * the nearest real frame, which the card dims and marks. Never a poster (TP1).
 */
internal class SeekShot(val image: ImageBitmap, val tile: StoryboardTile? = null, val atMs: Long = -1, val exact: Boolean = true) {
    /** Width over height of what is drawn, for the letterbox inside the 16:9 card. */
    val aspect: Float
        get() = if (tile != null) tile.width / tile.height.coerceAtLeast(1).toFloat() else image.width / image.height.coerceAtLeast(1).toFloat()

    val held: PreviewFrames.Held get() = PreviewFrames.Held(atMs, exact)
}

/**
 * What the hover's card shows for the moment under the pointer: [shot] (the last picture had,
 * which stays up while the next is fetched), whether it is the answer for this moment ([fresh]),
 * a frame of it or the nearest one, and whether every source has had its chance and none had a
 * real frame at all ([gaveUp]).
 */
internal class SeekShotState(val shot: SeekShot?, val fresh: Boolean, val gaveUp: Boolean)

/**
 * The picture for [positionMs]: the storyboard's tile of the moment first, else the video's own
 * frame (in memory, our own storyboard on the disk, or decoded from the engine's second decoder),
 * else the nearest real frame of either, dimmed. Asked again when the pointer crosses a second of
 * the video, or a source lands something. After [GIVE_UP_MS] without an answer for the moment the
 * card stops shimmering and shows the time alone; a picture that lands later still replaces it.
 */
@Composable
internal fun rememberSeekShot(positionMs: Long): SeekShotState {
    val board = LocalStoryboard.current
    val frames = LocalFrameSource.current
    val boardReady = board?.ready?.collectAsState()?.value != null
    if (frames != null) {
        // The frame decoder's one worker, for as long as the hover is up: leaving the bar stops it.
        LaunchedEffect(frames) { frames.run() }
    }
    var shot by remember { mutableStateOf<SeekShot?>(null) }
    var freshKey by remember { mutableStateOf(-1L) }
    var gaveUpKey by remember { mutableStateOf(-1L) }
    val key = positionMs / TILE_STEP_MS
    LaunchedEffect(key, board, frames, boardReady) {
        val timer = launch {
            delay(GIVE_UP_MS)
            gaveUpKey = key
        }
        fun answer(found: SeekShot?) {
            timer.cancel()
            if (found == null) {
                gaveUpKey = key
            } else {
                shot = found
                freshKey = key
            }
        }
        val tile = board?.shotAt(positionMs)
        if (tile?.exact == true) return@LaunchedEffect answer(tile)
        if (frames == null) {
            // Nothing else to ask. A stand in tile is shown dimmed; with the storyboard still coming, wait for it.
            if (tile != null || board == null || boardReady) answer(tile)
            return@LaunchedEffect
        }
        val at = frames.timeFor(positionMs)
        frames.ownAt(positionMs)?.let { return@LaunchedEffect answer(it) }
        // A short rest before asking, so a sweep across the bar does not queue a decode per second.
        delay(FRAME_REST_MS)
        frames.want(at)
        frames.landed.first { frames.cached(at) != null || frames.declined(at) }
        val image = frames.cached(at)
        if (image != null) return@LaunchedEffect answer(SeekShot(image, atMs = at, exact = true))
        // No frame of the moment anywhere: the nearer of the storyboard's and our own nearest.
        val own = frames.nearest(positionMs)
        val pick = PreviewFrames.better(positionMs, tile?.held, own?.held)
        val best = if (pick != null && tile != null && tile.held == pick) tile else own
        if (best != null || board == null || boardReady) answer(best)
    }
    return SeekShotState(shot, fresh = freshKey == key && shot != null, gaveUp = gaveUpKey == key && freshKey != key)
}

/** Draws [shot] letterboxed inside the card, the part a storyboard's tile names where it is one. */
@Composable
private fun SeekShotPicture(shot: SeekShot, modifier: Modifier = Modifier) {
    val tile = shot.tile
    Canvas(modifier.fillMaxSize()) {
        val boxAspect = size.width / size.height.coerceAtLeast(1f)
        val aspect = shot.aspect.coerceIn(0.2f, 5f)
        val w: Float
        val h: Float
        if (aspect >= boxAspect) {
            w = size.width
            h = size.width / aspect
        } else {
            h = size.height
            w = size.height * aspect
        }
        val dst = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt())
        val dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1))
        if (tile != null) {
            drawImage(shot.image, srcOffset = IntOffset(tile.x, tile.y), srcSize = IntSize(tile.width, tile.height), dstOffset = dst, dstSize = dstSize)
        } else {
            drawImage(shot.image, dstOffset = dst, dstSize = dstSize)
        }
    }
}

/**
 * The card's face when no real frame can be had at all: the time large on a plain dark field.
 * Never Telegram's poster or any other still, which once stood in for the moment (2026-10-28).
 */
@Composable
private fun SeekTimeOnly(time: String) {
    Box(Modifier.fillMaxSize().background(FallbackGround), contentAlignment = Alignment.Center) {
        Text(time, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * What hovering or dragging the timebar shows over it: a 16:9 card at a standard size, the
 * skeleton's shimmer until the picture for the moment arrives (Telegram's storyboard, else the
 * video's own frame or our own storyboard), the picture fading in, and the time in a chip at its
 * foot. Where no frame is of the moment the nearest real one shows dimmed with a small hint of its
 * own time; where there is none at all, the time large alone; with scrub pictures off it is the
 * time chip alone.
 *
 * Kept whole inside the bar's two ends, centred on the pointer where there is room, and lifted
 * clear of the times above the bar. Placed from the bar's top left (in a right to left layout
 * too: the bar runs left to right), and measured on its own, so it takes no room from the bar.
 */
@Composable
internal fun SeekPreview(
    time: String,
    positionMs: Long,
    pointerX: Float,
    barWidth: Float,
    modifier: Modifier = Modifier,
) {
    val pictures = LocalStoryboard.current != null || LocalFrameSource.current != null
    val density = LocalDensity.current
    val lift = with(density) { PREVIEW_LIFT.roundToPx() }
    Box(
        modifier.layout { measurable, _ ->
            val placeable = measurable.measure(Constraints())
            layout(0, 0) {
                val x = (pointerX - placeable.width / 2f).roundToInt().coerceIn(0, (barWidth.roundToInt() - placeable.width).coerceAtLeast(0))
                placeable.place(x, -(placeable.height + lift))
            }
        },
    ) {
        if (!pictures) {
            Chip(time)
        } else {
            val width = min(CARD_WIDTH, with(density) { barWidth.toDp() }.coerceAtLeast(CARD_MIN_WIDTH))
            SeekCard(time, positionMs, Modifier.requiredSize(width, width * 9f / 16f))
        }
    }
}

@Composable
private fun SeekCard(time: String, positionMs: Long, modifier: Modifier) {
    val state = rememberSeekShot(positionMs)
    val shape = RoundedCornerShape(8.dp)
    val shot = state.shot
    val picture = shot?.takeIf { state.fresh || !state.gaveUp }
    val showPicture = picture != null
    // A frame of another moment, the nearest real one: dimmed, with its own time in a hint (TP1).
    val nearest = picture != null && !picture.exact
    val target = if (nearest) NEAR_ALPHA else 1f
    val fade = remember { Animatable(0f) }
    LaunchedEffect(showPicture, target) {
        if (!showPicture) fade.snapTo(0f)
        else if (Motion.reduced) fade.snapTo(target)
        else fade.animateTo(target, tween(Motion.Fast))
    }
    Box(
        modifier
            .clip(shape)
            .background(Color.Black)
            .border(1.dp, Color.White.copy(alpha = 0.28f), shape),
    ) {
        when {
            picture != null -> SeekShotPicture(picture, Modifier.alpha(fade.value))
            state.gaveUp -> SeekTimeOnly(time)
            else -> SkeletonBox(rememberShimmer(), Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp))
        }
        if (nearest && picture != null) {
            Hint(nearHint(SeekMath.clock(picture.atMs)), Modifier.align(Alignment.TopStart).padding(6.dp))
        }
        if (!(state.gaveUp && !showPicture)) {
            Chip(time, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
        }
    }
}

/** The hint over a nearest frame: an "about" sign and the moment the picture is of. */
internal fun nearHint(frameClock: String): String = "≈ $frameClock"

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = Color.White.copy(alpha = 0.9f),
        fontSize = 11.sp,
        maxLines = 1,
    )
}

/** How much of a nearest frame shows through the black over it, as on Android (ScrubPreviewRules.NEAR_ALPHA). */
private const val NEAR_ALPHA = 0.5f

/** How far above the timebar's top the card's bottom edge sits: clear of the times and a loop chip. */
private val PREVIEW_LIFT = 34.dp

/** The card's standard size: 240 by 135, 16:9, narrowed only where the bar itself is narrower. */
internal val CARD_WIDTH = 240.dp
private val CARD_MIN_WIDTH = 120.dp

private val FallbackGround = Color(0xFF1C1F24)

/**
 * The hover's frames for one video from the engine's second decoder, kept in a small cache, and
 * our own storyboard of them (TP1): every frame made is also kept on the disk ([PreviewStore],
 * under [videoKey]), and while the video plays [build] adds one about every ten seconds of what
 * the demuxer already holds, so a moment whose bytes are gone still has its picture and one with
 * none has the nearest.
 *
 * One decode at a time, the latest asked for next: the hover used to start a decode per ten
 * seconds of the video and cancel it the moment the pointer moved on, so a sweep across the bar
 * never finished one. A decode under way now runs to its end (its frame is kept), and only the
 * newest wish waits behind it.
 */
internal class FrameSource(
    private val durationMs: () -> Long = { 0L },
    /**
     * The video's name in [PreviewStore], read each time; null keeps its frames in memory only (a
     * protected video, one not checked yet, a file of no message).
     */
    private val videoKey: () -> String? = { null },
    /** The profile the frames on the disk belong to: the one open when the video started. */
    private val stamp: AccountStamp = Accounts.stamp,
    private val fetch: suspend (Long) -> ImageBitmap?,
) {
    private val cache = com.tmplayer.platform.LruMap<Long, ImageBitmap>(FRAME_CACHE)
    private val misses = com.tmplayer.platform.LruMap<Long, Long>(FRAME_CACHE)
    private val wanted = MutableStateFlow<Long?>(null)
    private val disk = Mutex()
    private var stored: MutableSet<Long>? = null

    /** Whether the hover's worker is up: our own storyboard waits rather than decode beside it. */
    @Volatile
    var hovering = false
        private set

    /** Counts up each time a decode ends, picture or none, for the hover to look again. */
    val landed = MutableStateFlow(0L)

    /** The moment the frame for [positionMs] is decoded at: a slot's middle, slots finer on a short video. */
    fun timeFor(positionMs: Long): Long {
        val step = stepMs()
        return (positionMs / step) * step + step / 2
    }

    private fun stepMs(): Long = (durationMs() / SLOTS).coerceIn(MIN_STEP_MS, MAX_STEP_MS)

    fun cached(at: Long): ImageBitmap? = cache[at]

    /** Whether the frame for [at] could not be had a moment ago (not on the disk yet, a failed decode). */
    fun declined(at: Long): Boolean {
        val time = misses[at] ?: return false
        return System.currentTimeMillis() - time < MISS_MEMORY_MS
    }

    fun want(at: Long) {
        if (cached(at) != null || declined(at)) {
            landed.value = landed.value + 1
            return
        }
        wanted.value = at
    }

    /** The one worker: decodes the newest wish, then the next, until the hover leaves. */
    suspend fun run() {
        hovering = true
        try {
            wanted.collect { at ->
                if (at == null || cached(at) != null) return@collect
                val image = grab(at)
                if (image != null) keep(at, image) else misses[at] = System.currentTimeMillis()
                if (wanted.value == at) wanted.value = null
                landed.value = landed.value + 1
            }
        } finally {
            hovering = false
        }
    }

    /**
     * A frame of the moment [positionMs] that is already made: decoded for it this session, or
     * our own storyboard's on the disk for its ten seconds. Null where none is.
     */
    suspend fun ownAt(positionMs: Long): SeekShot? {
        val at = timeFor(positionMs)
        cached(at)?.let { return SeekShot(it, atMs = at, exact = true) }
        val slot = Trickplay.bucketMs(PreviewFrames.clamp(positionMs, durationMs()))
        cached(slot)?.let { return SeekShot(it, atMs = slot, exact = true) }
        return fromDisk(slot)?.let { SeekShot(it, atMs = slot, exact = true) }
    }

    /** The real frame nearest [positionMs] of those made this session and kept on the disk, for the card to dim; null for none. */
    suspend fun nearest(positionMs: Long): SeekShot? {
        val held = HashSet<Long>(cache.keys).apply { addAll(storedSlots()) }
        repeat(NEAREST_TRIES) {
            val pick = PreviewFrames.pick(PreviewFrames.clamp(positionMs, durationMs()), held) ?: return null
            val image = cached(pick.atMs) ?: fromDisk(pick.atMs)
            if (image != null) return SeekShot(image, atMs = pick.atMs, exact = pick.exact)
            held.remove(pick.atMs)
        }
        return null
    }

    /**
     * One more frame of our own storyboard while the video plays at [playMs]: the next slot whose
     * part the demuxer holds (from the playing slot to [bufferedMs]) and which has no frame yet, or
     * any slot all along a file that is [whole] on this device (a download, a local file, a stream
     * that has all arrived). True when a frame was made, false when none could be, null while the
     * hover is up. Never a byte fetched.
     */
    suspend fun build(playMs: Long, bufferedMs: Long, whole: Boolean = false): Boolean? {
        if (hovering) return null
        val duration = durationMs()
        val have = HashSet<Long>(cache.keys).apply { addAll(storedSlots()) }
        // A video kept in memory only fills its small cache once, so it does not make the same frames again and again.
        if (videoKey() == null && have.size >= FRAME_CACHE - 4) return false
        val from = Trickplay.bucketMs(playMs)
        val slot = PreviewFrames.nextBuildSlot(playMs, duration, have, whole = whole) { whole || it in from..bufferedMs } ?: return false
        kotlin.coroutines.coroutineContext.ensureActive()
        val image = grab(slot) ?: return false
        keep(slot, image)
        return true
    }

    private suspend fun grab(at: Long): ImageBitmap? = try {
        fetch(at)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        Logger.w(TAG, "Frame grab at $at ms failed", e)
        null
    }

    /** A frame just made: in memory, and on the disk for its ten seconds where the video has a key. */
    private suspend fun keep(at: Long, image: ImageBitmap) {
        cache[at] = image
        val key = videoKey() ?: return
        val slot = Trickplay.bucketMs(at)
        if (slot in storedSlots()) return
        withContext(Dispatchers.IO) {
            val bytes = runCatching {
                org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, JPEG_QUALITY)?.bytes
            }.getOrNull() ?: return@withContext
            PreviewStore.keep(key, slot, bytes, stamp)
            disk.withLock { stored?.add(slot) }
        }
    }

    private suspend fun storedSlots(): Set<Long> = disk.withLock {
        stored ?: (videoKey()?.let { key -> withContext(Dispatchers.IO) { runCatching { PreviewStore.slots(key, stamp) }.getOrDefault(emptySet()) } } ?: emptySet())
            .toMutableSet().also { stored = it }
    }

    /** Our own storyboard's frame of [slot] from the disk; one that does not decode is dropped. */
    private suspend fun fromDisk(slot: Long): ImageBitmap? {
        val key = videoKey() ?: return null
        if (slot !in storedSlots()) return null
        val image = withContext(Dispatchers.IO) {
            val bytes = PreviewStore.read(key, slot, stamp) ?: return@withContext null
            runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
        }
        if (image == null) {
            withContext(Dispatchers.IO) { PreviewStore.forget(key, slot, stamp) }
            disk.withLock { stored?.remove(slot) }
            return null
        }
        cache[slot] = image
        return image
    }

    private companion object {
        const val TAG = "SeekFrames"
        const val SLOTS = 120L
        const val MIN_STEP_MS = 1_000L
        const val MAX_STEP_MS = 10_000L
        const val MISS_MEMORY_MS = 4_000L
        const val NEAREST_TRIES = 4
        const val JPEG_QUALITY = 80
    }
}

internal val LocalFrameSource = staticCompositionLocalOf<FrameSource?> { null }

private const val FRAME_REST_MS = 120L
private const val FRAME_CACHE = 32

/** No answer from any source for this long and the card shows the time alone instead of shimmering. */
private const val GIVE_UP_MS = 1_500L

/** Pointer moves inside one step of the video ask for no new tile. */
private const val TILE_STEP_MS = 1_000L
