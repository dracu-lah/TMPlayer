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

    private var opening = false

    /** Android 13's notification question, put once per demo at its first download; [leave] resets it. */
    var askedNotifications = false

    /** The demo's own folder: its downloads and its metadata cache, and nothing outside it. */
    fun dir(context: Context): File = File(context.applicationContext.cacheDir, "demo")

    override fun open(activity: Activity) {
        val owner = activity as? ComponentActivity ?: return
        if (opening) return
        opening = true
        owner.lifecycleScope.launch {
            try {
                if (enter(owner)) owner.startActivity(DemoActivity.intent(owner))
            } finally {
                opening = false
            }
        }
    }

    override fun bringBack(activity: Activity): Boolean {
        if (!on.value) return false
        // DemoActivity is singleTask in its own task: this brings that task up with the screen it
        // had (the intent only delivers to it), or opens it again when the system dropped it.
        activity.startActivity(DemoActivity.intent(activity))
        return true
    }

    /**
     * Opens the sandbox with this device's settings (no account's) and background audio on, so
     * the media playback service is one press away. True once the demo is open, also when it
     * already was; false when it could not open, with nothing of it left. The demo's screens
     * start only after this, so every store they build is on the copy ([DataSandbox]).
     */
    suspend fun enter(context: Context): Boolean = enter(context) { it.setBackgroundAudio(true) }

    /** [enter] with the first write into the copy given, so a test can make it fail. */
    internal suspend fun enter(context: Context, seed: suspend (SettingsStore) -> Unit): Boolean {
        if (on.value) return true
        val app = context.applicationContext
        try {
            DataSandbox.fill(app)
            // A screen that went away while the copy was read takes the demo with it.
            currentCoroutineContext().ensureActive()
            seed(SettingsStore(app))
            DemoMetadata.install(app)
        } catch (e: Throwable) {
            DemoMetadata.restore()
            DataSandbox.clear()
            // An install that failed part way may have written into the demo's cache folder.
            runCatching { sweep(app) }
            if (e is CancellationException || e !is Exception) throw e
            Logger.w(TAG, "the demo could not open", e)
            return false
        }
        on.value = true
        Logger.i(TAG, "demo opened")
        return true
    }

    /** Called by each demo activity in `onCreate`, so [leave] can close it. */
    fun attach(activity: Activity) {
        screens.removeAll { it.get().let { open -> open == null || open === activity } }
        screens += WeakReference(activity)
    }

    /**
     * Back to the sign in: the demo's services and notifications stop, every demo activity is
     * asked to finish, [activity] with them, then the metadata and the real stores are back and
     * `cacheDir/demo` is deleted. The sign in (MainActivity, under them in the task) shows again.
     * Safe to call twice.
     */
    fun leave(activity: Activity) {
        val app = activity.applicationContext
        DemoDownloads.clear(app)
        app.stopService(Intent(app, DemoDownloadService::class.java))
        PlaybackService.stop(app)
        // profile-notifications: a cancel only, of the demo's own notification
        NotificationManagerCompat.from(app).cancel(DemoDownloadService.NOTIFICATION_ID)
        val open = screens.mapNotNull { it.get() } + activity
        screens.clear()
        open.distinct().filterNot { it.isFinishing }.forEach { it.finish() }
        DemoMetadata.restore()
        // The screens and services above stop later; their stores drop what they still write.
        DataSandbox.clear()
        sweep(app)
        askedNotifications = false
        on.value = false
        Logger.i(TAG, "demo closed")
    }

    override fun sweep(context: Context) {
        val dir = dir(context)
        if (!dir.exists()) return
        if (!dir.deleteRecursively()) Logger.w(TAG, "the demo folder could not all be deleted")
    }
}
