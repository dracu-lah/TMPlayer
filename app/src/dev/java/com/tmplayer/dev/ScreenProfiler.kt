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
import android.view.FrameMetrics
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.Window
import com.tmplayer.data.FrameStats
import com.tmplayer.data.FrameSummary
import com.tmplayer.data.PerfTag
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
    }

    private const val PREFS = "tm_dev_metrics"
    private const val KEY_HUD = "hud"
    private const val SAMPLE_MS = 3_000L

    private val lock = Any()
    private val buckets = LinkedHashMap<String, Bucket>()

    /** The screen being recorded; null while no activity of the app is started. Guarded by [lock]. */
    private var current: String? = null
    private var since = 0L
    private var cpuSince = 0L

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

    /** The last 2 seconds of frames, as (end time ns, ms), for the HUD. Guarded by [lock]. */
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
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) {
                if (a is MetricsActivity) return
                val d = a.windowManager.defaultDisplay
                hz = d.refreshRate
                budgetMs = FrameStats.budgetMs(hz)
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
        val ms = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0
        val now = SystemClock.elapsedRealtimeNanos()
        synchronized(lock) {
            val b = bucket(current ?: return@synchronized)
            FrameStats.keep(b.ms, ms)
            b.drawn++
            recent.addLast(now to ms)
            lastMs = ms
            while (recent.isNotEmpty() && now - recent.first().first > 2_000_000_000L) recent.removeFirst()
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
        current = next
        if (next == null) {
            worker?.removeCallbacks(sample)
            return
        }
        bucket(next)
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
        }
        since = now
        cpuSince = cpu
    }

    /** Heap, native and PSS on the profiler's thread: PSS takes a while to read. */
    private val sample: Runnable = object : Runnable {
        override fun run() {
            if (SystemClock.elapsedRealtime() - lastSample >= SAMPLE_MS) {
                lastSample = SystemClock.elapsedRealtime()
                val rt = Runtime.getRuntime()
                val heap = (rt.totalMemory() - rt.freeMemory()) shr 20
                val nat = android.os.Debug.getNativeHeapAllocatedSize() shr 20
                val info = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
                synchronized(lock) {
                    current?.let {
                        val b = bucket(it)
                        b.heapMb = maxOf(b.heapMb, heap)
                        b.nativeMb = maxOf(b.nativeMb, nat)
                        b.pssMb = maxOf(b.pssMb, (info.totalPss shr 10).toLong())
                    }
                }
            }
            worker?.removeCallbacks(this)
            if (synchronized(lock) { current } != null) worker?.postDelayed(this, SAMPLE_MS)
        }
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
                    val slow = recent.count { it.second > budgetMs * 1.5 }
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
                cpuPct = FrameStats.cpuPct(b.cpuMs, active),
                heapMb = b.heapMb,
                nativeMb = b.nativeMb,
                pssMb = b.pssMb,
            )
        }.filterValues { it.frames > 0 || it.activeMs > 0 }
    }

    fun device(): String = "${Build.MANUFACTURER} ${Build.MODEL} sdk${Build.VERSION.SDK_INT}"

    fun refreshHz(): Float = hz

    fun json(): String = FrameStats.toJson(device(), hz, summaries())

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
