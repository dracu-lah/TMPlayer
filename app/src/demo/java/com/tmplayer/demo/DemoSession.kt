package com.tmplayer.demo

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.lifecycleScope
import com.tmplayer.data.DataSandbox
import com.tmplayer.data.DemoEntry
import com.tmplayer.data.SettingsStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.platform.Logger
import com.tmplayer.player.PlaybackService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.lang.ref.WeakReference

/**
 * The reviewer demo's life (CP35): in with [enter], out with [leave], and [sweep] for a process
 * that ended inside it. While it is on, the settings, watched list and bookmarks are in-memory
 * copies ([DataSandbox]) and its files live only under `cacheDir/demo`, so leaving, a crash or a
 * killed process leaves nothing of the demo behind. Main thread only, apart from [enter]'s read.
 */
object DemoSession : DemoEntry {

    private const val TAG = "tm-demo"

    private val on = MutableStateFlow(false)

    /** Whether the demo is open. */
    val active: StateFlow<Boolean> = on.asStateFlow()

    /** The demo's activities alive now, finished together by [leave]. */
    private val screens = mutableListOf<WeakReference<Activity>>()

    /** The online metadata the demo replaced, put back by [leave]. */
    private var metadataBefore: OnlineMetadata? = null

    private var opening = false

    /** The demo's own folder: its downloads and its metadata cache, and nothing outside it. */
    fun dir(context: Context): File = File(context.applicationContext.cacheDir, "demo")

    override fun open(activity: Activity) {
        val owner = activity as? ComponentActivity ?: return
        if (opening) return
        opening = true
        owner.lifecycleScope.launch {
            try {
                enter(owner)
                owner.startActivity(DemoActivity.intent(owner))
            } finally {
                opening = false
            }
        }
    }

    /**
     * Opens the sandbox with this device's settings (no account's) and background audio on, so
     * the media playback service is one press away. Does nothing when the demo is already open.
     */
    suspend fun enter(context: Context) {
        if (on.value) return
        val app = context.applicationContext
        DataSandbox.fill(app)
        try {
            // A screen that went away while the copy was read takes the demo with it.
            currentCoroutineContext().ensureActive()
            SettingsStore(app).setBackgroundAudio(true)
        } catch (e: CancellationException) {
            DataSandbox.clear()
            throw e
        }
        metadataBefore = OnlineMetadata.current
        on.value = true
        Logger.i(TAG, "demo opened")
    }

    /** Called by each demo activity in `onCreate`, so [leave] can close it. */
    fun attach(activity: Activity) {
        screens.removeAll { it.get().let { open -> open == null || open === activity } }
        screens += WeakReference(activity)
    }

    /**
     * Back to the sign in: the demo's services and notifications stop, the metadata and the real
     * stores are back, `cacheDir/demo` is deleted and every demo activity finishes, [activity]
     * with them. The sign in (MainActivity, under them in the task) shows again. Safe to call twice.
     */
    fun leave(activity: Activity) {
        val app = activity.applicationContext
        DemoDownloads.clear(app)
        app.stopService(Intent(app, DemoDownloadService::class.java))
        PlaybackService.stop(app)
        NotificationManagerCompat.from(app).cancel(DemoDownloadService.NOTIFICATION_ID)
        if (on.value) OnlineMetadata.current = metadataBefore
        metadataBefore = null
        DataSandbox.clear()
        sweep(app)
        on.value = false
        val open = screens.mapNotNull { it.get() } + activity
        screens.clear()
        open.distinct().filterNot { it.isFinishing }.forEach { it.finish() }
        Logger.i(TAG, "demo closed")
    }

    override fun sweep(context: Context) {
        val dir = dir(context)
        if (!dir.exists()) return
        if (!dir.deleteRecursively()) Logger.w(TAG, "the demo folder could not all be deleted")
    }
}
