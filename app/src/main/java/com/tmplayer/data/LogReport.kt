package com.tmplayer.data

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.tmplayer.platform.FileLogSink
import com.tmplayer.platform.KeptLog
import com.tmplayer.platform.Logger
import com.tmplayer.player.DecoderLister
import com.tmplayer.player.LastVideoCodec
import com.tmplayer.player.PlaybackMarks
import com.tmplayer.player.StutterVerdict
import com.tmplayer.player.TraceFacts
import com.tmplayer.player.TraceFile
import com.tmplayer.player.TraceText
import com.tmplayer.ui.settings.feedbackFacts
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Gathers what "Send logs" holds on Android (L5) and hands it to [LogBundle]: the earlier run's
 * crash, the device's facts, the decoders it lists for the last video's codec, the last playback
 * sessions and the marked moments, the last Playback test, the app's own log and this process's
 * logcat. Every part reads local files or the system's own lists; nothing leaves the device here.
 *
 * Blocking: call it off the main thread.
 */
object LogReport {

    private const val TAG = "LogReport"

    fun build(context: Context, known: Collection<String>): LogBundle.Result {
        val app = context.applicationContext
        val codec = LastVideoCodec.read(DiagnosticFiles.codecFile(app))
        val decoders = DecoderReport.lines(DecoderLister.read(listOfNotNull(codec) + DecoderLister.COMMON), codec)
        val parts = LogBundle.Parts(
            crash = guarded("crash") { CrashReports.logLines() },
            device = guarded("device") { deviceLines(app) },
            decoders = decoders,
            sessions = guarded("sessions") { sessionBlocks(File(app.filesDir, TraceFile.NAME)) },
            marks = guarded("marks") { PlaybackMarks(PlaybackMarks.fileIn(app)).reportLines() },
            playbackTest = guarded("playback test") { readLines(File(app.filesDir, DiagnosticFiles.PLAYBACK_TEST)) },
            appLog = guarded("app log") { AppLog.get(app).readLines() },
            // iOS keeps its own lines and TDLib's ([KeptLog]): it has no logcat, and an export that
            // asked for one held nothing but its header (an iPad, 2026-11-15). Android reads its logcat.
            logcat = guarded("logcat") { KeptLog.lines(LogExport.MAX_LINES) ?: ownLogcat() },
        )
        return LogBundle.build(feedbackFacts(app), parts, known)
    }

    /** The playback trace's sessions as blocks of lines, oldest first. */
    fun sessionBlocks(file: File): List<List<String>> = TraceFile(file).read().map { session ->
        val verdict = StutterVerdict.classify(session.samples).name.lowercase()
        listOf("Session started ${FileLogSink.stamp(session.startedAtMs)}, ${session.samples.size} reading(s), verdict $verdict") +
            TraceFacts.lines(session.facts, session.hops) +
            TraceText.lines(session.samples)
    }

    private fun readLines(file: File): List<String> = if (file.isFile) file.readText().lines().filter { it.isNotBlank() } else emptyList()

    private fun deviceLines(context: Context): List<String> = buildList {
        add("Model: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), hardware ${Build.HARDWARE}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add("Chip: ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
        add("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), security patch ${Build.VERSION.SECURITY_PATCH}")
        add("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
        add("CPU cores: ${Runtime.getRuntime().availableProcessors()}")
        val _ = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            add(
                "Memory: ${info.totalMem / MB} MB in all, app limit ${am.memoryClass} MB (${am.largeMemoryClass} MB large)" +
                    if (am.isLowRamDevice) ", a low memory device" else "",
            )
        }
        val _ = runCatching { addAll(fastModeLines(context)) }
        val _ = runCatching { add(compiledLine(context)) }
        add("Build: ${com.tmplayer.BuildConfig.BUILD_TYPE}, version code ${com.tmplayer.BuildConfig.VERSION_CODE}")
        addAll(backgroundLines(context))
    }

    /** Whether Android compiled this install ahead of time, who installed it and how long ago: no path, no name. */
    private fun compiledLine(context: Context): String {
        val apk = File(context.applicationInfo.sourceDir)
        val oat = listOf("arm64", "arm", "x86_64", "x86").map { File(apk.parentFile, "oat/$it") }
            // The one the running process would use first, then whatever is there.
            .sortedBy { it.name.endsWith("64") != Process.is64Bit() }
            .firstOrNull { File(it, "base.odex").isFile }
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
        }.getOrNull()
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrNull()
        return compiledLine(
            odex = oat?.let { sizeOf(File(it, "base.odex")) },
            vdex = oat?.let { sizeOf(File(it, "base.vdex")) },
            installer = installer,
            days = installed?.let { TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - it).coerceAtLeast(0) },
        )
    }

    /** The file's size, or null when it is not there or cannot be read. */
    internal fun sizeOf(file: File): Long? = runCatching { file.takeIf { it.isFile }?.length() }.getOrNull()

    /**
     * Compiled code makes the odex larger than the vdex (58 against 17 MB; not compiled: 0.4 against
     * 19 MB, as scripts/perf/tv-install.sh checks). Either size missing is "unknown".
     */
    internal fun compiledLine(odex: Long?, vdex: Long?, installer: String?, days: Long?): String {
        val compiled = when {
            odex == null || vdex == null || vdex <= 0 -> "unknown"
            odex > vdex -> "yes"
            else -> "no"
        }
        val sizes = if (odex != null && vdex != null) " (odex ${odex / 1024} KB, vdex ${vdex / 1024} KB)" else ""
        return "Code: compiled=$compiled$sizes, installer ${installer ?: "unknown"}, installed ${days ?: "unknown"} day(s) ago"
    }

    /** Fast mode and the frames measured, in the words every platform's log uses ([FastModeLines]). */
    private fun fastModeLines(context: Context): List<String> {
        val settings = SettingsStore(context)
        val facts = LowEndProbe.facts(context)
        return runBlocking {
            val verdict = settings.fastMode(facts).first()
            val known = listOf(
                facts.totalMemoryBytes?.let { "${it / MB}MB" }.orEmpty(),
                if (facts.process64Bit) "64bit" else "32bit",
                "api${facts.sdk}",
                if (facts.lowRamDevice) "low-ram" else "normal",
            )
            listOf(
                FastModeLines.mode(verdict.on, settings.fastChoice.first().stored, verdict.reason.logged, known, settings.effects.first().stored),
                FrameVerdict.decode(settings.frameFigures.first()).let { figures ->
                    com.tmplayer.frameWatchMissing()?.let { why -> FastModeLines.frames(figures, why) } ?: FastModeLines.frames(figures)
                },
            )
        }
    }

    /** What the phone allows the app in the background, and how its last runs ended (D6). */
    private fun backgroundLines(context: Context): List<String> = buildList {
        val _ = runCatching {
            val am = context.getSystemService(ActivityManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) am?.isBackgroundRestricted?.let { add("Background restricted: ${yesNo(it)}") }
            val power = context.getSystemService(android.os.PowerManager::class.java)
            // Null on iOS, which has no such setting: the line is left out rather than answered.
            power?.isIgnoringBatteryOptimizations(context.packageName)?.let { add("Ignores battery optimisation: ${yesNo(it)}") }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                am?.getHistoricalProcessExitReasons(context.packageName, 0, EXITS)?.forEach {
                    add(exitLine(FileLogSink.stamp(it.timestamp), it.reason, it.importance, it.status, it.description))
                }
            }
        }
    }

    private fun yesNo(value: Boolean): String = if (value) "yes" else "no"

    private const val EXITS = 5

    private inline fun <T> guarded(what: String, block: () -> List<T>): List<T> = try {
        block()
    } catch (e: Exception) {
        Logger.w(TAG, "$what could not be read for the report", e)
        emptyList()
    }

    /** This process's last [LogExport.MAX_LINES] logcat lines, which an app may read without a permission. */
    private fun ownLogcat(): List<String> {
        val process = ProcessBuilder(
            "logcat", "-d", "-v", "threadtime", "-t", LogExport.MAX_LINES.toString(), "--pid=${Process.myPid()}",
        ).redirectErrorStream(true).start()
        // Read on a thread of its own with a deadline: a logcat that never exits (some vendor builds) must not hold the report.
        val lines = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().useLines { seq -> seq.forEach { lines.add(it) } }
            } catch (_: java.io.IOException) {
                // Destroyed at the deadline: what was read stays.
            }
        }.apply { isDaemon = true; start() }
        return try {
            reader.join(LOGCAT_DEADLINE_MS)
            TdlibWarnings.inLogcat(lines.toList()).takeLast(LogExport.MAX_LINES)
        } finally {
            process.destroy()
        }
    }

    private const val LOGCAT_DEADLINE_MS = 5_000L

    private const val MB = 1024L * 1024L
}
