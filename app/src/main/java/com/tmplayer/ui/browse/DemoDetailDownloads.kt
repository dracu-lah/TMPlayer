package com.tmplayer.ui.browse

import androidx.compose.runtime.staticCompositionLocalOf
import com.tmplayer.data.MediaItem

/**
 * What a video's page shows of a demo download (CP35): the demo's clips are saved by its own
 * downloader, not the app's queue, so the page reads this instead. Null outside the demo, where
 * the page reads the queue and the download index as always.
 */
class DemoDetailDownloads(
    /** Where [item]'s download is, or null when there is none. */
    val state: (MediaItem) -> State?,
    /** Stops [item]'s download. */
    val cancel: (MediaItem) -> Unit,
    /** The page's Restart was pressed for [item]: its next play starts at 0, not at the Resume point. */
    val startOver: (MediaItem) -> Unit = {},
) {
    sealed interface State {
        /** Waiting or coming down, [fraction] of it (0 to 1). */
        data class Coming(val fraction: Float) : State

        /** Saved on this device. */
        data object Saved : State
    }
}

val LocalDemoDownloads = staticCompositionLocalOf<DemoDetailDownloads?> { null }
