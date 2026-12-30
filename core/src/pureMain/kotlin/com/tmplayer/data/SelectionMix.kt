package com.tmplayer.data

/** What a selection of a chat's videos may tick. */
object SelectionMix {

    /**
     * Whether a tile in a selection can be ticked as a video: every listed video can, a cut video
     * as the one video it is. A bare piece the listing could not join to the rest is left
     * unticked, as it plays nothing alone.
     */
    fun pickable(item: MediaItem): Boolean = item.pieces.isNotEmpty() || item.splitPiece?.certain != true
}
