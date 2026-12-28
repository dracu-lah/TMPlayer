package com.tmplayer.player

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.tmplayer.data.DiagnosticFiles
import com.tmplayer.platform.Logger
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Feeds [PlaybackTrace] while a video plays (reliability plan L1): one reading every
 * [intervalMs] (5 s, 2 s on a tester's build, see [TraceCadence]) of the frames dropped, the
 * audio underruns, the buffer ahead, the bitrate, the decoder and how long the data source was
 * blocked on TDLib ([TdReadCounters]).
 *
 * What it costs: one handler tick per interval on the main thread, which reads a handful of
 * numbers and makes one [TraceSample]; the disk is written on a single low-priority thread. It
 * ticks only while the player plays or buffers: a pause stops the ticks (one last reading is
 * taken as it pauses) and the next play starts them again, so an idle player costs nothing. It
 * stops with the player ([stop]), and never holds a title, a file name or a chat: a [TraceSample]
 * has no field for one.
 *
 * Main thread only, except the writer thread it owns.
 */
@UnstableApi
class PlaybackRecorder(
    private val context: Context,
    private val file: TraceFile,
    private val handler: Handler,
    val intervalMs: Long,
    private val engine: String = "exoplayer",
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val elapsedClock: () -> Long = SystemClock::elapsedRealtime,
) {

    private var player: ExoPlayer? = null
    private var writer: ExecutorService? = null
    private val sampler = TraceSampler()
    private var ring = PlaybackTraceRing(maxSessions = 1)

    /** The video on screen from press to leave: it outlives the players a ladder hop makes. */
    private var run: VideoRun? = null
    private var runKey = ""
    private var rebuffers = 0
    private var videoAt = 0L
    private var seekAt = 0L
    private var seekedAt = 0L
    private var seekFrameDue = false

    /** Asks the screen for what only it knows (the line, the parts, the file's size), before a line is written. */
    var describe: (VideoRun) -> Unit = {}

    private var scheduled = false
    private var windowOpen = false

    /** Keeps [playing] at the number of recorders whose player is playing or buffering now. */
    private fun setWindow(open: Boolean) {
        if (open == windowOpen) return
        windowOpen = open
        if (open) playing.incrementAndGet() else playing.decrementAndGet()
    }

    private val drops = DroppedFrameCounter()
    private var speed = 1.0
    private var underruns = 0
    private var decoder = ""
    private var hardware = true
    private var bitrateKbps = 0
    private var videoFormat: Format? = null
    private var audioFormat: Format? = null
    private var memoryLevel = 0
    private var memoryLevelAt = 0L

    private val tick = Runnable {
        scheduled = false
        takeSample()
        schedule()
    }

    private val listener = object : AnalyticsListener {
        override fun onPlaybackParametersChanged(eventTime: AnalyticsListener.EventTime, playbackParameters: PlaybackParameters) {
            speed = maxOf(speed, playbackParameters.speed.toDouble())
        }

        override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
            underruns++
        }

        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            decoder = decoderName
            hardware = !DecoderNames.isSoftware(decoderName) && !DecoderSwitch.softwareVideoChosen(player)
            // The decoder's claims and its start time (RL12), read off the main thread: the codec list is a few milliseconds.
            val format = videoFormat
            collect {
                val claims = if (format == null) mapOf("dec.name" to decoderName) else {
                    DecoderFacts.claims(decoderName, format.sampleMimeType.orEmpty(), format.width, format.height, format.frameRate.toDouble())
                }
                claims + SessionFacts.format(format, audioFormat) + ("t.decoderInit" to initializationDurationMs.toString())
            }
        }

        override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            videoFormat = format
            val rate = maxOf(format.averageBitrate, format.bitrate)
            if (rate > 0) bitrateKbps = rate / 1000
            // Told here and not only at the decoder's start, which comes before the player has said what it plays.
            noteFacts(SessionFacts.format(format, audioFormat))
            // The codec, kept for Send logs' list of the decoders the device has for it (L5).
            val _ = format.sampleMimeType?.let { mime -> writer?.let { w -> runCatching { w.execute { LastVideoCodec.remember(DiagnosticFiles.codecFile(context), mime) } } } }
        }

        override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            audioFormat = format
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) = playStateChanged()

        override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) = playStateChanged()
    }

    private val trimCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            // Only the levels that say "this app is in front and the device is short": the later
            // ones (UI hidden, background) are about the app not being seen, not about the video.
            if (level in RUNNING_MODERATE..RUNNING_CRITICAL) {
                handler.post {
                    memoryLevel = level
                    memoryLevelAt = elapsedClock()
                }
            }
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        override fun onLowMemory() = Unit
    }

    private var registered = false

    /** Starts a session on [exo]: a new one in the file, the counters at zero. */
    fun attach(exo: ExoPlayer) {
        stop()
        player = exo
        ring = PlaybackTraceRing(maxSessions = 1)
        drops.reset(droppedSoFar(exo))
        speed = speedOf(exo)
        underruns = 0
        rebuffers = 0
        decoder = ""
        hardware = true
        bitrateKbps = 0
        videoFormat = null
        audioFormat = null
        memoryLevel = 0
        TdReadCounters.reset()
        val started = wallClock()
        ring.startSession(started)
        val thread = Executors.newSingleThreadExecutor { task ->
            Thread(task, "playback-trace").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }
        writer = thread
        run?.newDecoder()
        val _ = runCatching { thread.execute { file.startSession(started) } }
        val _ = runCatching { exo.addAnalyticsListener(listener) }
        // The device, the screen and how the last run ended: once per session, off the main thread.
        collect { SessionFacts.device(context) + SessionFacts.display(context) + SessionFacts.earlierExit(context) }
        val _ = runCatching {
            context.applicationContext.registerComponentCallbacks(trimCallbacks)
            registered = true
        }
        playStateChanged()
    }

    /** Stops the ticks, takes the last reading, and lets the writer finish what it has. Safe to call twice. */
    fun stop() {
        val exo = player ?: return
        handler.removeCallbacks(tick)
        scheduled = false
        if (windowOpen) takeSample()
        setWindow(false)
        noteCounters()
        run?.let { it.facts(SessionFacts.format(exo.videoFormat, null)) }
        val _ = runCatching { exo.removeAnalyticsListener(listener) }
        if (registered) {
            val _ = runCatching { context.applicationContext.unregisterComponentCallbacks(trimCallbacks) }
            registered = false
        }
        player = null
        writer?.shutdown()
        writer = null
    }

    /** The readings of this session so far, oldest first (at most 720). */
    fun currentSamples(): List<TraceSample> = ring.currentSamples()

    /** The readings of the last [windowMs] of this session. */
    fun lastWindow(windowMs: Long): List<TraceSample> {
        val all = ring.currentSamples()
        val newest = all.lastOrNull()?.atMs ?: return emptyList()
        return all.filter { it.atMs > newest - windowMs }
    }

    /**
     * A reading of this moment, then the last [windowMs] of the session: what "Report stutter"
     * keeps (L3). Pressed twice, during a seek or before the first reading it gives what there is.
     */
    fun momentWindow(windowMs: Long): List<TraceSample> {
        if (windowOpen) takeSample()
        return lastWindow(windowMs)
    }

    /**
     * Adds [facts] to this session (research section 6: the ladder, the decoder, the counters, the
     * device): kept in the ring for the verdict and written on the writer thread. Unknown keys are
     * dropped by [TraceFacts.clean]. Cheap and safe to call at any moment, also before [attach].
     */
    fun noteFacts(facts: Map<String, String>) {
        val clean = TraceFacts.clean(facts)
        if (clean.isEmpty()) return
        run?.facts(clean)
        ring.addFacts(clean)
        val at = wallClock()
        val thread = writer ?: return
        val _ = runCatching { thread.execute { file.appendFacts(at, clean) } }
    }

    /** The decoder's counters now, as facts: at a hop and at the end of the session (research: "frozen versus slow"). */
    fun noteCounters() = noteFacts(SessionFacts.counters(player))

    /**
     * Runs [read] on the writer thread and notes what it returns as facts, on the main thread. A
     * reading that throws, or that comes back after the session ended, is dropped.
     */
    private fun collect(read: () -> Map<String, String>) {
        val thread = writer ?: return
        val _ = runCatching {
            thread.execute {
                val facts = runCatching(read).getOrNull() ?: return@execute
                handler.post { if (player != null) noteFacts(facts) }
            }
        }
    }

    /** Adds one ladder hop to this session. */
    fun noteHop(hop: TraceHop) {
        // A hop is said again when its result is known.
        if (hop.result == TraceHop.PENDING) run?.hop()
        ring.addHop(hop)
        val thread = writer ?: return
        val _ = runCatching { thread.execute { file.appendHop(hop) } }
    }

    /** A video was pressed: the one before is written up, and this one counted from now. The same [key] again is the same video. */
    fun video(key: String) {
        if (run != null && key == runKey) return
        endVideo()
        runKey = key
        videoAt = elapsedClock()
        run = VideoRun(videoAt)
    }

    /** The viewer left the video: its one end line. Safe to call twice. */
    fun endVideo() {
        val video = run ?: return
        runCatching {
            // A wait the viewer left in the middle of is written too.
            buffering(false, null)
            noteCounters()
            describe(video)
            video.end(elapsedClock())?.let { Logger.i(VideoRun.LOG_TAG, it) }
        }
        run = null
        runKey = ""
    }

    /** Waiting with nothing to play, from the screen's own player listener (iOS has no analytics one). */
    fun buffering(waiting: Boolean, aheadMs: Long?) {
        val video = run ?: return
        val now = elapsedClock()
        if (waiting) {
            video.waitBegan(now, aheadMs)
            return
        }
        val from = video.waitingSince ?: return
        describe(video)
        // A wait in the middle of play is a rebuffer; a seek's or the opening's is not one.
        if (video.waitAt == WaitAt.Playing) rebuffers++
        val line = video.waitEnded(now, TdReadCounters.waitedWithin(from, now))
        line?.let { Logger.i(VideoRun.LOG_TAG, it) }
    }

    fun ready() {
        val video = run ?: return
        video.recovered()
        val now = elapsedClock()
        if (!video.pictureSeen) noteFacts(mapOf("t.open" to "${now - videoAt} ms"))
        if (seekAt > 0) {
            noteFacts(mapOf("t.seek" to "${now - seekAt} ms"))
            seekAt = 0L
        }
    }

    /** A frame is on the screen: the first one, or the first after a seek. */
    fun frameShown() {
        val now = elapsedClock()
        run?.picture(now)?.let { noteFacts(mapOf("t.firstFrame" to "$it ms")) }
        if (seekFrameDue) noteFacts(mapOf("t.seekFrame" to "${now - seekedAt} ms"))
        seekFrameDue = false
    }

    fun seeked() {
        seekedAt = elapsedClock()
        seekAt = seekedAt
        seekFrameDue = true
        run?.seeked()
    }

    fun failed(kind: EndFailure) {
        run?.failed(kind, elapsedClock())
    }

    /** The sheet on screen says [key], a catalog key: logged, so a report says what the person saw. */
    fun shown(key: String) {
        Logger.i(VideoRun.LOG_TAG, "Shown: $key")
        val video = run ?: return
        val now = elapsedClock()
        video.shown(key, now)
        // Send logs is on the sheet and the end line is only written on leaving, so it is said now too.
        runCatching {
            noteCounters()
            describe(video)
            val readWait = video.waitingSince?.let { TdReadCounters.waitedWithin(it, now) }
            video.soFar(now, readWait)?.let { Logger.i(VideoRun.LOG_TAG, it) }
        }
    }

    /** It went to another screen or app: `cast` or `external`. */
    fun elsewhere(where: String) {
        run?.elsewhere = where
    }

    /** Another file takes this video's place. */
    fun newFile() {
        run?.newFile()
    }

    fun finished() {
        run?.finished = true
    }

    /** The facts of this session so far. */
    fun facts(): Map<String, String> = ring.currentFacts()

    /** What the verdict says about this session so far. */
    fun verdict(): StutterCause = StutterVerdict.classify(ring.currentSamples())

    private fun running(exo: ExoPlayer): Boolean =
        exo.playWhenReady && (exo.playbackState == Player.STATE_READY || exo.playbackState == Player.STATE_BUFFERING)

    /** The play state moved: start the ticks when it plays or buffers, close the window when it does not. */
    private fun playStateChanged() {
        val exo = player ?: return
        if (running(exo)) {
            if (!windowOpen) {
                setWindow(true)
                sampler.rebase(elapsedClock(), cpuTimeMs())
            }
            schedule()
        } else if (windowOpen) {
            handler.removeCallbacks(tick)
            scheduled = false
            takeSample()
            setWindow(false)
        }
    }

    private fun schedule() {
        val exo = player ?: return
        if (scheduled || !windowOpen) return
        if (!running(exo)) {
            playStateChanged()
            return
        }
        scheduled = true
        handler.postDelayed(tick, intervalMs)
    }

    private fun takeSample() {
        val exo = player ?: return
        val now = elapsedClock()
        val ahead = runCatching { (exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0L) }.getOrDefault(0L)
        val readings = TraceReadings(
            droppedFrames = drops.since(droppedSoFar(exo)),
            speed = maxOf(speed, speedOf(exo)),
            underruns = underruns,
            bufferAheadMs = ahead,
            bitrateKbps = bitrateKbps,
            decoder = decoder,
            hardware = hardware,
            reading = TdReadCounters.take(),
            cpuTimeMs = cpuTimeMs(),
            cores = Runtime.getRuntime().availableProcessors(),
            thermal = thermalStatus(),
            memoryLevel = if (now - memoryLevelAt <= MEMORY_STICKY_MS) memoryLevel else 0,
            engine = engine,
            rebuffers = rebuffers,
            lineBps = LineSpeed.recent() ?: 0L,
        )
        speed = speedOf(exo)
        underruns = 0
        rebuffers = 0
        val sample = sampler.sample(wallClock(), now, readings)
        run?.let { video ->
            describe(video)
            // A sample taken while waiting is the wait's to say.
            if (video.waitingSince == null) {
                video.reading(sample.intervalMs, sample.droppedFrames, sample.underruns, sample.bufferAheadMs, sample.readWaitMs)
                    ?.let { Logger.i(VideoRun.LOG_TAG, it) }
            }
        }
        // A reading that covers no time (the pause came a moment after a tick) is not worth a line.
        if (sample.intervalMs < MIN_WINDOW_MS && sample.droppedFrames == 0 && sample.underruns == 0 && sample.rebuffers == 0 && sample.readWaitMs == 0L) return
        ring.add(sample)
        val thread = writer ?: return
        val _ = runCatching { thread.execute { file.append(sample) } }
    }

    private fun droppedSoFar(exo: ExoPlayer): Int = runCatching {
        exo.videoDecoderCounters?.let {
            it.ensureUpdated()
            it.droppedBufferCount
        }
    }.getOrNull() ?: 0

    private fun speedOf(exo: ExoPlayer): Double = runCatching { exo.playbackParameters.speed.toDouble() }.getOrDefault(1.0)

    private fun cpuTimeMs(): Long = runCatching { android.os.Process.getElapsedCpuTime() }.getOrDefault(-1L)

    private val power: PowerManager? by lazy { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }

    private fun thermalStatus(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return TraceSample.UNKNOWN
        return runCatching { power?.currentThermalStatus }.getOrNull() ?: TraceSample.UNKNOWN
    }

    companion object {
        /** Recorders whose player plays or buffers now: above zero, a video is playing (Playback test refuses then). */
        val playing = java.util.concurrent.atomic.AtomicInteger(0)

        /** A window shorter than this with nothing in it is dropped. */
        const val MIN_WINDOW_MS = 1_000L

        /** A trim-memory level counts for this long after it was heard. */
        const val MEMORY_STICKY_MS = 30_000L

        /** `TRIM_MEMORY_RUNNING_MODERATE` and `_CRITICAL`, spelt as numbers: the constants are deprecated from Android 14 though the levels still arrive. */
        private const val RUNNING_MODERATE = 5
        private const val RUNNING_CRITICAL = 15

        /** The trace file in the app's private folder. */
        fun fileIn(context: Context): TraceFile = TraceFile(java.io.File(context.filesDir, TraceFile.NAME))
    }
}
