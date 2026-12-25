package com.tmplayer.desktop.player

import com.tmplayer.player.EnginePick

/**
 * The decoder's rules on the desktop (T9): mpv only, hardware (`hwdec=auto`) or software (`hwdec=no`).
 * The device's default is Settings' software decoding (and the panel's line); a pick stored for one
 * video by an earlier build's player chip still counts until the panel's line is used on it.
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
