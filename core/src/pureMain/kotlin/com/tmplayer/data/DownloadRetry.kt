package com.tmplayer.data

/**
 * Whether a failed download request is asked again (BG-1c) instead of becoming a Failed row: only
 * for a failure that passes by itself ([TransientRetry]), and never for TDLib's verdicts, which
 * carry a 4xx code (bad request, gone, not savable) whatever their words. Bytes that landed since
 * the last failure start the count again. One per fetch.
 */
class DownloadRetry(private val retry: TransientRetry = TransientRetry()) {
    private var landedAtFailure = -1L

    /** How long to wait before asking again, or null when the row fails now. */
    fun nextWaitMs(code: Int, message: String?, landedBytes: Long): Long? {
        if (code in 400..499 && code != FLOOD) return null
        if (landedAtFailure >= 0 && landedBytes > landedAtFailure) retry.reset()
        landedAtFailure = landedBytes
        return retry.nextWaitMs(RuntimeException(message.orEmpty()))
    }

    private companion object {
        const val FLOOD = 429
    }
}
