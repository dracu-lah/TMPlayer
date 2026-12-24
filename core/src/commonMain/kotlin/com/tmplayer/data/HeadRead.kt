package com.tmplayer.data

import kotlinx.coroutines.delay

/** How a file's first bytes are read without touching a download that is under way. */
internal object HeadRead {

    private const val POLL_MS = 250L

    /**
     * The bytes already [onDisk], else those [fetch] brings. TDLib's downloadFile replaces a running
     * download's offset, limit and priority, so while one runs (a save, a play) [fetch] is never
     * called: the bytes are waited for, for as long as the caller's time limit allows.
     */
    suspend fun read(onDisk: suspend () -> ByteArray?, downloading: suspend () -> Boolean, fetch: suspend () -> Unit): ByteArray? {
        while (true) {
            onDisk()?.let { return it }
            if (!downloading()) break
            delay(POLL_MS)
        }
        fetch()
        return onDisk()
    }
}
