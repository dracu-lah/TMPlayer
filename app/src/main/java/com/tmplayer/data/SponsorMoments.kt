package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A finished download as the sponsor flow sees it (place 6), apart from a finished video: both set
 * [SupportReminder.moment], and the shell tells them apart by this time. The one line after a
 * download is taken once ([take]), so a screen rebuilt behind the player does not post it twice.
 */
object SponsorMoments {
    private val download = MutableStateFlow(0L)
    private var taken = 0L

    /** When the last download landed, or 0. */
    val downloadAt: StateFlow<Long> get() = download

    /** A download landed in Downloads at [at]: the same time [SupportReminder.downloadFinished] was given. */
    fun downloadFinished(at: Long) {
        download.value = at
    }

    /** Takes the moment at [at], true the first time only. */
    @Synchronized
    fun take(at: Long): Boolean {
        if (at <= 0L || at == taken) return false
        taken = at
        return true
    }
}
