package com.tmplayer.data

/**
 * What the player does differently on a low-end device, pure so it is tested alone (ANR triage,
 * 2026-11-18): a Redmi 6A (4 cores, 2 GB, Android 9) stopped answering while FFmpeg decoded the
 * picture in software (`ExoPlayer:SimpleDecoder` in `FfmpegVideoDecoder.decode`). NextLib starts
 * one decoding thread per core, so all four cores went to the picture and none was left for the
 * screen. A normal device is left exactly as it was.
 *
 * Not changed: holding the decoder back until the player's screen has resumed. The trace was
 * of steady decoding well into the video, which a later start would not have helped.
 */
object LowEndDevice {

    /**
     * Low end for this purpose: Android's own low RAM flag, or less memory than
     * [DeviceFitRules]'s line (2 GiB on a phone, 1.5 GiB on a TV). Unlike [DeviceFitRules.assess],
     * an old Android version or a 32-bit only device is not counted: that says nothing of its CPU.
     */
    fun isLowEnd(lowRamDevice: Boolean, totalMemoryBytes: Long?, tv: Boolean): Boolean {
        val line = if (tv) DeviceFitRules.TV_MEMORY_BYTES else DeviceFitRules.PHONE_MEMORY_BYTES
        return lowRamDevice || (totalMemoryBytes != null && totalMemoryBytes in 1 until line)
    }

    /**
     * Whether the player's memory levers take their small settings (the read ahead, VLC's cache,
     * FFmpeg's decoding threads, Home's pictures while a video plays): [lowEnd], or a 32-bit
     * process on a device with about 2 GB or less. Such a process has the memory of a 2 GB device
     * and FFmpeg's frames, TDLib and the codec all in it (TMP-8H4B, 2026-12-03: a TCL TV, Android
     * 11, armeabi-v7a only, 2 GB, which [isLowEnd] leaves out as a TV over 1.5 GiB; its H.264 went
     * from the chip to FFmpeg on all four cores and the app was killed for memory). A 64-bit
     * process on the same memory, and every device over [TIGHT_32_BIT_BYTES], is left as it was.
     */
    fun tightMemory(lowEnd: Boolean, process64Bit: Boolean, totalMemoryBytes: Long?): Boolean =
        lowEnd || (!process64Bit && totalMemoryBytes != null && totalMemoryBytes in 1 until TIGHT_32_BIT_BYTES)

    /** A "2 GB" device reports anything from 1.8 to 2 GiB, a 3 GB one over 2.7 GiB: the line is between. */
    const val TIGHT_32_BIT_BYTES: Long = 5L * 1024 * 1024 * 1024 / 2

    /**
     * The decoding threads for FFmpeg's software video decoder: null leaves NextLib's own (one per
     * core). On a low-end device, half the cores rounded up and never all of them, so at least
     * one is free for the screen and the sound: 2 of 4, 4 of 8, 1 of 2 or of 1.
     */
    fun softwareVideoThreads(cores: Int, lowEnd: Boolean): Int? {
        if (!lowEnd || cores <= 0) return null
        return ((cores + 1) / 2).coerceAtMost(cores - 1).coerceAtLeast(1)
    }
}
