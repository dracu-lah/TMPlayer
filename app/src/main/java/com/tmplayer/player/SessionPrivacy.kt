package com.tmplayer.player

import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.SensitiveGate

/**
 * Whether the media session (notification, lock screen) names no video and shows the app's own
 * icon: the app lock asks on open, or [item] is 18+ and [SensitiveGate] still hides it (LG7).
 */
internal fun sessionNeutral(sessionPrivate: Boolean, item: MediaItem): Boolean = sessionPrivate || SensitiveGate.hidden(item)

/**
 * The 18+ mark the player goes by (LG7). It fails closed: a way in that says nothing (a link,
 * Continue watching, the next episode, another app) counts as marked until the message is read,
 * and the message's own mark wins over whatever the opener said.
 */
internal class SensitiveMark {
    var sensitive = true
        private set

    /** The mark the opener passed, or null when it passed none. */
    fun opened(passed: Boolean?) {
        sensitive = passed ?: true
    }

    /** The message's mark, read; true when it differs from the one the player went by. */
    fun postRead(marked: Boolean): Boolean {
        val changed = marked != sensitive
        sensitive = marked
        return changed
    }
}

/**
 * Fetches a picture of the video and hands it to [use] only while [current] is still shown: a
 * fetch that lands after the video was hidden (the message read again said 18+) is dropped (LG7).
 */
internal suspend fun <T : Any> fetchWhileShown(current: () -> MediaItem, fetch: suspend () -> T?, use: suspend (T) -> Unit) {
    if (SensitiveGate.hidden(current())) return
    val picture = fetch() ?: return
    if (SensitiveGate.hidden(current())) return
    use(picture)
}
