package com.tmplayer.data

import android.app.ActivityManager
import android.content.Context

/**
 * This device read once into [LowEndDevice.isLowEnd]: the low RAM flag and the total memory,
 * which do not change while the app runs. False when the system will not say.
 */
object LowEndProbe {

    @Volatile
    private var answer: Boolean? = null

    @Volatile
    private var tight: Boolean? = null

    fun isLowEnd(context: Context): Boolean = answer ?: runCatching {
        LowEndDevice.isLowEnd(
            lowRamDevice = manager(context)?.isLowRamDevice == true,
            totalMemoryBytes = totalMemory(context),
            tv = FormFactor.isTv(context),
        )
    }.getOrDefault(false).also { answer = it }

    /** [LowEndDevice.tightMemory] for this device and this process: low end, or 32-bit on about 2 GB. */
    fun isMemoryTight(context: Context): Boolean = tight ?: runCatching {
        LowEndDevice.tightMemory(
            lowEnd = isLowEnd(context),
            process64Bit = android.os.Process.is64Bit(),
            totalMemoryBytes = totalMemory(context),
        )
    }.getOrDefault(false).also { tight = it }

    /** What the one weak-device rule reads ([FastFacts.weak]). */
    fun facts(context: Context): FastFacts = runCatching {
        FastFacts(
            lowRamDevice = manager(context)?.isLowRamDevice == true,
            totalMemoryBytes = totalMemory(context),
            tv = FormFactor.isTv(context),
            process64Bit = android.os.Process.is64Bit(),
            sdk = android.os.Build.VERSION.SDK_INT,
        )
    }.getOrDefault(FastFacts())

    private fun manager(context: Context): ActivityManager? =
        context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    private fun totalMemory(context: Context): Long? {
        val info = ActivityManager.MemoryInfo().also { manager(context)?.getMemoryInfo(it) }
        return info.totalMem.takeIf { it > 0 }
    }
}
