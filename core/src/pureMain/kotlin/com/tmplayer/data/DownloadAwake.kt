package com.tmplayer.data

/**
 * Whether a download needs the processor and Wi-Fi kept awake (BG-1a): only while bytes move, so a
 * row that waits, is paused or has failed never holds anything.
 */
object DownloadAwake {
    /** A running row with no new byte for this long no longer holds. */
    const val GRACE_MS = 90_000L

    /**
     * One row. [running] is being fetched, [copying] is being moved into Downloads and not waiting
     * for a player. [lastByteAtMs] is when a running row last grew (or started), on [hold]'s clock.
     */
    data class Row(val running: Boolean, val copying: Boolean, val lastByteAtMs: Long)

    fun hold(rows: List<Row>, nowMs: Long): Boolean =
        rows.any { it.copying || (it.running && nowMs - it.lastByteAtMs in 0 until GRACE_MS) }
}
