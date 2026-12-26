package com.tmplayer.data

/**
 * TDLib's download priorities (1 to 32, the higher served first; among equals the later ask, which
 * is why a resumed download once went ahead of the video on screen). Only playback asks at
 * [PLAYBACK]. A file both watched and downloaded has one priority in TDLib: the player's ask sets
 * it, and once no player has the file it is asked at [DOWNLOAD] again ([com.tmplayer.player.TdByteWindow]).
 */
object Priorities {
    /** The video on screen, and the header reads that open it. */
    const val PLAYBACK = 32

    /** The next piece of a joined video, asked just before the player reaches it. */
    const val SEAM = 31

    /** The viewer's downloads. */
    const val DOWNLOAD = 28

    /** The first bytes of a chat's files, read to tell what they are: above downloads, or the wait times out. */
    const val ARCHIVE_HEAD = 29

    /** A details page warming the start of its video. */
    const val WARMUP = 24
}
