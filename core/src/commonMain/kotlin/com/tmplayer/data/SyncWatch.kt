package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate

/**
 * A change to anything the sync file holds (a mark, a list, a favourite, the chosen chats, a
 * folder) asks for a write, wherever in the app it was made: the stores are watched, not the call
 * sites. Nothing is computed while a video is open (leaving the player writes), and nothing is
 * asked for what the file already holds, so taking another device's file in answers nobody.
 */
class SyncWatch(
    private val playing: () -> Boolean,
    /** What this device would put in the file, the same for the same stores. */
    private val local: suspend () -> Any,
    /** Whether the file as last seen already holds everything here. */
    private val covered: suspend () -> Boolean,
    private val ask: () -> Unit,
) {
    /** Collects [changes], one look for each burst of them, until cancelled. */
    suspend fun watch(changes: Flow<Any>) {
        var before: Any? = null
        changes.conflate().collect {
            if (before != null) delay(NOTICE_MS)
            if (playing()) return@collect
            try {
                val now = local()
                val first = before == null
                if (now == before) return@collect
                before = now
                if (!first && !covered()) ask()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A store that cannot be read: the next change looks again.
            }
        }
    }

    companion object {
        /** A burst of store writes is looked at once. */
        const val NOTICE_MS = 2_000L
    }
}
