package com.tmplayer.player

/**
 * Where each video's picture was zoomed to, kept for the life of the player screen (T15): going to the
 * next episode and back, or a switch of decoder or engine that rebuilds the picture, finds the zoom
 * where it was left. Never written to the disk and never synced: a zoom is a look at one session, and a
 * video that is not in here starts at its fit.
 *
 * Bounded (the least recently used key goes first), so a long playlist cannot grow it. A video with no
 * key (no chat message and no file) is not remembered. A fit is not stored at all: forgetting is the
 * same as 100 per cent, so [recall] answers null for it.
 */
class ZoomMemory(private val capacity: Int = CAPACITY) {
    // Insertion order is the use order: a key is removed and put back on every touch.
    private val held = LinkedHashMap<String, PictureZoom>()

    val size: Int get() = held.size

    /** Keeps [zoom] for [key]; a fit, a zoom that is not a number or a blank key forgets the video's zoom instead. */
    fun remember(key: String?, zoom: PictureZoom) {
        if (key.isNullOrBlank()) return
        held.remove(key)
        if (!zoom.changed || !zoom.scale.isFinite() || !zoom.panX.isFinite() || !zoom.panY.isFinite()) return
        held[key] = zoom
        while (held.size > capacity.coerceAtLeast(1)) {
            val oldest = held.keys.iterator().next()
            held.remove(oldest)
        }
    }

    /** The zoom last kept for [key], or null for the fit. */
    fun recall(key: String?): PictureZoom? {
        if (key.isNullOrBlank()) return null
        val zoom = held.remove(key) ?: return null
        held[key] = zoom
        return zoom
    }

    fun forget(key: String?) {
        if (key != null) held.remove(key)
    }

    companion object {
        const val CAPACITY = 32

        /** One video's key: its chat message, else its file; null when it has neither (nothing to tell it by). */
        fun keyOf(chatId: Long, messageId: Long, fileId: Int): String? = when {
            messageId != 0L -> "m$chatId:$messageId"
            fileId != 0 -> "f$fileId"
            else -> null
        }
    }
}
