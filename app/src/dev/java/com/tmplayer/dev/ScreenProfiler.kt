package com.tmplayer.dev

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.Trace
import android.graphics.Color
import android.view.FrameMetrics
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.view.Window
import com.tmplayer.data.FrameStats
import com.tmplayer.data.FrameSummary
import com.tmplayer.data.PerfTag
import java.io.File

/**
 * Debug and preview builds only (src/dev): every frame the app draws, filed under the screen on show
 * ([PerfTag]), so a device pass can ask for p50, p90, p99, jank and idle frames per screen. Nothing runs
 * in a release: the class is not compiled there, and [PerfTag.sink] stays null.
 *
 * `adb shell am broadcast -a com.tmplayer.DUMP_PERF` writes the summary and logs it under `tm-perf-dump`;
 * add `--ez reset true` to start the next round from zero. [install] is called by name from
 * `PerfHook` in the main source set. Uses [FrameMetrics] (API 24 and up) rather than a library, so no
 * dependency is added; below 24 the profiler stays off.
 */
object ScreenProfiler {

    private class Bucket {
        val ms = ArrayList<Double>()
        var activeNs = 0L
        var since = 0L
    }

    private val lock = Any()
    private val buckets = LinkedHashMap<String, Bucket>()
    private var current = "launch"
    private var lastShell = "launch"
    private var budgetMs = FrameStats.budgetMs(60f)
    private var hz = 60f
    private var thread: HandlerThread? = null

    /** The last 2 seconds of frames, as (end time ns, ms), for the HUD. Guarded by [lock]. */
    private val recent = ArrayDeque<Pair<Long, Double>>()
    private var lastMs = 0.0

    @Volatile
    var hudOn = false
    private val ui = Handler(android.os.Looper.getMainLooper())
    private var hudView: TextView? = null
    private var hudHost: Activity? = null

    @JvmStatic
    fun install(app: Application) {
        if (Build.VERSION.SDK_INT < 24 || thread != null) return
        val t = HandlerThread("tm-profiler").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        PerfTag.sink = ::switchTo
        switchTo("launch")
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) {
                val d = a.windowManager.defaultDisplay
                hz = d.refreshRate
                budgetMs = FrameStats.budgetMs(hz)
                // The player has no Compose screen to tag it; coming back to the shell restores its last tag.
                if (a.javaClass.simpleName == "PlayerActivity") PerfTag.screen("player") else switchTo(lastShell)
                a.window.addOnFrameMetricsAvailableListener(listener, handler)
                hudHost = a
                refreshHud()
            }

            override fun onActivityStopped(a: Activity) {
                runCatching { a.window.removeOnFrameMetricsAvailableListener(listener) }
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
            bucket(current).ms.add(ms)
            recent.addLast(now to ms)
            lastMs = ms
            while (recent.isNotEmpty() && now - recent.first().first > 2_000_000_000L) recent.removeFirst()
        }
    }

    /** Shows or hides the corner HUD (`--ez hud true`): fps, jank over 2 s, last frame, screen, heap. */
    fun setHud(on: Boolean) {
        hudOn = on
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
            isClickable = false
            isFocusable = false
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
                    Quad(n / 2.0, if (n == 0) 0.0 else slow * 100.0 / n, lastMs, current)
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

    private fun switchTo(name: String) {
        synchronized(lock) {
            val now = SystemClock.elapsedRealtimeNanos()
            buckets[current]?.let { if (it.since != 0L) it.activeNs += now - it.since; it.since = 0L }
            current = name
            if (name != "player") lastShell = name
            bucket(name).since = now
        }
        // A marker in a Perfetto or systrace capture where the screen changed.
        Trace.beginSection("tm-screen:$name".take(127))
        Trace.endSection()
    }

    /** The screens seen so far, summarized; the one on show counts its time up to now. */
    fun summaries(): Map<String, FrameSummary> = synchronized(lock) {
        val now = SystemClock.elapsedRealtimeNanos()
        buckets.mapValues { (_, b) ->
            val active = b.activeNs + if (b.since != 0L) now - b.since else 0L
            FrameStats.summarize(b.ms, budgetMs, active / 1_000_000L)
        }.filterValues { it.frames > 0 || it.activeMs > 0 }
    }

    fun json(): String = FrameStats.toJson("${Build.MANUFACTURER} ${Build.MODEL} sdk${Build.VERSION.SDK_INT}", hz, summaries())

    fun reset() = synchronized(lock) {
        buckets.clear()
        bucket(current).since = SystemClock.elapsedRealtimeNanos()
    }

    /** Writes [json] to the app's external files folder and logs it; returns the file. */
    fun dump(context: Context): File? {
        val text = json()
        android.util.Log.i("tm-perf-dump", text)
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        return runCatching { File(dir, "perf.json").also { it.writeText(text) } }.getOrNull()
    }
}
