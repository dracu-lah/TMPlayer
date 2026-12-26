package com.tmplayer.desktop.player

import com.tmplayer.player.EndFailure
import com.tmplayer.player.LineState
import com.tmplayer.player.VideoRun

/**
 * The desktop's side of the `Wait:` and `Video end:` lines ([VideoRun]), fed from the engine's poll
 * as [PlaybackMeter] is, so nothing is asked of mpv at the close. No title, path or name goes in.
 */
internal class DesktopVideoEnd(
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val log: (String) -> Unit,
) {

    private var run: VideoRun? = null
    private var windowFrom = 0L
    private var windowDrops: Int? = null
    private var lastDrops = 0

    /** A video is being opened. */
    @Synchronized
    fun opened() {
        end()
        run = VideoRun(now())
        windowFrom = 0L
        windowDrops = null
        lastDrops = 0
    }

    @Synchronized
    fun sample(p: MpvFormats.Props, playing: Boolean, current: () -> Boolean = { true }) {
        val video = run ?: return
        if (!current()) return
        val at = now()
        read(video, p)
        val waiting = p.bool("paused-for-cache") == true
        val ahead = p.double("demuxer-cache-duration")?.takeIf { it >= 0 }?.let { (it * 1000).toLong() }
        val speed = p.double("cache-speed")?.takeIf { it > 0 }?.toLong()
        if (speed != null) video.rateBps = speed
        val seeking = p.bool("seeking") == true
        if (seeking) video.seeked()
        if ((p.int("estimated-frame-number") ?: 0) > 0) video.picture(at)
        val shown = p.int("frame-drop-count")
        val decoded = p.int("decoder-frame-drop-count")
        if (shown != null || decoded != null) {
            val drops = (shown ?: 0) + (decoded ?: 0)
            windowDrops = (windowDrops ?: 0) + (drops - lastDrops).coerceAtLeast(0)
            lastDrops = drops
        }
        if (waiting) {
            // mpv pauses for its cache only when it has run dry, so the wait is for data.
            // No speed read is not a silent line.
            video.line = p.double("cache-speed")?.let { if (it > 0) LineState.Arriving else LineState.Silent }
            video.waitBegan(at, ahead)
        } else {
            val from = video.waitingSince
            if (from != null) video.waitEnded(at, at - from)?.let(log)
            if (!seeking) video.settled()
        }
        if (!playing || waiting) {
            windowFrom = 0L
            return
        }
        ahead?.let { video.aheadMs = it }
        if (windowFrom == 0L) {
            windowFrom = at
        } else if (at - windowFrom >= WINDOW_MS) {
            video.reading(at - windowFrom, windowDrops, null, ahead, 0)?.let(log)
            windowFrom = at
            windowDrops = null
        }
    }

    private fun read(video: VideoRun, p: MpvFormats.Props) {
        p.string("file-format")?.let { video.container = VideoRun.shortType(it.substringBefore(',')) }
        // mpv 0.41 has no video-codec-name any more.
        (p.string("video-codec-name") ?: p.string("video-format"))?.let { video.codec = it }
        p.int("video-params/w")?.takeIf { it > 0 }?.let { video.width = it }
        p.int("video-params/h")?.takeIf { it > 0 }?.let { video.height = it }
        (p.string("video-params/hw-pixelformat") ?: p.string("video-params/pixelformat"))?.let { format ->
            video.bitDepth = BIT_DEPTH.find(format)?.groupValues?.get(1)?.toIntOrNull() ?: 8
        }
        p.double("container-fps")?.takeIf { it.isFinite() && it > 0 }?.let { video.fps = it }
        p.string("hwdec-current")?.let {
            video.hardware = it != "no"
            video.decoder = if (it == "no") "software" else it
        }
        val size = p.double("file-size")?.takeIf { it > 0 }?.toLong()
        val duration = p.double("duration")?.takeIf { it > 0 }
        if (size != null) {
            video.sizeBytes = size
            if (duration != null) video.needBps = (size / duration).toLong()
        }
    }

    /** mpv gave up with [code] (its `mpv_error` number as text, or null); [key] is the sheet's words. */
    @Synchronized
    fun failed(
        code: String?,
        codec: String?,
        key: String?,
        head: ByteArray? = null,
        starved: Boolean = false,
        current: () -> Boolean = { true },
    ) {
        val video = run ?: return
        if (!current()) return
        codec?.let { video.codec = video.codec ?: it }
        head?.let { video.head = VideoRun.headWord(it) }
        video.failed(
            // mpv names a format error when the bytes never came ([TdMediaData.gaveUpOnTelegram]).
            if (starved) EndFailure.Starved else when (code?.toIntOrNull()) {
                AO_INIT_FAILED -> EndFailure.Sound
                NOTHING_TO_PLAY -> EndFailure.Decoder
                UNKNOWN_FORMAT -> EndFailure.NoExtractor
                else -> EndFailure.Other
            },
            now(),
        )
        video.shown(key ?: "other", now())
        log("Shown: ${key ?: "other"}")
        video.soFar(now(), null)?.let(log)
    }

    /** The video is over or left: its one end line. */
    @Synchronized
    fun end() {
        run?.let { video ->
            video.waitingSince?.let { from -> video.waitEnded(now(), now() - from)?.let(log) }
            video.end(now())?.let(log)
        }
        run = null
    }

    private companion object {
        const val WINDOW_MS = 5_000L

        /** mpv's `MPV_ERROR_AO_INIT_FAILED`. */
        const val AO_INIT_FAILED = -14

        /** mpv's `MPV_ERROR_NOTHING_TO_PLAY`: no decoder took any track. */
        const val NOTHING_TO_PLAY = -16

        /** mpv's `MPV_ERROR_UNKNOWN_FORMAT`. */
        const val UNKNOWN_FORMAT = -17
        val BIT_DEPTH = Regex("p0?(\\d{2})(?:le|be)?$")
    }
}
