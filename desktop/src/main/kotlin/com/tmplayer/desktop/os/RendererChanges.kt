package com.tmplayer.desktop.os

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.tmplayer.desktop.player.MpvNatives
import com.tmplayer.platform.Logger

/**
 * How often Skiko has changed the window's renderer, a lost graphics device above all
 * ([DeviceLoss]). mpv is tied to the device it started on, so an open player makes a new engine
 * at each change, and Fast mode does not judge the frames around one.
 */
object RendererChanges {
    var count by mutableIntStateOf(0)
        private set

    /**
     * On the event thread, after Skiko has switched. The idle engine goes first, and one in use is
     * then destroyed rather than pooled when its player lets go of it.
     */
    fun note(releasePool: () -> Unit = MpvNatives::releasePool) {
        val why = DeviceLoss.Session.shared.lastReason
        if (why != 0) {
            DeviceLoss.Session.shared.lastReason = 0
            Logger.w("Window", "Drawing again with ${RenderCheck.api ?: "another renderer"} after a lost device (0x${Integer.toHexString(why)})")
        }
        releasePool()
        count++
    }
}
