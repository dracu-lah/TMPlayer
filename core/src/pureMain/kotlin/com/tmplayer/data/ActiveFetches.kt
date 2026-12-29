package com.tmplayer.data

/**
 * What TDLib is fetching now, from its file updates, to find a file it fetches for nobody: a video
 * closed or deleted whose request was left running takes the line from the download being waited
 * for. Holds at most [MOST_FILES]. Not thread safe.
 */
class ActiveFetches {
    private class Fetch {
        var sizeBytes = 0L

        /** Time to bytes on disk, about one a second, the first one the start of the window. */
        val seen = ArrayDeque<Pair<Long, Long>>()
    }

    private val files = LinkedHashMap<Int, Fetch>()

    fun note(fileId: Int, active: Boolean, downloadedBytes: Long, sizeBytes: Long, nowMs: Long) {
        if (fileId <= 0 || downloadedBytes < 0) return
        // Taken out and put back, so the file heard of longest ago is the first to go.
        val known = files.remove(fileId)
        if (!active) return
        val fetch = known ?: Fetch()
        fetch.sizeBytes = maxOf(fetch.sizeBytes, sizeBytes)
        val seen = fetch.seen
        if (seen.size > 1 && nowMs - seen[seen.size - 2].first < SAMPLE_MS) seen.removeLast()
        seen.addLast(nowMs to downloadedBytes)
        while (seen.size > 1 && nowMs - seen[1].first >= WINDOW_MS) seen.removeFirst()
        files[fileId] = fetch
        while (files.size > MOST_FILES) files.remove(files.keys.first())
    }

    /**
     * The files over [LEAST_SIZE_BYTES] that grew in the last [WINDOW_MS] and are not [owned], each
     * with the bytes it grew by.
     */
    fun strangers(nowMs: Long, owned: (Int) -> Boolean): List<Pair<Int, Long>> = files.mapNotNull { (id, fetch) ->
        val (heardAt, bytes) = fetch.seen.last()
        val grown = bytes - fetch.seen.first().second
        if (fetch.sizeBytes <= LEAST_SIZE_BYTES || nowMs - heardAt >= WINDOW_MS || grown <= 0 || owned(id)) {
            null
        } else {
            id to grown
        }
    }

    fun clear() = files.clear()

    companion object {
        const val WINDOW_MS = 10_000L
        const val SAMPLE_MS = 1_000L
        const val LEAST_SIZE_BYTES = 20L * 1024 * 1024
        const val MOST_FILES = 64
    }
}
