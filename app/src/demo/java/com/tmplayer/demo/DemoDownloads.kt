package com.tmplayer.demo

import android.content.Context
import com.tmplayer.platform.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * under `cacheDir/demo/downloads`, which [DemoSession.leave] and [DemoSession.sweep] delete.
 * Nothing is fetched yet: [start] only logs until the download service is built.
 */
object DemoDownloads {
    private const val TAG = "tm-demo"

    private val states = MutableStateFlow<Map<String, DemoDownload>>(emptyMap())

    val state: StateFlow<Map<String, DemoDownload>> = states.asStateFlow()

    /** The folder the finished clips are in. */
    fun dir(context: Context): File = File(DemoSession.dir(context), "downloads")

    fun start(context: Context, clip: DemoClip) {
        Logger.i(TAG, "download of ${clip.slug} asked, not built yet")
    }

    fun cancel(context: Context, slug: String) {
        Logger.i(TAG, "cancel of $slug asked, not built yet")
    }

    /** The finished file of [slug], or null when it is not downloaded. */
    fun fileFor(context: Context, slug: String): File? = File(dir(context), "$slug.mp4").takeIf { it.isFile }

    /** Forgets every download; the files go with the demo's folder. */
    fun clear(context: Context) {
        states.value = emptyMap()
    }
}
