package com.tmplayer.data

/**
 * TDLib's download priorities (1 to 32, the higher served first; among equals the later ask, which
 * is why a resumed download once went ahead of the video on screen). Only playback asks at
 * [PLAYBACK]. A file both watched and downloaded has one priority in TDLib: the player's ask sets
 * it, the download waits while a player has the file and asks at [DOWNLOAD] again after.
 */
object Priorities {
    /** The video on screen, and the header reads that open it. */
    const val PLAYBACK = 32

    /** The next piece of a joined video, asked just before the player reaches it. */
    const val SEAM = 31

    /** The viewer's downloads. */
    const val DOWNLOAD = 28

    /** The first bytes of a chat's files, read to tell what they are. */
    const val ARCHIVE_HEAD = 24

    /** A details page warming the start of its video. */
    const val WARMUP = 24
}
