package com.tmplayer.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/**
 * Whether an ending for [reason] ([ApplicationExitInfo]) on Android [sdk] was the phone closing the
 * app: signalled, low memory, too many resources, asked to stop, other, or frozen. Under Android 11
 * the reason is unknown, and from 14 the download job carries on by itself.
 */
fun closedByPhone(reason: Int, sdk: Int): Boolean =
    sdk >= Build.VERSION_CODES.R && sdk < Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        (reason == 2 || reason == 3 || reason == 9 || reason == 10 || reason == 13 || reason == 14)

/**
 * Whether the app's last ending was the phone's doing. Not after an update, which Android before 14
 * reports as asked to stop. Blocking: call it off the main thread.
 */
fun lastExitWasThePhone(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    return runCatching {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val last = manager.getHistoricalProcessExitReasons(context.packageName, 0, 0)
            .filter { it.processName == context.packageName }
            .maxByOrNull { it.timestamp } ?: return false
        // Nullable for iOS, which knows no update time: unknown is never counted against the phone.
        val updated: Long? = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        updated != null && updated < last.timestamp && closedByPhone(last.reason, Build.VERSION.SDK_INT)
    }.logFailure("ClosedWhileDownloading", "read the last exit").getOrDefault(false)
}

/** One past ending as a line of Send logs; Android promises nothing about [description]. */
fun exitLine(time: String, reason: Int, importance: Int, status: Int, description: String?): String {
    val name = EXIT_NAMES.getOrNull(reason) ?: "unnamed"
    val said = description?.replace(Regex("\\s+"), " ")?.trim()?.take(MAX_DESCRIPTION).orEmpty()
    return "Exit $time: reason $reason ($name), importance $importance, status $status" +
        if (said.isEmpty()) "" else ", $said"
}

private const val MAX_DESCRIPTION = 120

/** [ApplicationExitInfo]'s reasons, by number. */
private val EXIT_NAMES = listOf(
    "unknown", "exit self", "signaled", "low memory", "crash", "native crash", "not responding",
    "initialization failure", "permission change", "excessive resource usage", "user requested",
    "user stopped", "dependency died", "other", "freezer", "package state change", "package updated",
)
