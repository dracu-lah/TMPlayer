package com.tmplayer.desktop.player

import com.tmplayer.player.EnginePick

/**
 * The engine chip's rules on the desktop (T9): mpv only, so the chip is HW (`hwdec=auto`) or SW
 * (`hwdec=no`). The device's default is Settings' software decoding (and the panel's line); the
 * chip changes one video, remembered for it on this computer ([com.tmplayer.data.SettingsStore.setVideoEnginePick]).
 */
object DesktopEngine {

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
