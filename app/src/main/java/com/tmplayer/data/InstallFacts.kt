package com.tmplayer.data

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.util.concurrent.TimeUnit

/** The install's facts for "Send logs", read from Android; iOS has a twin that answers nothing. */
object InstallFacts {

    /** Whether Android compiled this install ahead of time, who installed it and how long ago: no path, no name. */
    fun line(context: Context): String? {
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
        return LogReport.compiledLine(
            odex = oat?.let { LogReport.sizeOf(File(it, "base.odex")) },
            vdex = oat?.let { LogReport.sizeOf(File(it, "base.vdex")) },
            installer = installer,
            days = installed?.let { TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - it).coerceAtLeast(0) },
        )
    }
}
