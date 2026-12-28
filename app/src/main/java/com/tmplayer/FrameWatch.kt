package com.tmplayer

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.annotation.RequiresApi
import com.tmplayer.data.FastFacts
import com.tmplayer.data.FrameStats
import com.tmplayer.data.FrameVerdict
import com.tmplayer.data.PerfTag
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.TelegramLink
import com.tmplayer.data.WatchCache
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The frame watch of a release build: how long the app's own windows take to draw while the viewer
 * moves, for Fast mode's measured half ([FrameVerdict]). Only [MainActivity]'s window is watched, so
 * the player's frames never count, and it is let go once there is a verdict. Nothing is allocated
 * for a frame. What it concludes is applied at the next start, never under the viewer.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal class FrameWatch private constructor(
    private val power: PowerManager,
    private val updatedAt: Long,
    private val version: String,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) : Application.ActivityLifecycleCallbacks, Window.OnFrameMetricsAvailableListener {

    private val thread = HandlerThread("tm-frames").apply { start() }
    private val handler = Handler(thread.looper)
    private val start = System.currentTimeMillis()

    @Volatile
    private var screen = "launch"

    // Main thread.
    @Volatile
    private var activity: MainActivity? = null
    private var listening: Window? = null
    private var wanted = false

    // The watch's own thread.
    private var meter: FrameVerdict.Meter? = null
    private val seen = HashSet<String>()
    private var visit = ""
    private var firstVisit = true
    private var powerReadAt = 0L
    private var saving = false
    private var hot = false
    private var split = false
    private var hz = 60f

    @Volatile
    private var display: android.view.Display? = null

    private fun install(app: Application, facts: FastFacts) {
        // The profiler of a debug build keeps its sink: it is called first, then the name is kept.
        val other = PerfTag.sink
        PerfTag.sink = { name -> other?.invoke(name); screen = name }
        app.registerActivityLifecycleCallbacks(this)
        scope.launch {
            // Read again when the mode changes: figures are of one version with one mode, and picking
            // Automatic again has cleared them.
            combine(settings.fastChoice, settings.fastMode(facts)) { choice, verdict -> choice to verdict.on }
                .distinctUntilChanged()
                .collect { (_, fast) ->
                    val figures = FrameVerdict.decode(settings.frameFigures.first()).measuring(version, fast)
                    handler.post {
                        meter = FrameVerdict.Meter(com.tmplayer.data.FormFactor.isTv(app), start, figures)
                        val learning = !figures.done
                        main.post { wanted = learning; follow() }
                    }
                }
        }
    }

    private val main = Handler(android.os.Looper.getMainLooper())

    private fun follow() {
        val window = if (wanted) activity?.window else null
        if (window === listening) return
        listening?.let { old -> val _ = runCatching { old.removeOnFrameMetricsAvailableListener(this) } }
        listening = window
        if (window == null) return
        display = activity?.windowManager?.defaultDisplay
        window.addOnFrameMetricsAvailableListener(this, handler)
    }

    override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropped: Int) {
        val meter = meter ?: return
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val name = screen
        if (name != visit) {
            visit = name
            firstVisit = seen.add(name)
        }
        val now = SystemClock.elapsedRealtime()
        if (now - powerReadAt >= DEVICE_READ_MS) readDevice(now)
        val took = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        // Before Android 12 a frame does not say its deadline.
        val deadline = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) metrics.getMetric(FrameMetrics.DEADLINE) else 0L
        val phase = phase(
            sinceStartMs = now - android.os.Process.getStartElapsedRealtime(),
            sinceUpdateMs = System.currentTimeMillis() - updatedAt,
            firstVisit = firstVisit,
            saving = saving,
            hot = hot,
            playing = WatchCache.anyPlaying(),
            catchingUp = Td.link.value == TelegramLink.Updating,
            refreshHz = hz,
            splitScreen = split,
        )
        if (!meter.frame(name, took / 1_000_000.0, late(took, deadline, FrameStats.budgetMs(hz)), now - MainActivity.lastInputAt, phase)) return
        val figures = meter.figures
        scope.launch {
            val _ = runCatchingCancellable { settings.setFrameFigures(FrameVerdict.encode(figures)) }
                .logFailure("FrameWatch", "settings.setFrameFigures")
        }
        if (figures.done) main.post { wanted = false; follow() }
    }

    /** What changes now and then, read once a second rather than on every frame. */
    private fun readDevice(now: Long) {
        powerReadAt = now
        saving = power.isPowerSaveMode
        hot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        hz = display?.refreshRate?.takeIf { it >= 1f } ?: 60f
        split = activity?.isInMultiWindowMode == true
    }

    override fun onActivityStarted(activity: Activity) {
        if (activity is MainActivity) {
            this.activity = activity
            follow()
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (activity === this.activity) {
            this.activity = null
            follow()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    companion object {
        private const val START_MS = 10_000L
        private const val FRESH_MS = 24 * 60 * 60 * 1_000L
        private const val DEVICE_READ_MS = 1_000L

        /** A screen run slower than this (a television at 24, 25 or 30 Hz) says nothing about the device. */
        private const val MIN_HZ = 49f

        /** The same allowance as the profiler's: with no deadline named, two vsyncs, not one. */
        fun late(tookNs: Long, deadlineNs: Long, budgetMs: Double): Boolean =
            tookNs / 1_000_000.0 > FrameStats.allowedMs(deadlineNs / 1_000_000.0, budgetMs)

        fun install(app: Application, facts: FastFacts, settings: SettingsStore, scope: CoroutineScope) {
            val power = app.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull() ?: return
            FrameWatch(power, info.lastUpdateTime, info.versionName.orEmpty(), settings, scope).install(app, facts)
        }

        /**
         * Whether a frame may count: never the first seconds of a launch, the first day after an
         * install or update, a screen's first visit, a phone saving power or hot, with a video open,
         * while Telegram is still bringing chats in, on a slow screen or in a split one.
         */
        fun phase(
            sinceStartMs: Long,
            sinceUpdateMs: Long,
            firstVisit: Boolean,
            saving: Boolean,
            hot: Boolean,
            playing: Boolean,
            catchingUp: Boolean,
            refreshHz: Float,
            splitScreen: Boolean,
        ): FrameVerdict.Phase = when {
            playing -> FrameVerdict.Phase.Video
            sinceStartMs < START_MS || catchingUp -> FrameVerdict.Phase.Start
            sinceUpdateMs in 0 until FRESH_MS -> FrameVerdict.Phase.FreshInstall
            firstVisit -> FrameVerdict.Phase.FirstVisit
            saving || refreshHz < MIN_HZ -> FrameVerdict.Phase.PowerSaver
            splitScreen -> FrameVerdict.Phase.SplitScreen
            hot -> FrameVerdict.Phase.Hot
            else -> FrameVerdict.Phase.Counting
        }
    }
}

/** Why a log with no frame figures has none, where the watch never runs; null where it does. */
internal fun frameWatchMissing(): String? = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> "Android 7 or older"
    com.tmplayer.data.SafeMode.active -> "safe mode"
    else -> null
}
