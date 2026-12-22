package com.tmplayer.data

/**
 * What Hide watched (users, 2026-12-17) leaves off Home: Recently added, the carousel and the
 * starred chats' rows. Watched marks are per message, so a video is matched by its copy and film
 * keys too: a film finished in 1080p leaves no 720p copy behind, in any chat. Continue watching is
 * not asked, and a chat's own page and See all list everything.
 */
data class HideWatched(
    /** The progress keys ([ProgressKeys]) of what was watched. */
    val keys: Set<String> = emptySet(),
    /** The copy and film keys of the same videos. */
    val videos: Set<String> = emptySet(),
    /** The copy and film keys of videos begun again: no copy of one is hidden. */
    val begun: Set<String> = emptySet(),
) {
    fun hides(item: MediaItem): Boolean {
        if (keys.isEmpty() && videos.isEmpty()) return false
        // Begun again in any copy: the tile that folds the watched one with it stays.
        if (begun.isNotEmpty() && keysOf(item).any { it in begun }) return false
        if (item.progressKey in keys || item.versions.any { it.progressKey in keys }) return true
        return videos.isNotEmpty() && keysOf(item).any { it in videos }
    }

    /** A show stays while one of its episodes, or one of its season files, is unwatched. */
    fun hides(entry: ShelfEntry): Boolean = when (entry) {
        is ShelfEntry.File -> hides(entry.item)
        is ShelfEntry.Show -> (keys.isNotEmpty() || videos.isNotEmpty()) &&
            entry.series.episodes.all { it.watched(::hides) } &&
            entry.series.packs.all { hides(it.item) }
    }

    /**
     * With the keys of every one of [items] that is itself marked, for marks that carry no name
     * (the web keeps ids only): its copies among what Home has read go with it.
     */
    fun learning(items: Sequence<MediaItem>): HideWatched {
        if (keys.isEmpty()) return this
        val found = items.filter { it.progressKey in keys }.flatMap { keysOf(it) }.filterNot { it in begun }.toHashSet()
        return if (videos.containsAll(found)) this else copy(videos = videos + found)
    }

    companion object {
        val NONE = HideWatched()

        private fun keysOf(item: MediaItem): List<String> =
            listOfNotNull(VideoCopies.keyOf(item), SameTitle.filmKey(item))

        private fun keysOf(record: ResumeRecord): List<String> = listOfNotNull(
            VideoCopies.keyOf(record),
            if (record.fileName != null) SameTitle.filmKey(record.toMediaItem()) else null,
        )

        /** An old mark has no file name: its title is read as cautiously as an old resume record's. */
        private fun keysOf(record: WatchedRecord): List<String> =
            if (record.fileName == null) listOfNotNull(VideoCopies.keyOfTitle(record.title)) else keysOf(record.toMediaItem())

        /**
         * The Watched list, any resume record whose position has reached [ResumeRules.watched] (not
         * yet moved to the list), and [ids] (bare progress keys, as the web has them). A video
         * picked up again is being watched now, so it stays on Home (VK, 2026-12-18).
         */
        fun of(watched: Collection<WatchedRecord>, resume: List<ResumeRecord>, ids: Set<String> = emptySet()): HideWatched {
            val keys = HashSet(ids)
            val videos = HashSet<String>()
            watched.forEach {
                keys += it.key
                videos += keysOf(it)
            }
            val begun = HashSet<String>()
            resume.forEach {
                val key = ProgressKeys.of(it.chatId, it.messageId)
                if (ResumeRules.watched(it.positionMs, it.durationMs)) {
                    keys += key
                    videos += keysOf(it)
                } else if (ResumeRules.canResume(it.positionMs, it.durationMs)) {
                    keys -= key
                    begun += keysOf(it)
                }
            }
            videos -= begun
            return HideWatched(keys, videos, begun)
        }
    }
}
