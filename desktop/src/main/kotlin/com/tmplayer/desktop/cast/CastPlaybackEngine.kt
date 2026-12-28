package com.tmplayer.desktop.cast

import com.tmplayer.cast.CastFormats
import com.tmplayer.cast.CastPhase
import com.tmplayer.cast.CastPlan
import com.tmplayer.cast.CastRefusal
import com.tmplayer.cast.CastRoute
import com.tmplayer.cast.CastServer
import com.tmplayer.cast.CastSource
import com.tmplayer.cast.CastStateMapper
import com.tmplayer.cast.CastStreams
import com.tmplayer.cast.CastView
import com.tmplayer.cast.HlsRendition
import com.tmplayer.cast.HlsTrackMatch
import com.tmplayer.cast.LanAddress
import com.tmplayer.cast.MediaProbe
import com.tmplayer.cast.MkvHls
import com.tmplayer.cast.LinkEstimator
import com.tmplayer.cast.TranscodePlanner
import com.tmplayer.cast.TranscodeProgress
import com.tmplayer.cast.TranscodeSlot
import com.tmplayer.cast.TranscodeStop
import com.tmplayer.cast.dlna.dlnaServing
import com.tmplayer.data.runCatchingCancellable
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openani.mediamp.source.MediaData
import java.io.File
import java.io.IOException
import java.util.Locale

/** What the TV is told the video is called. */
data class CastTitle(val title: String, val subtitle: String = "")

/**
 * The player as the overlay sees it, with the picture on a TV: every [PlaybackEngine] call turned
 * into the Cast protocol, and the receiver's MEDIA_STATUS turned back into [PlaybackStatus], so the
 * keys, the timebar, the volume and the menus drive the TV with no change of their own.
 *
 * [open] reads what the video is ([MediaProbe]), plans how the receiver can play it
 * ([CastFormats.plan]), serves it from this computer ([CastServer], [CastStreams]) and loads it,
 * walking down the plan's routes when the receiver turns one away. Matroska goes as HLS where it
 * can, so the receiver seeks itself and switches soundtracks and subtitles by EDIT_TRACKS_INFO; a
 * rewrapped stream has no seeking of its own on the receiver, so a seek there is a new stream
 * from the cue before it. What the overlay shows follows the receiver ([CastStateMapper]).
 */
class CastPlaybackEngine(
    val receiver: Receiver,
    private val describe: () -> CastTitle,
) : PlaybackEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.tmplayer.platform.JobFailures.handler("CastPlaybackEngine"))
    private val _state = MutableStateFlow(PlaybackStatus())
    override val state: StateFlow<PlaybackStatus> = _state.asStateFlow()
    private val _tracks = MutableStateFlow<List<MediaTrack>>(emptyList())
    override val tracks: StateFlow<List<MediaTrack>> = _tracks.asStateFlow()

    private val _note = MutableStateFlow<String?>(null)

    /** A line for the casting panel: what was converted, what will not play, what cannot show. */
    val note: StateFlow<String?> = _note.asStateFlow()

    private val _phase = MutableStateFlow(CastPhase.Starting)

    /** What the TV is doing, for the casting panel. */
    val phase: StateFlow<CastPhase> = _phase.asStateFlow()

    private var server: CastServer? = null
    private var streams: CastStreams? = null
    private var data: MediaData? = null
    private var source: CastSource? = null
    private var name = "video"
    private var probe: MediaProbe? = null
    private var plan: CastPlan? = null
    private var routeIndex = 0
    private var route: CastRoute? = null
    private var published: CastStreams.Published? = null
    private var audio: Int? = null

    private class Sub(val id: Int, val label: String, val language: String?, val url: String)

    private val subs = ArrayList<Sub>()
    private var activeSub: Int? = null
    private var hlsAudio: HlsRendition? = null
    private var hlsText: HlsRendition? = null
    private var tracksSent = false
    private val mapper = CastStateMapper()
    private var wantPlaying = true
    private var speed = 1f
    private var loadedAt = 0L
    private var loading = false
    /** Restarts after this computer's source broke, and whether the TV was already idle last time. */
    private val resumes = com.tmplayer.cast.CastResumeTries(::nowMs)
    private var wasStopped = false
    /** Where the TV is, taken only from a playing, paused or buffering TV, so a reload or fallback keeps it. */
    private var place = com.tmplayer.cast.CastPlace()
    private val targetMs: Long get() = place.ms
    private var watcher: Job? = null

    /** The user's ffmpeg, for a video the receiver cannot play otherwise; null when there is none. */
    private var ffmpeg: DesktopFfmpeg? = null

    /** One transcode at a time; its progress drives the casting panel's card. */
    private val transcodes = TranscodeSlot(
        factory = { FfmpegTranscoder(ffmpeg ?: throw IOException(L.castTranscodeNeedsFfmpeg)) },
        health = DesktopDeviceHealth()::read,
    )

    /**
     * How fast the link to the receiver is, for a transcode's bitrate: the OS's word on the
     * interface the server is bound to until the server has timed the receiver taking a file's bytes.
     */
    private val link = LinkEstimator(DesktopLinkSpeed(local = { LanAddress.forReceiver(receiver.address) }))

    /** The running or last transcode, for the casting panel; null when the cast is not converted. */
    val transcode: StateFlow<TranscodeProgress?> = transcodes.progress

    private fun nowMs() = System.nanoTime() / 1_000_000

    override suspend fun open(data: MediaData, startAtMs: Long, prefs: OpenPrefs) {
        withContext(Dispatchers.IO) {
            closeData()
            this@CastPlaybackEngine.data = data
            _state.value = PlaybackStatus(buffering = true, volume = volumePercent())
            _phase.value = CastPhase.Starting
            subs.clear()
            activeSub = null
            hlsText = null
            place = com.tmplayer.cast.CastPlace(startAtMs)
            try {
                val src = StreamBytesCastSource.of(data) ?: throw IOException(L.castCannotCastContainer)
                source = src
                name = StreamBytesCastSource.nameOf(data)
                val p = MediaProbe.of(src, name)
                probe = p
                val preferred = prefs.audioLanguage?.let { lang -> p.audio.firstOrNull { sameLanguage(it.language, lang) }?.number }
                ffmpeg = DesktopFfmpeg.detect()
                val pl = receiver.adapt(CastFormats.plan(p, receiver.caps, preferred, canConvertAudio = false, transcoder = ffmpeg?.ability, linkKbps = link.estimate().kbps, receiverContainers = receiver.containers))
                plan = pl
                Logger.i(TAG, "Plan for $name on ${receiver.model} (${receiver.kind}): $pl ($p)")
                if (!pl.castable) {
                    throw IOException(
                        when {
                            // ffmpeg on this computer would have converted it: say so.
                            ffmpeg?.ability == null && pl.refusal != CastRefusal.Pictures -> L.castTranscodeNeedsFfmpeg
                            pl.refusal == CastRefusal.VideoCodec -> L.castCannotCastPicture
                            pl.refusal == CastRefusal.Resolution -> L.castPictureTooLarge
                            else -> L.castCannotCastContainer
                        },
                    )
                }
                audio = pl.audioTrack
                speed = prefs.speed
                ensureServer()
                routeIndex = 0
                watch()
                startRoute(startAtMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(TAG, "Cast open failed", e)
                _state.value = PlaybackStatus(error = e.message ?: failureText())
                _phase.value = CastPhase.Failed
            }
        }
    }

    /** The TV turned the video down: 4K where it may only play 1080p, or the plain failure. */
    private fun failureText(): String =
        if (CastFormats.mayBeTooLarge(probe?.video, receiver.caps)) L.castLoadFailedLarge else receiver.lastError ?: L.castLoadFailed

    private fun ensureServer() {
        if (server?.running == true) return
        val bind = LanAddress.forReceiver(receiver.address) ?: throw IOException(L.castConnectFailed(receiver.name))
        val hear = receiver.onClientRequest?.let { f -> { from: java.net.InetAddress, _: String -> f(from) } }
        val s = receiver.allowedClient?.let { CastServer(bind, allowed = it, meter = link.meter, onRequest = hear) } ?: CastServer(bind, meter = link.meter)
        s.start()
        server = s
        streams = if (receiver.kind == ReceiverKind.Dlna) CastStreams(s, serving = ::dlnaServing, transcodes = transcodes) else CastStreams(s, transcodes = transcodes)
    }

    /** Loads the plan's current route at [atMs], moving down the plan while the receiver refuses. */
    private suspend fun startRoute(atMs: Long) {
        val pl = plan ?: return
        while (routeIndex < pl.routes.size) {
            val r = pl.routes[routeIndex]
            if (load(r, atMs)) return
            routeIndex++
        }
        throw IOException(failureText())
    }

    /** One LOAD; true when the receiver took it. */
    private suspend fun load(r: CastRoute, atMs: Long): Boolean {
        val st = streams ?: return false
        val src = source ?: return false
        val p = probe ?: return false
        loading = true
        place.expect(atMs, nowMs())
        publishState()
        try {
            val chosen = when (r) {
                is CastRoute.Hls -> r.copy(audioTrack = audio?.takeIf { a -> r.audio.any { it.number == a } } ?: r.audioTrack)
                is CastRoute.Remux -> r.copy(audioTrack = audio?.takeIf { a -> p.audio.firstOrNull { it.number == a }?.codec in CastFormats.MP4_AUDIO })
                // Planned again with the link as it is now (it may have been measured since the cast began).
                is CastRoute.Transcode -> ffmpeg?.ability?.let { TranscodePlanner.retarget(r, p, receiver.caps, it, link.estimate().kbps, receiver.containers) } ?: r
                else -> r
            }
            val pub = st.publish(src, p, chosen, atMs, name)
            val title = describe()
            val duration = pub.durationMs.takeIf { it > 0 } ?: if (p.durationMs > 0) (p.durationMs - pub.offsetMs).coerceAtLeast(0) else 0
            val answer = receiver.load(
                ReceiverLoad(
                    url = pub.url,
                    mime = pub.mime,
                    title = title.title,
                    subtitle = title.subtitle,
                    durationMs = duration,
                    startMs = if (pub.seekable) atMs else 0L,
                    autoplay = wantPlaying,
                    hls = pub.hls,
                    seekable = pub.seekable,
                    sizeBytes = if (pub.seekable && !pub.hls) src.length else 0,
                    sideTracks = if (pub.hls) emptyList() else subs.map { SideTrack(it.id, it.label, it.language, it.url) },
                    activeTrackIds = if (pub.hls) emptyList() else listOfNotNull(activeSub),
                ),
            )
            if (answer !is ReceiverAnswer.Loaded) {
                Logger.w(TAG, "Receiver refused ${chosen::class.simpleName}")
                return false
            }
            published = pub
            route = chosen
            loadedAt = System.nanoTime()
            if (chosen !is CastRoute.Transcode) transcodes.clear()
            mapper.loaded(nowMs(), wantPlaying)
            if (pub.hls) {
                hlsAudio = pub.renditions.firstOrNull { it.kind == HlsRendition.Kind.Audio && it.trackNumber == audio }
                    ?: pub.renditions.firstOrNull { it.kind == HlsRendition.Kind.Audio && it.isDefault }
                hlsText = pub.renditions.firstOrNull { it.fileId != null && it.fileId == activeSub?.toLong() }
                    ?: hlsText?.let { prev -> pub.renditions.firstOrNull { it.uri == prev.uri } }
                tracksSent = false
            }
            if (speed != 1f) receiver.setRate(speed.toDouble())
            _note.value = noteFor(chosen)
            _state.value = _state.value.copy(opened = true, error = null, durationMs = p.durationMs.takeIf { it > 0 } ?: duration)
            publishTracks()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "Load failed", e)
            return false
        } finally {
            loading = false
            publishState()
        }
    }

    private fun noteFor(r: CastRoute): String? {
        val p = probe ?: return null
        val audioCodec = p.audio.firstOrNull { it.number == audio }?.codec
        return when {
            r is CastRoute.Transcode -> L.castConvertingComputer
            r is CastRoute.ConvertAudio -> L.castSoundConvertedComputer
            r is CastRoute.Hls -> if (r.audio.isEmpty() && p.audio.isNotEmpty()) L.castSilent else null
            audioCodec != null && CastFormats.audioSupport(audioCodec, receiver.caps) == com.tmplayer.cast.Support.No -> L.castSilent
            r is CastRoute.Remux && r.audioTrack == null && p.audio.isNotEmpty() -> L.castSilent
            com.tmplayer.cast.CAST_SUBTITLES && p.text.any { it.isText } && subs.isEmpty() -> L.castSubtitlesInside
            else -> null
        }
    }

    /** Keeps [state] in step with the receiver, and moves to the next route if the receiver fails early. */
    private fun watch() {
        watcher?.cancel()
        watcher = scope.launch {
            launch { receiver.volume.collect { publishState() } }
            launch { receiver.media.collect { m -> onMedia(m) } }
            launch { transcodes.progress.collect { t -> onTranscode(t) } }
            while (true) {
                delay(TICK_MS)
                publishState()
                closeIfIdle()
            }
        }
    }

    /**
     * A transcode stopped by itself (too hot, a failure): the TV's player is stopped before it
     * plays the cut stream to its end, and the panel says why with Try again and Play here.
     */
    private fun onTranscode(t: TranscodeProgress?) {
        val stop = t?.stop ?: return
        if (route !is CastRoute.Transcode) return
        val text = transcodeStopText(stop, t.message) ?: return
        Logger.w(TAG, "Transcode stopped: $stop (${t.message})")
        val _ = runCatching { receiver.stopMedia() }
        _state.value = _state.value.copy(error = text)
        _phase.value = CastPhase.Failed
    }

    /** What the panel says for a transcode that stopped; null for one that needs no word (replaced, or the TV hung up). */
    private fun transcodeStopText(stop: TranscodeStop, message: String?): String? = when (stop) {
        TranscodeStop.Cancelled -> L.castTranscodeCancelled
        TranscodeStop.TooHot -> L.castTranscodeTooHotComputer
        TranscodeStop.BatteryLow -> L.castTranscodeBatteryLow
        TranscodeStop.NoEncoder -> L.castTranscodeNeedsFfmpeg
        TranscodeStop.Failed -> L.castTranscodeFailed
        TranscodeStop.ReceiverGone -> null
    }

    /** The panel's Stop converting: the TV's player stops and the transcode with it. */
    fun cancelTranscode() {
        if (!transcodes.running) return
        val _ = runCatching { receiver.stopMedia() }
        transcodes.cancel()
    }

    /** A DLNA cast paused with no request from the TV for its limit closes the port; Play starts it again at the place. */
    private fun closeIfIdle() {
        val limit = receiver.idleLimitMs ?: return
        val s = server?.takeIf { it.running } ?: return
        if (_phase.value != CastPhase.Paused || s.idleMs() < limit) return
        Logger.i(TAG, "Paused and untouched for ${s.idleMs() / 1000} s, closing the server")
        val _ = runCatching { receiver.stopMedia() }
        val _ = runCatching { s.stop() }
        wantPlaying = false
        _note.value = L.castIdleClosed
    }

    private suspend fun onMedia(m: RemoteMediaStatus) {
        val pub = published ?: return
        if (m.contentId != null && m.contentId != pub.url) return
        publishState()
        // Judged once, as the TV goes idle: a source that gives up later is not why it stopped.
        val stopped = _phase.value == CastPhase.Stopped || _phase.value == CastPhase.Failed
        val justStopped = stopped && !wasStopped
        wasStopped = stopped
        if (_phase.value == CastPhase.Failed && !loading) {
            val sinceLoad = (System.nanoTime() - loadedAt) / 1_000_000
            val pl = plan
            if (pl != null && sinceLoad < EARLY_FAILURE_MS && routeIndex + 1 < pl.routes.size) {
                Logger.i(TAG, "Receiver failed on ${route?.let { it::class.simpleName }}, trying the next way")
                routeIndex++
                published = null
                runCatchingCancellable { startRoute(targetMs) }.onFailure { _state.value = _state.value.copy(error = failureText()) }
                return
            }
            if (justStopped) resumeAfterBreak(m.toReceiverMedia().idleReason)
            return
        }
        if (justStopped && !loading) resumeAfterBreak(m.toReceiverMedia().idleReason)
        if (pub.hls && !tracksSent && m.tracks.isNotEmpty()) {
            tracksSent = true
            // A soundtrack the TV left out of its list: what it has on instead, so the menu shows that.
            hlsAudio = HlsTrackMatch.settle(hlsAudio, pub.renditions, m.tracks, m.activeTrackIds.map { it.toLong() })
            hlsAudio?.trackNumber?.let { audio = it }
            sendTracks(force = false)
        }
        if (pub.hls) publishTracks()
    }

    /**
     * The TV stopped because this computer's own source broke under it: the video is loaded again
     * at its place, a few times at most, then the panel says so and Try again is the viewer's.
     */
    private suspend fun resumeAfterBreak(reason: com.tmplayer.cast.IdleReason?) {
        val r = route ?: return
        val ago = server?.sourceBrokeAgoMs()?.takeIf { it <= (System.nanoTime() - loadedAt) / 1_000_000 }
        val at = targetMs
        // A transcode that was stopped here has already said why.
        val stoppedHere = !wantPlaying || (r is CastRoute.Transcode && transcodes.progress.value?.stop.let { it != null && it != TranscodeStop.Failed && it != TranscodeStop.ReceiverGone })
        fun again(tries: Int) = com.tmplayer.cast.CastResume.reload(reason, stoppedHere, at, _state.value.durationMs, ago, tries)
        if (!again(0)) return
        if (again(resumes.count)) {
            resumes.used()
            Logger.i(TAG, "The source broke and the TV stopped; loading again at ${at / 1000} s")
            _state.value = _state.value.copy(error = null)
            if (!load(r, at)) _state.value = _state.value.copy(error = failureText())
        } else {
            Logger.w(TAG, "The source broke again after ${resumes.count} restarts; not loading again")
            _state.value = _state.value.copy(error = L.castFailedStoppedError)
        }
    }

    private fun sendTracks(force: Boolean) {
        val pub = published ?: return
        val m = receiver.media.value
        val map = HlsTrackMatch.match(pub.renditions, m.tracks)
        val active = m.activeTrackIds.map { it.toLong() }
        val ids = HlsTrackMatch.activeIds(map, m.tracks, active, hlsAudio, hlsText)
        Logger.i(TAG, "Tracks ${m.tracks} matched $map; active $active -> $ids")
        if (force || ids.toSet() != active.toSet()) receiver.setActiveTracks(ids)
    }

    private fun publishState() {
        val pub = published
        val m = receiver.media.value
        val mine = pub != null && (m.contentId == null || m.contentId == pub.url)
        val v = receiver.volume.value
        val p = probe
        val duration = p?.durationMs?.takeIf { it > 0 } ?: pub?.durationMs ?: 0L
        val media = if (mine) m.toReceiverMedia().let { it.copy(positionMs = it.positionMs + pub.offsetMs) } else null
        val view = if (pub == null && !loading) {
            CastView(CastPhase.Starting, targetMs, wantPlaying)
        } else {
            mapper.map(media, loading, nowMs(), targetMs, duration)
        }
        // A failed or reloading receiver says 0, which must not become the place ([CastPlace]).
        if (!loading && mine) place.heard(view, nowMs())
        _phase.value = view.phase
        val error = when (view.phase) {
            CastPhase.Failed -> _state.value.error ?: failureText()
            // The TV playing again clears an old complaint.
            CastPhase.Playing, CastPhase.Paused, CastPhase.Buffering -> null
            else -> _state.value.error
        }
        _state.value = _state.value.copy(
            opened = pub != null,
            positionMs = place.ms,
            durationMs = duration,
            bufferedMs = place.ms,
            playing = view.showsPause,
            buffering = view.busy,
            seekPending = loading,
            // A transcode cut short ends the TV's stream early: that is not the end of the video.
            ended = view.phase == CastPhase.Ended && (route !is CastRoute.Transcode || transcodes.progress.value?.stop == null),
            error = error,
            volume = (v.level * 100).toInt(),
            muted = v.muted,
            speed = speed,
        )
    }

    private fun publishTracks() {
        val p = probe ?: return
        val pub = published
        if (pub?.hls == true) {
            // Only the soundtracks the TV kept, the one it has on marked.
            val m = receiver.media.value
            val audioTracks = HlsTrackMatch.audioOffers(pub.renditions, m.tracks, m.activeTrackIds.map { it.toLong() }, hlsAudio).mapNotNull { o ->
                val a = p.audio.firstOrNull { it.number == o.rendition.trackNumber } ?: return@mapNotNull null
                MediaTrack(a.number, TrackType.Audio, a.name, a.language, a.codec, a.channels.takeIf { it > 0 }, o.selected, a.isDefault, false)
            }
            val texts = pub.renditions.filter { it.kind == HlsRendition.Kind.Text }.mapIndexed { i, r ->
                MediaTrack(TEXT_BASE + i, TrackType.Subtitle, r.name, r.language, "webvtt", null, r.uri == hlsText?.uri, false, r.fileId != null)
            }
            _tracks.value = audioTracks + texts
            return
        }
        val audioTracks = p.audio.map { a ->
            MediaTrack(a.number, TrackType.Audio, a.name, a.language, a.codec, a.channels.takeIf { it > 0 }, a.number == audio, a.isDefault, false)
        }
        val subTracks = subs.map { s -> MediaTrack(s.id, TrackType.Subtitle, s.label, s.language, "webvtt", null, s.id == activeSub, false, true) }
        _tracks.value = audioTracks + subTracks
    }

    private fun volumePercent(): Int = (receiver.volume.value.level * 100).toInt()

    // ---- the controls ------------------------------------------------------------------------

    override fun play() {
        wantPlaying = true
        when (_phase.value) {
            CastPhase.Ended -> {
                seekTo(0)
                receiver.play()
            }
            CastPhase.Stopped, CastPhase.Failed -> retry()
            else -> {
                mapper.requested(true, nowMs())
                receiver.play()
            }
        }
        publishState()
    }

    override fun pause() {
        wantPlaying = false
        mapper.requested(false, nowMs())
        receiver.pause()
        publishState()
    }

    override fun stop() {
        wantPlaying = false
        receiver.stopMedia()
        _state.value = _state.value.copy(playing = false)
    }

    override fun togglePlay() = if (_state.value.playing && !_state.value.ended) pause() else play()

    /** After the TV refused or was stopped: the same way again from where it was, or the plan from the top. */
    fun retry() {
        _state.value = _state.value.copy(error = null)
        val at = targetMs
        scope.launch {
            val r = route
            val ok = if (r != null && published != null) {
                // The server may have been closed while it sat paused.
                runCatching { ensureServer() }.isSuccess && load(r, at)
            } else runCatchingCancellable { ensureServer(); routeIndex = 0; startRoute(at) }.isSuccess
            if (!ok) _state.value = _state.value.copy(error = failureText())
        }
    }

    override fun seekTo(positionMs: Long) {
        val pub = published ?: return
        if (pub.seekable && !receiver.canSeek) {
            // Said, not pretended: the TV's own list of what it allows leaves Seek out.
            _note.value = L.castCannotSeek
            return
        }
        val target = positionMs.coerceAtLeast(0).let { t -> _state.value.durationMs.takeIf { it > 0 }?.let { t.coerceAtMost(it - 500) } ?: t }
        place.expect(target, nowMs())
        _state.value = _state.value.copy(positionMs = target, seekPending = true)
        if (pub.seekable) {
            receiver.seek(target)
        } else {
            // A rewrap starts again from the cue before the target.
            val r = route ?: return
            scope.launch { if (!load(r, target)) _state.value = _state.value.copy(error = failureText()) }
        }
    }

    override fun seekBy(deltaMs: Long) = seekTo(_state.value.positionMs + deltaMs)

    override fun frameStep(forward: Boolean) = Unit

    override fun setSpeed(speed: Float) {
        this.speed = speed
        receiver.setRate(speed.toDouble())
        publishState()
    }

    override fun setVolume(percent: Int) {
        if (receiver.volume.value.fixed) return
        receiver.setVolume(percent.coerceIn(0, 100) / 100.0)
    }

    override fun setMuted(muted: Boolean) = receiver.setMuted(muted)

    override fun selectTrack(type: TrackType, id: Int?) {
        val pub = published
        when (type) {
            TrackType.Audio -> {
                if (id == null) return
                if (pub?.hls == true) {
                    val m = receiver.media.value
                    val r = HlsTrackMatch.renditionFor(id, pub.renditions, m.tracks) ?: return
                    if (r == HlsTrackMatch.playing(pub.renditions, m.tracks, m.activeTrackIds.map { it.toLong() })) return
                    audio = id
                    hlsAudio = r
                    publishTracks()
                    if (HlsTrackMatch.match(pub.renditions, receiver.media.value.tracks)[r] != null) {
                        sendTracks(force = true)
                    } else {
                        // No match in the receiver's list: the playlist again, starting on that soundtrack.
                        val at = targetMs
                        route?.let { rt -> scope.launch { load(rt, at) } }
                    }
                    return
                }
                if (id == audio) return
                val r = route
                if (r is CastRoute.Direct) {
                    // The receiver plays the file's own soundtrack; no other is reachable.
                    _note.value = L.castAudioCannotSwitch
                    return
                }
                audio = id
                publishTracks()
                val at = _state.value.positionMs
                val p = probe
                val next = if (r is CastRoute.Transcode && p != null) {
                    val ability = ffmpeg?.ability
                    if (ability == null) r else TranscodePlanner.retarget(r.copy(audioTrack = id), p, receiver.caps, ability, link.estimate().kbps, receiver.containers)
                } else CastRoute.Remux(id)
                scope.launch { load(next, at) }
            }
            TrackType.Subtitle -> {
                if (pub?.hls == true) {
                    val texts = pub.renditions.filter { it.kind == HlsRendition.Kind.Text }
                    hlsText = id?.let { texts.getOrNull(it - TEXT_BASE) }
                    activeSub = hlsText?.fileId?.toInt()
                    publishTracks()
                    sendTracks(force = true)
                    return
                }
                activeSub = id
                receiver.setActiveTracks(listOfNotNull(id?.toLong()))
                publishTracks()
            }
            TrackType.Video -> Unit
        }
    }

    override fun addSubtitle(path: String): Boolean {
        // Casting goes without subtitles for now (CAST_SUBTITLES): the TV's stream is left alone.
        if (!com.tmplayer.cast.CAST_SUBTITLES) return false
        val st = streams ?: return false
        val file = File(path)
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        val id = SUB_BASE + subs.size
        val url = runCatching { st.subtitle(id, bytes, file.extension.ifBlank { "srt" }, file.nameWithoutExtension) }.getOrNull() ?: return false
        subs += Sub(id, file.nameWithoutExtension, null, url)
        activeSub = id
        publishTracks()
        // Side tracks are declared in the LOAD, and HLS renditions in the playlist, so the video
        // is loaded again where it is.
        val r = route ?: return true
        val at = _state.value.positionMs
        scope.launch { load(r, at) }
        return true
    }

    override fun setScale(scale: VideoScale) = Unit
    override fun setDownmix(stereo: Boolean) = Unit
    override fun setVolumeBoost(on: Boolean) = Unit
    override fun setSubtitleStyle(style: SubtitleStyle) = Unit
    override fun setSubtitleDelay(ms: Long) = Unit
    override fun setAudioDelay(ms: Long) = Unit
    override suspend fun screenshot(file: File, withSubtitles: Boolean): Boolean = false
    override fun setAbLoop(loop: AbLoop?) = Unit

    override fun details(): List<Pair<String, String>> {
        val p = probe
        val out = ArrayList<Pair<String, String>>()
        out += L.castCastingTo(receiver.name) to receiver.model
        p?.video?.let { out += "Video" to "${it.codec} ${it.width}x${it.height}" }
        p?.audio?.firstOrNull { it.number == audio }?.let { out += "Audio" to "${it.codec} ${it.channels}ch" }
        route?.let { out += "Route" to (if (it is CastRoute.Hls) "HLS (${MkvHls.CONTENT_TYPE})" else it.toString()) }
        return out
    }

    /** Where the video is, for the switch back to this computer. */
    val positionMs: Long get() = _state.value.positionMs

    override fun close() {
        transcodes.clear()
        watcher?.cancel()
        val _ = runCatching { receiver.stopMedia() }
        scope.cancel()
        val _ = runCatching { server?.stop() }
        server = null
        closeData()
    }

    /** Lets go of the stream and the server without telling the receiver anything (it is gone). */
    fun abandon() {
        transcodes.clear()
        watcher?.cancel()
        scope.cancel()
        val _ = runCatching { server?.stop() }
        server = null
        closeData()
    }

    private fun closeData() {
        val _ = runCatching { data?.close() }
        data = null
        source = null
        published = null
    }

    private fun sameLanguage(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        if (a.equals(b, ignoreCase = true)) return true
        return runCatching { Locale.forLanguageTag(a).isO3Language == Locale.forLanguageTag(b).isO3Language }.getOrDefault(false)
    }

    private companion object {
        const val TAG = "CastEngine"
        const val TICK_MS = 250L
        const val EARLY_FAILURE_MS = 20_000L
        const val SUB_BASE = 1000
        const val TEXT_BASE = 2000
    }
}
