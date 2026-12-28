package com.tmplayer.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import io.sentry.Hint
import io.sentry.hints.AbnormalExit
import io.sentry.hints.NativeCrashExit
import io.sentry.util.HintUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.TimeZone

/**
 * The app stopping in a way its own crash handler never sees: Android killing it for not
 * responding (an ANR), or a crash in native code (TDLib, FFmpeg, the media codecs).
 *
 * Neither runs any of this app's code as it happens, so nothing can be written down at the time.
 * Android keeps a list of how each recent process ended instead (`getHistoricalProcessExitReasons`,
 * Android 11 and newer), and Sentry's ANR and tombstone integrations build their reports from that
 * list at the next start. With the switch off, [latestUnasked] reads the same list, so the viewer
 * can be asked about the newest such exit as they are about a crash.
 */
internal enum class ExitKind { NotResponding, NativeCrash }

/** One process exit from Android's list: what it was and when, in its own milliseconds. */
internal data class AppExit(val kind: ExitKind, val timestamp: Long)

internal object CrashExits {

    /** How far back the list is read: enough for the last few starts, and a stop for a long one. */
    private const val MAX_EXITS = 16

    /** How long an answered crash, and the stack of a freeze, stay in the log a viewer sends. */
    const val KEPT_MILLIS = 14L * 24 * 60 * 60 * 1000

    /**
     * The main thread of the newest "not responding" exit as lines for the log a viewer sends
     * ([AnrTrace]), from Android 11. Empty when there is none, it is older than [KEPT_MILLIS], it
     * is not after [after] (turned down, or from before a sign out), or Android kept no trace.
     * Never for a report: only [CrashReports.logLines] calls it.
     */
    fun freezeLines(context: Context, now: Long, after: Long = Long.MIN_VALUE): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyList()
        val exit = manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS)
            .filter { it.reason == ApplicationExitInfo.REASON_ANR && it.timestamp > after && now - it.timestamp <= KEPT_MILLIS }
            .maxByOrNull { it.timestamp } ?: return emptyList()
        val bytes = ByteArray(AnrTrace.MAX_CHARS)
        var read = 0
        exit.traceInputStream?.use { stream ->
            while (read < bytes.size) {
                val got = stream.read(bytes, read, bytes.size - read)
                if (got < 0) break
                read += got
            }
        }
        val frames = AnrTrace.mainThread(String(bytes, 0, read))
        if (frames.isEmpty()) return emptyList()
        val moment = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(exit.timestamp))
        // The mapping ids are the running build's, so only for a freeze since it was installed.
        val updated = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val build = if (exit.timestamp < updated) {
            "from before the last update"
        } else {
            val ids = runCatching {
                context.assets.open(CrashReports.DEBUG_META).use { CrashRecord.proguardUuidsIn(it.reader().readText()) }
            }.getOrDefault(emptyList())
            "Mapping ids: ${ids.joinToString(" ").ifEmpty { "none" }}"
        }
        return listOf("Last freeze (not responding), main thread only", "  $moment, $build") +
            frames.map { "    $it" } + ""
    }

    /**
     * The newest ANR or native crash after [askedUpTo] and no older than [CrashRecord.KEEP_MILLIS],
     * or null.
     */
    fun latestUnasked(context: Context, askedUpTo: Long, now: Long): AppExit? =
        exits(context).filter { it.timestamp > askedUpTo && now - it.timestamp <= CrashRecord.KEEP_MILLIS }
            .maxByOrNull { it.timestamp }

    /** The newest ANR or native crash of any age, for marking everything up to it as dealt with. */
    fun latest(context: Context): Long? = exits(context).maxOfOrNull { it.timestamp }

    /**
     * This app's ANRs and native crashes in Android's list. ANRs from Android 11; native crashes
     * from Android 12, where the SDK's tombstone integration starts, since an exit nothing could
     * send would be asked about for nothing.
     */
    private fun exits(context: Context): List<AppExit> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyList()
        val list = runCatching { manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS) }
            .getOrNull() ?: return emptyList()
        return list.mapNotNull { info ->
            when {
                info.reason == ApplicationExitInfo.REASON_ANR -> AppExit(ExitKind.NotResponding, info.timestamp)
                info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> AppExit(ExitKind.NativeCrash, info.timestamp)
                else -> null
            }
        }
    }

    /**
     * The moment of the process exit a report is about, when the SDK built it from Android's list:
     * the ANR integration's hint is an [AbnormalExit], the tombstone integration's a
     * [NativeCrashExit], and both carry the exit's own timestamp. Null for every other report.
     */
    fun exitTime(hint: Hint?): Long? = when (val sdk = hint?.let(HintUtils::getSentrySdkHint)) {
        is AbnormalExit -> sdk.timestamp()
        is NativeCrashExit -> sdk.timestamp()
        else -> null
    }

    /**
     * Whether a report about the exit at [exitTime] may go.
     *
     * Never one at or before [declinedUpTo]: the viewer said Don't send, and turning the switch on
     * later must not send it after all. The one the viewer has just agreed to send ([accepted])
     * goes whatever the switch says; any other goes only with the switch on ([enabled]).
     */
    fun allows(exitTime: Long, declinedUpTo: Long, accepted: Long?, enabled: Boolean): Boolean = when {
        exitTime <= declinedUpTo -> false
        exitTime == accepted -> true
        else -> enabled
    }
}

/**
 * What the viewer has been asked about and turned down, in a small private file of its own.
 *
 * [askedUpTo] is the newest exit the viewer was asked about, or that went with the switch on, so
 * nothing is asked about twice. [declinedUpTo] is the newest exit they said Don't send to, which
 * the beforeSend gate holds to for good (see [CrashExits.allows]). Both are Android's exit
 * timestamps, and both only ever move forward.
 */
internal class ExitAnswers(private val file: File) {

    private val props by lazy { load() }

    private fun load() = Properties().apply {
        val _ = runCatching { if (file.isFile) file.inputStream().use { load(it) } }
    }

    @get:Synchronized
    val askedUpTo: Long get() = props.getProperty(ASKED)?.toLongOrNull() ?: Long.MIN_VALUE

    @get:Synchronized
    val declinedUpTo: Long get() = props.getProperty(DECLINED)?.toLongOrNull() ?: Long.MIN_VALUE

    /** Exits up to here stay out of the logs a viewer sends: turned down, or before a sign out. */
    @get:Synchronized
    val hiddenFromLogs: Long
        get() = maxOf(declinedUpTo, props.getProperty(SIGNED_OUT)?.toLongOrNull() ?: Long.MIN_VALUE)

    /** A sign out at [timestamp]. Says nothing about what is asked or sent. */
    @Synchronized
    fun markSignedOut(timestamp: Long) {
        props.setProperty(SIGNED_OUT, timestamp.toString())
        save()
    }

    /** Asked about, or sent: not to be offered again. */
    @Synchronized
    fun markAsked(timestamp: Long) {
        if (timestamp <= askedUpTo) return
        props.setProperty(ASKED, timestamp.toString())
        save()
    }

    /** Turned down: not offered again, and never sent, even with the switch on later. */
    @Synchronized
    fun markDeclined(timestamp: Long) {
        if (timestamp > askedUpTo) props.setProperty(ASKED, timestamp.toString())
        if (timestamp > declinedUpTo) props.setProperty(DECLINED, timestamp.toString())
        save()
    }

    private fun save() {
        val _ = runCatching {
            file.parentFile?.mkdirs()
            val partial = File(file.path + ".part")
            partial.outputStream().use { props.store(it, null) }
            partial.renameTo(file)
        }
    }

    private companion object {
        const val ASKED = "askedUpTo"
        const val DECLINED = "declinedUpTo"
        const val SIGNED_OUT = "signedOutUpTo"
    }
}
