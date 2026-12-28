package com.tmplayer.desktop.os

import androidx.compose.ui.awt.ComposeWindow
import org.jetbrains.skia.Canvas
import org.jetbrains.skiko.SkikoRenderDelegate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * How the app's own screens did, for the log: frames drawn, frames late while moving, event thread
 * stalls and how long a page took to draw its first frame, by kind of page and never by name.
 * Nothing is written while nothing is drawn. Times are passed in, in milliseconds.
 */
internal class WindowMeter(private val maxLines: Int = MAX_LINES) {
    private class Tally {
        var frames = 0
        var moving = 0
        var late = 0
        var longest = 0L
        var stalls = 0
        var open = 0L
    }

    private val pages = LinkedHashMap<String, Tally>()
    private var page = "unknown"
    private var lastFrame: Long? = null
    private var openedAt: Long? = null
    private var since: Long? = null
    private var written = 0
    private var stalledAt: Long? = null
    private var stalledFor = 0L
    private var hz = DEFAULT_HZ

    /** The display's rate, which says how soon the next frame of a moving picture is due. */
    @Synchronized
    fun rate(now: Double?) {
        hz = now?.takeIf { it.isFinite() && it in 20.0..1000.0 } ?: DEFAULT_HZ
    }

    @Synchronized
    fun page(name: String, now: Long) {
        if (name == page) return
        // The first page is the app's start, not a press.
        openedAt = now.takeIf { page != "unknown" }
        page = name
        lastFrame = null
    }

    @Synchronized
    fun frame(now: Long) {
        val tally = tally(now)
        tally.frames++
        stalledAt?.let { if (now - it < WATCH_AFTER) stalled(tally, stalledFor) }
        stalledAt = null
        openedAt?.let { pressed ->
            val took = now - pressed
            if (took in 0..LONGEST_BELIEVED) tally.open = maxOf(tally.open, took)
            openedAt = null
        }
        // The player's frames are the video's, which keeps its own time (PlaybackMeter).
        val gap = lastFrame?.let { now - it }
        if (page != PLAYER && gap != null && gap in 1 until MOVING_GAP) {
            tally.moving++
            if (gap > 1500.0 / hz) tally.late++
        }
        lastFrame = now
    }

    /**
     * The event thread took [ms] to answer one ping. A stall with nothing drawn lately (a press
     * after a quiet spell) is kept until a frame follows it, and dropped when none does.
     */
    @Synchronized
    fun answered(ms: Long, now: Long) {
        if (ms < 0 || ms > LONGEST_BELIEVED) return
        if (lastFrame?.let { now - it < WATCH_AFTER } == true) {
            stalled(tally(now), ms)
        } else if (ms > STALL) {
            stalledAt = now
            stalledFor = ms
        }
    }

    private fun stalled(tally: Tally, ms: Long) {
        tally.longest = maxOf(tally.longest, ms)
        if (ms > STALL) tally.stalls++
    }

    /** The last minute's line once it is over, or null. */
    @Synchronized
    fun line(now: Long): String? = since?.takeIf { now - it >= PERIOD }?.let { flush() }

    /** What has been measured since the last line, when it is enough to say anything. */
    @Synchronized
    fun flush(): String? {
        val worth = pages.values.sumOf { it.frames } >= FEW_FRAMES || pages.values.any { it.stalls > 0 }
        if (!worth || written >= maxLines) {
            if (written >= maxLines) pages.clear()
            return null
        }
        written++
        val parts = pages.entries.joinToString("; ") { (name, t) ->
            val slow = if (t.moving > 0) "${t.late * 100 / t.moving}%" else "none moving"
            val open = if (t.open > 0) " open=${t.open}ms" else ""
            "$name frames=${t.frames} slow=$slow stall=${t.longest}ms over100=${t.stalls}$open"
        }
        pages.clear()
        since = null
        return "Screens at ${hz.toInt()} Hz: $parts"
    }

    private fun tally(now: Long): Tally {
        if (since == null) since = now
        return pages.getOrPut(page) { Tally() }
    }

    /** [inner] as it was, then [drawn]; nothing [drawn] throws reaches Skiko or stops the drawing. */
    internal class Metered(private val inner: SkikoRenderDelegate, private val drawn: (startedMs: Long) -> Unit) : SkikoRenderDelegate {
        override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) {
            val started = System.nanoTime() / 1_000_000
            inner.onRender(canvas, width, height, nanoTime)
            val _ = runCatching { drawn(started) }
        }
    }

    /** One ping of the event thread at a time, so a long stall is counted once. */
    internal class Ping {
        private var sentAt: Long? = null
        private var ticked: Long? = null
        private var slept = false

        /** Called every [TICK] ms; true when a ping is to be posted now. */
        @Synchronized
        fun tick(now: Long, watch: Boolean): Boolean {
            // Ticks far apart are a computer that slept, or a process that was stopped.
            if (ticked?.let { now - it > ASLEEP } == true) slept = true
            ticked = now
            if (!watch || sentAt != null) return false
            sentAt = now
            slept = false
            return true
        }

        /** How long the ping took, or null when the computer slept meanwhile. */
        @Synchronized
        fun answered(now: Long): Long? {
            val sent = sentAt ?: return null
            sentAt = null
            return (now - sent).takeUnless { slept || ticked?.let { now - it > ASLEEP } == true }
        }
    }

    /** The meter on [window]: it counts what Skiko draws and never asks for a frame itself. */
    internal class Watch(private val meter: WindowMeter, private val log: (String) -> Unit) : AutoCloseable {
        private val ticker = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "window-meter").apply { isDaemon = true }
        }

        fun page(name: String) = meter.page(name, now())

        /** [drawn] hears of every frame too, with when its drawing began (Fast mode's frame watch). */
        fun start(window: ComposeWindow, drawn: (startedMs: Long) -> Unit = {}) {
            runCatching {
                val layer = RenderCheck.skiaLayer(window) ?: return@runCatching
                val inner = layer.renderDelegate ?: return@runCatching
                layer.renderDelegate = Metered(inner) { started ->
                    meter.frame(now())
                    drawn(started)
                }
            }
            val ping = Ping()
            var ticks = 0
            val _ = ticker.scheduleWithFixedDelay({
                // Nothing here may end the schedule.
                val _ = runCatching {
                    val at = now()
                    if (ticks++ % (1000 / TICK).toInt() == 0) meter.rate(RenderCheck.displayHz())
                    val shown = window.isShowing && window.extendedState and java.awt.Frame.ICONIFIED == 0
                    if (ping.tick(at, shown)) {
                        javax.swing.SwingUtilities.invokeLater {
                            val answered = now()
                            ping.answered(answered)?.let { meter.answered(it, answered) }
                        }
                    }
                    meter.line(at)?.let(log)
                }
            }, TICK, TICK, TimeUnit.MILLISECONDS)
        }

        override fun close() {
            ticker.shutdownNow()
            meter.flush()?.let(log)
        }

        private fun now(): Long = System.nanoTime() / 1_000_000
    }

    companion object {
        const val PLAYER = "player"
        const val PERIOD = 60_000L
        const val TICK = 200L
        private const val MAX_LINES = 30
        private const val DEFAULT_HZ = 60.0
        private const val MOVING_GAP = 100L
        private const val WATCH_AFTER = 2_000L
        private const val STALL = 100L
        private const val ASLEEP = 5_000L
        private const val LONGEST_BELIEVED = 30_000L
        private const val FEW_FRAMES = 30
    }
}
