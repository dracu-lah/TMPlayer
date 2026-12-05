package com.tmplayer.player

/**
 * libmpv on Android (T9): listed in the engine sheet, not in any build yet, so its line is greyed
 * "Not in this build" and [EngineSelector] plays a stored mpv pick in ExoPlayer
 * ([EngineReason.PickUnavailable]) until a build carries it.
 *
 * Why not yet (checked 2026-12-05, docs/ARCHITECTURE.md "Engine switch"): the maintained prebuilt,
 * `dev.jdtech.mpv:libmpv:1.1.0` (Maven Central, GPL-3.0-or-later, arm64 16 KB aligned, about 27 MB
 * for arm64), ships FFmpeg as shared libraries named `libavcodec.so`, `libavutil.so`,
 * `libswresample.so` and `libswscale.so`, the same names NextLib's FFmpeg decoders (and the app's
 * own container reader) use. One APK can hold only one file of each name, so one side would load
 * the other's FFmpeg: a crash, not a fallback. It also declares minSdk 26 (the app's floor is 23)
 * and ships its own `libc++_shared.so` beside libVLC's. What is left is in the T9 handoff: a libmpv
 * build with FFmpeg linked statically (or renamed), a guard for Android 8.0 and later, and the
 * [EngineBackend] over `dev.jdtech.mpv.MPVLib`.
 */
object MpvRuntime {
    /** No build carries libmpv yet. */
    const val BUNDLED: Boolean = false

    /** Whether libmpv can run on this device: its build, a 64-bit ARM processor and Android 8.0 or later. */
    fun onDevice(): Boolean = BUNDLED &&
        android.os.Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a") &&
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
}
