package com.tmplayer.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import com.tmplayer.data.guardedLifecycleScope as lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.tmplayer.cast.AndroidAudioConverter
import com.tmplayer.cast.AndroidDeviceHealth
import com.tmplayer.cast.AndroidLinkSpeed
import com.tmplayer.cast.LinkEstimator
import com.tmplayer.cast.AndroidTranscodeAbility
import com.tmplayer.cast.EngineTranscoder
import com.tmplayer.cast.TranscodeAbility
import com.tmplayer.cast.TranscodePlanner
import com.tmplayer.cast.TranscodeProgress
import com.tmplayer.cast.TranscodeSlot
import com.tmplayer.cast.TranscodeStop
import com.tmplayer.cast.TransformerEngine
import com.tmplayer.cast.CastFormats
import com.tmplayer.cast.CastLoadRequest
import com.tmplayer.cast.CastPhase
import com.tmplayer.cast.CastPlan
import com.tmplayer.cast.CastReader
import com.tmplayer.cast.CastRecovery
import com.tmplayer.cast.CastRefusal
import com.tmplayer.cast.CastRoute
import com.tmplayer.cast.CastServer
import com.tmplayer.cast.CastSessionState
import com.tmplayer.cast.CastSource
import com.tmplayer.cast.CAST_SUBTITLES
import com.tmplayer.cast.CastPlace
import com.tmplayer.cast.CastStateMapper
import com.tmplayer.cast.CastStreams
import com.tmplayer.cast.CastSubtitle
import com.tmplayer.cast.CastSupport
import com.tmplayer.cast.CastView
import com.tmplayer.cast.HlsRendition
import com.tmplayer.cast.HlsTrackMatch
import com.tmplayer.cast.LanAddress
import com.tmplayer.cast.MediaProbe
import com.tmplayer.cast.ReceiverCaps
import com.tmplayer.cast.RemoteStatus
import com.tmplayer.cast.Support
import com.tmplayer.data.EpisodeSteps
import com.tmplayer.data.MediaItem
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.ui.player.CastRemoteState
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * A video file's bytes for the cast server, read through the player's own Media3 data sources
 * (TdDataSource for a Telegram file, JoinedDataSource for split pieces, the disk for a download),
 * so a cast keeps to Low storage mode's and "Save mobile data"'s bounds as the phone's playback does.
 *
 * A stalled read needs no [CastSource.askAgain] here: the cast server's retry
 * ([com.tmplayer.cast.RecoveringCastSource]) opens a fresh data source at the byte it stopped at,
 * and TdDataSource's open asks TDLib for the download from there.
 */
@UnstableApi
class DataSourceCastSource(
    private val factory: DataSource.Factory,
    private val uri: Uri,
    override val length: Long,
    private val readTimeoutMs: Long = CastRecovery.ATTEMPT_TIMEOUT_MS,
) : CastSource {

    override fun open(position: Long): CastReader {
        val source = factory.createDataSource()
        try {
            timed { source.open(DataSpec.Builder().setUri(uri).setPosition(position).build()) }
        } catch (e: Throwable) {
            val _ = runCatching { source.close() }
            throw e
        }
        return object : CastReader {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val n = timed { source.read(buffer, offset, length) }
                return if (n == C.RESULT_END_OF_INPUT) -1 else n
            }

            override fun close() = source.close()
        }
    }

    private fun <T> timed(block: () -> T): T {
        if (readTimeoutMs <= 0L) return block()
        val caller = Thread.currentThread()
        val guard = Any()
        var done = false
        var timedOut = false
        val timer = watchdog.schedule({
            synchronized(guard) {
                if (!done) {
                    timedOut = true
                    caller.interrupt()
                }
            }
        }, readTimeoutMs, TimeUnit.MILLISECONDS)
        try {
            return block()
        } catch (e: InterruptedIOException) {
            val byTimeout = synchronized(guard) {
                done = true
                timedOut
            }
            if (byTimeout) {
                Thread.interrupted()
                throw IOException("Cast read timed out after ${readTimeoutMs}ms", e)
            }
            throw e
        } finally {
            timer.cancel(false)
            val clearInterrupt = synchronized(guard) {
                done = true
                timedOut
            }
            if (clearInterrupt) Thread.interrupted()
        }
    }

    private companion object {
        val watchdog: ScheduledExecutorService = ScheduledThreadPoolExecutor(1) { r ->
            Thread(r, "cast-read-timeout").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }
}

/** One audio, subtitle or speed choice as the cast screen's pickers list it. */
data class CastChoice(val id: Long, val label: String, val selected: Boolean)

/**
 * The phone's player while the video is on a TV (CP73): the Cast button's picker, the hand over
 * from the phone's own player at its position and back again, the cast server and the plan
 * ([CastFormats]), the LOAD and its fallbacks, and the remote that stands in for the picture
 * ([CastRemoteScreen]). The Cast framework draws the notification and the lock screen controls
 * from the same session.
 *
 * A Matroska file goes as HLS where it can ([CastRoute.Hls]): the receiver then knows the whole
 * length, seeks itself, and switches soundtracks and subtitles by its own track ids, which the
 * pickers find with [HlsTrackMatch]. What the screen says follows the receiver's own status
 * ([CastStateMapper]): a TV that pauses or stalls stops the phone's clock with it.
 *
 * The activity keeps its ExoPlayer: stopped while casting, so its stream lets go and TDLib serves
 * the TV alone, and prepared again at the TV's position when the cast ends or the viewer asks to
 * play here.
 */
@UnstableApi
class PlayerCast(
    private val activity: ComponentActivity,
    root: ViewGroup,
    val support: CastSupport,
    private val hooks: Hooks,
) {
    interface Hooks {
        /** Stops the phone's playback for the cast; where it was, or null before anything played. */
        fun handOff(): Long?

        /** Plays here again from [positionMs]. */
        fun takeBack(positionMs: Long)

        /** The video's bytes and file name, or null before they are known. */
        suspend fun source(): Pair<CastSource, String>?

        fun title(): String
        fun subtitleLine(): String
        fun audioLanguage(): String?

        /** The subtitle files loaded over this video: file, MIME type, label. */
        fun subtitleFiles(): List<Triple<File, String, String>>

        val episodes: StateFlow<EpisodeSteps>
        fun playEpisode(item: MediaItem)

        /** The TV reached the end: the phone's end of video logic (next episode, Finished). */
        fun onEnded()

        /** The cast screen went up or came down. */
        fun onCasting(casting: Boolean)

        fun close()
    }

    /** What the remote draws. */
    val screen = mutableStateOf(CastRemoteState(title = "", device = ""))
    val pickerOpen = mutableStateOf(false)
    val audioPickerOpen = mutableStateOf(false)
    val subtitlePickerOpen = mutableStateOf(false)
    val speedPickerOpen = mutableStateOf(false)
    val audioChoices = mutableStateOf(emptyList<CastChoice>())
    val subtitleChoices = mutableStateOf(emptyList<CastChoice>())

    /** Set once the activity has its player and its stream: a session up before then waits for it. */
    var ready = false

    /** True while the cast screen stands in for the picture. */
    var casting = false
        private set

    private var server: CastServer? = null

    /** What the running server was made for, to make it again when the TV's network or kind changes. */
    private var serverBind: java.net.InetAddress? = null
    private var serverDlna = false
    private var streams: CastStreams? = null
    private var source: CastSource? = null
    private var name = "video"
    private var probe: MediaProbe? = null
    private var plan: CastPlan? = null
    private var routeIndex = 0
    private var route: CastRoute? = null
    private var published: CastStreams.Published? = null
    private var audio: Int? = null

    /** Side tracks, for a file played as it is or the one rewrapped stream. */
    private val subs = ArrayList<CastSubtitle>()
    private var activeSub: Long? = null

    /** HLS: the soundtrack and subtitles chosen, and whether the receiver has been told. */
    private var hlsAudio: HlsRendition? = null
    private var hlsText: HlsRendition? = null
    private var tracksSent = false

    /** This phone turns sound into AAC (NextLib's FFmpeg decoders are there). */
    private var canConvert = false

    /** What this phone transcodes with; null on a TV (never casts) or without an H.264 encoder. */
    private var transcodeAbility: TranscodeAbility? = null

    /**
     * One transcode at a time, for a video the TV cannot play otherwise: Transformer on the
     * phone's decoders and hardware encoders, stopped past the battery and heat limits.
     */
    private val transcodes = TranscodeSlot(
        factory = { EngineTranscoder({ TransformerEngine(activity) }) },
        health = AndroidDeviceHealth(activity)::read,
    )

    /**
     * How fast the link to the TV is, for a transcode's bitrate: this phone's Wi-Fi rate until the
     * cast server has timed the TV taking a file's bytes. Held steady between askings.
     */
    private val link = LinkEstimator(AndroidLinkSpeed(activity))

    /**
     * Codecs this TV was seen to turn away: an HLS soundtrack sent as it is that the receiver left
     * out of its track list (E-AC-3 on the Mi TV Stick). A fallback to the rewrap converts them.
     */
    private val refusedCodecs = HashSet<String>()

    private val mapper = CastStateMapper()
    private var view = CastView(CastPhase.Starting, 0, true)
    private var device = ""
    private var lost = false
    private var error: String? = null
    private var note: String? = null
    private var rate = 1f
    private var wantPlaying = true
    private var loading = false
    private var loadedAt = 0L
    /** Restarts after this phone's source broke, and whether the TV was already idle last time. */
    private val resumes = com.tmplayer.cast.CastResumeTries(SystemClock::elapsedRealtime)
    private var wasStopped = false
    private var endedReported = false
    /** Where the TV is in the video, taken only from a playing, paused or buffering TV ([CastPlace]). */
    private var place = CastPlace()
    private val lastKnownMs: Long get() = place.ms
    private var seekTarget: Long? = null
    private var seekAt = 0L
    private var starting: Job? = null
    private var ticker: Job? = null

    private val composeView = ComposeView(activity).apply {
        visibility = View.GONE
        // Not named Content: inside apply that resolves to ComposeView.Content (see PlayerMorePanel).
        setContent { TMPlayerTheme { CastRemoteScreen(this@PlayerCast) } }
    }
    private val pickerView = ComposeView(activity).apply {
        setContent { TMPlayerTheme { CastPickerHost(this@PlayerCast) } }
    }

    init {
        root.addView(composeView, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(pickerView, ViewGroup.LayoutParams(0, 0))
        activity.lifecycleScope.launch { support.session.collect(::onSession) }
        activity.lifecycleScope.launch { support.remote.collect(::onRemote) }
        activity.lifecycleScope.launch { transcodes.progress.collect(::onTranscode) }
        // A transcode of an earlier run that died part way left nothing, but its folder goes anyway.
        TransformerEngine.clearScratch(activity)
    }

    val connected: Boolean get() = support.session.value is CastSessionState.Connected

    /**
     * Where the TV is in the video, for the resume writes; null while not casting. Kept through a
     * reload or a fallback too (published is null then), so a write in between saves the TV's place
     * and not the stopped phone player's, which is still where the cast began.
     */
    val positionMs: Long? get() = if (casting) lastKnownMs else null
    val durationMs: Long get() = probe?.durationMs ?: 0L
    val playing: Boolean get() = casting && view.phase == CastPhase.Playing

    fun openPicker() {
        pickerOpen.value = true
    }

    private fun onSession(state: CastSessionState) {
        when (state) {
            is CastSessionState.Connected -> {
                if (casting && lost) {
                    // Back after a drop: the receiver may have kept playing, or not; load again here.
                    lost = false
                    device = state.name
                    reload(lastKnownMs)
                } else if (!casting && ready) {
                    begin(hooks.handOff())
                } else if (casting && state.name != device) {
                    // Another TV picked while casting (Cast or DLNA): the video goes there at its place.
                    Logger.i(TAG, "Moving the cast to another TV")
                    begin(lastKnownMs)
                }
            }
            // Dropped, or a Reconnect that did not get through: the cast screen stays up saying
            // the TV was lost, with Reconnect and Play here, and the TV's place stays the one kept
            // for Continue watching. Nothing plays on the phone until the viewer says so; playing
            // here by itself took the sound to the phone's speaker, with nobody looking at it.
            is CastSessionState.Suspended, is CastSessionState.Lost, is CastSessionState.Failed -> if (casting) {
                if (!lost) Logger.i(TAG, "Cast session ${state::class.simpleName}; waiting for Reconnect or Play here")
                lost = true
                refresh()
            }
            // Stopped by the viewer from outside the cast screen (the notification, the system's
            // Cast dialog): the video carries on here at the TV's place, as Stop casting does.
            is CastSessionState.Idle -> if (casting) end(resumeHere = true)
            is CastSessionState.Connecting -> Unit
        }
    }

    /**
     * The phone's video goes to the TV. [startMs] is where it had reached, or null when nothing
     * played yet (a video opened with a session up), which starts at the saved position the
     * activity already seeked to.
     */
    fun begin(startMs: Long?) {
        val connectedState = support.session.value as? CastSessionState.Connected ?: return
        casting = true
        endedReported = false
        wantPlaying = true
        lost = false
        error = null
        note = null
        rate = 1f
        published = null
        place = CastPlace(startMs ?: 0L)
        device = connectedState.name
        link.reset()
        view = CastView(CastPhase.Starting, lastKnownMs, true)
        refresh()
        composeView.visibility = View.VISIBLE
        hooks.onCasting(true)
        startTicker()
        starting?.cancel()
        starting = activity.lifecycleScope.launch {
            try {
                val (src, file) = hooks.source() ?: throw IOException(L.castCannotCastContainer)
                source = src
                name = file
                canConvert = AndroidAudioConverter.available()
                transcodeAbility = withContext(Dispatchers.IO) { AndroidTranscodeAbility.probe(activity) }
                val p = withContext(Dispatchers.IO) { MediaProbe.of(src, file) }
                probe = p
                val preferred = hooks.audioLanguage()?.let { lang -> p.audio.firstOrNull { sameLanguage(it.language, lang) }?.number }
                val caps = capsFor(connectedState.model)
                val pl = support.adapt(CastFormats.plan(p, caps, preferred, canConvertAudio = canConvert, transcoder = transcodeAbility, linkKbps = link.estimate().kbps, receiverContainers = support.receiverContainers))
                plan = pl
                Logger.i(TAG, "Plan for a video on ${connectedState.model}: $pl ($p)")
                if (!pl.castable) {
                    throw IOException(
                        when {
                            // A phone with an encoder would have converted it: said why it cannot.
                            transcodeAbility == null && AndroidTranscodeAbility.noEncoder && pl.refusal != CastRefusal.Pictures -> L.castTranscodeNoEncoderPhone
                            pl.refusal == CastRefusal.VideoCodec -> L.castCannotCastPicture
                            pl.refusal == CastRefusal.Resolution -> L.castPictureTooLarge
                            else -> L.castCannotCastContainer
                        },
                    )
                }
                audio = pl.audioTrack
                withContext(Dispatchers.IO) { ensureServer(connectedState) }
                subs.clear()
                if (CAST_SUBTITLES) hooks.subtitleFiles().forEach { (f, mime, label) -> addSubtitleFile(f, mime, label) }
                activeSub = subs.lastOrNull()?.id
                routeIndex = 0
                startRoute(lastKnownMs)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(TAG, "Cast failed to start: ${e.javaClass.simpleName}")
                error = e.message ?: failureText()
                refresh()
            }
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = activity.lifecycleScope.launch {
            while (isActive && casting) {
                delay(TICK_MS)
                refresh()
                closeIfIdle()
            }
        }
    }

    /** What the connected TV plays: its own word (DLNA's Sink list), else the model name decides. */
    private fun capsFor(model: String?): ReceiverCaps = support.caps ?: ReceiverCaps.forModel(model)

    /**
     * The cast server on the phone's address on the TV's network. Made again when it is not running
     * (closed for a long pause) or the phone's address or the kind of TV changed under it (the Wi-Fi
     * switched). A DLNA TV gets a server open to its address alone with the DLNA headers.
     */
    private fun ensureServer(state: CastSessionState.Connected) {
        val bind = LanAddress.forReceiver(state.address) ?: throw IOException(L.castConnectFailed(state.name))
        val access = support.serverAccess
        if (server?.running == true && serverBind == bind && serverDlna == (access != null)) return
        val _ = runCatching { server?.stop() }
        val s = if (access != null) {
            CastServer(bind, allowed = access.allowed, meter = link.meter, onRequest = access.onRequest?.let { hear -> { from, _ -> hear(from) } })
        } else {
            CastServer(bind, meter = link.meter)
        }
        s.start()
        server = s
        serverBind = bind
        serverDlna = access != null
        streams = CastStreams(s, converterFactory = { AndroidAudioConverter() }, serving = access?.serving, transcodes = transcodes)
    }

    /**
     * A DLNA cast paused with no request from the TV for 30 minutes closes the port and lets the
     * service go; the TV's player is stopped, and Play loads the video again at the place
     * ([retry] makes the server again).
     */
    private fun closeIfIdle() {
        val limit = support.serverAccess?.idleLimitMs ?: return
        val s = server?.takeIf { it.running } ?: return
        if (view.phase != CastPhase.Paused || s.idleMs() < limit) return
        Logger.i(TAG, "Paused and untouched for ${s.idleMs() / 1000} s, closing the server")
        support.stopMedia()
        val _ = runCatching { s.stop() }
        wantPlaying = false
        note = L.castIdleClosed
        refresh()
    }

    private suspend fun startRoute(atMs: Long) {
        val pl = plan ?: return
        while (routeIndex < pl.routes.size) {
            if (load(pl.routes[routeIndex], atMs)) return
            routeIndex++
        }
        throw IOException(failureText())
    }

    private fun retarget(r: CastRoute.Transcode, p: MediaProbe): CastRoute.Transcode {
        val ability = transcodeAbility ?: return r
        val caps = capsFor((support.session.value as? CastSessionState.Connected)?.model)
        return TranscodePlanner.retarget(r, p, caps, ability, link.estimate().kbps, support.receiverContainers)
    }

    private suspend fun load(r: CastRoute, atMs: Long): Boolean {
        val st = streams ?: return false
        val src = source ?: return false
        val p = probe ?: return false
        loading = true
        // Every load starts where it was asked to, and the place stays there until the TV is.
        place.expect(atMs, SystemClock.elapsedRealtime())
        refresh()
        try {
            val chosen = when (r) {
                is CastRoute.Hls -> r.copy(audioTrack = audio?.takeIf { a -> r.audio.any { it.number == a } } ?: r.audioTrack)
                is CastRoute.Remux -> {
                    val number = r.audioTrack?.let { audio ?: it }
                    val codec = p.audio.firstOrNull { it.number == number }?.codec
                    // A soundtrack this TV turned away in the playlist goes as AAC in the rewrap too.
                    if (number != null && codec in refusedCodecs && canConvert) CastRoute.ConvertAudio(number)
                    else r.copy(audioTrack = number?.takeIf { codec in CastFormats.MP4_AUDIO })
                }
                is CastRoute.ConvertAudio -> audio?.let { CastRoute.ConvertAudio(it) } ?: r
                // Planned again with the link as it is now (it may have been measured since the cast began).
                is CastRoute.Transcode -> retarget(r, p)
                else -> r
            }
            val pub = withContext(Dispatchers.IO) { st.publish(src, p, chosen, atMs, name) }
            val request = CastLoadRequest(
                url = pub.url,
                mime = pub.mime,
                title = hooks.title(),
                subtitle = hooks.subtitleLine(),
                durationMs = pub.durationMs.takeIf { it > 0 } ?: if (p.durationMs > 0) (p.durationMs - pub.offsetMs).coerceAtLeast(0) else 0,
                startMs = if (pub.seekable) atMs else 0,
                seekable = pub.seekable,
                sizeBytes = if (pub.seekable && !pub.hls) src.length else 0,
                autoplay = wantPlaying,
                // HLS carries its subtitles in the playlist; side tracks are for the rest.
                subtitles = if (pub.hls) emptyList() else subs.toList(),
                activeTrackIds = if (pub.hls) emptyList() else listOfNotNull(activeSub),
                hls = pub.hls,
            )
            val ok = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                support.load(request) { result -> if (cont.isActive) cont.resumeWith(Result.success(result)) }
            }
            if (!ok) return false
            published = pub
            route = chosen
            loadedAt = System.nanoTime()
            if (chosen !is CastRoute.Transcode) transcodes.clear()
            mapper.loaded(SystemClock.elapsedRealtime(), wantPlaying)
            if (pub.hls) {
                val renditions = pub.renditions
                // The viewer's soundtrack, as it is where it is sent so; the receiver's list, once
                // in, says which copy the TV actually takes ([onRemote]).
                hlsAudio = audio?.let { HlsTrackMatch.renditionFor(it, renditions, emptyList()) }
                    ?: renditions.firstOrNull { it.kind == HlsRendition.Kind.Audio && it.isDefault }
                // A subtitle file the viewer had on, else the one picked before a reload, else none.
                hlsText = renditions.firstOrNull { it.fileId != null && it.fileId == activeSub }
                    ?: hlsText?.let { prev -> renditions.firstOrNull { it.uri == prev.uri } }
                tracksSent = false
            }
            if (rate != 1f) support.setRate(rate.toDouble())
            error = null
            note = noteFor(chosen)
            publishChoices()
            return true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "Load failed", e)
            return false
        } finally {
            loading = false
            refresh()
        }
    }

    private fun reload(atMs: Long) {
        val r = route ?: return retryFromStart(atMs)
        activity.lifecycleScope.launch {
            // The server may be closed (a long pause) or on an address the phone left.
            val state = support.session.value as? CastSessionState.Connected
            if (state != null && streams != null) {
                val ready = runCatchingCancellable { withContext(Dispatchers.IO) { ensureServer(state) } }
                ready.exceptionOrNull()?.let { e ->
                    Logger.w(TAG, "Cast server could not be made again", e)
                    error = e.message ?: failureText()
                    loading = false
                    refresh()
                    return@launch
                }
            }
            if (!load(r, atMs)) {
                error = failureText()
                refresh()
            }
        }
    }

    private fun retryFromStart(atMs: Long) {
        activity.lifecycleScope.launch {
            routeIndex = 0
            runCatchingCancellable { startRoute(atMs) }.onFailure {
                error = failureText()
                refresh()
            }
        }
    }

    /**
     * What the cast screen says when the TV turns the video down: that it is 4K where the TV may
     * only play 1080p (an unnamed TV, which was tried), or the plain failure.
     */
    private fun failureText(): String {
        support.refusal?.let { return it }
        val model = (support.session.value as? CastSessionState.Connected)?.model
        return if (CastFormats.mayBeTooLarge(probe?.video, capsFor(model))) L.castLoadFailedLarge else L.castLoadFailed
    }

    private fun noteFor(r: CastRoute): String? {
        val p = probe ?: return null
        val model = (support.session.value as? CastSessionState.Connected)?.model
        val audioCodec = p.audio.firstOrNull { it.number == audio }?.codec
        return when {
            r is CastRoute.Transcode -> L.castConvertingPhone
            r is CastRoute.ConvertAudio -> L.castSoundConvertedPhone
            r is CastRoute.Hls && r.audio.isEmpty() && p.audio.isNotEmpty() -> L.castSilent
            r is CastRoute.Hls && hlsAudio?.converted == true -> L.castSoundConvertedPhone
            r is CastRoute.Remux && r.audioTrack == null && p.audio.isNotEmpty() -> L.castSilent
            r is CastRoute.Direct && audioCodec != null && CastFormats.audioSupport(audioCodec, capsFor(model)) == Support.No -> L.castSilent
            CAST_SUBTITLES && r !is CastRoute.Hls && p.text.any { it.isText } && subs.isEmpty() -> L.castSubtitlesInside
            else -> null
        }
    }

    private var remote = RemoteStatus()

    private fun onRemote(m: RemoteStatus) {
        remote = m
        if (!casting) return
        val pub = published ?: return
        if (m.contentId != null && m.contentId != pub.url) return
        refresh()
        // Judged once, as the TV goes idle: a source that gives up later is not why it stopped.
        val stopped = view.phase == CastPhase.Stopped || view.phase == CastPhase.Failed
        val justStopped = stopped && !wasStopped
        wasStopped = stopped
        if (view.phase == CastPhase.Failed && !loading) {
            val pl = plan
            val since = (System.nanoTime() - loadedAt) / 1_000_000
            if (pl != null && since < EARLY_FAILURE_MS && routeIndex + 1 < pl.routes.size) {
                Logger.i(TAG, "Receiver failed on ${route?.let { it::class.simpleName }}, trying the next way")
                routeIndex++
                val at = lastKnownMs
                published = null
                activity.lifecycleScope.launch {
                    runCatchingCancellable { startRoute(at) }.onFailure {
                        error = failureText()
                        refresh()
                    }
                }
                return
            }
            if (justStopped) resumeAfterBreak(m.media?.idleReason)
            return
        }
        if (justStopped && !loading) resumeAfterBreak(m.media?.idleReason)
        if (pub.hls && !tracksSent && m.tracks.isNotEmpty()) {
            tracksSent = true
            settleAudio(pub, m)
            sendTracks(force = false)
        }
        // The picker follows what the TV has on, whoever changed it.
        if (pub.hls) publishChoices()
        if (view.phase == CastPhase.Ended && !endedReported && !transcodeCut()) {
            endedReported = true
            hooks.onEnded()
        }
    }

    /**
     * The TV stopped because this phone's own source broke under it: the video is loaded again at
     * its place, a few times at most, then the screen says so and Try again is the viewer's.
     */
    private fun resumeAfterBreak(reason: com.tmplayer.cast.IdleReason?) {
        val ago = server?.sourceBrokeAgoMs()?.takeIf { it <= (System.nanoTime() - loadedAt) / 1_000_000 }
        val at = lastKnownMs
        fun again(tries: Int) = com.tmplayer.cast.CastResume.reload(reason, !wantPlaying || error != null, at, durationMs, ago, tries)
        if (!again(0)) return
        if (again(resumes.count)) {
            resumes.used()
            Logger.i(TAG, "The source broke ${ago?.div(1000)} s ago and the TV stopped; loading again at ${at / 1000} s")
            loading = true
            reload(at)
        } else {
            Logger.w(TAG, "The source broke again after ${resumes.count} restarts; not loading again")
            // Nothing more will be loaded by itself: the phone may sleep.
            support.stopMedia()
            error = L.castFailedStoppedError
            refresh()
        }
    }

    /** The TV's stream is a transcode that stopped before its end: an Ended from the TV is not the video's end. */
    private fun transcodeCut(): Boolean = route is CastRoute.Transcode && transcodes.progress.value?.stop != null

    /**
     * A transcode stopped by itself (too hot, the battery low, a failure) or by Stop converting:
     * the TV's player is stopped before it plays the cut stream to its end, and the screen says
     * why, with Try again and Play here. A transcode replaced by a seek, or one the TV hung up on,
     * says nothing.
     */
    private fun onTranscode(t: TranscodeProgress?) {
        if (!casting || route !is CastRoute.Transcode) return
        val text = when (t?.stop ?: return) {
            TranscodeStop.Cancelled -> L.castTranscodeCancelled
            TranscodeStop.TooHot -> L.castTranscodeTooHot
            TranscodeStop.BatteryLow -> L.castTranscodeBatteryLow
            TranscodeStop.NoEncoder -> L.castTranscodeNoEncoderPhone
            TranscodeStop.Failed -> L.castTranscodeFailed
            TranscodeStop.ReceiverGone -> return
        }
        Logger.w(TAG, "Transcode stopped: ${t.stop} (${t.message})")
        support.stopMedia()
        wantPlaying = false
        error = text
        refresh()
    }

    /** Stop converting, from the progress card: the transcode and the TV's player stop. */
    fun cancelConvert() {
        if (!transcodes.running) return
        support.stopMedia()
        transcodes.cancel()
    }

    /**
     * The receiver's track list is in: the soundtracks it left out are ones this TV cannot play
     * (remembered, so the rewrap converts them too), and the soundtrack wanted becomes a copy the
     * TV kept: the same track as AAC where its Dolby was turned away, else what the TV has on, so
     * the picker never shows a track the TV is not playing.
     */
    private fun settleAudio(pub: CastStreams.Published, m: RemoteStatus) {
        val p = probe ?: return
        val playable = HlsTrackMatch.playableAudio(pub.renditions, m.tracks)
        pub.renditions.filter { it.kind == HlsRendition.Kind.Audio && !it.converted && it !in playable }.forEach { r ->
            p.audio.firstOrNull { it.number == r.trackNumber }?.codec?.let(refusedCodecs::add)
        }
        val settled = HlsTrackMatch.settle(hlsAudio, pub.renditions, m.tracks, m.activeTrackIds)
        if (settled != hlsAudio) Log.i(TAG, "Soundtrack ${hlsAudio?.name} not on the TV's list; ${settled?.name} instead")
        hlsAudio = settled
        settled?.trackNumber?.let { audio = it }
        route?.let { note = noteFor(it) }
    }

    /** The HLS soundtrack and subtitles the viewer wants, as the receiver's track ids. */
    private fun sendTracks(force: Boolean) {
        val pub = published ?: return
        val map = HlsTrackMatch.match(pub.renditions, remote.tracks)
        val ids = HlsTrackMatch.activeIds(map, remote.tracks, remote.activeTrackIds, hlsAudio, hlsText)
        Log.i(TAG, "Tracks ${remote.tracks} matched $map; active ${remote.activeTrackIds} -> $ids")
        if (force || ids.toSet() != remote.activeTrackIds.toSet()) support.setActiveTracks(ids)
    }

    /** The screen, from what is known now: the receiver's state run through the mapper. */
    private fun refresh() {
        if (!casting) return
        val now = SystemClock.elapsedRealtime()
        val pub = published
        val mine = pub != null && (remote.contentId == null || remote.contentId == pub.url)
        val duration = probe?.durationMs?.takeIf { it > 0 } ?: pub?.durationMs ?: 0L
        val media = if (mine) remote.media?.let { it.copy(positionMs = it.positionMs + (pub?.offsetMs ?: 0)) } else null
        view = when {
            pub == null && !loading -> CastView(CastPhase.Starting, lastKnownMs, wantPlaying)
            else -> mapper.map(media, loading, now, lastKnownMs, duration)
        }
        // The place moves only on the TV's word while it plays, pauses or buffers this video: a
        // failed or reloading receiver says 0, which must not become the place.
        if (!loading && mine) place.heard(view, now)
        var shown = place.ms
        // A seek just asked for: its target, until the TV is there.
        seekTarget?.let { target ->
            if (now - seekAt < SEEK_HOLD_MS && kotlin.math.abs(shown - target) > 2_000) shown = target else seekTarget = null
        }
        screen.value = CastRemoteState(
            title = hooks.title(),
            subtitle = hooks.subtitleLine(),
            device = device,
            phase = view.phase,
            lost = lost,
            error = error ?: failureText().takeIf { view.phase == CastPhase.Failed && it != L.castLoadFailed },
            note = note,
            positionMs = shown,
            durationMs = duration,
            showsPause = view.showsPause,
            volume = remote.volume.toFloat(),
            muted = remote.muted,
            volumeFixed = remote.volumeFixed,
            hasAudioChoice = audioChoices.value.size > 1,
            hasSubtitles = com.tmplayer.cast.CastSubtitleNote.buttonStays(CAST_SUBTITLES, hasTextTracks(), hasLoadedSubtitleFiles()),
            subtitlesOn = if (pub?.hls == true) hlsText != null else activeSub != null,
            speed = if (remote.supportsRate) rate else null,
            converting = transcodes.progress.value?.takeIf { route is CastRoute.Transcode || loading },
        )
    }

    /** The pickers' lists, from the probe and the renditions. */
    private fun publishChoices() {
        val p = probe ?: return
        val pub = published
        audioChoices.value = if (pub?.hls == true) {
            // Only what the TV kept, the one it has on marked ([HlsTrackMatch.audioOffers]).
            HlsTrackMatch.audioOffers(pub.renditions, remote.tracks, remote.activeTrackIds, hlsAudio).mapNotNull { o ->
                val a = p.audio.firstOrNull { it.number == o.rendition.trackNumber } ?: return@mapNotNull null
                CastChoice(a.number.toLong(), audioLabel(a, converted = o.rendition.converted), o.selected)
            }
        } else {
            p.audio.map { a -> CastChoice(a.number.toLong(), audioLabel(a), a.number == audio) }
        }
        subtitleChoices.value = if (pub?.hls == true) {
            pub.renditions.filter { it.kind == HlsRendition.Kind.Text }.mapIndexed { i, r ->
                val t = r.trackNumber?.let { n -> p.text.firstOrNull { it.number == n } }
                val label = t?.let { textLabel(it.name, it.language, r.name) } ?: r.name
                CastChoice(i.toLong(), label, r.uri == hlsText?.uri)
            }
        } else {
            subs.map { CastChoice(it.id, it.name, it.id == activeSub) }
        }
    }

    /** A soundtrack's line, with the codec the TV is sent: AAC for one this phone converts. */
    private fun audioLabel(a: com.tmplayer.cast.AudioTrack, converted: Boolean = false): String {
        val label = listOfNotNull(
            a.name?.takeIf { it.isNotBlank() },
            a.language?.let { L.messages.formatter.trackLanguage(it) ?: it },
        ).distinct().joinToString(" · ").ifBlank { L.playerTrackNumber(a.number.toString()) }
        val codec = if (converted) com.tmplayer.cast.Codecs.AAC else a.codec
        return "$label (${codec.uppercase(Locale.ROOT)})"
    }

    private fun textLabel(name: String?, language: String?, fallback: String): String =
        listOfNotNull(name?.takeIf { it.isNotBlank() }, language?.let { L.messages.formatter.trackLanguage(it) ?: it })
            .distinct().joinToString(" · ").ifBlank { fallback }

    // ---- the controls ------------------------------------------------------------------------

    fun togglePlay() {
        val now = SystemClock.elapsedRealtime()
        when (view.phase) {
            CastPhase.Ended -> {
                wantPlaying = true
                seekTo(0)
                support.play()
            }
            CastPhase.Stopped, CastPhase.Failed -> {
                wantPlaying = true
                retry()
            }
            else -> {
                wantPlaying = !view.showsPause
                mapper.requested(wantPlaying, now)
                if (wantPlaying) support.play() else support.pause()
            }
        }
        refresh()
    }

    fun seekTo(positionMs: Long) {
        val pub = published ?: return
        val duration = screen.value.durationMs
        val target = positionMs.coerceAtLeast(0).let { if (duration > 0) it.coerceAtMost(duration - 500) else it }
        if (pub.seekable && !remote.canSeek) {
            // Said, not pretended: the TV's own list of what it allows leaves Seek out.
            note = L.castCannotSeek
            refresh()
            return
        }
        place.expect(target, SystemClock.elapsedRealtime())
        endedReported = false
        seekTarget = target
        seekAt = SystemClock.elapsedRealtime()
        if (pub.seekable) support.seek(target) else reload(target)
        refresh()
    }

    fun seekBy(deltaMs: Long) = seekTo(lastKnownMs + deltaMs)

    fun setVolume(level: Float) = support.setVolume(level.toDouble())

    fun toggleMute() = support.setMuted(!remote.muted)

    /** Volume keys while casting move the TV's volume, five per cent a press. */
    fun stepVolume(up: Boolean) {
        if (remote.volumeFixed) return
        val now = remote.volume.toFloat()
        support.setVolume((now + if (up) VOLUME_STEP else -VOLUME_STEP).coerceIn(0f, 1f).toDouble())
    }

    fun pickAudio(id: Long) {
        audioPickerOpen.value = false
        val number = id.toInt()
        val pub = published
        val r = route
        if (pub?.hls == true) {
            // The copy the TV kept: the track as it is, else as AAC.
            val rendition = HlsTrackMatch.renditionFor(number, pub.renditions, remote.tracks) ?: return
            if (rendition == HlsTrackMatch.playing(pub.renditions, remote.tracks, remote.activeTrackIds)) return
            audio = number
            hlsAudio = rendition
            r?.let { note = noteFor(it) }
            publishChoices()
            val map = HlsTrackMatch.match(pub.renditions, remote.tracks)
            if (map[rendition] != null) {
                sendTracks(force = true)
            } else {
                // The receiver's list has no match for it: start the playlist again on that soundtrack.
                reload(lastKnownMs)
            }
            refresh()
            return
        }
        if (number == audio) return
        if (r is CastRoute.Direct) {
            note = L.castAudioCannotSwitch
            refresh()
            return
        }
        audio = number
        publishChoices()
        val track = probe?.audio?.firstOrNull { it.number == number }
        val codec = track?.codec
        val p = probe
        val ability = transcodeAbility
        val next = when {
            // A transcode goes on as one, its sound made for the new track.
            r is CastRoute.Transcode && p != null && ability != null -> retarget(r.copy(audioTrack = number), p)
            codec != null && codec in CastFormats.MP4_AUDIO -> CastRoute.Remux(number)
            else -> CastRoute.ConvertAudio(number)
        }
        val at = lastKnownMs
        activity.lifecycleScope.launch {
            if (!load(next, at)) {
                error = failureText()
                refresh()
            }
        }
    }

    /** A subtitle choice by its id in [subtitleChoices], or off with null. */
    fun pickSubtitle(id: Long?) {
        subtitlePickerOpen.value = false
        val pub = published
        if (pub?.hls == true) {
            val texts = pub.renditions.filter { it.kind == HlsRendition.Kind.Text }
            hlsText = id?.let { texts.getOrNull(it.toInt()) }
            activeSub = hlsText?.fileId
            publishChoices()
            sendTracks(force = true)
            refresh()
            return
        }
        activeSub = id
        support.setActiveTracks(listOfNotNull(id))
        publishChoices()
        refresh()
    }

    fun pickSpeed(speed: Float) {
        speedPickerOpen.value = false
        rate = speed
        support.setRate(speed.toDouble())
        refresh()
    }

    /** A subtitle file loaded while casting; true once it is on the TV. */
    fun addSubtitle(file: File, mime: String, label: String): Boolean {
        if (!casting) return false
        // Casting goes without subtitles for now: the file stays with the phone's player, which
        // has it when the video comes back, and the TV's stream is left alone.
        if (!CAST_SUBTITLES) return true
        if (!addSubtitleFile(file, mime, label)) return false
        activeSub = subs.last().id
        publishChoices()
        // Side tracks are declared in the LOAD, and HLS renditions in the playlist, so the video
        // is loaded again where it is, the new subtitles on.
        reload(lastKnownMs)
        return true
    }

    private fun addSubtitleFile(file: File, mime: String, label: String): Boolean {
        val st = streams ?: return false
        val id = SUB_BASE + subs.size
        val ext = when (mime) {
            MimeTypes.TEXT_SSA -> "ass"
            MimeTypes.TEXT_VTT -> "vtt"
            else -> "srt"
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        val url = runCatching { st.subtitle(id.toInt(), bytes, ext, label) }.getOrNull() ?: return false
        subs += CastSubtitle(id, label, null, url)
        return true
    }

    fun playEpisode(item: MediaItem) = hooks.playEpisode(item)

    private fun hasTextTracks() = probe?.text?.any { it.isText } == true

    private fun hasLoadedSubtitleFiles() = runCatching { hooks.subtitleFiles().isNotEmpty() }.getOrDefault(false)

    /**
     * Said over the subtitle picker: that the file's own text subtitles stay behind, or, while
     * casting goes without subtitles ([CAST_SUBTITLES] off), that none are sent, and then the
     * picker offers no tracks (WP-82). See [com.tmplayer.cast.CastSubtitleNote].
     */
    fun subtitlesInsideNote(): String? =
        com.tmplayer.cast.CastSubtitleNote.note(CAST_SUBTITLES, hasTextTracks(), hasLoadedSubtitleFiles(), published?.hls == true)

    val episodes: StateFlow<EpisodeSteps> get() = hooks.episodes

    /** Try again after the TV refused or stopped: the same way again from where it was, or the plan from the top. */
    fun retry() {
        error = null
        lost = false
        val at = lastKnownMs
        if (published == null || route == null) retryFromStart(at) else reload(at)
        refresh()
    }

    /** Stop casting: the session ends, the TV's player stops, and the video carries on here. */
    fun stopCasting() {
        val at = lastKnownMs
        end(resumeHere = false)
        support.endSession()
        hooks.takeBack(at)
    }

    /** Play here, after the TV was lost or refused the video. */
    fun playHere() = stopCasting()

    fun reconnect() {
        val dev = support.devices.value.firstOrNull { it.name == device }
        if (dev != null) support.connect(dev.id) else pickerOpen.value = true
    }

    fun back() = hooks.close()

    private fun end(resumeHere: Boolean) {
        if (!casting) return
        val at = lastKnownMs
        casting = false
        starting?.cancel()
        ticker?.cancel()
        transcodes.clear()
        val _ = runCatching { server?.stop() }
        server = null
        streams = null
        published = null
        composeView.visibility = View.GONE
        hooks.onCasting(false)
        if (resumeHere) hooks.takeBack(at)
    }

    /**
     * The activity is going away. The TV is stopped only when it is still playing this activity's
     * video: the next episode's player loads its own a moment before this one is destroyed.
     */
    fun release() {
        val mine = published?.url
        val onTv = support.remote.value.contentId
        if (casting && mine != null && onTv == mine) support.stopMedia()
        // A DLNA cast lives in this server and the service that keeps it alive: both go with the
        // activity, unless the next episode's player already loaded its own video on the TV.
        if (casting && support.serverAccess != null && (mine == null || onTv == null || onTv == mine)) support.endSession()
        casting = false
        ticker?.cancel()
        transcodes.clear()
        val _ = runCatching { server?.stop() }
        server = null
    }

    private fun sameLanguage(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        if (a.equals(b, ignoreCase = true)) return true
        return runCatching { Locale.forLanguageTag(a).isO3Language == Locale.forLanguageTag(b).isO3Language }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "TMPlayerCast"
        private const val EARLY_FAILURE_MS = 20_000L
        private const val SUB_BASE = 1000L
        private const val VOLUME_STEP = 0.05f
        private const val TICK_MS = 250L
        private const val SEEK_HOLD_MS = 4_000L

        /** The speeds the receiver is offered: the Default Media Receiver takes 0.5 to 2. */
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    }
}
