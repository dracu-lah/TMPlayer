package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * A count of downloads that landed in Downloads during this run of the app. Nothing reads it for its
 * value: a screen that wants to look again when a download finishes (the storage popup's size check)
 * keys on it, and a count never replays a missed event the way a signal would.
 */
object DownloadsLanded {
    private val landed = MutableStateFlow(0)
    val count: StateFlow<Int> get() = landed

    fun note() {
        landed.update { if (it == Int.MAX_VALUE) 0 else it + 1 }
    }
}
