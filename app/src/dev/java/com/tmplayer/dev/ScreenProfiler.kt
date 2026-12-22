package com.tmplayer.dev

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.Trace
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.FrameMetrics
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.Window
import androidx.profileinstaller.ProfileVerifier
import com.tmplayer.BuildConfig
import com.tmplayer.data.FrameStage
import com.tmplayer.data.FrameStats
import com.tmplayer.data.FrameSummary
import com.tmplayer.data.PerfTag
import com.tmplayer.data.PlayerWaits
import com.tmplayer.data.ScreenTally
import java.io.File

/**
 * Debug and preview builds only (src/dev): every frame the app draws, filed under the screen on show
 * ([PerfTag]), so a device pass can ask for p50, p90, p99, jank and idle frames per screen. Nothing runs
 * in a release: the class is not compiled there, and [PerfTag.sink] stays null. Time, CPU and memory
 * count only while an activity of the app is started; [MetricsActivity] is left out of all of it.
 *
 * `adb shell am broadcast -a com.tmplayer.DUMP_PERF` writes the summary and logs it under `tm-perf-dump`;
 * add `--ez reset true` to start the next round from zero. [install] is called by name from
 * `PerfHook` in the main source set. Uses [FrameMetrics] (API 24 and up) rather than a library, so no
 * dependency is added; below 24 the profiler stays off.
 */
object ScreenProfiler {

    private class Bucket {
        val ms = ArrayDeque<Double>()
        var drawn = 0L
        var activeNs = 0L
        var cpuMs = 0L
        var heapMb = 0L
        var nativeMb = 0L
        var pssMb = 0L
        val tally = ScreenTally()
        var visits = 0
        var gcCount = 0L
        var gcMs = 0L
        var threads = 0
        var thermal = -1
        var hz = 0.0
        var batteryC = 0.0
        var rebuffers = 0
        var rebufferMs = 0L
        var dropped = 0L
    }

    private const val PREFS = "tm_dev_metrics"
    private const val KEY_HUD = "hud"
    private const val SAMPLE_MS = 3_000L
    private const val OPEN_LIMIT_NS = 30_000_000_000L

    private val lock = Any()
    private val buckets = LinkedHashMap<String, Bucket>()

    /** The screen being recorded; null while no activity of the app is started. Guarded by [lock]. */
    private var current: String? = null
    private var since = 0L
    private var cpuSince = 0L
    private var gcCountSince = 0L
    private var gcMsSince = 0L

    /** When the screen on show was named (`System.nanoTime`), and what of its opening is still awaited. */
    private var openAt = 0L
    private var awaitFrame = false
    private var awaitReady = false
    private val waits = PlayerWaits()

    /** What the profiler itself costs, for [about]. */
    private var listenerNs = 0L
    private var listened = 0L
    private var sampleNs = 0L
    private var samples = 0

    @Volatile
    private var compiled = "unknown"

    /** What the shell last said is on show, and what an activity of its own (the player) overrides it with. */
    private var shellTag = "launch"
    private var activityTag: String? = null
    private var started = 0
    private var lastSample = 0L
    private var budgetMs = FrameStats.budgetMs(60f)
    private var hz = 60f
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private var app: Application? = null

    /** The last 2 seconds of frames, as (end time ns, ms past the deadline), for the HUD. Guarded by [lock]. */
    private val recent = ArrayDeque<Pair<Long, Double>>()
    private var lastMs = 0.0

    @Volatile
    var hudOn = false
        private set
    private val ui = Handler(android.os.Looper.getMainLooper())
    private var hudView: TextView? = null
    private var hudHost: Activity? = null

    @JvmStatic
    fun install(app: Application) {
        if (Build.VERSION.SDK_INT < 24 || thread != null) return
        val t = HandlerThread("tm-profiler").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        worker = handler
        this.app = app
        hudOn = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HUD, false)
        PerfTag.sink = { name -> synchronized(lock) { shellTag = name; retag() } }
        PerfTag.window = { view -> watch(view as View) }
        PerfTag.readySink = ::ready
        PerfTag.countSink = ::count
        readCompiled()
        // A 60/120 Hz switch or the player matching a video's rate changes the budget mid screen.
        val displays = app.getSystemService(DisplayManager::class.java)
        displays.registerDisplayListener(
            object : DisplayManager.DisplayListener {
                override fun onDisplayChanged(id: Int) {
                    if (id != Display.DEFAULT_DISPLAY) return
                    displays.getDisplay(id)?.let { synchronized(lock) { rate(it.refreshRate) } }
                }

                override fun onDisplayAdded(id: Int) = Unit
                override fun onDisplayRemoved(id: Int) = Unit
            },
            handler,
        )
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) {
                if (a is MetricsActivity) return
                val d = a.windowManager.defaultDisplay
                synchronized(lock) { rate(d.refreshRate) }
                // The player has no Compose screen to tag it.
                synchronized(lock) {
                    started++
                    activityTag = if (a.javaClass.simpleName == "PlayerActivity") "player" else null
                    retag()
                }
                a.window.addOnFrameMetricsAvailableListener(listener, handler)
                hudHost = a
                refreshHud()
            }

            override fun onActivityStopped(a: Activity) {
                if (a is MetricsActivity) return
                runCatching { a.window.removeOnFrameMetricsAvailableListener(listener) }
                synchronized(lock) {
                    started = (started - 1).coerceAtLeast(0)
                    retag()
                }
                if (hudHost === a) { removeHud(); hudHost = null }
            }

            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        })
    }

    private val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
        val began = System.nanoTime()
        val total = m.getMetric(FrameMetrics.TOTAL_DURATION)
        val ms = total / 1_000_000.0
        val vsync = if (Build.VERSION.SDK_INT >= 26) m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) else began - total
        val now = SystemClock.elapsedRealtimeNanos()
        synchronized(lock) {
            // Before Android 12 a frame does not say its deadline: two budgets, for the frame drawn ahead.
            val allowedMs = if (Build.VERSION.SDK_INT >= 31) m.getMetric(FrameMetrics.DEADLINE) / 1_000_000.0 else budgetMs * 2
            val b = bucket(current ?: return@synchronized)
            FrameStats.keep(b.ms, ms)
            b.drawn++
            b.hz = hz.toDouble()
            b.tally.frame(ms, vsync / 1_000_000.0, budgetMs, allowedMs)
            if (ms > allowedMs) blame(b.tally, m)
            val shown = vsync + total - openAt
            if (awaitFrame && shown >= 0) {
                awaitFrame = false
                if (shown < OPEN_LIMIT_NS) b.tally.opened(shown / 1_000_000.0)
            }
            recent.addLast(now to ms - allowedMs)
            lastMs = ms
            while (recent.isNotEmpty() && now - recent.first().first > 2_000_000_000L) recent.removeFirst()
            listenerNs += System.nanoTime() - began
            listened++
        }
    }

    private fun rate(refreshHz: Float) {
        hz = refreshHz
        budgetMs = FrameStats.budgetMs(refreshHz)
    }

    /** Where a slow frame's time went. */
    private fun blame(tally: ScreenTally, m: FrameMetrics) {
        if (Build.VERSION.SDK_INT < 24) return
        fun add(stage: FrameStage, metric: Int) = tally.stage(stage, m.getMetric(metric) / 1_000_000.0)
        add(FrameStage.Delay, FrameMetrics.UNKNOWN_DELAY_DURATION)
        add(FrameStage.Input, FrameMetrics.INPUT_HANDLING_DURATION)
        add(FrameStage.Animation, FrameMetrics.ANIMATION_DURATION)
        add(FrameStage.Layout, FrameMetrics.LAYOUT_MEASURE_DURATION)
        add(FrameStage.Draw, FrameMetrics.DRAW_DURATION)
        add(FrameStage.Sync, FrameMetrics.SYNC_DURATION)
        add(FrameStage.Command, FrameMetrics.COMMAND_ISSUE_DURATION)
        add(FrameStage.Swap, FrameMetrics.SWAP_BUFFERS_DURATION)
        if (Build.VERSION.SDK_INT >= 31) {
            add(FrameStage.Gpu, FrameMetrics.GPU_DURATION)
            val over = m.getMetric(FrameMetrics.TOTAL_DURATION) - m.getMetric(FrameMetrics.DEADLINE)
            if (over > 0) tally.overrun(over / 1_000_000.0)
        }
    }

    private fun ready(name: String) = synchronized(lock) {
        val on = current
        if (name != on) return@synchronized
        if (name == "player") waits.picture()
        if (awaitReady) {
            awaitReady = false
            val took = System.nanoTime() - openAt
            if (took < OPEN_LIMIT_NS) bucket(on).tally.ready(took / 1_000_000.0)
        }
    }

    /** The player's counts, and the next video opening in the same player. */
    private fun count(key: String, value: Long) = synchronized(lock) {
        if (current != "player") return@synchronized
        val b = bucket("player")
        val now = SystemClock.elapsedRealtime()
        when (key) {
            "dropped" -> b.dropped += value.coerceAtLeast(0L)
            "seek" -> waits.seek()
            "buffering" -> if (value > 0) {
                if (waits.buffering(now)) b.rebuffers++
            } else {
                b.rebufferMs += waits.resumed(now)
            }
            "item" -> {
                b.rebufferMs += waits.resumed(now)
                waits.newItem()
                openAt = System.nanoTime()
                awaitFrame = false
                awaitReady = true
            }
        }
    }

    /** A dialog is a window of its own, which the activity's listener does not hear. */
    private fun watch(view: View): () -> Unit {
        val window = (view.parent as? DialogWindowProvider)?.window
        val handler = worker
        if (window == null || handler == null || Build.VERSION.SDK_INT < 24) return {}
        runCatching { window.addOnFrameMetricsAvailableListener(listener, handler) }
        return { runCatching { window.removeOnFrameMetricsAvailableListener(listener) } }
    }

    /** Files the time and CPU so far under the screen left, and starts the next one. Under [lock]. */
    private fun retag() {
        val next = if (started == 0) null else activityTag ?: shellTag
        val was = current
        if (next == was) return
        settle()
        was?.let {
            val left = bucket(it)
            left.tally.left()
            left.rebufferMs += waits.resumed(SystemClock.elapsedRealtime())
        }
        current = next
        if (next == null) {
            worker?.removeCallbacks(sample)
            return
        }
        bucket(next).visits++
        openAt = System.nanoTime()
        awaitFrame = true
        awaitReady = true
        if (next == "player") waits.newItem()
        if (was == null) worker?.postDelayed(sample, 1_000L)
        // A marker in a Perfetto or systrace capture where the screen changed.
        Trace.beginSection("tm-screen:$next".take(127))
        Trace.endSection()
    }

    /** Adds what has passed since the last call to the screen on show. Under [lock]. */
    private fun settle() {
        val now = SystemClock.elapsedRealtimeNanos()
        val cpu = android.os.Process.getElapsedCpuTime()
        current?.let { name ->
            val b = bucket(name)
            b.activeNs += now - since
            b.cpuMs += cpu - cpuSince
            b.gcCount += stat("art.gc.gc-count") - gcCountSince
            b.gcMs += stat("art.gc.gc-time") - gcMsSince
        }
        gcCountSince = stat("art.gc.gc-count")
        gcMsSince = stat("art.gc.gc-time")
        since = now
        cpuSince = cpu
    }

    private fun stat(name: String): Long = android.os.Debug.getRuntimeStat(name)?.toLongOrNull() ?: 0L

    /** Heap, native and PSS on the profiler's thread: PSS takes a while to read. */
    private val sample: Runnable = object : Runnable {
        override fun run() {
            if (SystemClock.elapsedRealtime() - lastSample >= SAMPLE_MS) {
                lastSample = SystemClock.elapsedRealtime()
                val rt = Runtime.getRuntime()
                val heap = (rt.totalMemory() - rt.freeMemory()) shr 20
                val nat = android.os.Debug.getNativeHeapAllocatedSize() shr 20
                val began = System.nanoTime()
                val info = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
                val threads = java.io.File("/proc/self/task").list()?.size ?: Thread.activeCount()
                val thermal = app?.let(::thermal) ?: -1
                val battery = app?.let(::batteryC) ?: 0.0
                synchronized(lock) {
                    current?.let {
                        val b = bucket(it)
                        b.heapMb = maxOf(b.heapMb, heap)
                        b.nativeMb = maxOf(b.nativeMb, nat)
                        b.pssMb = maxOf(b.pssMb, (info.totalPss shr 10).toLong())
                        b.threads = maxOf(b.threads, threads)
                        b.thermal = maxOf(b.thermal, thermal)
                        b.batteryC = maxOf(b.batteryC, battery)
                    }
                    sampleNs += System.nanoTime() - began
                    samples++
                }
            }
            worker?.removeCallbacks(this)
            if (synchronized(lock) { current } != null) worker?.postDelayed(this, SAMPLE_MS)
        }
    }

    private fun thermal(context: Context): Int =
        if (Build.VERSION.SDK_INT < 29) {
            -1
        } else {
            context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus ?: -1
        }

    private fun batteryC(context: Context): Double {
        val status = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (status?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    }

    /** Whether ART has compiled the app, on a thread of its own: the answer can take seconds. */
    private fun readCompiled() = kotlin.concurrent.thread(name = "tm-profile-status") {
        compiled = runCatching {
            val status = ProfileVerifier.getCompilationStatusAsync().get()
            when {
                status.isCompiledWithProfile -> "yes"
                status.hasProfileEnqueuedForCompilation() -> "not yet"
                else -> "no"
            }
        }.getOrDefault("unknown")
    }

    /** What says whether the numbers can be trusted, and what measuring them cost. */
    fun about(): Map<String, String> = synchronized(lock) {
        mapOf(
            "build" to BuildConfig.BUILD_TYPE,
            "compiled" to compiled,
            "profiler" to "%d us per frame, %.0f ms per memory sample, off the main thread".format(
                if (listened == 0L) 0L else listenerNs / listened / 1000,
                if (samples == 0) 0.0 else sampleNs / samples / 1_000_000.0,
            ),
        )
    }

    /**
     * Shows or hides the corner HUD: fps, jank over 2 s, last frame, screen, heap. [remember] keeps the
     * choice across restarts (the metrics screen's switch); adb's `--ez hud true` lasts for the run.
     */
    fun setHud(on: Boolean, remember: Boolean = false) {
        hudOn = on
        if (remember) app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean(KEY_HUD, on)?.apply()
        ui.post { refreshHud() }
    }

    private fun removeHud() {
        hudView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        hudView = null
    }

    private fun refreshHud() {
        removeHud()
        val a = hudHost ?: return
        if (!hudOn) return
        val t = TextView(a).apply {
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xB0000000.toInt())
            setPadding(12, 4, 12, 4)
            typeface = android.graphics.Typeface.MONOSPACE
            setOnClickListener {
                a.startActivity(Intent(a, MetricsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            // A tap opens the numbers; a remote never lands on it (after the listener, which would make it focusable).
            isFocusable = false
            isFocusableInTouchMode = false
        }
        a.addContentView(t, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).also { it.topMargin = 60 })
        hudView = t
        // At most twice a second, plain text, no blur.
        t.post(object : Runnable {
            override fun run() {
                if (hudView !== t) return
                val (fps, jank, last, screen) = synchronized(lock) {
                    val n = recent.size
                    val slow = recent.count { it.second > 0.0 }
                    Quad(n / 2.0, if (n == 0) 0.0 else slow * 100.0 / n, lastMs, current ?: "-")
                }
                val rt = Runtime.getRuntime()
                val heap = (rt.totalMemory() - rt.freeMemory()) shr 20
                val nat = android.os.Debug.getNativeHeapAllocatedSize() shr 20
                t.text = "%s\n%.0f fps  jank %.0f%%  last %.1fms\nheap %dM native %dM".format(screen, fps, jank, last, heap, nat)
                t.postDelayed(this, 500)
            }
        })
    }

    private data class Quad(val a: Double, val b: Double, val c: Double, val d: String)

    private fun bucket(name: String) = buckets.getOrPut(name) { Bucket() }

    /** The screens seen so far, summarized; the one on show counts its time up to now. */
    fun summaries(): Map<String, FrameSummary> = synchronized(lock) {
        settle()
        buckets.mapValues { (_, b) ->
            val active = b.activeNs / 1_000_000L
            FrameStats.summarize(b.ms, budgetMs, active, b.drawn).copy(
                over = b.tally.over.toInt(),
                slow = b.tally.slow.toInt(),
                jankPct = b.tally.jankPct,
                cpuPct = FrameStats.cpuPct(b.cpuMs, active),
                heapMb = b.heapMb,
                nativeMb = b.nativeMb,
                pssMb = b.pssMb,
                extras = b.tally.extras().copy(
                    visits = b.visits,
                    gcCount = b.gcCount,
                    gcMs = b.gcMs,
                    threads = b.threads,
                    thermal = b.thermal,
                    hz = b.hz,
                    batteryC = b.batteryC,
                    rebuffers = b.rebuffers,
                    rebufferMs = b.rebufferMs,
                    droppedFrames = b.dropped,
                ),
            )
        }.filterValues { it.frames > 0 || it.activeMs > 0 }
    }

    fun device(): String = "${Build.MANUFACTURER} ${Build.MODEL} sdk${Build.VERSION.SDK_INT}"

    fun refreshHz(): Float = hz

    fun json(): String = FrameStats.toJson(device(), hz, summaries(), about())

    fun reset() = synchronized(lock) {
        settle()
        buckets.clear()
        current?.let { bucket(it) }
        Unit
    }

    /** Writes [json] to the app's external files folder and logs it; returns the file. */
    fun dump(context: Context): File? {
        val text = json()
        android.util.Log.i("tm-perf-dump", text)
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        return runCatching { File(dir, "perf.json").also { it.writeText(text) } }.getOrNull()
    }
}
