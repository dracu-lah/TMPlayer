package com.tmplayer.player

import kotlin.coroutines.cancellation.CancellationException

/**
 * How a stream in Low storage mode deletes its file before asking for it again elsewhere (a seek
 * outside the window, or a roll): the running download is cancelled first, then the file deleted.
 *
 * TDLib's `deleteFile` unlinks the partial file but leaves the running download alive, and the
 * request that follows a moment later re-aims that same download instead of starting a new one.
 * Its first part then lands in the file just deleted: TDLib throws that download away, reports
 * it stopped with nothing on the disk, and only the wait's next request starts one that works.
 * Measured on a Xiaomi phone (2026-12-12): 4.1 to 5.6 s to the first byte after a seek, against
 * 1.9 to 2.4 s with the download cancelled first, which makes the next request a fresh download.
 *
 * Each step is tried whatever the other did: a failed cancel (nothing running) still deletes, and
 * a failed delete leaves the request to go out as before.
 */
internal object FreshDelete {

    suspend fun run(cancel: suspend () -> Unit, delete: suspend () -> Unit) {
        attempt(cancel)
        attempt(delete)
    }

    private suspend fun attempt(step: suspend () -> Unit) {
        try {
            step()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best effort: see above.
        }
    }
}
