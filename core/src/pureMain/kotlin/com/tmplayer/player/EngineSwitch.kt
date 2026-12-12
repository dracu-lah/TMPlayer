package com.tmplayer.player

import com.tmplayer.data.PlayerEngine

/**
 * What the viewer picked for a video in the player's engine popover (T9), MX Player's HW and SW:
 * [Hardware] is ExoPlayer on the device's decoder, [Software] ExoPlayer with the app's FFmpeg video
 * decoder first. No pick is Auto. libVLC, libmpv and the system's own MediaPlayer are picks only in
 * a build with them (`-PtmVlc=true`); elsewhere a stored one reads as Auto ([EngineSwitch.kept]).
 *
 * [key] is what is stored; [chip] the short label the player's chip shows ("HW", "SW", "VLC"; a
 * technical abbreviation, the same in every language, as MX Player's is).
 */
enum class EnginePick(val key: String, val engine: PlayerEngine, val software: Boolean, val chip: String) {
    Hardware("hw", PlayerEngine.ExoPlayer, false, "HW"),
    Software("sw", PlayerEngine.ExoPlayer, true, "SW"),
    Vlc("vlc", PlayerEngine.Vlc, false, "VLC"),
    Mpv("mpv", PlayerEngine.Mpv, false, "MPV"),
    System("system", PlayerEngine.System, false, "SYS"),
    ;

    companion object {
        /** The pick stored as [stored] (any case, spaces aside), or null for anything else. */
        fun from(stored: String?): EnginePick? {
            val clean = stored?.trim()?.lowercase()?.takeIf { it.length in 1..12 } ?: return null
            return entries.firstOrNull { it.key == clean }
        }

        /** The pick that names what plays: [engine], with the FFmpeg video decoder first ([software]) on ExoPlayer. */
        fun of(engine: PlayerEngine, software: Boolean): EnginePick = when (engine) {
            PlayerEngine.ExoPlayer -> if (software) Software else Hardware
            PlayerEngine.Vlc -> Vlc
            PlayerEngine.Mpv -> Mpv
            PlayerEngine.System -> System
        }
    }
}

/**
 * The engine picked per video (T9): one bounded line of `<chat>_<message>=<pick>` pairs, newest
 * last, at most [MAX] (the oldest go first). A device fact: never synced, left out of backups.
 *
 * The line comes from the app's own settings file, which another build or a damaged disk may have
 * written: [decode] skips every entry it cannot read and keeps the rest, and never throws.
 */
class EnginePicks private constructor(private val picks: LinkedHashMap<String, EnginePick>) {

    val size: Int get() = picks.size

    /** The pick for the video [key] ([com.tmplayer.data.ProgressKeys.of]), or null for none. */
    fun pickFor(key: String): EnginePick? = picks[key]

    /** With [key] picked as [pick], moved to the newest; null takes the video's pick away. */
    fun with(key: String, pick: EnginePick?): EnginePicks {
        if (!VideoKeys.valid(key)) return this
        val next = LinkedHashMap(picks)
        next.remove(key)
        if (pick != null) next[key] = pick
        while (next.size > MAX) next.remove(next.keys.first())
        return EnginePicks(next)
    }

    /** As stored: `-100123_45=sw;77_12=vlc`. */
    fun encode(): String = picks.entries.joinToString(";") { "${it.key}=${it.value.key}" }

    companion object {
        /** Videos remembered: enough for a season binge on every device, small enough for one setting. */
        const val MAX = 300

        val None = EnginePicks(LinkedHashMap())

        fun decode(stored: String?): EnginePicks {
            if (stored.isNullOrBlank() || stored.length > MAX * 64) return None
            val picks = LinkedHashMap<String, EnginePick>()
            for (part in stored.split(';')) {
                val key = part.substringBefore('=', "").trim()
                val pick = EnginePick.from(part.substringAfter('=', "")) ?: continue
                if (!VideoKeys.valid(key)) continue
                picks.remove(key)
                picks[key] = pick
            }
            while (picks.size > MAX) picks.remove(picks.keys.first())
            return EnginePicks(picks)
        }
    }
}

/**
 * A bounded set of video keys, newest last (T9's `lag_quiet`: the videos whose lag offer was
 * dismissed). Same rules as [EnginePicks]: at most [MAX], a bad entry skipped, never throws.
 */
class VideoKeySet private constructor(private val keys: LinkedHashSet<String>) {

    val size: Int get() = keys.size

    operator fun contains(key: String): Boolean = key in keys

    fun plus(key: String): VideoKeySet {
        if (!VideoKeys.valid(key)) return this
        val next = LinkedHashSet(keys)
        next.remove(key)
        next.add(key)
        while (next.size > MAX) next.remove(next.first())
        return VideoKeySet(next)
    }

    fun encode(): String = keys.joinToString(";")

    companion object {
        const val MAX = 300
        val None = VideoKeySet(LinkedHashSet())

        fun decode(stored: String?): VideoKeySet {
            if (stored.isNullOrBlank() || stored.length > MAX * 48) return None
            val keys = LinkedHashSet<String>()
            for (part in stored.split(';')) {
                val key = part.trim()
                if (!VideoKeys.valid(key)) continue
                keys.remove(key)
                keys.add(key)
            }
            while (keys.size > MAX) keys.remove(keys.first())
            return VideoKeySet(keys)
        }
    }
}

/** The video keys [EnginePicks] and [VideoKeySet] keep: `<chat>_<message>`, both whole numbers. */
object VideoKeys {
    private val pattern = Regex("-?[0-9]{1,20}_[0-9]{1,20}")

    fun valid(key: String): Boolean = key.length <= 42 && pattern.matches(key)
}

/**
 * What an engine can do in TMPlayer (T9), for the engine sheet's detail lines and the matrix in
 * docs/ARCHITECTURE.md. "Device" values depend on the TV or phone; these say what the engine
 * passes on.
 */
data class EngineCaps(
    /** The app's own subtitle look (size, colour, lift, the style sheet); false: the engine draws them itself. */
    val appSubtitles: Boolean,
    /** Any subtitles at all. */
    val subtitles: Boolean,
    val audioTracks: Boolean,
    val speed: Boolean,
    /** HDR10 passed to the screen where the device shows it. */
    val hdr: Boolean,
    val dolbyVision: Boolean,
    val passthrough: Boolean,
    /** A video in pieces, the 3D view, the picture turn, the remedy ladder and the stutter report. */
    val exoExtras: Boolean,
    /** Reads a video still downloading only through the loopback stream (a size known, saving allowed). */
    val needsLoopback: Boolean,
) {
    companion object {
        fun of(pick: EnginePick): EngineCaps = when (pick) {
            EnginePick.Hardware -> EngineCaps(true, true, true, true, hdr = true, dolbyVision = true, passthrough = true, exoExtras = true, needsLoopback = false)
            EnginePick.Software -> EngineCaps(true, true, true, true, hdr = false, dolbyVision = false, passthrough = true, exoExtras = true, needsLoopback = false)
            EnginePick.Vlc -> EngineCaps(false, true, true, true, hdr = true, dolbyVision = false, passthrough = true, exoExtras = false, needsLoopback = true)
            EnginePick.Mpv -> EngineCaps(false, true, true, true, hdr = true, dolbyVision = false, passthrough = false, exoExtras = false, needsLoopback = true)
            EnginePick.System -> EngineCaps(false, false, true, true, hdr = true, dolbyVision = true, passthrough = false, exoExtras = false, needsLoopback = true)
        }
    }
}

/** Why a line of the engine sheet cannot be picked for this video. */
enum class EngineBlock {
    /** This build does not carry the engine (F-Droid, or a build without it). */
    NotInBuild,

    /** The engine's library is not for this processor (libmpv is 64-bit ARM only) or failed to load here. */
    NotOnDevice,

    /** A video in pieces, a cast, the 3D view or a turned picture: only ExoPlayer draws those. */
    ExoOnly,

    /** Still downloading from a chat that does not allow saving, or of unknown size: no loopback stream. */
    NoStream,
}

/** One line of the engine sheet: [pick], ticked when [playing], greyed with [block] when it cannot be picked. */
data class EngineOption(val pick: EnginePick, val playing: Boolean, val block: EngineBlock?, val crashedHere: Boolean = false)

/** What the engine sheet is drawn from: what this build and device have and what the video allows. */
data class EngineSheetFacts(
    val playing: EnginePick,
    val vlcInBuild: Boolean,
    val vlcOnDevice: Boolean,
    val mpvInBuild: Boolean,
    val mpvOnDevice: Boolean,
    /** The system's MediaPlayer is offered: only in a build with the other engines (`-PtmVlc=true`). */
    val systemInBuild: Boolean = vlcInBuild,
    /** A video in pieces, a cast, the 3D view or a turned picture. */
    val exoOnly: Boolean = false,
    /** The loopback stream can serve this video (downloaded, or a size known in a chat that allows saving). */
    val streamable: Boolean = true,
    /** Engines that crashed natively here ([EngineCrashes.AUTOMATIC_LIMIT] or more). */
    val crashed: Set<PlayerEngine> = emptySet(),
)

/** The engine sheet's rules (T9). Pure, so the sheet and the selector agree in one test. */
object EngineSwitch {

    /** Every engine, in the sheet's order, each with whether it can be picked for this video. */
    fun options(facts: EngineSheetFacts): List<EngineOption> = EnginePick.entries.map { pick ->
        EngineOption(pick, playing = pick == facts.playing, block = blockOf(pick, facts), crashedHere = pick.engine in facts.crashed)
    }

    private fun blockOf(pick: EnginePick, facts: EngineSheetFacts): EngineBlock? {
        when (pick) {
            EnginePick.Hardware, EnginePick.Software -> return null
            EnginePick.Vlc -> {
                if (!facts.vlcInBuild) return EngineBlock.NotInBuild
                if (!facts.vlcOnDevice) return EngineBlock.NotOnDevice
            }
            EnginePick.Mpv -> {
                if (!facts.mpvInBuild) return EngineBlock.NotInBuild
                if (!facts.mpvOnDevice) return EngineBlock.NotOnDevice
            }
            EnginePick.System -> if (!facts.systemInBuild) return EngineBlock.NotInBuild
        }
        if (facts.exoOnly) return EngineBlock.ExoOnly
        if (!facts.streamable) return EngineBlock.NoStream
        return null
    }

    /**
     * The engine popover's lines, in order: Auto (null), HW and SW always, then each other engine
     * this build has and this video can use now. Without the other engines (`-PtmVlc` off, the
     * default) that is the three lines and nothing else.
     */
    fun popover(facts: EngineSheetFacts): List<EnginePick?> =
        listOf(null, EnginePick.Hardware, EnginePick.Software) +
            options(facts).filter { it.pick.engine != PlayerEngine.ExoPlayer && it.block == null }.map { it.pick }

    /**
     * A stored pick as this build reads it: HW and SW always, another engine only when the build
     * has the other engines ([sideEngines]); else Auto (null), so a VLC, mpv or system player pick
     * saved by an older version plays in Auto rather than on a fixed fallback.
     */
    fun kept(pick: EnginePick?, sideEngines: Boolean): EnginePick? =
        pick?.takeIf { it.engine == PlayerEngine.ExoPlayer || sideEngines }
}

/**
 * The engine chip's words: the pick when one is forced for the video ("HW", "SW", or another
 * engine's), else [auto] and what decodes the picture now ("Auto HW", "Auto SW").
 */
object EngineChip {
    fun label(pick: EnginePick?, playing: EnginePick, auto: String): String = pick?.chip ?: "$auto ${playing.chip}"
}

/**
 * The lag offer's watch (T9): "Choppy? Try software decoder" once, after sustained dropped frames
 * or a stall while a picture plays on the device decoder. Pure: the player feeds it a sample a
 * second with its own clock, the test a fake one.
 *
 * - Dropped frames: [DROPS_PER_WINDOW] or more in a [WINDOW_MS] window, in [WINDOWS] windows in a
 *   row. One bad second (a seek, a scene cut) is not lag.
 * - A stall: playing, ready and not buffering while the position stands still for [STALL_MS].
 *   Buffering is the line's fault, not the decoder's, and is never a reason.
 * - Quiet for [SEEK_QUIET_MS] after a seek or a start, while hidden or paused, on software, once
 *   it has fired, and for a video the viewer dismissed it on ([quiet]).
 */
class LagWatch(private val quiet: Boolean = false) {

    var fired: Boolean = false
        private set

    private var windowStart = -1L
    private var windowDropsAtStart = 0L
    private var badWindows = 0
    private var stillSince = -1L
    private var lastPosition = Long.MIN_VALUE
    private var quietUntil = 0L

    /** A seek or a new start: the counts begin again after [SEEK_QUIET_MS]. */
    fun seeked(nowMs: Long) {
        quietUntil = nowMs + SEEK_QUIET_MS
        windowStart = -1L
        badWindows = 0
        stillSince = -1L
        lastPosition = Long.MIN_VALUE
    }

    /**
     * One sample. [droppedTotal] is the decoder's running count of dropped frames. True exactly
     * once: the moment to raise the offer.
     */
    fun sample(
        nowMs: Long,
        positionMs: Long,
        droppedTotal: Long,
        playing: Boolean,
        ready: Boolean,
        buffering: Boolean,
        hidden: Boolean,
        software: Boolean,
    ): Boolean {
        if (fired || quiet) return false
        val watching = playing && ready && !buffering && !hidden && !software && nowMs >= quietUntil
        if (!watching) {
            windowStart = -1L
            stillSince = -1L
            lastPosition = Long.MIN_VALUE
            if (!playing || hidden || software) badWindows = 0
            return false
        }
        // The stall: the position standing still while everything says it plays.
        if (positionMs != lastPosition) {
            lastPosition = positionMs
            stillSince = nowMs
        } else if (stillSince >= 0 && nowMs - stillSince >= STALL_MS) {
            return fire()
        }
        // The dropped frames, by windows.
        if (windowStart < 0 || droppedTotal < windowDropsAtStart) {
            windowStart = nowMs
            windowDropsAtStart = droppedTotal
            return false
        }
        if (nowMs - windowStart >= WINDOW_MS) {
            val dropped = droppedTotal - windowDropsAtStart
            badWindows = if (dropped >= DROPS_PER_WINDOW) badWindows + 1 else 0
            windowStart = nowMs
            windowDropsAtStart = droppedTotal
            if (badWindows >= WINDOWS) return fire()
        }
        return false
    }

    private fun fire(): Boolean {
        fired = true
        return true
    }

    companion object {
        const val WINDOW_MS = 10_000L
        const val DROPS_PER_WINDOW = 30L
        const val WINDOWS = 2
        const val STALL_MS = 4_000L
        const val SEEK_QUIET_MS = 3_000L

        /** How long the toast stays up: long enough to read and reach with the remote. */
        const val TOAST_MS = 12_000L
    }
}
