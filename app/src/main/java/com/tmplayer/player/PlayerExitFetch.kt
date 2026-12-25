package com.tmplayer.player

import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable

/**
 * Runs [cancel] for a file a closing player pulled, unless a download is pulling it this moment.
 * Asked here, inside the player's background job, so a row paused or held for Wi-Fi since the
 * close began is seen as such: it asks TDLib for nothing, and left running the whole file would
 * load, on mobile data too.
 */
internal suspend fun cancelUnlessFetching(fileId: Int, cancel: suspend () -> Unit) {
    if (OfflineDownloads.isFetching(fileId)) return
    val _ = runCatchingCancellable { cancel() }.logFailure("PlayerExitFetch", "cancelDownload")
}
