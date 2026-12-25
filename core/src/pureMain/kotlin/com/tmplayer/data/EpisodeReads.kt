package com.tmplayer.data

/**
 * Watches the reads behind one [EpisodeSteps]: a read that failed, or came back with part of its
 * searches unanswered, leaves the steps [EpisodeSteps.unread].
 */
class EpisodeReads {
    var unread = false
        private set

    suspend fun <T> read(partial: (T) -> Boolean = { false }, fetch: suspend () -> T): T? =
        runCatchingCancellable { fetch() }
            .onSuccess { if (partial(it)) unread = true }
            .onFailure { unread = true }
            .getOrNull()
}
