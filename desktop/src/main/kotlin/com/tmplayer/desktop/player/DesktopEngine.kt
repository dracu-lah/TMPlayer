package com.tmplayer.desktop.player

import com.tmplayer.player.EnginePick

/**
 * The engine chip's rules on the desktop (T9): mpv only, so the chip is HW (`hwdec=auto`) or SW
 * (`hwdec=no`). The device's default is Settings' software decoding (and the panel's line); the
 * chip changes one video, remembered for it on this computer ([com.tmplayer.data.SettingsStore.setVideoEnginePick]).
 */
object DesktopEngine {

    /**
     * The engines a computer has to choose from. libmpv is the only engine bundled on the desktop
     * today (libVLC is not shipped), so the choice is [DesktopEngineChoice.Automatic] or mpv; a build
     * that bundles libVLC adds its choice here and nowhere else.
     */
    fun offered(): List<DesktopEngineChoice> = listOf(DesktopEngineChoice.Automatic, DesktopEngineChoice.Mpv)

    /** Software or not for a video with [pick] stored, on a computer whose default is [deviceSoftware]. */
    fun softwareFor(pick: EnginePick?, deviceSoftware: Boolean): Boolean = when (pick) {
        EnginePick.Software -> true
        EnginePick.Hardware -> false
        // VLC, mpv and the system player are Android's; a stored one (never synced, so only from a
        // build that offered them here) plays as the device's default.
        else -> deviceSoftware
    }

    /** What the chip stores for this video: nothing when it matches the device's default, so the video follows it again. */
    fun pickFor(software: Boolean, deviceSoftware: Boolean): EnginePick? = when {
        software == deviceSoftware -> null
        software -> EnginePick.Software
        else -> EnginePick.Hardware
    }
}

/**
 * Settings' default engine on a computer, stored as [key] in `desktop.properties`: [Automatic] lets
 * TMPlayer choose (what [com.tmplayer.player.EngineAdvisor.forDesktop] recommends), [Mpv] names libmpv.
 * Anything unknown, blank or missing reads as [Automatic].
 */
enum class DesktopEngineChoice(val key: String) {
    Automatic("automatic"),
    Mpv("mpv"),
    ;

    companion object {
        fun from(stored: String?): DesktopEngineChoice {
            val clean = stored?.trim()?.lowercase()?.takeIf { it.length <= 20 } ?: return Automatic
            return entries.firstOrNull { it.key == clean } ?: Automatic
        }
    }
}
