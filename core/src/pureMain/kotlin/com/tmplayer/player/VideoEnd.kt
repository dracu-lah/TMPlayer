package com.tmplayer.player

import kotlin.math.roundToInt

/*
 * One report must be enough to say why a video stuttered, stopped or did not start: every player
 * feeds a [VideoRun], which writes a `Wait:` line per stall and one `Video end:` line per video.
 * Every value that is not known is written as `unknown`, never as zero or no. No field takes a
 * file name, a chat name, a link or an account: words are cut to [word].
 */

/** Which of Android's decoders run on the CPU, by name. */
object DecoderNames {

    /** The names a software decoder goes by: Google's reference codecs, the FFmpeg extension, libvpx and libdav1d. */
    fun isSoftware(name: String): Boolean {
        val n = name.lowercase()
        if (n.isEmpty()) return false
        return n.startsWith("c2.android.") || n.startsWith("omx.google.") || n.contains("ffmpeg") ||
            n.contains("libvpx") || n.contains("dav1d") || n.startsWith("c2.ffmpeg") || n.contains(".sw.")
    }
}

enum class EndOutcome(val word: String) {
    Played("played"),
    LeftEarly("left-early"),
    NeverStarted("never-started"),
    Stopped("stopped"),
    Refused("refused"),
}

enum class EndCause(val word: String) {
    DecoderSilent("decoder-silent"),
    DecoderError("decoder-error"),
    DecoderSlow("decoder-slow"),
    TooLarge("too-large"),
    LineWaiting("line-waiting"),
    LineDown("line-down"),
    TelegramSlow("telegram-slow"),
    PartMissing("part-missing"),
    ArchivePacked("archive-packed"),
    NotAVideo("not-a-video"),
    ContainerBroken("container-broken"),
    RenderLate("render-late"),
    Memory("memory"),
    None("none"),
    /** Something went wrong and the facts do not say what. */
    Unknown("unknown"),
}

/** What a player said went wrong, before [VideoRun] weighs it against what it counted. */
enum class EndFailure {
    Decoder,
    /** Nothing could read the container: the first bytes ([VideoRun.head]) say why. */
    NoExtractor,
    Malformed,
    PartMissing,
    ArchivePacked,
    NotAVideo,
    LineDown,
    /** Stuck while the reader waited for bytes. */
    Starved,
    TelegramSlow,
    TooLarge,
    Memory,
    /** Stuck with no word on why. */
    Stuck,
    Other,
}

enum class LineState(val word: String) {
    Arriving("arriving"),
    Silent("silent"),
    Down("down"),
    Capped("capped"),
}

enum class WaitAt(val word: String) {
    Opening("opening"),
    Seek("seek"),
    Playing("playing"),
}

enum class WaitCause(val word: String) {
    Data("data"),
    Decoder("decoder"),
    Render("render"),
    Unknown("unknown"),
}

private const val DROP_WINDOW_MS = 5_000L

/** One stall. Null is "not measured". */
data class Wait(
    val at: WaitAt,
    val forMs: Long,
    val bufferedMs: Long? = null,
    val readWaitMs: Long? = null,
    val line: LineState? = null,
    val rateBps: Long? = null,
    val needBps: Long? = null,
    val drops: Int? = null,
    val underruns: Int? = null,
    val hardware: Boolean? = null,
    /** Whether the clock or the frames moved while waiting. */
    val moving: Boolean? = null,
) {

    fun cause(): WaitCause {
        val buffered = bufferedMs ?: return WaitCause.Unknown
        val read = readWaitMs ?: return WaitCause.Unknown
        if (forMs <= 0 || buffered < 0 || read < 0) return WaitCause.Unknown
        val waited = read >= forMs / 2
        if (buffered < StutterVerdict.FED_BUFFER_MS) return if (waited) WaitCause.Data else WaitCause.Unknown
        if (waited) return WaitCause.Unknown
        // 15 or more in 5 s: a long reading with a few drops is not a decoder that fell behind.
        val dropped = (drops ?: 0) * DROP_WINDOW_MS >= StutterVerdict.MIN_DROPPED_FRAMES * maxOf(forMs, DROP_WINDOW_MS)
        if (moving == false || dropped) return WaitCause.Decoder
        if (moving == true && drops == 0 && (underruns ?: 0) > 0) return WaitCause.Render
        return WaitCause.Unknown
    }

    fun line(): String = "Wait: cause=${cause().word} for=${forMs}ms at=${at.word} " +
        "buffered=${bufferedMs.ms()} readWait=${readWaitMs.ms()} line=${line?.word ?: UNKNOWN} " +
        "rate=${rate(rateBps)} need=${rate(needBps)} drops=${drops ?: UNKNOWN} decoder=${decoderKind(hardware)}"
}

/**
 * One video from the press to the leave. A hop to another decoder or engine stays in the same run.
 * Not thread safe: a player calls it from the one thread it keeps.
 */
class VideoRun(private val startedAtMs: Long) {

    var container: String? = null
    var codec: String? = null
    var bitDepth: Int? = null
    var width: Int? = null
    var height: Int? = null
    var fps: Double? = null
    var parts: Int? = null
    var decoder: String? = null
    var hardware: Boolean? = null
    /** Frames the decoder gave; null when the player does not count them. */
    var frames: Long? = null
    var aheadMs: Long? = null
    var line: LineState? = null
    var rateBps: Long? = null
    var needBps: Long? = null
    var head: String? = null
    var sizeBytes: Long? = null
    /** The name's ending alone, `mkv` or `001`, never the name. */
    var ending: String? = null
    var finished = false
    /** False when the player cannot say whether a picture came up. */
    var countsPicture = true

    private var firstPictureMs: Long? = null
    private var playedMs: Long? = null
    private var droppedFrames = 0L
    private var hops = 0
    private var shown: String? = null
    private var failure: EndFailure? = null
    private var failedAtMs: Long? = null
    private var ended = false

    private var waitStartedAt: Long? = null
    private var waitingAt = WaitAt.Opening
    private var waitBuffered: Long? = null
    private var seeked = false
    private var waitLines = 0
    private val count = IntArray(WaitCause.entries.size)
    private val spent = LongArray(WaitCause.entries.size)
    /** Data and decoder waits before the first picture, which the totals leave out. */
    private var openingDataMs = 0L

    val pictureSeen: Boolean get() = firstPictureMs != null
    val failed: EndFailure? get() = failure

    /** The first frame is on the screen; answers the time it took, the first time only. */
    fun picture(nowMs: Long): Long? {
        if (firstPictureMs != null) return null
        val took = (nowMs - startedAtMs).coerceAtLeast(0L)
        firstPictureMs = took
        return took
    }

    /** The viewer (or the player) moved: the wait that follows is a seek's, not a rebuffer. */
    fun seeked() {
        if (pictureSeen) seeked = true
    }

    fun waitBegan(nowMs: Long, bufferedMs: Long?) {
        if (waitStartedAt != null) return
        waitStartedAt = nowMs
        waitBuffered = bufferedMs?.takeIf { it >= 0 }
        waitingAt = when {
            !pictureSeen && playedMs == null -> WaitAt.Opening
            seeked -> WaitAt.Seek
            else -> WaitAt.Playing
        }
    }

    val waitingSince: Long? get() = waitStartedAt

    /** The wait is over; answers its line when it was long enough to write. */
    fun waitEnded(nowMs: Long, readWaitMs: Long?): String? {
        val from = waitStartedAt ?: return null
        waitStartedAt = null
        seeked = false
        val forMs = (nowMs - from).coerceAtLeast(0L)
        if (forMs < MIN_WAIT_MS) return null
        return note(
            Wait(
                at = waitingAt, forMs = forMs, bufferedMs = waitBuffered, readWaitMs = readWaitMs?.coerceAtMost(forMs),
                line = line, rateBps = rateBps, needBps = needBps, drops = 0, hardware = hardware, moving = false,
            ),
        )
    }

    /**
     * A reading of [intervalMs] of play: frames dropped and underruns in it. A heavy drop with a fed
     * buffer and a quiet reader is a decoder wait, a sound underrun with the clock moving a render one.
     */
    fun reading(intervalMs: Long, dropped: Int, underruns: Int, bufferedMs: Long?, readWaitMs: Long?): String? {
        if (intervalMs <= 0) return null
        playedMs = (playedMs ?: 0L) + intervalMs
        droppedFrames += dropped.coerceAtLeast(0)
        bufferedMs?.let { aheadMs = it }
        if (dropped < StutterVerdict.MIN_DROPPED_FRAMES && underruns <= 0) return null
        val wait = Wait(
            at = WaitAt.Playing, forMs = intervalMs, bufferedMs = bufferedMs, readWaitMs = readWaitMs, line = line,
            rateBps = rateBps, needBps = needBps, drops = dropped, underruns = underruns, hardware = hardware, moving = true,
        )
        return if (wait.cause() == WaitCause.Unknown) null else note(wait)
    }

    private fun note(wait: Wait): String? {
        val cause = wait.cause()
        if (wait.at == WaitAt.Playing) {
            count[cause.ordinal]++
            spent[cause.ordinal] += wait.forMs
        } else if (cause == WaitCause.Data && wait.at == WaitAt.Opening) {
            openingDataMs += wait.forMs
        }
        return if (waitLines++ < MAX_WAIT_LINES) wait.line() else null
    }

    fun hop() {
        hops++
    }

    /** The error or slow sheet said [key], a catalog key, never its text. */
    fun shown(key: String, nowMs: Long) {
        shown = word(key)
        if (failedAtMs == null) failedAtMs = nowMs
    }

    fun failed(kind: EndFailure, nowMs: Long) {
        // A later, vaguer word does not replace a clear one.
        if (failure != null && (kind == EndFailure.Other || kind == EndFailure.Stuck)) return
        failure = kind
        if (failedAtMs == null) failedAtMs = nowMs
    }

    /** It plays again: what failed on the way is behind it. */
    fun recovered() {
        failure = null
        failedAtMs = null
        shown = null
    }

    /** Takes what a trace's facts ([TraceFacts]) say about the video and its decoder. */
    fun facts(facts: Map<String, String>) {
        facts["fmt.container"]?.let { container = shortType(it) }
        facts["fmt.codecs"]?.takeIf { it.isNotBlank() }?.let { codec = shortType(it) }
        facts["fmt.depth"]?.toIntOrNull()?.takeIf { it > 0 }?.let { bitDepth = it }
        facts["fmt.fps"]?.toDoubleOrNull()?.takeIf { it > 0 }?.let { fps = it }
        facts["fmt.size"]?.split('x')?.let { size ->
            val w = size.getOrNull(0)?.toIntOrNull() ?: 0
            val h = size.getOrNull(1)?.toIntOrNull() ?: 0
            if (w > 0 && h > 0) {
                width = w
                height = h
            }
        }
        facts["dec.name"]?.takeIf { it.isNotBlank() }?.let {
            decoder = it
            hardware = !DecoderNames.isSoftware(it)
        }
        facts["cnt.rendered"]?.toLongOrNull()?.let { frames = it }
    }

    fun outcome(nowMs: Long): EndOutcome {
        val started = pictureSeen || (!countsPicture && (playedMs ?: 0L) > 0)
        val failed = failure
        if (!started) {
            return when {
                failed == EndFailure.PartMissing || failed == EndFailure.ArchivePacked ||
                    failed == EndFailure.NotAVideo || failed == EndFailure.TooLarge -> EndOutcome.Refused
                failed != null || shown != null -> EndOutcome.NeverStarted
                after(nowMs) < NEVER_AFTER_MS || !countsPicture -> EndOutcome.LeftEarly
                else -> EndOutcome.NeverStarted
            }
        }
        return when {
            failed != null || shown != null -> EndOutcome.Stopped
            finished || (playedMs ?: after(nowMs)) >= PLAYED_MS -> EndOutcome.Played
            else -> EndOutcome.LeftEarly
        }
    }

    fun cause(nowMs: Long): EndCause {
        val fourK = (width ?: 0) >= FOUR_K_WIDTH
        val software = hardware == false
        val dataMs = spent[WaitCause.Data.ordinal] + openingDataMs
        val decoderMs = spent[WaitCause.Decoder.ordinal]
        val renderMs = spent[WaitCause.Render.ordinal]
        val starvedByWaits = dataMs > 0 && dataMs >= decoderMs
        val noFrame = !pictureSeen && countsPicture && (frames ?: 0L) == 0L
        fun byLine() = when (line) {
            LineState.Down -> EndCause.LineDown
            LineState.Capped -> EndCause.TelegramSlow
            else -> EndCause.LineWaiting
        }
        when (failure) {
            EndFailure.PartMissing -> return EndCause.PartMissing
            EndFailure.ArchivePacked -> return EndCause.ArchivePacked
            EndFailure.NotAVideo -> return EndCause.NotAVideo
            EndFailure.TooLarge -> return EndCause.TooLarge
            EndFailure.Memory -> return EndCause.Memory
            EndFailure.LineDown -> return EndCause.LineDown
            EndFailure.TelegramSlow -> return EndCause.TelegramSlow
            EndFailure.Starved -> return byLine()
            EndFailure.Malformed -> return EndCause.ContainerBroken
            EndFailure.NoExtractor -> return when (head) {
                "zip", "rar", "7z" -> EndCause.ArchivePacked
                "other" -> EndCause.NotAVideo
                "video" -> EndCause.ContainerBroken
                else -> EndCause.Unknown
            }
            EndFailure.Decoder -> return if (software && fourK) EndCause.TooLarge else EndCause.DecoderError
            EndFailure.Stuck -> return when {
                software && fourK -> EndCause.TooLarge
                starvedByWaits -> byLine()
                noFrame -> EndCause.DecoderSilent
                pictureSeen -> EndCause.DecoderSlow
                else -> EndCause.Unknown
            }
            EndFailure.Other, null -> Unit
        }
        if (!pictureSeen && countsPicture) {
            val ahead = aheadMs
            return when {
                line == LineState.Down -> EndCause.LineDown
                starvedByWaits -> byLine()
                after(nowMs) < NEVER_AFTER_MS && failure == null && shown == null -> EndCause.None
                software && fourK -> EndCause.TooLarge
                ahead != null && ahead >= StutterVerdict.FED_BUFFER_MS && noFrame -> EndCause.DecoderSilent
                else -> EndCause.Unknown
            }
        }
        val minutes = (playedMs ?: 0L).coerceAtLeast(StutterVerdict.MIN_WINDOW_MS) / 60_000.0
        val dropsPerMin = droppedFrames / minutes
        val dropping = droppedFrames >= StutterVerdict.MIN_DROPPED_FRAMES && dropsPerMin >= StutterVerdict.MIN_DROPS_PER_MIN
        return when {
            starvedByWaits && dataMs >= renderMs -> byLine()
            decoderMs > 0 && decoderMs >= renderMs -> EndCause.DecoderSlow
            dropping && (software || dropsPerMin >= StutterVerdict.DECODER_HEAVY_DROPS_PER_MIN) -> EndCause.DecoderSlow
            renderMs > 0 || dropping -> EndCause.RenderLate
            failure != null || shown != null -> EndCause.Unknown
            !countsPicture && playedMs == null -> EndCause.Unknown
            else -> EndCause.None
        }
    }

    private fun after(nowMs: Long): Long = ((failedAtMs ?: nowMs) - startedAtMs).coerceAtLeast(0L)

    /** The end line, once: null when it has been written. */
    fun end(nowMs: Long): String? {
        if (ended) return null
        ended = true
        // A wait still going on is the one the viewer gave up on.
        val from = waitStartedAt
        if (from != null && !pictureSeen) waitEnded(failedAtMs ?: nowMs, null)
        val size = if (width != null && height != null) "${width}x$height" else UNKNOWN
        val file = listOf(
            container?.let(::word) ?: UNKNOWN,
            codec?.let(::word) ?: UNKNOWN,
            bitDepth?.let { "${it}bit" } ?: UNKNOWN,
            size,
            fps?.let { it.roundToInt().toString() } ?: UNKNOWN,
        ).joinToString("/")
        val first = when {
            firstPictureMs != null -> seconds(firstPictureMs!!)
            countsPicture -> "none"
            else -> UNKNOWN
        }
        val extra = buildString {
            head?.let { append(" head=").append(word(it)) }
            sizeBytes?.takeIf { it > 0 }?.let { append(" size=").append(it / MB).append("MB") }
            ending?.let { append(" ending=").append(word(it)) }
        }
        val waits = WaitCause.entries.filter { it == WaitCause.Data || it == WaitCause.Decoder || count[it.ordinal] > 0 }
            .joinToString(" ") { "${it.word}=${count[it.ordinal]}/${seconds(spent[it.ordinal])}" }
        return "Video end: outcome=${outcome(nowMs).word} cause=${cause(nowMs).word} after=${seconds(after(nowMs))} " +
            "file=$file parts=${parts ?: UNKNOWN} decoder=${decoder?.let(::word) ?: UNKNOWN} ${decoderKind(hardware)} " +
            "first=$first frames=${frames ?: UNKNOWN} dropped=${if (playedMs == null) UNKNOWN else droppedFrames.toString()} " +
            "ahead=${aheadMs?.let(::seconds) ?: UNKNOWN} line=${line?.word ?: UNKNOWN} rate=${rate(rateBps)} " +
            "need=${rate(needBps)} hops=$hops seen=${shown ?: "nothing"}$extra waits: $waits"
    }

    companion object {
        /** The log tag of both lines: kept on a stable build too. */
        const val LOG_TAG = "tm-video"

        /** A shorter stall is not worth a line. */
        const val MIN_WAIT_MS = 1_000L

        /** A video that stalls all evening must not push everything else out of the log. */
        const val MAX_WAIT_LINES = 20

        /** No picture after this long is a video that did not start, not one left at once. */
        const val NEVER_AFTER_MS = 8_000L
        const val PLAYED_MS = 60_000L
        private const val FOUR_K_WIDTH = 3_200
        private const val MB = 1024L * 1024L

        /** The first bytes as one word: `video`, `zip`, `rar`, `7z` or `other`; null when there are too few. */
        fun headWord(head: ByteArray): String? {
            if (head.size < 8) return null
            return when (com.tmplayer.data.ArchiveSniff.kind(head)) {
                com.tmplayer.data.ArchiveSniff.Kind.Rar4, com.tmplayer.data.ArchiveSniff.Kind.Rar5 -> "rar"
                com.tmplayer.data.ArchiveSniff.Kind.Zip -> "zip"
                com.tmplayer.data.ArchiveSniff.Kind.SevenZip -> "7z"
                null -> if (com.tmplayer.data.ArchiveSniff.videoHead(head)) "video" else "other"
            }
        }

        /** The ending of [name] alone, short and plain; null when it has none. */
        fun endingOf(name: String?): String? = name?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it.length in 1..5 && it.all { c -> c in 'a'..'z' || c in '0'..'9' } }

        /** `video/x-matroska` as `mkv`, `video/av01` as `av01`, `hvc1.2.4` as `hvc1`. */
        fun shortType(raw: String): String? {
            val tail = raw.substringAfterLast('/').removePrefix("x-").substringBefore('.').lowercase()
            val name = when (tail) {
                "matroska" -> "mkv"
                "mp2t" -> "ts"
                "quicktime" -> "mov"
                else -> tail
            }
            return name.takeIf { it.isNotBlank() }
        }
    }
}

private const val UNKNOWN = "unknown"
private const val MAX_WORD = 48

/** A machine word only: no spaces, no `@`, no slashes, so no name or link fits. */
private fun word(raw: String): String = buildString {
    for (c in raw) {
        if (length >= MAX_WORD) break
        append(if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '.' || c == '-' || c == '_' || c == ',') c else '_')
    }
}.ifEmpty { UNKNOWN }

private fun Long?.ms(): String = if (this == null) UNKNOWN else "${this}ms"

private fun decoderKind(hardware: Boolean?): String = when (hardware) {
    true -> "hw"
    false -> "sw"
    null -> UNKNOWN
}

private fun seconds(ms: Long): String = "${ms / 1000}.${ms % 1000 / 100}s"

/** Bytes a second as `1.1MB/s`; null or nothing measured is unknown. */
private fun rate(bps: Long?): String = if (bps == null || bps <= 0) UNKNOWN else {
    val tenths = (bps.coerceAtMost(TraceLimits.MAX_SPEED_BPS) + 50_000) / 100_000
    "${tenths / 10}.${tenths % 10}MB/s"
}
