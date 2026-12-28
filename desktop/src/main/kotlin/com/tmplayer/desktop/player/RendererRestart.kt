package com.tmplayer.desktop.player

import com.tmplayer.data.ResumeState

/** How the video stood when the renderer changed, for the engine opened in its place. */
internal data class Carried(
    val itemId: String,
    val status: PlaybackStatus,
    val tracks: ResumeState,
    /** A subtitle file that was on, or null when a track of the video's own or none was. */
    val subtitle: String?,
) {
    fun applyTo(prefs: OpenPrefs): OpenPrefs = prefs.copy(
        paused = !status.playing,
        speed = status.speed,
        scale = status.scale,
        volume = status.volume,
        muted = status.muted,
        volumeBoost = status.volumeBoost,
        nightMode = status.nightMode,
        downmix = status.downmix,
        subtitleStyle = status.subtitleStyle,
        delays = status.delays,
        hwdec = OpenPrefs.hwdecFor(status.softwareDecoding),
        resume = tracks,
    )
}

/** At most [MOST] restarts in [WITHIN_MS]: a computer that keeps losing its device is told, not looped. */
internal class RestartBudget(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val spent = ArrayDeque<Long>()

    fun allow(): Boolean {
        val at = now()
        while (spent.isNotEmpty() && at - spent.first() > WITHIN_MS) spent.removeFirst()
        if (spent.size >= MOST) return false
        spent.addLast(at)
        return true
    }

    private companion object {
        const val MOST = 2
        const val WITHIN_MS = 5 * 60_000L
    }
}
