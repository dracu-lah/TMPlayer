package com.tmplayer.demo

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.player.StreamStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** Where one demo download is. */
sealed interface DemoDownload {
    data object Waiting : DemoDownload

    data class Running(val done: Long, val total: Long) : DemoDownload

    data class Done(val file: File) : DemoDownload

    data class Failed(val reason: String) : DemoDownload
}

/**
 * The demo's downloads (CP35), by clip slug: in memory, so they end with the process, and the files
 * under `cacheDir/demo/downloads`, which [clear] (from [DemoSession.leave]) and [DemoSession.sweep]
 * delete. One clip is fetched at a time by [drain], which [DemoDownloadService] runs on a worker
 * thread; asking for a clip that is already waiting, running or saved does nothing. Everything here
 * ends with the demo: [clear] stops the running fetch (it deletes its `.part` and never renames it)
 * and forgets the queue, so no download can finish into a demo that was left.
 */
object DemoDownloads {
    private const val TAG = "tm-demo"

    /** Extra on the intent that opens the demo on its Downloads page (the notification's tap). */
    const val EXTRA_OPEN = "com.tmplayer.demo.OPEN_DOWNLOADS"

    /** Free space wanted over the clip's size: 10 percent. */
    private const val HEADROOM = 1.1

    private val states = MutableStateFlow<Map<String, DemoDownload>>(emptyMap())

    val state: StateFlow<Map<String, DemoDownload>> = states.asStateFlow()

    private val lock = Any()
    private val queue = ArrayDeque<DemoClip>()

    // Written under [lock]; the volatile reads are the running fetch's cancel poll.
    @Volatile private var epoch = 0
    @Volatile private var cancelling = 0
    private var attempts = 0
    private var running: DemoClip? = null
    private var runningAttempt = 0

    /** The fetch itself, replaceable by a test. */
    internal var fetcher: (clip: DemoClip, target: File, cancelled: () -> Boolean, onProgress: (Long, Long) -> Unit) -> DemoFetch.Result =
        { clip, target, cancelled, onProgress -> DemoFetch.fetch(clip.url, clip.sha256, clip.sizeBytes, target, cancelled, onProgress) }

    /** The free bytes where the clips go, replaceable by a test. */
    internal var freeBytes: (File) -> Long = { dir -> generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace ?: 0L }

    /** Starts the service that fetches; a test swaps it for nothing. */
    internal var launcher: (Context) -> Unit = { app ->
        ContextCompat.startForegroundService(app, Intent(app, DemoDownloadService::class.java))
    }

    /** The folder the finished clips are in. */
    fun dir(context: Context): File = File(DemoSession.dir(context), "downloads")

    /**
     * Queues [clip]. False when it is already waiting, running or saved (one job per clip); a
     * failed one starts again.
     */
    fun start(context: Context, clip: DemoClip): Boolean {
        val app = context.applicationContext
        synchronized(lock) {
            if (states.value[clip.slug].let { it is DemoDownload.Waiting || it is DemoDownload.Running }) return false
            val saved = fileFor(app, clip.slug)
            if (saved != null) {
                states.update { it + (clip.slug to DemoDownload.Done(saved)) }
                return false
            }
            queue.addLast(clip)
            states.update { it + (clip.slug to DemoDownload.Waiting) }
        }
        val launched = runCatching { launcher(app) }
        launched.exceptionOrNull()?.let { error ->
            // No service to fetch: the clip must not wait for nobody.
            Logger.w(TAG, "the download service could not start", error)
            synchronized(lock) {
                if (queue.remove(clip)) states.update { it + (clip.slug to DemoDownload.Failed(L.demoDownloadFailed)) }
            }
            return false
        }
        return true
    }

    /**
     * Stops, dismisses or removes [slug]: the running fetch is cancelled (its `.part` goes), a
     * waiting one leaves the queue, a failed one is forgotten and a saved one's file is deleted.
     */
    fun cancel(context: Context, slug: String) {
        synchronized(lock) {
            if (running?.slug == slug) cancelling = runningAttempt
            queue.removeAll { it.slug == slug }
            states.update { it - slug }
        }
        fileFor(context, slug)?.delete()
    }

    /** The finished file of [slug], or null when it is not downloaded. */
    fun fileFor(context: Context, slug: String): File? = File(dir(context), "$slug.mp4").takeIf { it.isFile }

    /** The slug being fetched, for the notification's Cancel. */
    internal fun runningSlug(): String? = synchronized(lock) { running?.slug }

    /** Whether a clip is waiting for [drain]. */
    internal fun hasWork(): Boolean = synchronized(lock) { queue.isNotEmpty() }

    /** The service ended without the demo being left (system, time limit): nothing goes on in the background. */
    internal fun abort() {
        synchronized(lock) {
            val text = L.demoDownloadFailed
            running?.let { clip ->
                cancelling = runningAttempt
                states.update { it + (clip.slug to DemoDownload.Failed(text)) }
            }
            queue.forEach { clip -> states.update { it + (clip.slug to DemoDownload.Failed(text)) } }
            queue.clear()
        }
    }

    /**
     * Forgets every download, stops the running fetch and deletes the files. The running thread
     * sees the new epoch, so it deletes what it holds and records nothing.
     */
    fun clear(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            epoch++
            queue.clear()
            states.value = emptyMap()
        }
        runCatching {
            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(DemoDownloadService.NOTIFICATION_ID)
            manager.cancel(DemoDownloadService.DONE_ID)
        }
        dir(app).deleteRecursively()
    }

    /**
     * Fetches the queue, one clip at a time, on the calling thread, until it is empty. [onClip]
     * says which clip starts, [onProgress] how far it is, [onSaved] that it was saved.
     */
    internal fun drain(
        context: Context,
        onClip: (DemoClip) -> Unit = {},
        onProgress: (DemoClip, Long, Long) -> Unit = { _, _, _ -> },
        onSaved: (DemoClip) -> Unit = {},
    ) {
        val app = context.applicationContext
        while (true) {
            val (clip, ids) = synchronized(lock) {
                val next = queue.removeFirstOrNull() ?: return
                running = next
                runningAttempt = ++attempts
                next to (epoch to runningAttempt)
            }
            onClip(clip)
            try {
                if (runOne(app, clip, ids.first, ids.second, onProgress)) onSaved(clip)
            } finally {
                synchronized(lock) { running = null }
            }
        }
    }

    /** True when [clip] was saved into the demo that is still open. */
    private fun runOne(app: Context, clip: DemoClip, mine: Int, attempt: Int, onProgress: (DemoClip, Long, Long) -> Unit): Boolean {
        val folder = dir(app)
        val target = File(folder, "${clip.slug}.mp4")
        val cancelled = { epoch != mine || cancelling == attempt }
        val needed = (clip.sizeBytes * HEADROOM).toLong()
        val free = freeBytes(folder)
        if (free < needed) {
            finish(clip, mine, attempt, DemoDownload.Failed(L.demoDownloadSpace(needed = StreamStats.formatBytes(needed), free = StreamStats.formatBytes(free))))
            return false
        }
        publish(clip, mine, attempt, DemoDownload.Running(0, clip.sizeBytes))
        val result = runCatching {
            fetcher(clip, target, cancelled) { done, total ->
                publish(clip, mine, attempt, DemoDownload.Running(done, total))
                onProgress(clip, done, total)
            }
        }.getOrElse {
            Logger.w(TAG, "download of ${clip.slug} failed", it)
            DemoFetch.Result.Failed(DemoFetch.Reason.Network)
        }
        return when (result) {
            is DemoFetch.Result.Done -> finish(clip, mine, attempt, DemoDownload.Done(result.file), result.file)
            is DemoFetch.Result.Failed -> {
                Logger.w(TAG, "download of ${clip.slug} gave ${result.reason}")
                val failed = if (result.reason == DemoFetch.Reason.Cancelled) null else DemoDownload.Failed(L.demoDownloadFailed)
                finish(clip, mine, attempt, failed)
                false
            }
        }
    }

    private fun publish(clip: DemoClip, mine: Int, attempt: Int, now: DemoDownload) {
        synchronized(lock) {
            if (epoch == mine && cancelling != attempt) states.update { it + (clip.slug to now) }
        }
    }

    /**
     * Records the end of [clip]'s [attempt], or forgets it for a null [now]. A demo left
     * meanwhile records nothing and its [file] is deleted. True when the end is a saved file.
     */
    private fun finish(clip: DemoClip, mine: Int, attempt: Int, now: DemoDownload?, file: File? = null): Boolean {
        synchronized(lock) {
            val stale = epoch != mine || cancelling == attempt
            if (stale) {
                // Whoever cancelled or aborted this attempt already set the state; a newer ask for
                // the same clip may own it now, so it is left alone.
                file?.delete()
                return false
            }
            states.update { if (now == null) it - clip.slug else it + (clip.slug to now) }
            return now is DemoDownload.Done
        }
    }
}
