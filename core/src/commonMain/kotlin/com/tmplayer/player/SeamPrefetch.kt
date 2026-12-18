package com.tmplayer.player

/**
 * Whether the next piece of a joined video may be asked for ahead of the seam. The ask is a
 * convenience, so any bound the viewer set wins over it: a player that is gone, a piece the
 * session no longer plays, Save mobile data on a metered network, and Low storage mode (whose
 * rolling window is per piece, so a download ahead of the read would break it).
 */
object SeamPrefetch {
    fun allowed(playerBound: Boolean, pieceInSession: Boolean, saveDataActive: Boolean, lowStorageRolling: Boolean): Boolean =
        playerBound && pieceInSession && !saveDataActive && !lowStorageRolling
}
