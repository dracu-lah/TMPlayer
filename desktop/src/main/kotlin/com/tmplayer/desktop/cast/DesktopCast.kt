package com.tmplayer.desktop.cast

import com.tmplayer.desktop.player.AbLoop
import com.tmplayer.desktop.player.MediaTrack
import com.tmplayer.desktop.player.OpenPrefs
import com.tmplayer.desktop.player.PlaybackEngine
import com.tmplayer.desktop.player.PlaybackStatus
import com.tmplayer.desktop.player.TrackType
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.VideoScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.openani.mediamp.source.MediaData
import java.io.File

/**
 * The desktop's one cast session, shared by every player window it opens: which device, whether
 * the channel is up, and the finding of devices while the picker is open. A video opened while
 * a session is up goes to the TV from the start; the next episode follows it there.
 */
object DesktopCast {

    sealed interface State {
        data object Idle : State
        data class Connecting(val device: CastTarget) : State
        data class Connected(val device: CastTarget, val receiver: Receiver) : State

        /** The channel broke: the TV went off or left the network. Reconnect, or play here. */
        data class Lost(val device: CastTarget) : State

        data class Failed(val device: CastTarget, val message: String) : State
    }

    val discovery = CastFinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.tmplayer.platform.JobFailures.handler("DesktopCast"))
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private var watching: Job? = null

    init {
        // A switch, sign out or remove ends a cast (HX88): the video on the TV is the last profile's.
        com.tmplayer.data.Accounts.onSwitch { disconnectForSwitch() }
    }

    internal fun disconnectForSwitch() {
        watching?.cancel()
        val receiver = (_state.value as? State.Connected)?.receiver
        _state.value = State.Idle
        if (receiver != null) scope.launch { val _ = runCatching { receiver.stopReceiver() } }
    }

    fun connect(device: CastTarget) {
        (state.value as? State.Connected)?.let { if (it.device.id == device.id) return else it.receiver.stopReceiver() }
        watching?.cancel()
        _state.value = State.Connecting(device)
        scope.launch {
            val receiver = Receiver.of(device)
            try {
                receiver.connect()
            } catch (e: Exception) {
                Logger.w(TAG, "Could not connect to ${device.name}", e)
                val _ = runCatching { receiver.close() }
                if ((state.value as? State.Connecting)?.device == device) _state.value = State.Failed(device, L.castConnectFailed(device.name))
                return@launch
            }
            if ((state.value as? State.Connecting)?.device != device) {
                receiver.close()
                return@launch
            }
            _state.value = State.Connected(device, receiver)
            watching = scope.launch {
                receiver.lost.first { it }
                if ((state.value as? State.Connected)?.receiver === receiver) _state.value = State.Lost(device)
                val _ = runCatching { receiver.close() }
            }
        }
    }

    /** Ends the cast: the TV's player stops and the session closes. */
    fun disconnect() {
        watching?.cancel()
        (state.value as? State.Connected)?.receiver?.stopReceiver()
        _state.value = State.Idle
    }

    /** Forgets a lost or failed session without telling the TV anything. */
    fun forget() {
        watching?.cancel()
        _state.value = State.Idle
    }

    fun reconnect() {
        val device = when (val s = state.value) {
            is State.Lost -> s.device
            is State.Failed -> s.device
            else -> return
        }
        connect(discovery.find(device.id) ?: device)
    }

    private const val TAG = "DesktopCast"
}

/**
 * The engine the player screen holds: this computer's mpv, or the TV while a cast is on. Every
 * call goes to whichever is [active]. [state] and [tracks] are the active engine's own flows, so
 * a composable reading them through [activeFlow] follows a switch; code that collects for longer
 * uses [updates], which carries on across one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingEngine(local: PlaybackEngine) : PlaybackEngine {

    /** mpv on this computer; another one after a change of renderer ([replaceLocal]). */
    var local: PlaybackEngine = local
        private set

    /** The subtitle file last added to the open video, to add again on a new engine. */
    var addedSubtitle: String? = null
        private set

    private val _active = MutableStateFlow(local)
    val activeFlow: StateFlow<PlaybackEngine> = _active.asStateFlow()
    val active: PlaybackEngine get() = _active.value
    val cast: CastPlaybackEngine? get() = active as? CastPlaybackEngine

    override val state: StateFlow<PlaybackStatus> get() = active.state
    override val tracks: StateFlow<List<MediaTrack>> get() = active.tracks

    /** The active engine's status, switch after switch. */
    val updates: Flow<PlaybackStatus> = _active.flatMapLatest { it.state }

    /**
     * Hands playback to [engine]. Leaving this computer stops mpv, which lets go of its stream so
     * TDLib serves the TV alone; leaving the TV closes the cast engine and its server (telling the
     * receiver to stop only when [tellReceiver]). The caller opens the video again on the new
     * engine, at the place the old one reached.
     */
    fun switchTo(engine: PlaybackEngine, tellReceiver: Boolean = true) {
        val old = _active.value
        if (old === engine) return
        when {
            old === local -> { val _ = runCatching { local.stop() } }
            old is CastPlaybackEngine -> { val _ = runCatching { if (tellReceiver) old.close() else old.abandon() } }
        }
        _active.value = engine
    }

    /** Puts [next] in [local]'s place and closes the old one. A cast that is on stays on. */
    fun replaceLocal(next: PlaybackEngine) {
        val old = local
        local = next
        if (_active.value === old) _active.value = next
        val _ = runCatching { old.close() }
    }

    override fun probeFor(id: String) = active.probeFor(id)
    private var opening = false
    private var openPaused = false

    /** A video is on its way to [open]: what [heardAway] hears from here on is about it. */
    fun openStarted() {
        opening = true
        openPaused = false
    }

    /** The computer sleeps or its screen locks: a video still opening opens paused. */
    fun heardAway() {
        if (opening && cast == null) openPaused = true
    }

    override suspend fun open(data: MediaData, startAtMs: Long, prefs: OpenPrefs) {
        addedSubtitle = null
        val engine = active
        try {
            engine.open(data, startAtMs, if (openPaused) prefs.copy(paused = true) else prefs)
            // Heard while this open was under way, the prefs already handed over.
            if (openPaused) engine.pause()
        } finally {
            opening = false
            openPaused = false
        }
    }
    override fun play() = active.play()
    override suspend fun previewFrame(positionMs: Long, width: Int, height: Int) = active.previewFrame(positionMs, width, height)
    override fun pause() = active.pause()
    override fun stop() = active.stop()
    override fun togglePlay() = active.togglePlay()
    override fun seekTo(positionMs: Long) = active.seekTo(positionMs)
    override fun seekBy(deltaMs: Long) = active.seekBy(deltaMs)
    override fun seekToExact(positionMs: Long) = active.seekToExact(positionMs)
    override fun frameStep(forward: Boolean) = active.frameStep(forward)
    override fun setSpeed(speed: Float) = active.setSpeed(speed)
    override fun setVolume(percent: Int) = active.setVolume(percent)
    override fun setMuted(muted: Boolean) = active.setMuted(muted)
    override fun selectTrack(type: TrackType, id: Int?) = active.selectTrack(type, id)
    override fun setScale(scale: VideoScale) = active.setScale(scale)
    override fun setZoom(zoom: Double, panX: Double, panY: Double) = active.setZoom(zoom, panX, panY)
    override fun setPictureRotation(degrees: Int) = active.setPictureRotation(degrees)
    override fun setDownmix(stereo: Boolean) = active.setDownmix(stereo)
    override fun setSoftwareDecoding(on: Boolean) = active.setSoftwareDecoding(on)
    override fun stutterFacts(appVersion: String) = active.stutterFacts(appVersion)
    override fun setVolumeBoost(on: Boolean) = active.setVolumeBoost(on)
    override fun setNightMode(on: Boolean) = active.setNightMode(on)
    override fun setStereo3d(stereo: com.tmplayer.player.Stereo3d) = active.setStereo3d(stereo)
    override fun setSubtitleStyle(style: SubtitleStyle) = active.setSubtitleStyle(style)
    override fun setSubtitleDelay(ms: Long) = active.setSubtitleDelay(ms)
    override fun setAudioDelay(ms: Long) = active.setAudioDelay(ms)
    override fun addSubtitle(path: String): Boolean = active.addSubtitle(path).also { if (it) addedSubtitle = path }
    override fun replaceSubtitle(path: String): Boolean = active.replaceSubtitle(path).also { if (it) addedSubtitle = path }
    override suspend fun screenshot(file: File, withSubtitles: Boolean): Boolean = active.screenshot(file, withSubtitles)
    override fun setAbLoop(loop: AbLoop?) = active.setAbLoop(loop)
    override fun details(): List<Pair<String, String>> = active.details()

    override fun close() {
        (active as? CastPlaybackEngine)?.close()
        local.close()
    }
}

/** [PlaybackEngine.state] as a flow that follows a [SwitchingEngine] across a switch. */
fun PlaybackEngine.stateUpdates(): Flow<PlaybackStatus> = (this as? SwitchingEngine)?.updates ?: state
