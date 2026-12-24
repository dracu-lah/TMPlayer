package com.tmplayer.ui.browse

import com.tmplayer.data.FeedLane
import com.tmplayer.data.FeedMerge
import com.tmplayer.data.FolderFeed
import com.tmplayer.data.HomeRows
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What Home's folder video rows are read with (folders plan, section 3): one search across the
 * account, shared by every folder and kept [WINDOW_MS], then a page of one member at a time only
 * while a row is not final ([FolderFeed]). A page read once serves every folder the chat is in, and
 * stays for the life of this Home: a refresh asks for the window again and nothing else, which is
 * where a chat's new videos show.
 *
 * Called from the main thread only, like the rest of Home's view model.
 */
internal class HomeFolderFeed(
    scope: CoroutineScope,
    private val clock: () -> Long,
    private val window: suspend () -> FolderFeed.Window,
    private val page: suspend (chatId: Long) -> MediaPage,
    /** A chat already read elsewhere on Home (a starred row), which then costs nothing here. */
    private val held: (chatId: Long) -> Pair<List<MediaItem>, FeedLane>?,
    private val keep: suspend (List<MediaItem>) -> List<MediaItem>,
) {
    /** A failed read is the asking row's alone to report, never the scope's. */
    private val own = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext.job))

    /** Chats read for one row, and for every folder row in one visit. */
    var rowCap = ROW_CHATS
    var visitCap = VISIT_CHATS

    private var visit = 0
    private var shared: Deferred<FolderFeed.Window>? = null
    private var sharedAt = 0L
    private val pages = HashMap<Long, Deferred<MediaPage>>()

    private val _reads = MutableStateFlow<Map<Int, HomeRows.FolderRead>>(emptyMap())
    val reads: StateFlow<Map<Int, HomeRows.FolderRead>> = _reads.asStateFlow()

    /** Last session's tiles, until this run has read the folder itself. */
    fun seed(folderId: Int, videos: List<MediaItem>) {
        if (videos.isNotEmpty()) _reads.update { if (folderId in it) it else it + (folderId to HomeRows.FolderRead(videos, loaded = false)) }
    }

    /** A new visit: the window is searched again and the visit's chats are counted afresh. */
    fun refresh() {
        visit = 0
        shared = null
    }

    fun clear() {
        refresh()
        pages.values.forEach { it.cancel() }
        pages.clear()
        _reads.value = emptyMap()
    }

    /** A folder that failed for good: it shows what it has, so an empty one gives up its place. */
    fun giveUp(folderId: Int) {
        _reads.update { it + (folderId to HomeRows.FolderRead(it[folderId]?.videos.orEmpty(), loaded = true)) }
    }

    /** Reads the newest videos of [members]; a failure is thrown and keeps what is on screen. */
    suspend fun read(folderId: Int, members: List<Long>) {
        var state = FolderFeed.start(members, emptyMap(), searched())
        val have = state.lanes.mapTo(HashSet()) { it.chatId }
        for (chatId in have) {
            val ready = held(chatId)
            if (ready != null) {
                state = state.copy(
                    lanes = state.lanes.map { if (it.chatId == chatId) ready.second else it },
                    videos = state.videos + ready.first,
                )
            } else {
                val asked = pages[chatId]?.takeIf { it.isCompleted && !it.isCancelled } ?: continue
                state = FolderFeed.read(state, chatId, asked.await(), counted = false)
            }
        }
        while (true) {
            val lane = FolderFeed.next(state, FolderFeed.ROW_VIDEOS, rowCap) ?: break
            val asked = pages[lane.chatId]
            val counted = asked == null
            if (counted && visit >= visitCap) break
            val running = asked ?: own.async { page(lane.chatId) }.also {
                pages[lane.chatId] = it
                visit++
            }
            val answer = runCatchingCancellable { running.await() }.getOrElse { failure ->
                pages.remove(lane.chatId)
                throw failure
            }
            state = FolderFeed.read(state, lane.chatId, answer, counted)
        }
        val settled = FeedMerge.settled(state.videos, state.lanes)
        // Ten in their final place, or else everything found: the caps stopped the read.
        val found = if (settled.size >= FolderFeed.ROW_VIDEOS) settled else state.videos.distinctBy { it.id }.sortedWith(FeedMerge.newestFirst)
        val kept = keep(found)
        _reads.update { it + (folderId to HomeRows.FolderRead(kept, loaded = true, complete = state.lanes.all { lane -> lane.done })) }
    }

    private suspend fun searched(): FolderFeed.Window {
        val now = clock()
        val running = shared?.takeIf { now - sharedAt < WINDOW_MS && !it.isCancelled }
            ?: own.async { window() }.also {
                shared = it
                sharedAt = now
            }
        return runCatchingCancellable { running.await() }.getOrElse { failure ->
            shared = null
            throw failure
        }
    }

    companion object {
        const val WINDOW_MS = 3 * 60_000L

        /** Phone, desktop. */
        const val ROW_CHATS = 10
        const val VISIT_CHATS = 40

        /** A television, which is weak. */
        const val TV_ROW_CHATS = 6
        const val TV_VISIT_CHATS = 18
    }
}
