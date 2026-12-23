package com.tmplayer.data

/**
 * What is written beside the download queue (BG-1e): the file ids that were on their way when it
 * was written, and how many times in a row the app ended with no new byte since. A row the viewer
 * paused is not in it.
 */
data class DownloadBusy(val ids: Set<Int>, val kills: Int) {
    fun encode(): String = "$kills|" + ids.joinToString(",")

    companion object {
        val NONE = DownloadBusy(emptySet(), 0)

        /** After this many endings in a row without a byte, nothing resumes by itself. */
        const val MAX_KILLS = 2
        private const val MAX_IDS = 1_000
        private const val MAX_TEXT = 20_000

        /** Anything that is not what [encode] writes reads as [NONE]; ids that are no file ids are skipped. */
        fun decode(text: String?): DownloadBusy {
            if (text == null || text.length > MAX_TEXT) return NONE
            val kills = text.substringBefore('|', "").toIntOrNull() ?: return NONE
            val ids = text.substringAfter('|').splitToSequence(',')
                .mapNotNull { it.toIntOrNull()?.takeIf { id -> id > 0 } }
                .take(MAX_IDS)
                .toSet()
            return DownloadBusy(ids, kills.coerceIn(0, MAX_KILLS))
        }
    }
}
