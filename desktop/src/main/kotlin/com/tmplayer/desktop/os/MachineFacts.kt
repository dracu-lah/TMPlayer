package com.tmplayer.desktop.os

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import java.io.File
import java.util.concurrent.TimeUnit

/** This computer, for the log: each fact reads as null when it cannot be had. */
internal object MachineFacts {
    private val windows get() = OsInfo.osTag == "windows"
    private val linux get() = OsInfo.osTag == "linux"

    fun processor(): String? = runCatching {
        when {
            windows -> System.getenv("PROCESSOR_IDENTIFIER")
            linux -> cpuModel(File("/proc/cpuinfo").readText())
            else -> sysctl("machdep.cpu.brand_string")
        }
    }.getOrNull()?.let(::clean)

    fun totalMemoryMb(): Long? = runCatching {
        when {
            windows -> {
                val status = WinBase.MEMORYSTATUSEX()
                if (Kernel32.INSTANCE.GlobalMemoryStatusEx(status)) status.ullTotalPhys.toLong() / MB else null
            }
            linux -> memTotalMb(File("/proc/meminfo").readText())
            else -> sysctl("hw.memsize")?.trim()?.toLongOrNull()?.div(MB)
        }
    }.getOrNull()?.takeIf { it > 0 }

    /** "battery", "mains", or null. */
    fun power(): String? = runCatching {
        when {
            windows -> Memory(12).let { status ->
                val got = Function.getFunction("kernel32", "GetSystemPowerStatus").invokeInt(arrayOf<Any>(status))
                // ACLineStatus, the first byte: 0 on battery, 1 on the charger, 255 unknown.
                if (got == 0) null else when (status.getByte(0).toInt()) {
                    0 -> "battery"
                    1 -> "mains"
                    else -> null
                }
            }
            linux -> File("/sys/class/power_supply").listFiles().orEmpty()
                .mapNotNull { File(it, "online").takeIf(File::isFile)?.readText()?.trim() }
                .takeIf { it.isNotEmpty() }
                ?.let { if ("1" in it) "mains" else "battery" }
            else -> null
        }
    }.getOrNull()

    /**
     * Whether the computer is saving power: Windows' battery saver, a Mac's Low Power Mode (macOS 12
     * on) or Linux's power saver profile. False where the system has no way to say.
     */
    fun saving(): Boolean = runCatching {
        when {
            windows -> Memory(12).let { status ->
                // SystemStatusFlag, the fourth byte of SYSTEM_POWER_STATUS.
                Function.getFunction("kernel32", "GetSystemPowerStatus").invokeInt(arrayOf<Any>(status)) != 0 && status.getByte(3).toInt() == 1
            }
            linux -> linuxSaving(
                read("/sys/firmware/acpi/platform_profile"),
                read("/sys/devices/system/cpu/cpu0/cpufreq/energy_performance_preference"),
            )
            else -> hasLowPowerMode(System.getProperty("os.version")) && macLowPower()
        }
    }.getOrDefault(false)

    /** The firmware's profile, else what a power saver asks of the processor. */
    fun linuxSaving(profile: String?, preference: String?): Boolean =
        profile?.trim() in setOf("low-power", "cool", "quiet") || preference?.trim() == "power"

    /** `isLowPowerModeEnabled` came with macOS 12: asking an older one would end the process. */
    fun hasLowPowerMode(version: String?): Boolean = (version?.substringBefore('.')?.toIntOrNull() ?: 0) >= 12

    private fun read(path: String): String? = runCatching { File(path).readText() }.getOrNull()

    private fun macLowPower(): Boolean {
        val objc = NativeLibrary.getInstance("objc")
        val send = objc.getFunction("objc_msgSend")
        val select = objc.getFunction("sel_registerName")
        val type = objc.getFunction("objc_getClass").invokePointer(arrayOf<Any>("NSProcessInfo")) ?: return false
        val info = send.invokePointer(arrayOf<Any?>(type, select.invokePointer(arrayOf<Any>("processInfo")))) ?: return false
        // A BOOL comes back in the lowest byte only.
        return send.invokeInt(arrayOf<Any?>(info, select.invokePointer(arrayOf<Any>("isLowPowerModeEnabled")))) and 0xFF != 0
    }

    fun cpuModel(cpuinfo: String): String? = cpuinfo.lineSequence()
        .firstOrNull { it.startsWith("model name") }?.substringAfter(':', "")?.let(::clean)

    fun memTotalMb(meminfo: String): Long? = meminfo.lineSequence()
        .firstOrNull { it.startsWith("MemTotal:") }
        ?.removePrefix("MemTotal:")?.trim()?.substringBefore(' ')?.toLongOrNull()
        ?.let { it / 1024 }?.takeIf { it > 0 }

    private fun clean(text: String): String? = text.filterNot(Char::isISOControl).trim().take(100).ifEmpty { null }

    private fun sysctl(name: String): String? {
        val process = ProcessBuilder("sysctl", "-n", name).redirectErrorStream(true).start()
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return null
        }
        return process.inputStream.readBytes().decodeToString().takeIf { process.exitValue() == 0 }
    }

    private const val MB = 1024L * 1024
}
