package com.tmplayer.player

/**
 * When a video cut into pieces (split parts, a RAR set's volumes) should start fetching the next
 * piece: before the reader reaches the seam, as the web reader does, so TDLib is not asked for a
 * new file's first bytes cold when the buffer is about to run dry. Shared by Android's joined data
 * source and desktop's joined stream.
 */
object PieceSeam {

    /** The least bytes to fetch ahead of a seam, whatever the bitrate. */
    const val MIN_LEAD: Long = 32L * 1024 * 1024

    /** How many seconds of video the lead covers at the video's own bitrate. */
    const val LEAD_SECONDS: Long = 90

    /** The next read that is not in the piece being read: where it is, and how far off. */
    data class Ahead(val piece: Int, val offset: Long, val distance: Long)

    /** How many bytes of the next piece to ask for: [MIN_LEAD] or [LEAD_SECONDS] of video, capped at what the piece has from [offset]. */
    fun lead(bytesPerSecond: Long, available: Long): Long {
        val wanted = maxOf(MIN_LEAD, LEAD_SECONDS * bytesPerSecond.coerceAtLeast(0))
        return minOf(wanted, available.coerceAtLeast(0))
    }

    /** True when [distance] bytes from the seam are within the lead: not before, and never for an empty piece. */
    fun due(distance: Long, bytesPerSecond: Long, available: Long): Boolean {
        val lead = lead(bytesPerSecond, available)
        return lead > 0 && distance <= maxOf(MIN_LEAD, LEAD_SECONDS * bytesPerSecond.coerceAtLeast(0))
    }

    /**
     * The next piece the reader will have to open after [position] (a place in the joined bytes),
     * or null in the last piece or when the next read stays in the same piece. [shown] is the place
     * in the file shown and [windowStarts] / [windows] the RAR volumes' windows (empty without an
     * archive): the next window starts [windowStarts] further on, not at the next piece's byte 0.
     */
    fun next(map: PieceMap, position: Long, windowStarts: List<Long> = emptyList(), windows: PieceMap? = null, shown: Long = position): Ahead? {
        val here = map.locate(position) ?: return null
        val inPiece = map.sizes[here.index] - here.offset
        var toWindowEnd = Long.MAX_VALUE
        var windowTarget: Long? = null
        if (windows != null) {
            val spot = windows.locate(shown)
            if (spot != null) {
                toWindowEnd = windows.sizes[spot.index] - spot.offset
                windowTarget = windowStarts.getOrNull(spot.index + 1)
            }
        }
        if (toWindowEnd <= inPiece) {
            // The window ends first: the next one starts wherever the archive put it.
            val target = windowTarget ?: return null
            val there = map.locate(target) ?: return null
            if (there.index == here.index) return null
            return Ahead(there.index, there.offset, toWindowEnd)
        }
        val following = here.index + 1
        if (following >= map.count) return null
        // Skip empty pieces: the reader opens the first one that has a byte.
        val there = map.locate(map.startOf(following)) ?: return null
        if (there.index == here.index) return null
        return Ahead(there.index, there.offset, inPiece)
    }
}
