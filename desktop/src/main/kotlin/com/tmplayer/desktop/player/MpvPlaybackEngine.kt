package com.tmplayer.desktop.player

import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.FormatFacts
import com.tmplayer.data.FormatProbes
import com.tmplayer.data.ResumeState
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.desktop.os.NativeRefresh
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.player.AssMargins
import com.tmplayer.player.PictureColour
import com.tmplayer.player.RangeChoice
import com.tmplayer.player.Stereo3d
import com.tmplayer.player.SubtitleDirection
import com.tmplayer.player.SubtitlePick
import com.tmplayer.player.SubtitlePlan
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.SubtitleTrackInfo
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.ToneMapChoice
import com.tmplayer.player.TrackLanguages
import com.tmplayer.player.TrackRules
import com.tmplayer.player.VideoScale
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.PlaybackEvent
import org.openani.mediamp.features.Screenshots
import org.openani.mediamp.mpv.MPVHandle
import org.openani.mediamp.mpv.MpvMediampPlayer
import org.openani.mediamp.source.MediaData
import org.openani.mediamp.source.UriMediaData
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** libmpv and its friends, unpacked once into the app's own folder rather than a fresh temp dir per launch. */
object MpvNatives {
    /**
     * mpv's `ao` for the playback matrix alone ([runPlayerDev] `--expect`): `null` decodes and paces the
     * sound on a machine with no audio device. Null, the only value in the app, leaves mpv's own choice.
     */
    @Volatile
    internal var matrixAudioOutput: String? = null

    private val prepared = AtomicBoolean(false)
    private val switchHookInstalled = AtomicBoolean(false)

    internal val pool = WarmMpvPool<MpvPlaybackEngine>(
        createEngine = { hwdec, onClose -> MpvPlaybackEngine(hwdec = hwdec, returnToPool = onClose) },
        activateEngine = { engine, hwdec -> engine.prepareForLease(hwdec) },
        resetEngine = { engine -> engine.resetForPool() },
        destroyEngine = { engine -> engine.destroy() },
    )

    internal fun ensureSwitchHook() {
        if (switchHookInstalled.compareAndSet(false, true)) {
            com.tmplayer.data.Accounts.onSwitch { pool.onProfileSwitch() }
        }
    }

    fun prepare() {
        if (!prepared.compareAndSet(false, true)) return
        SubtitleFonts.prepare()
        // Before mediamp unpacks anything: it never overwrites, so an older runtime has to go first.
        NativeRefresh.prepare()
        runCatching { MpvMediampPlayer.prepareLibraries(DesktopPaths.nativeDir.absolutePath) }
            .onFailure { Logger.w("MpvNatives", "Falling back to mediamp's temp folder", it) }
        runCatching {
            MPVHandle.setLogHandler { m ->
                MpvLogLines.app.accept(m.level, m.prefix, m.line)?.let { Logger.w("mpv", it) }
            }
        }.onFailure { Logger.w("MpvNatives", "mpv's warnings will not be logged", it) }
    }

    /** Why libmpv would not load, kept for the session so the next play does not try again (HX36). */
    @Volatile
    private var unavailable: VideoEngineUnavailable? = null

    /**
     * Pre-warms one reusable [MpvPlaybackEngine] off the AWT event dispatch thread after the
     * desktop shell's first frame is drawn, so the first video open skips `mpv_create` and
     * `mpv_initialize`.
     */
    fun warmInBackground(hwdec: String = OpenPrefs.HWDEC_AUTO) {
        if (unavailable != null) return
        ensureSwitchHook()
        com.tmplayer.platform.Background.scope.launch(Dispatchers.IO) {
            val _ = runCatching {
                try {
                    pool.warmOffEdt(hwdec)
                } catch (e: LinkageError) {
                    Logger.w("MpvNatives", "libmpv could not be loaded during background warm-up", e)
                    unavailable = VideoEngineUnavailable(VideoEngineFailure.describe(e), e)
                }
            }.logFailure("MpvNatives", "warm up")
        }
    }

    /**
     * Borrows the pre-warmed [MpvPlaybackEngine] if idle, or creates a pooled one that resets and
     * returns on [PlaybackEngine.close] instead of destroying its native `mpv` handle every open.
     */
    fun acquire(hwdec: String): PlaybackEngine {
        unavailable?.let { throw it }
        ensureSwitchHook()
        try {
            return pool.acquire(hwdec)
        } catch (e: LinkageError) {
            Logger.w("MpvNatives", "libmpv could not be loaded", e)
            val failure = VideoEngineUnavailable(VideoEngineFailure.describe(e), e)
            unavailable = failure
            throw failure
        }
    }

    /** Releases any idle pooled engine immediately (for shutdown or tests). */
    fun releasePool() {
        pool.clear()
    }

    /**
     * A new standalone [MpvPlaybackEngine], or [VideoEngineUnavailable] when libmpv cannot be loaded. The
     * loader's failure is an `Error` (`UnsatisfiedLinkError`, then `NoClassDefFoundError` on every
     * later try), which nothing downstream catches, so it is caught here, once, and remembered:
     * a second play gets the same answer at once instead of loading the DLL into a policy again.
     */
    fun create(hwdec: String): PlaybackEngine {
        unavailable?.let { throw it }
        try {
            return MpvPlaybackEngine(hwdec)
        } catch (e: LinkageError) {
            Logger.w("MpvNatives", "libmpv could not be loaded", e)
            val failure = VideoEngineUnavailable(VideoEngineFailure.describe(e), e)
            unavailable = failure
            throw failure
        }
    }
}

/**
 * Single-slot warm pool for a reusable [MpvPlaybackEngine], invalidated and destroyed on every
 * profile switch ([com.tmplayer.data.Accounts.onSwitch]).
 *
 * The lock guards pointer swaps only and is never held across engine construction, reset or
 * destruction, so the AWT event dispatch thread can never deadlock against a native teardown.
 */
internal class WarmMpvPool<E : Any>(
    private val createEngine: (hwdec: String, returnToPool: (E) -> Boolean) -> E,
    private val activateEngine: (engine: E, hwdec: String) -> Unit,
    private val resetEngine: (engine: E) -> Unit,
    private val destroyEngine: (engine: E) -> Unit,
    private val stampOf: () -> com.tmplayer.data.AccountStamp = { com.tmplayer.data.Accounts.stamp },
    private val isEdt: () -> Boolean = { SwingUtilities.isEventDispatchThread() },
) {
    private class Entry<E>(val engine: E, val generation: Long, val stamp: com.tmplayer.data.AccountStamp)
    private class Lease(val generation: Long, val stamp: com.tmplayer.data.AccountStamp)

    private val lock = Any()
    private var pooled: Entry<E>? = null
    private val leased = java.util.IdentityHashMap<E, Lease>()
    private var warming = false
    private var generation = 0L

    val hasWarmEngine: Boolean
        get() = synchronized(lock) { pooled != null }

    fun warmOffEdt(hwdec: String): Boolean {
        if (isEdt()) return false
        val warmGen: Long
        val warmStamp: com.tmplayer.data.AccountStamp
        synchronized(lock) {
            if (pooled != null || leased.isNotEmpty() || warming) return false
            warming = true
            warmGen = generation
            warmStamp = stampOf()
        }
        val built = try {
            createEngine(hwdec, ::onLeaseClosed)
        } finally {
            synchronized(lock) { warming = false }
        }
        val kept = synchronized(lock) {
            if (pooled == null && leased.isEmpty() && generation == warmGen && stampOf() == warmStamp) {
                pooled = Entry(built, warmGen, warmStamp)
                true
            } else {
                false
            }
        }
        if (!kept) {
            val _ = runCatching { destroyEngine(built) }
        }
        return kept
    }

    fun acquire(hwdec: String): E {
        var stale: E? = null
        var reused: E? = null
        val leaseGen: Long
        val leaseStamp: com.tmplayer.data.AccountStamp
        synchronized(lock) {
            leaseGen = generation
            leaseStamp = stampOf()
            val candidate = pooled
            pooled = null
            if (candidate != null) {
                if (candidate.generation == leaseGen && candidate.stamp == leaseStamp) {
                    leased[candidate.engine] = Lease(leaseGen, leaseStamp)
                    reused = candidate.engine
                } else {
                    stale = candidate.engine
                }
            }
        }
        stale?.let { val _ = runCatching { destroyEngine(it) } }
        reused?.let { engine ->
            activateEngine(engine, hwdec)
            return engine
        }
        val fresh = createEngine(hwdec, ::onLeaseClosed)
        synchronized(lock) {
            leased[fresh] = Lease(leaseGen, leaseStamp)
        }
        activateEngine(fresh, hwdec)
        return fresh
    }

    private fun onLeaseClosed(engine: E): Boolean {
        val lease = synchronized(lock) { leased.remove(engine) } ?: return true
        val eligible = synchronized(lock) {
            pooled == null && lease.generation == generation && lease.stamp == stampOf()
        }
        if (!eligible) {
            val _ = runCatching { destroyEngine(engine) }
            return false
        }
        val resetOk = runCatching { resetEngine(engine) }.isSuccess
        if (!resetOk) {
            val _ = runCatching { destroyEngine(engine) }
            return false
        }
        val stored = synchronized(lock) {
            if (pooled == null && lease.generation == generation && lease.stamp == stampOf()) {
                pooled = Entry(engine, lease.generation, lease.stamp)
                true
            } else {
                false
            }
        }
        if (!stored) {
            val _ = runCatching { destroyEngine(engine) }
        }
        return stored
    }

    fun onProfileSwitch() {
        val evicted = synchronized(lock) {
            generation++
            val old = pooled
            pooled = null
            old
        }
        evicted?.let { val _ = runCatching { destroyEngine(it.engine) } }
    }

    fun clear() {
        val evicted = synchronized(lock) {
            generation++
            val old = pooled
            pooled = null
            old
        }
        evicted?.let { val _ = runCatching { destroyEngine(it.engine) } }
    }
}

/**
 * [PlaybackEngine] over libmpv through mediamp.
 *
 * Transport calls (play, pause, seek) go to mediamp's state machine on the Swing thread, which is
 * where it wants them; everything mediamp does not model (tracks, volume, speed, picture shape,
 * downmix) is set on mpv's properties directly, which libmpv allows from any thread.
 *
 * mediamp has no buffering signal during a seek stall, so a seek is "pending" from the moment it is
 * issued until mediamp reports it completed, and the position shown meanwhile is the target.
 *
 * @param hwdec mpv's `hwdec`; `auto-safe` by default, `no` for the force software setting.
 */
class MpvPlaybackEngine internal constructor(
    hwdec: String = OpenPrefs.HWDEC_AUTO,
    private val returnToPool: ((MpvPlaybackEngine) -> Boolean)? = null,
) : PlaybackEngine {

    constructor(hwdec: String = OpenPrefs.HWDEC_AUTO) : this(hwdec = hwdec, returnToPool = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + com.tmplayer.platform.JobFailures.handler("MpvPlaybackEngine"))

    /** Native handle calls from the UI thread's callers run here, in order, off the EDT. */
    private val mpvQueue = MpvCommandQueue(onFailure = { Logger.w("MpvPlaybackEngine", "mpv command failed", it) })

    /** What the open video did, logged once when it closes. */
    private val meter = PlaybackMeter()

    /** Its `Wait:` lines and its end line. */
    private val videoEnd = DesktopVideoEnd { Logger.i(com.tmplayer.player.VideoRun.LOG_TAG, it) }

    val player: MpvMediampPlayer

    private val handle: MPVHandle get() = player.impl as MPVHandle

    private val frameState by lazy { FrameState(handle) }

    /** The window has just drawn the video: counted for the log line (see [FramePacing]). Draw thread. */
    fun frameDrawn() {
        if (closed) return
        val s = _state.value
        meter.pacing.drawn(frameState.read(), System.nanoTime(), s.opened && s.playing && !s.buffering && !s.seekPending)
    }

    private val _state = MutableStateFlow(PlaybackStatus())
    override val state: StateFlow<PlaybackStatus> = _state.asStateFlow()

    private val _tracks = MutableStateFlow<List<MediaTrack>>(emptyList())
    override val tracks: StateFlow<List<MediaTrack>> = _tracks.asStateFlow()

    @Volatile
    private var seekTarget: Long? = null

    @Volatile
    private var seekIssuedAt = 0L

    /** Counts the seeks, so a keyframe seek's follower lets a newer seek land itself. */
    private val seekGeneration = java.util.concurrent.atomic.AtomicInteger()

    @Volatile
    private var tracksDirty = true

    /** The subtitle track [applyAssMargins] last settled, or [ASS_UNSETTLED] after a new file. */
    @Volatile
    private var assMarginsTrack = ASS_UNSETTLED

    /** What `sub-ass-style-overrides` was last set to. */
    @Volatile
    private var assOverrides = ""

    @Volatile
    private var closed = false

    private val destroyed = AtomicBoolean(false)
    private val inUse = AtomicBoolean(returnToPool == null)

    /** 3D video as last set, and what mpv was last given for it: the 3D and the frame size. */
    @Volatile
    private var stereo = Stereo3d.OFF

    @Volatile
    private var stereoApplied: Triple<Stereo3d, Int, Int>? = null

    /** The picture shape and the 3D drawn, weighed into `video-aspect-override` (HX16). */
    private val aspect = AspectOwner()

    /** True while the free zoom has the picture enlarged; the subtitles then keep to the window. */
    @Volatile
    private var zoomed = false

    /**
     * The shader file mpv was last given. mpv reads a shader file once per path and keeps it for
     * the player's life, so a file written again under the same name is never read again: each
     * change gets a file of its own, and the one before is deleted.
     */
    private var stereoShaderFile: java.io.File? = null

    /** Volume boost, as last set; [mpvVolume] scales by it. */
    @Volatile
    private var boost = false

    /** Two-tier `cache-pause-wait`: starts at 0.25 s (0.1 s local) per file, then steps up to 1.0 s once playback starts. */
    @Volatile
    private var cacheWaitSteppedUp = false

    @Volatile
    private var openStartAtMs = 0L

    @Volatile
    private var openGen = 0L

    init {
        MpvNatives.prepare()
        val shaderCacheDir = java.io.File(DesktopPaths.cacheDir, SHADER_CACHE_DIR_NAME)
        player = MpvMediampPlayer(Unit, SupervisorJob() + Dispatchers.Default, configureOptions = { h ->
            configureInitialOptions(
                setOption = { name, value -> val _ = h.option(name, value) },
                hwdec = hwdec,
                shaderCacheDir = shaderCacheDir,
            )
            MpvNatives.matrixAudioOutput?.let { val _ = h.option("ao", it) }
        })
        watch()
    }

    private fun watch() {
        scope.launch {
            player.state.collect { s ->
                _state.update { it.following(s.playWhenReady, s.isBuffering, s.mediaStatus is MediaStatus.Error) }
            }
        }
        scope.launch {
            // mediamp says the position on every video frame, and each copy into the state used
            // to recompose the whole player screen at the frame rate. About four a second reach
            // it now, which is all the clock and the bar can show; [poll] brings the last one in
            // once the picture stops, so a paused position is exact.
            var lastAt = 0L
            player.currentPositionMillis.collect { ms ->
                val gen = openGen
                if (!cacheWaitSteppedUp && _state.value.opened && !player.state.value.isBuffering && seekTarget == null && ms > 0 && ms != openStartAtMs) {
                    stepUpCachePauseWait(handle, gen)
                }
                if (seekTarget != null) return@collect
                val now = System.currentTimeMillis()
                if (now - lastAt < POSITION_EVERY_MS) return@collect
                lastAt = now
                _state.update { it.copy(positionMs = ms) }
            }
        }
        scope.launch {
            player.mediaProperties.collect { p ->
                if (p == null) return@collect
                _state.update {
                    it.copy(
                        durationMs = p.durationMillis ?: it.durationMs,
                        videoWidth = p.videoWidth ?: it.videoWidth,
                        videoHeight = p.videoHeight ?: it.videoHeight,
                    )
                }
            }
        }
        scope.launch {
            player.events.collect { e ->
                when (e) {
                    is PlaybackEvent.SeekCompleted -> landSeek(e.positionMillis)
                    is PlaybackEvent.MediaEnded -> _state.update { it.copy(ended = true, playing = false) }
                    is PlaybackEvent.ErrorOccurred -> {
                        Logger.w(TAG, "Playback failed: ${e.error.code} ${e.error.message}")
                        showFailure(e.error.message, e.error.code.toString(), e.error.message)
                    }
                    else -> Unit
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            var tick = 0
            while (isActive) {
                delay(POLL_MS)
                if (closed || !_state.value.opened) continue
                val _ = runCatching { poll(tick++) }
                val _ = runCatching { measure() }
            }
        }
        watchStalls()
    }

    /** Whether the video of generation [gen] is still open: a late sample must not follow [logPlayback]. */
    private fun stillOpen(gen: Long): Boolean = !closed && openGen == gen && _state.value.opened

    private fun measure() {
        val gen = openGen
        if (frameState.wantsSurface()) frameState.surface(RenderInfo.surface(player))
        val seen = PlaybackMeter.Screen(
            renderer = com.tmplayer.desktop.os.RenderCheck.api,
            surface = if (meter.wantsSurface()) RenderInfo.surface(player) else null,
            card = com.tmplayer.desktop.os.RenderCheck.card,
            displayHz = com.tmplayer.desktop.os.RenderCheck.displayHz(),
        )
        videoEnd.sample(MpvProps(handle), _state.value.playing) { stillOpen(gen) }
        meter.sample(MpvProps(handle), _state.value.playing, handle.bool("paused-for-cache") == true, seen) { stillOpen(gen) }
    }

    /** While a video plays, how long the event thread, which shows each frame, takes to answer a ping. */
    private fun watchStalls() {
        scope.launch {
            val waiting = AtomicBoolean(false)
            while (isActive) {
                delay(STALL_PING_MS)
                if (closed || !_state.value.opened || !_state.value.playing) continue
                if (!waiting.compareAndSet(false, true)) continue
                val posted = System.nanoTime()
                val gen = openGen
                java.awt.EventQueue.invokeLater {
                    meter.stall((System.nanoTime() - posted) / 1_000_000) { stillOpen(gen) }
                    waiting.set(false)
                }
            }
        }
    }

    private fun logPlayback() {
        val _ = runCatching { meter.take()?.let { Logger.i(TAG, it) } }
        val _ = runCatching { videoEnd.end() }
    }

    private fun poll(tick: Int) {
        val gen = openGen
        val h = handle
        val pausedForCache = h.bool("paused-for-cache")
        // mpv turns a picture it cannot decode off and plays the sound alone.
        if (!_state.value.noPicture && MpvLogLines.app.videoCodec != null && h.string("current-tracks/video/codec") == null) {
            _state.update { it.copy(noPicture = true) }
        }
        val seeking = h.bool("seeking")
        val cacheEnd = h.double("demuxer-cache-time")
        val duration = h.double("duration")
        val target = seekTarget
        // The completion event is the normal way out; this is for the seek it never reports.
        if (target != null && System.currentTimeMillis() - seekIssuedAt > SEEK_SETTLE_MS && seeking == false && pausedForCache != true) {
            landSeek(null)
        }
        // The position the throttle in [watch] may have left behind, once the picture has stopped.
        val stillAt = if (seekTarget == null && !player.state.value.playWhenReady && !_state.value.ended) {
            player.currentPositionMillis.value.takeIf { it > 0 }
        } else {
            null
        }
        _state.update {
            it.copy(
                positionMs = stillAt ?: it.positionMs,
                bufferedMs = cacheEnd?.let { s -> (s * 1000).toLong() } ?: it.bufferedMs,
                durationMs = duration?.takeIf { d -> d > 0 }?.let { d -> (d * 1000).toLong() } ?: it.durationMs,
                buffering = pausedForCache == true || it.seekPending || player.state.value.isBuffering,
                volume = h.double("volume")?.let { v -> (v / volumeScale()).roundToInt() } ?: it.volume,
                muted = h.bool("mute") ?: it.muted,
                speed = h.double("speed")?.toFloat() ?: it.speed,
                videoWidth = h.int("dwidth")?.takeIf { w -> w > 0 } ?: it.videoWidth,
                videoHeight = h.int("dheight")?.takeIf { v -> v > 0 } ?: it.videoHeight,
                source = sourceSize(h) ?: it.source,
            )
        }
        // A video opened with 3D on, or the next file at another size, gets its shader here.
        if (stereo.on || stereoApplied != null) applyStereo()
        if (!pictureLogged) logPicture(h)
        if (_state.value.opened && openGen == gen && !cacheWaitSteppedUp &&
            pausedForCache == false && seeking != true && !player.state.value.isBuffering &&
            ((h.int("estimated-frame-number") ?: 0) > 0 || h.bool("vo-configured") == true || (h.double("time-pos") ?: -1.0) >= 0.0)
        ) {
            stepUpCachePauseWait(h, gen)
        }
        if (tracksDirty || tick % TRACK_POLL_EVERY == 0) {
            tracksDirty = false
            _tracks.value = readTracks(h)
            recordProbe(h, _tracks.value)
            applyAssMargins(h, _tracks.value)
            val chapters = readChapters(h)
            if (chapters != _state.value.chapters) _state.update { it.copy(chapters = chapters) }
        }
    }

    /** The picture choices the open file was given, for [logPicture]. */
    @Volatile
    private var picture = ToneMapChoice.Auto to RangeChoice.Auto

    /** True until a file is opened, and again once its line is in the log. */
    @Volatile
    private var pictureLogged = true

    private fun sourceSize(h: MPVHandle): SourceSize? {
        val width = h.int("video-params/w")?.takeIf { it > 0 } ?: return null
        val height = h.int("video-params/h")?.takeIf { it > 0 } ?: return null
        val displayWidth = h.int("video-params/dw")?.takeIf { it > 0 } ?: return null
        val displayHeight = h.int("video-params/dh")?.takeIf { it > 0 } ?: return null
        return SourceSize(width, height, displayWidth, displayHeight, h.int("video-params/rotate") ?: 0)
    }

    /**
     * Once a file, as soon as mpv knows the picture (HX114): its colour as the file says it, the
     * range and transfer mpv draws it with, and the tone mapping in force, so a "too dark" report's
     * log says whether the video was HDR or full range. No file name.
     */
    private fun logPicture(h: MPVHandle) {
        val gamma = h.string("video-params/gamma") ?: return
        pictureLogged = true
        runCatching {
            val (tone, range) = picture
            // A hardware frame names its surface (d3d11, vaapi) here and its layout (p010) beside it.
            val pixels = h.string("video-params/hw-pixelformat") ?: h.string("video-params/pixelformat")
            val depth = pixels?.let { HW_DEPTH.find(it) ?: BIT_DEPTH.find(it) }?.groupValues?.get(1)?.toIntOrNull()
                ?: if (pixels != null) 8 else 0
            val matrix = h.string("video-params/colormatrix")
            val facts = PictureColour.Facts(
                primaries = h.string("video-params/primaries"),
                transfer = gamma,
                matrix = matrix,
                range = h.string("video-params/colorlevels"),
                bitDepth = depth,
                dolbyVision = matrix == "dolbyvision",
            )
            val line = PictureColour.line(
                engine = "mpv",
                facts = facts,
                tone = tone,
                range = range,
                toneMapping = h.string("tone-mapping") ?: PictureColour.mpvToneMapping(tone),
                extra = listOf(
                    "shown-range" to (h.string("video-out-params/colorlevels") ?: "unknown"),
                    "shown-transfer" to (h.string("video-out-params/gamma") ?: "unknown"),
                    "peak" to (h.string("video-params/sig-peak") ?: "unknown"),
                    "compute-peak" to (h.string("hdr-compute-peak") ?: "unknown"),
                    "hwdec" to (h.string("hwdec-current") ?: "unknown"),
                ),
            )
            Logger.i(PictureColour.LOG_TAG, line)
        }
    }

    /** mpv's `chapter-list`, in time order, without a mark mpv could not place. */
    private fun readChapters(h: MPVHandle): List<Chapter> {
        val count = h.int("chapter-list/count") ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            val seconds = h.double("chapter-list/$i/time") ?: return@mapNotNull null
            Chapter((seconds * 1000).roundToLong().coerceAtLeast(0), h.string("chapter-list/$i/title"))
        }.sortedBy { it.startMs }
    }

    private fun landSeek(at: Long?) {
        seekTarget = null
        _state.update {
            it.copy(
                seekPending = false,
                buffering = false,
                positionMs = at ?: player.currentPositionMillis.value,
            )
        }
    }

    /** The video the engine is playing, set by [probeFor], so what mpv lists is stored under it (FormatProbes). */
    @Volatile private var probeId: String? = null
    private var probedTracks: List<MediaTrack>? = null

    override fun probeFor(id: String) {
        probeId = id
        probedTracks = null
    }

    /**
     * Stores what the file declares ([FormatFacts.Probe]) once mpv lists its tracks, and again only
     * when the list changes. Reads mpv's own words: the codec, the profile text, the colour transfer,
     * the pixel format's bit depth and, where this mpv says so, the Dolby Vision profile. Never throws.
     */
    private fun recordProbe(h: MPVHandle, tracks: List<MediaTrack>) {
        val id = probeId ?: return
        if (tracks.isEmpty() || tracks == probedTracks) return
        probedTracks = tracks
        val _ = runCatching {
            val count = (h.int("track-list/count") ?: 0).coerceIn(0, MAX_PROBED_TRACKS)
            var video: Int? = null
            val sound = ArrayList<FormatFacts.AudioTrack>()
            for (i in 0 until count) {
                val selected = h.bool("track-list/$i/selected") == true
                when (h.string("track-list/$i/type")) {
                    "video" -> if (h.bool("track-list/$i/albumart") != true && (video == null || selected)) video = i
                    "audio" -> {
                        val track = FormatFacts.AudioTrack(
                            mime = h.string("track-list/$i/codec")?.let { "audio/$it" },
                            profile = h.string("track-list/$i/codec-profile"),
                            channels = h.int("track-list/$i/demux-channel-count") ?: 0,
                        )
                        if (selected) sound.add(0, track) else sound.add(track)
                    }
                }
            }
            val v = video
            val dolby = v?.let { h.int("track-list/$it/dolby-vision-profile") }?.takeIf { it > 0 }
            val depth = h.string("video-params/pixelformat")?.let { BIT_DEPTH.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0
            FormatProbes.record(
                id,
                FormatFacts.Probe(
                    videoMime = v?.let { h.string("track-list/$it/codec") }?.let { "video/$it" },
                    videoCodecs = dolby?.let { "dvhe.%02d.06".format(it) },
                    width = v?.let { h.int("track-list/$it/demux-w") } ?: 0,
                    height = v?.let { h.int("track-list/$it/demux-h") } ?: 0,
                    frameRate = (v?.let { h.double("track-list/$it/demux-fps") } ?: 0.0).toFloat(),
                    transfer = when (h.string("video-params/gamma")) {
                        "pq" -> FormatFacts.Transfer.Pq
                        "hlg" -> FormatFacts.Transfer.Hlg
                        null -> FormatFacts.Transfer.Unknown
                        else -> FormatFacts.Transfer.Sdr
                    },
                    bitDepth = depth,
                    audio = sound.take(MAX_PROBED_AUDIO),
                ),
            )
        }
    }

    private fun readTracks(h: MPVHandle): List<MediaTrack> {
        val count = h.int("track-list/count") ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            val type = when (h.string("track-list/$i/type")) {
                "audio" -> TrackType.Audio
                "sub" -> TrackType.Subtitle
                "video" -> TrackType.Video
                else -> return@mapNotNull null
            }
            MediaTrack(
                id = h.int("track-list/$i/id") ?: return@mapNotNull null,
                type = type,
                title = h.string("track-list/$i/title"),
                language = h.string("track-list/$i/lang"),
                codec = h.string("track-list/$i/codec"),
                channels = if (type == TrackType.Audio) h.int("track-list/$i/demux-channel-count") else null,
                selected = h.bool("track-list/$i/selected") == true,
                isDefault = h.bool("track-list/$i/default") == true,
                external = h.bool("track-list/$i/external") == true,
                forced = h.bool("track-list/$i/forced") == true,
                profile = if (type == TrackType.Audio) h.string("track-list/$i/codec-profile") else null,
            )
        }
    }

    /** The media the engine opened last: the one a scrub preview decodes ([PreviewReads]). */
    @Volatile
    private var openedData: MediaData? = null

    override suspend fun open(data: MediaData, startAtMs: Long, prefs: OpenPrefs) {
        openedData = data
        beginOpenGeneration(startAtMs)
        meter.pacing.cut()
        // Read again: a Windows window can change its render path between videos.
        frameState.surface(null)
        if (RenderInfo.claim()) {
            // The surface attaches a moment after the first open, so the backend is read later.
            scope.launch {
                delay(RENDER_INFO_DELAY_MS)
                Logger.i(TAG, RenderInfo.describe(player))
            }
        }
        seekTarget = null
        meter.pacing.speed(prefs.speed)
        _state.value = PlaybackStatus(
            positionMs = startAtMs,
            speed = prefs.speed,
            scale = prefs.scale,
            downmix = prefs.downmix,
            softwareDecoding = prefs.hwdec == OpenPrefs.HWDEC_SOFTWARE,
            decodedHere = true,
            volume = prefs.volume,
            muted = prefs.muted,
            volumeBoost = prefs.volumeBoost,
            nightMode = prefs.nightMode,
            subtitleStyle = prefs.subtitleStyle,
            subtitleDelayMs = prefs.delays.subtitleMs,
            audioDelayMs = prefs.delays.audioMs,
            buffering = true,
            stereo = stereo,
        )
        // After the state says nothing is open, so the poll cannot feed the old video back in.
        logPlayback()
        videoEnd.opened()
        _tracks.value = emptyList()
        // Track ids start again with each file, so the last file's ASS margins are settled again.
        assMarginsTrack = ASS_UNSETTLED
        val h = handle
        val _ = runCatching {
            // mpv compares these as written, so every spelling a file might use: `ja,jpn`.
            h.setPropertyString("alang", (listOfNotNull(prefs.audioLanguage) + prefs.audioMore).flatMap(TrackLanguages::spellings).distinct().joinToString(","))
            val subtitles = prefs.subtitles
            h.setPropertyString(
                "slang",
                (subtitles as? SubtitlePlan.On)?.languages.orEmpty().flatMap(TrackLanguages::spellings).distinct().joinToString(","),
            )
            // Off and "only when the audio is foreign" start with none; [pickSubtitles] puts a
            // forced track or the foreign audio's subtitles on once the tracks are listed.
            val startOff = subtitles is SubtitlePlan.Off || subtitles is SubtitlePlan.IfForeignAudio
            h.setPropertyString("sid", if (startOff) "no" else "auto")
            h.setPropertyString("aid", "auto")
            h.setPropertyDouble("speed", prefs.speed.toDouble())
            h.setPropertyBoolean("mute", prefs.muted)
            h.setPropertyString("audio-channels", if (prefs.downmix) "stereo" else "auto-safe")
            h.setPropertyString("hwdec", prefs.hwdec)
            // A turn is about one file: each opens upright.
            h.setPropertyString("video-rotate", "0")
        }
        // HDR tone mapping and Video range (HX114), before the file loads; mpv keeps both across
        // files, so each file sets them, Automatic included. Nothing else here sets `vf`.
        picture = prefs.toneMapping to prefs.videoRange
        pictureLogged = false
        runCatching {
            h.setPropertyString("tone-mapping", PictureColour.mpvToneMapping(prefs.toneMapping))
            h.setPropertyString("vf", PictureColour.mpvVideoFilter(prefs.videoRange))
        }.onFailure { Logger.w(TAG, "Could not set the picture choices", it) }
        applyVolumeBoost(prefs.volumeBoost, prefs.volume)
        // Before the file loads, so the decoder and the downmix start with it.
        applyNightOptions(prefs.nightMode)
        applyScale(prefs.scale)
        // mpv keeps the zoom across files; every file opens whole.
        setZoom(0.0, 0.0, 0.0)
        applySubtitleStyle(prefs.subtitleStyle)
        // Set before the file loads, so the first line is already in step; mpv keeps both across files.
        val _ = runCatching {
            h.setPropertyDouble("sub-delay", prefs.delays.subtitleMs / 1000.0)
            h.setPropertyDouble("audio-delay", prefs.delays.audioMs / 1000.0)
        }
        // mpv keeps a loop across files as well, and the last video's is no use to this one.
        setAbLoop(null)
        resetCachePauseWait(h, data is UriMediaData)
        try {
            withContext(Dispatchers.IO) {
                player.setMediaData(data, playWhenReady = !prefs.paused, startPositionMillis = startAtMs)
            }
            pickSubtitles(h, prefs.subtitles)
            prefs.resume?.let { restoreTracks(h, it) }
            // The leveller goes in once there is sound to put it on; see [addLeveller].
            if (prefs.volumeBoost) addLeveller()
            if (prefs.nightMode) addCompressor()
            tracksDirty = true
            _state.update { it.copy(opened = true, error = null, buffering = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.w(TAG, "Open failed", e)
            showFailure(e.message, null, e.message ?: L.playerOpenFailed)
            _state.update { it.copy(buffering = false) }
        }
    }

    /**
     * The error sheet's state for mpv's failure [message]; [otherwise] is its text when it carries
     * no mpv code. mpv's log has its own thread, so for "nothing to play" the line naming the codec
     * may still be on its way and is waited for a moment.
     */
    private suspend fun showFailure(message: String?, kind: String?, otherwise: String?) {
        val gen = openGen
        val code = MpvErrors.codeIn(message)
        val lines = MpvLogLines.app
        var waits = if (code == MpvErrors.NOTHING_TO_PLAY) LOG_WAITS else 0
        while (waits-- > 0 && lines.videoCodec == null && lines.audioCodec == null) delay(LOG_WAIT_MS)
        if (gen != openGen) return
        val failed = failedFrom(code, lines, failedFormat())
        val known = lines.videoCodec != null || lines.audioCodec != null
        val error = if (code != null) MpvErrors.describe(message, kind, known) else otherwise ?: MpvErrors.describe(message, kind)
        val media = openedData
        videoEnd.failed(
            code?.toString(), lines.videoCodec, com.tmplayer.i18n.L.messages.keyOf(error),
            head = firstBytes(media), starved = (media as? TdMediaData)?.gaveUpOnTelegram() == true,
        ) { gen == openGen }
        _state.update { it.copy(error = error, failedFormat = failed.line, failedDetails = failed.block) }
    }

    /** The file's first bytes, for the end line's word on what nothing could read; null when they are not to hand. */
    private suspend fun firstBytes(media: MediaData?): ByteArray? = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            withTimeoutOrNull(HEAD_WAIT_MS) {
                when (media) {
                    is TdMediaData -> media.bytes.readRange(0, minOf(HEAD_BYTES.toLong(), media.bytes.size).toInt())
                    is UriMediaData -> java.io.File(media.uri).takeIf { it.isFile }?.inputStream()?.use { it.readNBytes(HEAD_BYTES) }
                    else -> null
                }
            }
        }.getOrNull()
    }

    /** The format that would not play, from mpv's track list: see [MpvFormats]. Empty before any track was listed. */
    private fun failedFormat(): MpvFormats.Failure =
        runCatching { MpvFormats.describe(MpvProps(handle), L.playerErrorViaSoftware) }.getOrDefault(MpvFormats.Failure.NONE)

    /**
     * The subtitles [plan] wants, once the file's tracks and the soundtrack mpv chose are known.
     * mpv's own pick ignores `slang` for a track that is not flagged default, and cannot know
     * whether the audio is foreign, so both are settled here ([TrackRules.pickSubtitle]). A
     * language the series remembers but this file lacks still gets its first track, as before.
     */
    private fun pickSubtitles(h: MPVHandle, plan: SubtitlePlan) {
        val all = readTracks(h)
        val subs = all.filter { it.type == TrackType.Subtitle }
        val audio = all.firstOrNull { it.type == TrackType.Audio && it.selected }?.language
        val described = subs.map { SubtitleTrackInfo(it.language, isDefault = it.isDefault, forced = it.forced) }
        val pick = when (val picked = TrackRules.pickSubtitle(plan, audio, described)) {
            SubtitlePick.Leave -> if (plan is SubtitlePlan.On && subs.none { it.selected } && subs.isNotEmpty()) {
                SubtitlePick.Track(0)
            } else {
                picked
            }
            else -> picked
        }
        when (pick) {
            SubtitlePick.Leave -> Unit
            SubtitlePick.None -> if (subs.any { it.selected }) { val _ = runCatching { h.setPropertyString("sid", "no") } }
            is SubtitlePick.Track -> {
                val _ = subs[pick.index].takeIf { !it.selected }
                    ?.let { runCatching { h.setPropertyString("sid", it.id.toString()) } }
            }
        }
    }

    /**
     * The exact tracks a resumed video was playing with, over the series' languages. A place that
     * now holds a track in another language is left to them rather than guessed at.
     */
    private fun restoreTracks(h: MPVHandle, wanted: ResumeState) {
        val all = readTracks(h)
        val audio = all.filter { it.type == TrackType.Audio }
        val subs = all.filter { it.type == TrackType.Subtitle }
        val _ = wanted.audioTrack?.let { audio.getOrNull(it) }
            ?.takeIf { ResumeState.sameTrack(wanted.audioLanguage, it.language) }
            ?.let { runCatching { h.setPropertyString("aid", it.id.toString()) } }
        when {
            wanted.subtitlesOff -> { val _ = runCatching { h.setPropertyString("sid", "no") } }
            else -> {
                val _ = wanted.subtitleTrack?.let { subs.getOrNull(it) }
                    ?.takeIf { ResumeState.sameTrack(wanted.subtitleLanguage, it.language) }
                    ?.let { runCatching { h.setPropertyString("sid", it.id.toString()) } }
            }
        }
    }

    override fun play() {
        if (_state.value.ended) seekToExact(0)
        meter.pacing.cut()
        _state.update { it.copy(playing = true, ended = false) }
        onEdtAfterQueue { player.play() }
    }

    override fun pause() {
        meter.pacing.cut()
        _state.update { it.copy(playing = false) }
        onEdtAfterQueue { player.pause() }
    }

    override fun stop() {
        // mediamp puts its position back to zero on the way out; the state keeps where it was.
        seekTarget = null
        _state.update { it.copy(playing = false, opened = false, buffering = false, seekPending = false) }
        logPlayback()
        onEdtAfterQueue { player.stopPlayback() }
    }

    override fun togglePlay() = if (_state.value.playing) pause() else play()

    /**
     * To the key frame at or before [positionMs], as Android's CLOSEST_SYNC: mpv shows it as soon
     * as it is decoded, where mediamp's own seek (`absolute+exact`) decodes on from it to the very
     * frame first, up to a few seconds of picture for a file with sparse key frames.
     */
    override fun seekTo(positionMs: Long) = seek(positionMs, exact = false, relative = false)

    /**
     * By [deltaMs] from where it stands, to a key frame on the side it moves to: mpv's relative
     * seek looks forward for a forward skip, where an absolute one to the key frame before the
     * target could land behind where the skip started, over and over on a long key frame gap.
     */
    override fun seekBy(deltaMs: Long) {
        val base = seekTarget ?: _state.value.positionMs
        seek(SeekMath.clampSeek(base, deltaMs, _state.value.durationMs), exact = false, relative = true)
    }

    /** Through mediamp's seek, exact: Undo, a retry in place, Watch again from the end. */
    override fun seekToExact(positionMs: Long) = seek(positionMs, exact = true, relative = false)

    private fun seek(positionMs: Long, exact: Boolean, relative: Boolean) {
        if (!_state.value.opened) return
        meter.pacing.cut()
        val ended = _state.value.ended
        val base = seekTarget ?: _state.value.positionMs
        val target = SeekMath.clampTarget(positionMs, _state.value.durationMs)
        seekTarget = target
        seekIssuedAt = System.currentTimeMillis()
        val generation = seekGeneration.incrementAndGet()
        _state.update { it.copy(positionMs = target, seekPending = true, buffering = true, ended = false) }
        // After the end mediamp's own seek, which also takes it out of its ended state.
        if (exact || ended) {
            onEdtAfterQueue { player.seekTo(target) }
            return
        }
        mpvQueue.post {
            val sent = runCatching {
                if (relative) {
                    handle.command("seek", seconds(target - base), "relative+keyframes")
                } else {
                    handle.command("seek", seconds(target), "absolute+keyframes")
                }
            }.getOrDefault(false)
            if (sent) followKeyframeSeek(generation) else onEdt { player.seekTo(target) }
        }
    }

    /**
     * Lands a seek sent to mpv directly, which mediamp neither issued nor reports: once mpv says it
     * is no longer seeking, at the key frame it reached. A newer seek takes over; the poll's own
     * fallback ([poll]) still stands behind this.
     */
    private fun followKeyframeSeek(generation: Int) {
        scope.launch(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            var sawSeeking = false
            while (System.currentTimeMillis() - started < KEYFRAME_SEEK_FOLLOW_MS) {
                delay(KEYFRAME_SEEK_POLL_MS)
                if (closed || generation != seekGeneration.get() || seekTarget == null) return@launch
                val h = handle
                val seeking = h.bool("seeking")
                if (seeking == true) sawSeeking = true
                // mpv may not have started on it at the first look: give it a moment before an
                // idle "not seeking" counts as done.
                if (seeking == false && (sawSeeking || System.currentTimeMillis() - started >= KEYFRAME_SEEK_START_MS)) {
                    val at = h.double("time-pos")?.takeIf { it >= 0 }?.let { (it * 1000).roundToLong() }
                    if (generation == seekGeneration.get()) landSeek(at)
                    return@launch
                }
            }
        }
    }

    private fun seconds(ms: Long): String = String.format(java.util.Locale.ROOT, "%.3f", ms / 1000.0)

    override fun frameStep(forward: Boolean) {
        meter.pacing.cut()
        _state.update { it.copy(playing = false) }
        val _ = mpvQueue.post { runCatching { handle.command(if (forward) "frame-step" else "frame-back-step") } }
    }

    override fun setSpeed(speed: Float) {
        val s = speed.coerceIn(SeekMath.MIN_SPEED, SeekMath.MAX_SPEED)
        meter.pacing.speed(s)
        val _ = mpvQueue.post { runCatching { handle.setPropertyDouble("speed", s.toDouble()) } }
        _state.update { it.copy(speed = s) }
    }

    override fun setVolume(percent: Int) {
        val v = percent.coerceIn(0, 100)
        val _ = mpvQueue.post { runCatching { handle.setPropertyDouble("volume", mpvVolume(v)) } }
        // Turning the volume up is a way out of mute, as in every other player.
        if (v > 0 && _state.value.muted) setMuted(false)
        _state.update { it.copy(volume = v) }
    }

    override fun setMuted(muted: Boolean) {
        val _ = mpvQueue.post { runCatching { handle.setPropertyBoolean("mute", muted) } }
        _state.update { it.copy(muted = muted) }
    }

    override fun selectTrack(type: TrackType, id: Int?) {
        val property = when (type) {
            TrackType.Audio -> "aid"
            TrackType.Subtitle -> "sid"
            TrackType.Video -> "vid"
        }
        val _ = mpvQueue.post { runCatching { handle.setPropertyString(property, id?.toString() ?: "no") } }
        _tracks.update { list ->
            list.map { if (it.type == type) it.copy(selected = it.id == id) else it }
        }
        tracksDirty = true
    }

    override fun setScale(scale: VideoScale) {
        applyScale(scale)
        _state.update { it.copy(scale = scale) }
    }

    /**
     * Fit is mpv's default; Crop fills by panscan; Stretch drops the aspect ratio. A fixed shape
     * fits the picture at its ratio, through [applyAspect], which 3D shares.
     */
    private fun applyScale(scale: VideoScale) = runCatching {
        val h = handle
        val fill = VideoAspect.fill(scale)
        h.setPropertyDouble("panscan", fill.panscan)
        h.setPropertyBoolean("keepaspect", fill.keepAspect)
        applyAspect(aspect.scale(scale))
    }

    /**
     * mpv's own zoom and pan, so the picture is enlarged by the renderer that already scales it:
     * no extra pass and nothing per frame. While enlarged, plain text and ASS lines are placed in
     * the window rather than in the enlarged picture (`sub-use-margins`, `sub-ass-use-margins`)
     * and an ASS track's size follows the window (`sub-ass-scale-with-window`), so no line is
     * carried off the screen or blown up with the picture. Picture subtitles (PGS, VobSub) are
     * part of the picture to mpv and zoom with it. Each property on its own, so one this libmpv
     * does not know leaves the rest applied.
     */
    /** mpv's `video-rotate`, which the renderer applies to the next frame: no reload, no pause. */
    override fun setPictureRotation(degrees: Int) {
        val turn = com.tmplayer.player.PictureRotation.normalise(degrees)
        // False is mpv refusing it: the state keeps the turn that is on screen.
        val ok = runCatching { handle.setPropertyString("video-rotate", turn.toString()) }
            .onFailure { Logger.w(TAG, "video-rotate not applied", it) }
            .getOrDefault(false)
        if (ok) _state.update { it.copy(pictureRotation = turn) }
    }

    override fun setZoom(zoom: Double, panX: Double, panY: Double) {
        val safe = { v: Double -> if (v.isFinite()) v else 0.0 }
        val h = handle
        val _ = runCatching { h.setPropertyDouble("video-zoom", safe(zoom)) }
        val _ = runCatching { h.setPropertyDouble("video-pan-x", safe(panX)) }
        val _ = runCatching { h.setPropertyDouble("video-pan-y", safe(panY)) }
        // Off the fit either way (T15): zoomed out the picture is a smaller window, and the lines stay in the window too.
        val now = safe(zoom) != 0.0
        if (now == zoomed) return
        zoomed = now
        val word = if (now) "yes" else "no"
        val _ = runCatching { h.setPropertyString("sub-use-margins", word) }
        val _ = runCatching { h.setPropertyString("sub-ass-use-margins", word) }
        val _ = runCatching { h.setPropertyString("sub-ass-scale-with-window", word) }
    }

    /** `video-aspect-override` as [AspectOwner] has it for the shape and the 3D in force. */
    @Synchronized
    private fun applyAspect(wanted: String) {
        runCatching { handle.setPropertyString("video-aspect-override", wanted) }
            .onFailure { if (wanted == VideoAspect.NONE) { val _ = runCatching { handle.setPropertyString("video-aspect-override", "-1") } } }
    }

    override fun setStereo3d(stereo: Stereo3d) {
        this.stereo = stereo
        _state.update { it.copy(stereo = stereo) }
        if (_state.value.opened) { val _ = runCatching { applyStereo() } }
    }

    /**
     * mpv's user shader for 3D ([Stereo3d.mpvShader]), hooked before scaling, so hardware decoding
     * stays on and the subtitles, drawn after it, stay sharp. The shader keeps the frame's size;
     * the shape of one eye comes from `video-aspect-override`. Waits for the frame's size, which
     * the shader is written for, and does nothing while what mpv has is already right.
     */
    @Synchronized
    private fun applyStereo() {
        val h = handle
        val wanted = stereo
        if (!wanted.on) {
            if (stereoApplied == null) return
            val _ = runCatching { h.setPropertyString("glsl-shaders", "") }
            val _ = runCatching { stereoShaderFile?.delete() }
            stereoShaderFile = null
            stereoApplied = null
            // Back to the picture shape's aspect, or the file's own: a chosen ratio stays.
            applyAspect(aspect.stereoOff())
            return
        }
        val width = h.int("width")?.takeIf { it > 0 } ?: return
        val height = h.int("height")?.takeIf { it > 0 } ?: return
        val next = Triple(wanted, width, height)
        if (stereoApplied == next) return
        runCatching {
            // A new name every time: mpv would keep drawing the first shader it read at an old
            // one, so a change of layout (side by side to top and bottom), glasses or eyes after
            // the first did nothing but change the shape.
            val file = java.io.File.createTempFile("tmplayer-3d-", ".glsl").apply { deleteOnExit() }
            file.writeText(Stereo3d.mpvShader(wanted, width, height))
            h.setPropertyString("glsl-shaders", file.absolutePath)
            stereoShaderFile?.takeIf { it != file }?.delete()
            stereoShaderFile = file
            stereoApplied = next
            // One eye's shape, unless a fixed picture shape is chosen, which wins.
            applyAspect(aspect.stereo(wanted, width, height))
        }.onFailure { Logger.w(TAG, "3D shader not applied", it) }
    }

    override fun setSoftwareDecoding(on: Boolean) {
        // mpv's hwdec is a runtime property: the decoder is opened again in place.
        // Said as switched only when mpv took it (PB2-20): the menu's tick and the flash follow the state.
        val ok = runCatching { handle.setPropertyString("hwdec", OpenPrefs.hwdecFor(on)) }
            .onFailure { Logger.w(TAG, "hwdec not applied", it) }
            .isSuccess
        if (ok) _state.update { it.copy(softwareDecoding = on) }
    }

    override fun stutterFacts(appVersion: String): com.tmplayer.data.StutterReport.Facts? =
        if (!_state.value.opened) {
            null
        } else {
            // Report stutter's log carries the same numbers as the line at the close.
            meter.line()?.let { Logger.i(TAG, "Report stutter: $it") }
            runCatching { DesktopStutter.facts(MpvProps(handle), appVersion) }.getOrNull()
        }

    override fun setDownmix(stereo: Boolean) {
        val _ = runCatching { handle.setPropertyString("audio-channels", if (stereo) "stereo" else "auto-safe") }
        _state.update { it.copy(downmix = stereo) }
    }

    override fun setVolumeBoost(on: Boolean) {
        applyVolumeBoost(on, _state.value.volume)
        if (!_state.value.opened) {
            _state.update { it.copy(volumeBoost = on) }
            return
        }
        if (on) addLeveller() else { val _ = runCatching { handle.command("af", "remove", LEVELLER_LABEL) } }
        _state.update { it.copy(volumeBoost = on) }
    }

    /**
     * Night mode, as far as the bundled FFmpeg allows. mediamp builds it with `--disable-everything`
     * and only a handful of filters (aresample, anull and the like), so there is no `acompressor`
     * or `dynaudnorm` to squeeze the range the way the Android processor does. What is done:
     *
     * - A compressor is still asked for through `af`, which fails cleanly on this build and works
     *   the day the FFmpeg carries one ([addCompressor]).
     * - Dolby Digital and Dolby Digital Plus tracks carry their own dynamic range data, which mpv
     *   ignores by default (`ad-lavc-ac3drc` 0): turned to full, the track's own night mode.
     * - A surround track folded to two speakers keeps its centre channel, where the dialogue is,
     *   3 dB up, and the surrounds and the low effects channel down (swresample's mix levels).
     *
     * The decoder reads its option when it starts, so the track is selected again to take it,
     * which costs a moment of silence on the switch and none on an open.
     */
    override fun setNightMode(on: Boolean) {
        applyNightOptions(on)
        _state.update { it.copy(nightMode = on) }
        if (!_state.value.opened) return
        if (on) addCompressor() else { val _ = runCatching { handle.command("af", "remove", NIGHT_LABEL) } }
        val h = handle
        val aid = runCatching { h.getPropertyString("aid") }.getOrNull()
        if (!aid.isNullOrBlank() && aid != "no") {
            val _ = runCatching {
                h.setPropertyString("aid", "no")
                h.setPropertyString("aid", aid)
            }
        }
    }

    private fun applyNightOptions(on: Boolean) {
        val h = handle
        val _ = runCatching { h.setPropertyString("ad-lavc-ac3drc", if (on) NIGHT_AC3_DRC else "0") }
        val _ = runCatching { h.setPropertyString("audio-swresample-o", if (on) NIGHT_DOWNMIX else DIALOGUE_DOWNMIX) }
    }

    private fun addCompressor() {
        val added = runCatching { handle.command("af", "add", "$NIGHT_LABEL:$NIGHT_COMPRESSOR") }.getOrDefault(false)
        if (!added) Logger.i(TAG, "No acompressor in this FFmpeg; Night mode is Dolby range control and the dialogue lift")
    }

    private fun volumeScale(): Double = if (boost) BOOSTED_VOLUME_MAX / 100.0 else 1.0

    /** The volume the viewer set, 0 to 100, as mpv's own figure under the boost as it stands. */
    private fun mpvVolume(percent: Int): Double = percent * volumeScale()

    /**
     * The gain half of the boost: mpv's ceiling and the volume itself, in the order that never
     * leaves mpv holding a volume above its ceiling.
     */
    private fun applyVolumeBoost(on: Boolean, volume: Int) {
        val h = handle
        boost = on
        if (on) {
            val _ = runCatching { h.setPropertyDouble("volume-max", BOOSTED_VOLUME_MAX.toDouble()) }
            val _ = runCatching { h.setPropertyDouble("volume", mpvVolume(volume)) }
        } else {
            val _ = runCatching { h.setPropertyDouble("volume", mpvVolume(volume)) }
            val _ = runCatching { h.setPropertyDouble("volume-max", 100.0) }
        }
    }

    /**
     * The night mode half: `dynaudnorm`, which lifts quiet dialogue and holds back the loud scenes
     * the way the Android boost's compressor does. The FFmpeg mediamp ships is built with
     * `--disable-everything` and carries no such filter, so this is tried through mpv's `af`
     * command, which puts the chain back as it was when the filter cannot be made, rather than
     * through the property, which leaves a broken chain and no sound at all. Without it the boost
     * is the gain alone.
     */
    private fun addLeveller() {
        val added = runCatching { handle.command("af", "add", "$LEVELLER_LABEL:$LEVELLER") }.getOrDefault(false)
        if (!added) Logger.i(TAG, "No dynaudnorm in this FFmpeg; Volume boost is the gain alone")
    }

    override fun setSubtitleStyle(style: SubtitleStyle) {
        applySubtitleStyle(style)
        _state.update { it.copy(subtitleStyle = style) }
    }

    /**
     * Each property on its own ([SubtitleStyle.mpvProperties]), so one this libmpv does not know
     * leaves the others applied.
     *
     * The bundled libmpv is 0.41, where `background-box` draws one box behind the whole subtitle in
     * `sub-back-color` (mpv's colours are #AARRGGBB). `opaque-box`, the older style, boxes each line
     * in the outline colour instead and draws no outline, which is the fallback for a libmpv that
     * predates `background-box` (0.39). `sub-ass-override` stays at mpv's default, `scale`: the
     * colour, font and edge reach plain text tracks, and an ASS track keeps the look its author
     * gave it except for its size (`sub-scale`), its height (`sub-pos`) and its bottom margin
     * ([applyAssMargins]), checked with mpv 0.40 on a 288 line script (issue 36). PGS and VobSub
     * tracks are pictures and libass leaves them as they are.
     */
    private fun applySubtitleStyle(style: SubtitleStyle) {
        val h = handle
        // Lines inside the picture, never down in a wide video's black bars: where the phone and
        // the television put them, so a letterboxed video has its subtitles at the same height
        // on every device (PlayerActivity.subtitleBottomFraction).
        // While zoomed the window holds them instead (setZoom).
        val _ = runCatching { h.setPropertyString("sub-use-margins", if (zoomed) "yes" else "no") }
        for ((name, value) in style.mpvProperties(subtitleFont(style.face))) {
            val set = runCatching { h.setPropertyString(name, value) }.getOrDefault(false)
            if (!set && name == "sub-border-style" && value == "background-box") {
                val _ = runCatching {
                    h.setPropertyString("sub-outline-color", SubtitleStyle.mpvColour(style.boxArgb))
                    h.setPropertyString("sub-border-style", "opaque-box")
                }
            }
        }
    }

    /**
     * An ASS track's bottom lines brought down to where plain lines sit ([AssMargins]), once per
     * chosen track: its header is read when mpv has it, so a track whose decoder is not up yet is
     * tried again on the next track poll. A plain track clears an earlier track's overrides (mpv
     * would not apply them to it anyway). `sub-pos` then lifts both alike for Raised and High.
     */
    private fun applyAssMargins(h: MPVHandle, tracks: List<MediaTrack>) {
        val sub = tracks.firstOrNull { it.type == TrackType.Subtitle && it.selected }
        val id = sub?.id ?: ASS_NO_TRACK
        if (id == assMarginsTrack) return
        val styled = sub?.codec?.lowercase().let { it == "ass" || it == "ssa" }
        val wanted = if (styled) {
            AssMargins.bottomOverrides(h.string("sub-ass-extradata") ?: return)
        } else {
            ""
        }
        if (wanted != assOverrides) {
            val set = runCatching { h.setPropertyString("sub-ass-style-overrides", wanted) }.getOrDefault(false)
            if (!set) Logger.i(TAG, "This libmpv takes no sub-ass-style-overrides; ASS lines keep their margins")
            assOverrides = wanted
        }
        assMarginsTrack = id
    }

    /**
     * The family libass asks the system's font provider for. Fontconfig (Linux) knows the generic
     * names; Windows' DirectWrite and macOS' CoreText want a real family, so each gets one it
     * ships with. A missing family falls back to libass's default, never to no text.
     */
    private fun subtitleFont(face: com.tmplayer.player.SubtitleFace): String {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when (face) {
            com.tmplayer.player.SubtitleFace.Default -> "sans-serif"
            com.tmplayer.player.SubtitleFace.Serif -> when {
                "win" in os -> "Georgia"
                "mac" in os -> "Times New Roman"
                else -> "serif"
            }
            com.tmplayer.player.SubtitleFace.Monospace -> when {
                "win" in os -> "Consolas"
                "mac" in os -> "Menlo"
                else -> "monospace"
            }
        }
    }

    override fun setSubtitleDelay(ms: Long) {
        val _ = runCatching { handle.setPropertyDouble("sub-delay", ms / 1000.0) }
        _state.update { it.copy(subtitleDelayMs = ms) }
    }

    override fun setAudioDelay(ms: Long) {
        val _ = runCatching { handle.setPropertyDouble("audio-delay", ms / 1000.0) }
        _state.update { it.copy(audioDelayMs = ms) }
    }

    /** Where the marked copies of right to left subtitle files go; made when one is first needed. */
    private var subtitleCopies: File? = null

    /** [path], or the copy of it with its right to left lines embedded ([SubtitleDirection]). */
    private fun rightToLeftMarked(path: String): String = SubtitleDirection.forPlayer(File(path)) {
        subtitleCopies ?: Files.createTempDirectory("tmplayer-subtitles").toFile().also { subtitleCopies = it }
    }.path

    private fun dropSubtitleCopies() {
        val _ = runCatching { subtitleCopies?.deleteRecursively() }
        subtitleCopies = null
    }

    override fun addSubtitle(path: String): Boolean {
        if (!_state.value.opened) return false
        return load(rightToLeftMarked(path))
    }

    private fun load(path: String): Boolean {
        val ok = runCatching { handle.command("sub-add", path, "select") }.getOrDefault(false)
        tracksDirty = true
        return ok
    }

    /** The growing file loaded last (what mpv reads: it, or its marked copy) and the track id mpv gave it. */
    private var growing: Pair<String, Int>? = null

    override fun replaceSubtitle(path: String): Boolean {
        if (!_state.value.opened) return false
        // Marked again on every call, so a reload reads what the file holds now.
        val read = rightToLeftMarked(path)
        val before = growing
        // A file that gained right to left lines is now read from its copy: the old track goes.
        if (before != null && before.first == path && read != path) {
            val _ = runCatching { handle.command("sub-remove", before.second.toString()) }
            growing = null
        }
        val known = growing?.takeIf { it.first == read }
        if (known != null) {
            // `sub-reload <id>` re-reads the file under that track and leaves the selection alone.
            val ok = runCatching { handle.command("sub-reload", known.second.toString()) }.getOrDefault(false)
            if (ok) return true
        }
        val ok = load(read)
        // The track just added is the one selected.
        growing = if (ok) handle.int("sid")?.let { read to it } else null
        return ok
    }

    /**
     * Through mediamp's [Screenshots], which renders the frame off the same render context the
     * picture comes from, at the size it is drawn, and writes the PNG itself. mpv's own
     * `screenshot-to-file` cannot be used: it encodes through libavcodec, and the FFmpeg mediamp
     * ships has no image encoder at all. The subtitles are drawn by that render, so a bare
     * picture hides them for the moment it takes.
     */
    override suspend fun screenshot(file: java.io.File, withSubtitles: Boolean): Boolean {
        if (!_state.value.opened) return false
        val shots = player.features[Screenshots] ?: return false
        file.parentFile?.mkdirs()
        val h = handle
        val hideSubs = !withSubtitles && h.bool("sub-visibility") == true
        if (hideSubs) { val _ = runCatching { h.setPropertyBoolean("sub-visibility", false) } }
        try {
            shots.takeScreenshot(file.absolutePath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.w(TAG, "Screenshot failed", e)
        } finally {
            if (hideSubs) { val _ = runCatching { h.setPropertyBoolean("sub-visibility", true) } }
        }
        return file.isFile && file.length() > 0
    }

    override fun setAbLoop(loop: AbLoop?) {
        val end = loop?.endMs
        val _ = runCatching {
            if (loop == null || end == null) {
                handle.setPropertyString("ab-loop-b", "no")
                handle.setPropertyString("ab-loop-a", "no")
            } else {
                handle.setPropertyDouble("ab-loop-a", loop.startMs / 1000.0)
                handle.setPropertyDouble("ab-loop-b", end / 1000.0)
            }
        }
    }

    override fun details(): List<Pair<String, String>> {
        val h = handle
        return buildList {
            val w = h.int("video-params/w") ?: _state.value.videoWidth
            val ht = h.int("video-params/h") ?: _state.value.videoHeight
            val fps = h.double("container-fps") ?: h.double("estimated-vf-fps")
            if (w > 0 && ht > 0) add(L.playerDetailsLabelPicture to (fps?.let { L.playerDetailsPictureValue(w.toString(), ht.toString(), "%.3g".format(L.messages.locale, it)) } ?: "$w x $ht"))
            h.string("video-codec")?.let { add(L.playerDetailsLabelVideoCodec to it) }
            h.string("video-params/pixelformat")?.let { add(L.playerDetailsPixelFormat to it) }
            val hw = h.string("hwdec-current")
            add(L.playerDetailsHwdec to if (hw.isNullOrBlank() || hw == "no") L.playerDetailsSoftware else hw)
            val audio = listOfNotNull(
                h.string("audio-codec-name"),
                h.int("audio-params/channel-count")?.let { L.playerDetailsChannels(it) },
                h.int("audio-params/samplerate")?.let { L.playerDetailsHz(it.toString()) },
            )
            if (audio.isNotEmpty()) add(L.playerDetailsLabelSound to audio.joinToString(", "))
            add(L.playerDownmix to if (_state.value.downmix) L.commonOn else L.commonOff)
            add(
                L.playerVolumeBoost to when {
                    !_state.value.volumeBoost -> L.commonOff
                    h.string("af").orEmpty().contains("dynaudnorm") -> L.playerDetailsBoostLevelled
                    else -> L.playerDetailsBoostGain
                },
            )
            add(
                L.playerDetailsQuietLoudScenes to when {
                    !_state.value.nightMode -> L.commonOff
                    h.string("af").orEmpty().contains("acompressor") -> L.playerDetailsNightCompressed
                    else -> L.playerDetailsNightDolby
                },
            )
            // Read back from mpv rather than from the state, so the panel shows what is in force.
            h.double("sub-delay")?.let { add(L.playerDetailsSubtitleDelay to SyncDelays.label((it * 1000).roundToLong())) }
            h.double("audio-delay")?.let { add(L.playerDetailsAudioDelay to SyncDelays.label((it * 1000).roundToLong())) }
            h.string("file-format")?.let { add(L.playerDetailsContainer to it) }
            h.double("demuxer-cache-duration")?.let { add(L.playerDetailsBuffered to L.formatSecondsShort(L.messages.formatter.decimal(it, 1))) }
            h.string("current-vo")?.let { add(L.playerDetailsVideoOutput to it) }
            h.string("current-ao")?.let { add(L.playerDetailsAudioOutput to it) }
            h.string("mpv-version")?.let { add("mpv" to it) }
            h.string("ffmpeg-version")?.let { add("FFmpeg" to it) }
        }
    }

    /**
     * mediamp's frame preview: a second mpv on the same media, seeking to keyframes for the
     * timebar's hover. Its reads go through [PreviewReads], so a stream's preview decodes only what
     * is on the disk and never moves the playing video's download.
     */
    private val previewLock = kotlinx.coroutines.sync.Mutex()

    override suspend fun previewFrame(positionMs: Long, width: Int, height: Int): androidx.compose.ui.graphics.ImageBitmap? {
        if (closed || !_state.value.opened) return null
        val preview = runCatching { player.features[org.openani.mediamp.features.FramePreview] }.getOrNull() ?: return null
        val previewed = openedData as? TdMediaData
        val frame = previewLock.withLock {
            PreviewReads.media = previewed
            try {
                try {
                    preview.getPreviewFrame(positionMs, width, height)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Mostly a part of a stream not on the disk yet; the hover shows its fallback.
                    Logger.w(TAG, "Preview frame at $positionMs ms not had: ${e.message}")
                    null
                }
            } finally {
                PreviewReads.media = null
            }
        } ?: return null
        if (frame.width <= 0 || frame.height <= 0 || frame.pixels.size < frame.width * frame.height) return null
        val image = java.awt.image.BufferedImage(frame.width, frame.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, frame.width, frame.height, frame.pixels, 0, frame.width)
        return image.toComposeImageBitmap()
    }

    internal fun prepareForLease(hwdec: String) {
        if (destroyed.get()) return
        closed = false
        inUse.set(true)
        val _ = runCatching { handle.setPropertyString("hwdec", hwdec) }
        _state.update { it.copy(softwareDecoding = hwdec == OpenPrefs.HWDEC_SOFTWARE) }
    }

    internal fun resetForPool() {
        if (destroyed.get()) return
        beginOpenGeneration(0L)
        seekTarget = null
        seekGeneration.incrementAndGet()
        tracksDirty = true
        probeId = null
        probedTracks = null
        growing = null
        dropSubtitleCopies()
        assMarginsTrack = ASS_UNSETTLED
        assOverrides = ""
        picture = ToneMapChoice.Auto to RangeChoice.Auto
        pictureLogged = true
        boost = false
        zoomed = false
        stereo = Stereo3d.OFF
        stereoApplied = null
        val _ = runCatching { stereoShaderFile?.delete() }
        stereoShaderFile = null
        aspect.stereoOff()
        aspect.scale(VideoScale.Fit)
        _tracks.value = emptyList()
        _state.value = PlaybackStatus()
        logPlayback()
        val h = handle
        resetNativeForReuse(
            object : MpvResetOps {
                override fun stopPlayback() {
                    onEdtSync { player.stopPlayback() }
                }
                override fun command(vararg args: String): Boolean = runCatching { h.command(*args) }.getOrDefault(false)
                override fun setString(name: String, value: String): Boolean = runCatching { h.setPropertyString(name, value) }.getOrDefault(false)
                override fun setDouble(name: String, value: Double): Boolean = runCatching { h.setPropertyDouble(name, value) }.getOrDefault(false)
                override fun setBoolean(name: String, value: Boolean): Boolean = runCatching { h.setPropertyBoolean(name, value) }.getOrDefault(false)
            },
        )
    }

    override fun close() {
        if (destroyed.get()) return
        val poolReturn = returnToPool
        if (poolReturn != null) {
            if (!inUse.compareAndSet(true, false)) return
            if (poolReturn.invoke(this)) return
        }
        destroy()
    }

    internal fun destroy() {
        if (!destroyed.compareAndSet(false, true)) return
        inUse.set(false)
        closed = true
        logPlayback()
        scope.cancel()
        val shader = stereoShaderFile
        stereoShaderFile = null
        // After the queue truly drained, off the UI thread: no native call runs on a closed player.
        mpvQueue.closeThen {
            val _ = runCatching { player.close() }
            val _ = runCatching { shader?.delete() }
            dropSubtitleCopies()
        }
    }

    @Synchronized
    private fun beginOpenGeneration(startAtMs: Long) {
        openGen++
        openStartAtMs = startAtMs
        cacheWaitSteppedUp = false
        MpvLogLines.app.reset()
    }

    @Synchronized
    private fun resetCachePauseWait(h: MPVHandle, local: Boolean) {
        cacheWaitSteppedUp = false
        val _ = runCatching { h.setPropertyDouble("cache-pause-wait", cachePauseWaitFor(local)) }
    }

    @Synchronized
    private fun stepUpCachePauseWait(h: MPVHandle, expectedGen: Long) {
        if (cacheWaitSteppedUp || !_state.value.opened || openGen != expectedGen) return
        cacheWaitSteppedUp = true
        val _ = runCatching { h.setPropertyDouble("cache-pause-wait", CACHE_PAUSE_WAIT_STEADY_SEC) }
    }

    private fun onEdt(block: () -> Unit) {
        if (closed) return
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater { if (!closed) block() }
    }

    /** Keeps the order with mpv calls already queued: the UI call is handed over after them. */
    private fun onEdtAfterQueue(block: () -> Unit) {
        if (closed) return
        if (!mpvQueue.postThenEdt({ if (!closed) block() })) onEdt(block)
    }

    private fun onEdtSync(block: () -> Unit) {
        if (closed) return
        if (SwingUtilities.isEventDispatchThread()) {
            block()
        } else {
            val _ = runCatching { SwingUtilities.invokeAndWait { if (!closed) block() } }
        }
    }

    internal interface MpvResetOps {
        fun stopPlayback()
        fun command(vararg args: String): Boolean
        fun setString(name: String, value: String): Boolean
        fun setDouble(name: String, value: Double): Boolean
        fun setBoolean(name: String, value: Boolean): Boolean
    }

    internal companion object {
        const val RENDER_INFO_DELAY_MS = 3000L
        const val SHADER_CACHE_DIR_NAME = "mpv-shaders"
        const val CACHE_SECS = 30
        const val DEMUXER_HYSTERESIS_SECS = 10
        const val CACHE_PAUSE_WAIT_LOCAL_SEC = 0.1
        const val CACHE_PAUSE_WAIT_INITIAL_SEC = 0.25
        const val CACHE_PAUSE_WAIT_STEADY_SEC = 1.0

        fun cachePauseWaitFor(local: Boolean): Double =
            if (local) CACHE_PAUSE_WAIT_LOCAL_SEC else CACHE_PAUSE_WAIT_INITIAL_SEC

        /**
         * Configures initial libmpv options for fast start, 30 s read-ahead with 10 s demuxer
         * hysteresis, persistent GPU shader caching inside TMPlayer's cache dir, direct rendering
         * (`vd-lavc-dr=yes`), and `idle=yes` (`keep-open=no`) so one warmed handle stays alive
         * across opens while still emitting `MPV_EVENT_END_FILE` at EOF.
         */
        fun configureInitialOptions(
            setOption: (String, String) -> Unit,
            hwdec: String,
            shaderCacheDir: java.io.File,
            demuxerMaxMib: Int = demuxerMaxMiB(),
        ) {
            val _ = runCatching { shaderCacheDir.mkdirs() }
            setOption("hwdec", hwdec)
            // A hardware decoder that keeps failing drops to software rather than leaving a frozen
            // picture. mpv's default count, 3 bad pictures in a row: "yes" gave up on the first, so
            // one damaged picture moved the rest of the video to software.
            setOption("hwdec-software-fallback", "3")
            // Only pictures marked as interlaced are touched.
            setOption("deinterlace", "auto")
            setOption("vd-lavc-dr", "yes")
            setOption("idle", "yes")
            setOption("keep-open", "no")
            setOption("audio-channels", "auto-safe")
            // Subtitles come with the file and are drawn by libass inside the frame.
            setOption("sub-auto", "no")
            setOption("sub-font-size", SubtitleStyle().size.mpvFontSize.toString())
            setOption("sub-border-size", "2.5")
            setOption("msg-level", "all=warn")
            // Thirty seconds of read-ahead with ten seconds of hysteresis so the demuxer does not
            // wake on every single video frame once full, plus a persistent GPU shader cache.
            setOption("cache", "yes")
            setOption("cache-secs", CACHE_SECS.toString())
            setOption("demuxer-readahead-secs", CACHE_SECS.toString())
            setOption("demuxer-hysteresis-secs", DEMUXER_HYSTERESIS_SECS.toString())
            setOption("demuxer-max-bytes", "${demuxerMaxMib}MiB")
            setOption("demuxer-max-back-bytes", "${BACK_CACHE_MIB}MiB")
            setOption("cache-pause-wait", CACHE_PAUSE_WAIT_INITIAL_SEC.toString())
            setOption("gpu-shader-cache", "yes")
            setOption("gpu-shader-cache-dir", shaderCacheDir.absolutePath)
        }

        /**
         * Stops active playback, clears the playlist, and resets per-file properties so a pooled
         * engine starts the next video with no leftover filters, loops, transforms or delays.
         */
        fun resetNativeForReuse(ops: MpvResetOps) {
            ops.stopPlayback()
            ops.command("playlist-clear")
            ops.command("af", "remove", LEVELLER_LABEL)
            ops.command("af", "remove", NIGHT_LABEL)
            ops.setString("af", "")
            ops.setString("glsl-shaders", "")
            ops.setString("vf", "")
            ops.setString("tone-mapping", PictureColour.mpvToneMapping(ToneMapChoice.Auto))
            ops.setString("video-rotate", "0")
            ops.setDouble("video-zoom", 0.0)
            ops.setDouble("video-pan-x", 0.0)
            ops.setDouble("video-pan-y", 0.0)
            ops.setDouble("panscan", 0.0)
            ops.setBoolean("keepaspect", true)
            ops.setString("video-aspect-override", "-1")
            ops.setString("sub-use-margins", "no")
            ops.setString("sub-ass-use-margins", "no")
            ops.setString("sub-ass-scale-with-window", "no")
            ops.setString("sub-ass-style-overrides", "")
            ops.setBoolean("sub-visibility", true)
            ops.setString("ab-loop-b", "no")
            ops.setString("ab-loop-a", "no")
            ops.setDouble("sub-delay", 0.0)
            ops.setDouble("audio-delay", 0.0)
            ops.setDouble("speed", 1.0)
            ops.setBoolean("mute", false)
            ops.setDouble("volume", 100.0)
            ops.setDouble("volume-max", 100.0)
            ops.setString("ad-lavc-ac3drc", "0")
            ops.setString("audio-swresample-o", DIALOGUE_DOWNMIX)
            ops.setString("audio-channels", "auto-safe")
            ops.setString("sid", "auto")
            ops.setString("aid", "auto")
            ops.setDouble("cache-pause-wait", CACHE_PAUSE_WAIT_INITIAL_SEC)
        }

        const val TAG = "MpvPlaybackEngine"

        /** How long, in steps, mpv's log is waited on for the codec behind a "nothing to play". */
        private const val LOG_WAITS = 10
        private const val LOG_WAIT_MS = 20L

        /** Enough for a transport stream's second sync byte, and no longer than this for it. */
        private const val HEAD_BYTES = 200
        private const val HEAD_WAIT_MS = 1_000L

        const val POLL_MS = 250L
        const val STALL_PING_MS = 100L
        const val TRACK_POLL_EVERY = 8

        /** [assMarginsTrack] before the tracks of a new file are settled. */
        const val ASS_UNSETTLED = Int.MIN_VALUE

        /** [assMarginsTrack] with no subtitle track chosen. */
        const val ASS_NO_TRACK = -1

        private const val MAX_PROBED_TRACKS = 64
        private const val MAX_PROBED_AUDIO = 16

        /** "yuv420p10le" is ten bits, "yuv420p" is eight (no digits). */
        private val BIT_DEPTH = Regex("p(\\d{2})(?:le|be)?$")

        /** p010 and p016, the hardware decoders' 10 and 16 bit layouts. */
        private val HW_DEPTH = Regex("^p0(\\d{2})$")
        const val SEEK_SETTLE_MS = 600L

        /** How often, how long, and after how long an idle mpv counts, for a keyframe seek. */
        const val KEYFRAME_SEEK_POLL_MS = 30L
        const val KEYFRAME_SEEK_FOLLOW_MS = 15_000L
        const val KEYFRAME_SEEK_START_MS = 120L

        /** What the demuxer keeps behind the position, for a jump back of a few seconds. */
        const val BACK_CACHE_MIB = 48

        /** How often the position reaches the state while playing: about four times a second. */
        const val POSITION_EVERY_MS = 250L

        /**
         * The demuxer's read ahead, by the machine's memory: 128 MiB under 8 GB, 256 MiB under
         * 16 GB, 512 MiB above, enough for the thirty seconds of a high rate remux. It is mpv's
         * own memory, outside the JVM's heap. The machine's memory is taken as four times the
         * heap the JVM may grow to, its default share of it with no -Xmx set (none is): the
         * runtime image leaves java.management out, which would say it directly.
         */
        fun demuxerMaxMiB(): Int {
            val gib = Runtime.getRuntime().maxMemory() * 4 / (1024L * 1024 * 1024)
            return when {
                gib >= 15 -> 512
                gib >= 7 -> 256
                else -> 128
            }
        }

        /** The subtitle box: black at 70 %, dark enough to read on snow, light enough to see through. */
        const val BOX_COLOR = "#B3000000"

        /** Volume boost's leveller, through libavfilter at FFmpeg's own settings, and its label. */
        const val LEVELLER = "lavfi=[dynaudnorm]"
        const val LEVELLER_LABEL = "@boost"

        /** The Android processor's Night mode figures: -15 dBFS, 6 to 1, 6 dB of make up. */
        const val NIGHT_COMPRESSOR = "lavfi=[acompressor=threshold=0.18:ratio=6:attack=5:release=250:makeup=2]"
        const val NIGHT_LABEL = "@night"

        /** A Dolby track's own range control at full. */
        const val NIGHT_AC3_DRC = "1"

        /**
         * The fold to stereo when Night mode is off: the centre, where a film keeps its dialogue,
         * at full rather than swresample's 3 dB down, the surrounds 3 dB down and the low effects
         * channel well down, as the phone's fold (AudioDownmix.dialogueCoefficients) has them.
         * Folded the textbook way the voices sank under the music and the effects.
         */
        const val DIALOGUE_DOWNMIX = "clev=1.0,slev=0.7071,lfe_mix_level=0.35"

        /** The centre 3 dB up, the surrounds 6 dB down and no low effects, when folding to stereo. */
        const val NIGHT_DOWNMIX = "clev=1.414,slev=0.5,lfe_mix_level=0"
    }
}

private fun MPVHandle.string(name: String): String? = runCatching { getPropertyString(name) }.getOrNull()?.takeIf { it.isNotEmpty() }
private fun MPVHandle.int(name: String): Int? = runCatching { getPropertyInt(name) }.getOrNull()
private fun MPVHandle.double(name: String): Double? = runCatching { getPropertyDouble(name) }.getOrNull()
private fun MPVHandle.bool(name: String): Boolean? = runCatching { getPropertyBoolean(name) }.getOrNull()

/** mpv's properties as [MpvFormats] reads them. */
private class MpvProps(private val h: MPVHandle) : MpvFormats.Props {
    override fun string(name: String) = h.string(name)
    override fun int(name: String) = h.int(name)
    override fun double(name: String) = h.double(name)
    override fun bool(name: String) = h.bool(name)
}
