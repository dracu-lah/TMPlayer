package com.tmplayer

import android.app.Activity
import android.app.Application.ActivityLifecycleCallbacks
import android.os.Bundle
import com.tmplayer.data.MemoryTrim
import com.tmplayer.data.PageQueries
import com.tmplayer.data.Thumbnails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gives the pictures back once the app has been left: [MemoryTrim.AWAY_MS] after the last activity
 * stops, unless one starts first. A rotation is not leaving, and a screen over another (the player
 * over Home, picture in picture) keeps one started. [giveBack] runs on [scope], off the main thread.
 */
internal class AwayTrim(
    private val scope: CoroutineScope,
    private val giveBack: () -> Unit,
) : ActivityLifecycleCallbacks {
    private var started = 0
    private var pending: Job? = null

    override fun onActivityStarted(activity: Activity) {
        started++
        pending?.cancel()
        pending = null
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        if (started > 0 || activity.isChangingConfigurations || MemoryTrim.AWAY_MS <= 0) return
        pending?.cancel()
        pending = scope.launch {
            delay(MemoryTrim.AWAY_MS)
            if (MemoryTrim.away(MemoryTrim.AWAY_MS) == MemoryTrim.Pictures.All) giveBack()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    companion object {
        /**
         * The cache lets its pictures go (one a card still holds is not lost, so the page comes back
         * as it was; the rest come from the disk) and so do the answers nobody asked for lately.
         */
        fun giveBack() {
            val _ = runCatching {
                Thumbnails.trim(everything = true)
                PageQueries.cache.dropIdle(MemoryTrim.IDLE_QUERY_MS)
            }
        }
    }
}
