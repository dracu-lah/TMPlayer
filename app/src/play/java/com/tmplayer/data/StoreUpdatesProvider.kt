package com.tmplayer.data

import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The Google Play build (-PtmPlay=true): Play's in-app updates tell this app about new versions.
 * On the main thread, because the consent screen's launcher is called from it; a failure in one
 * of its jobs is logged and never ends the process.
 */
fun createStoreUpdates(context: Context): StoreUpdates {
    val app = context.applicationContext
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, e -> Logger.w("PlayUpdates", "Update job failed", e) },
    )
    return PlayStoreUpdates(
        manager = AppUpdateManagerFactory.create(app),
        scope = scope,
        skippedVersion = { SettingsStore(app).updatePrefs.skippedVersion() },
    )
}
