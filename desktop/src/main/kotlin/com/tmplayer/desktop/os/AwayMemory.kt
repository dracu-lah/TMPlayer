package com.tmplayer.desktop.os

import com.tmplayer.data.MemoryTrim
import com.tmplayer.data.PageQueries
import com.tmplayer.data.Thumbnails
import com.tmplayer.platform.Background
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gives the pictures kept in memory back once the window has been minimised or hidden for
 * [MemoryTrim.AWAY_MS], as Android's `AwayTrim` does. A card still on a page holds its own picture,
 * so the page comes back as it was; the rest load from the disk again.
 *
 * With a video open ([busy]: it plays on while the window is away, on a television it is cast to
 * too) nothing goes, and it is asked again as long as the window stays away. [collect] follows the
 * trim because the pictures are native memory that only a collection frees.
 */
class AwayMemory(
    private val scope: CoroutineScope,
    private val giveBack: () -> Unit = ::giveBack,
    private val collect: () -> Unit = System::gc,
    private val heapMb: () -> Long = ::heapUsedMb,
    private val log: (String) -> Unit = { System.err.println("I/AwayMemory: $it") },
) {
    /** Whether a video is open now; set by the window. */
    @Volatile
    var busy: () -> Boolean = { false }

    private var pending: Job? = null

    @Synchronized
    fun away() {
        pending?.cancel()
        pending = scope.launch {
            do delay(MemoryTrim.AWAY_MS) while (busy())
            val _ = runCatchingCancellable {
                val before = heapMb()
                giveBack()
                collect()
                log("pictures given back, heap ${before} MB, then ${heapMb()} MB")
            }.onFailure { log("could not give the pictures back: ${it.javaClass.simpleName}") }
        }
    }

    @Synchronized
    fun back() {
        pending?.cancel()
        pending = null
    }

    companion object {
        /** The process's, for the main window (`WindowPresence`). */
        val live = AwayMemory(Background.scope)

        /** The pictures, and the answers nobody asked for lately. */
        fun giveBack() {
            Thumbnails.trim(everything = true)
            PageQueries.cache.dropIdle(MemoryTrim.IDLE_QUERY_MS)
        }

        private fun heapUsedMb(): Long = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / (1024 * 1024) }
    }
}
