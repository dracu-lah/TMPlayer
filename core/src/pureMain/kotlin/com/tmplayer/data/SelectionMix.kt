package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * What a chat's listing mixes in with its plain videos when the viewer ticks several to download
 * (phone, television, desktop and web say the same): archives, which sit under the videos and
 * cannot be picked because no player opens them, and videos cut into parts, which are picked as
 * one video with all their parts (never a part alone: a part has no header and plays nothing).
 */
object SelectionMix {

    /** How many of each [items] and [archives] hold. */
    data class Mix(val archives: Int, val cutVideos: Int) {
        val any: Boolean get() = archives > 0 || cutVideos > 0

        /** The words for the selection's bar, or null when the listing holds neither. */
        val note: String?
            get() = listOfNotNull(
                archives.takeIf { it > 0 }?.let { L.gridSelectArchivesNote(it) },
                cutVideos.takeIf { it > 0 }?.let { L.gridSelectPartsNote(it) },
            ).joinToString(" ").ifEmpty { null }
    }

    fun of(items: List<MediaItem>, archives: List<ArchiveFile>): Mix =
        Mix(archives = archives.size, cutVideos = items.count { it.pieces.isNotEmpty() })

    /**
     * Whether a tile in a selection can be ticked as a video: every listed video can, a cut video
     * as the one video it is. A bare piece the listing could not join to the rest is left
     * unticked, as it plays nothing alone.
     */
    fun pickable(item: MediaItem): Boolean = item.pieces.isNotEmpty() || item.splitPiece?.certain != true
}
