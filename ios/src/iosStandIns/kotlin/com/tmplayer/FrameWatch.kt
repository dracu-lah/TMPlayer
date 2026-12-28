package com.tmplayer

import android.app.Application
import com.tmplayer.data.FastFacts
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.CoroutineScope

/** iOS has no frame figures yet: Fast mode's measured half is Android's. */
internal object FrameWatch {
    @Suppress("UNUSED_PARAMETER")
    fun install(app: Application, facts: FastFacts, settings: SettingsStore, scope: CoroutineScope) = Unit
}

internal fun frameWatchMissing(): String? = "not on iOS"
