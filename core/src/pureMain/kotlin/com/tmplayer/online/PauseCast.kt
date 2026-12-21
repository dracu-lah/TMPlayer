package com.tmplayer.online

import com.tmplayer.data.MediaItem
import com.tmplayer.data.VideoCorrections

/**
 * The cast line a paused player shows: up to [MAX] names from the extras already kept for the
 * playing title, with who they play when the provider said. Reads memory and the disk cache
 * only, never the network, so it is safe to ask while a video is on screen.
 */
object PauseCast {
    const val MAX = 6

    /** "Name (Role), Name, ...", or null when [extras] has no names. Pure. */
    fun line(extras: MetaExtras?): String? {
        val people = extras?.cast.orEmpty()
            .filter { it.name.isNotBlank() }
            .distinctBy { it.name.trim().lowercase() }
            .take(MAX)
        if (people.isEmpty()) return null
        return people.joinToString(", ") { person ->
            val role = person.role.trim()
            if (role.isEmpty()) person.name.trim() else "${person.name.trim()} ($role)"
        }
    }

    /** The line for [item] from what is kept, null when it is unmatched or lookups are off. Reads a file: call it off the main thread. */
    fun forItem(metadata: OnlineMetadata?, item: MediaItem): String? {
        metadata ?: return null
        return runCatching {
            val query = VideoCorrections.queryOf(item) ?: return null
            val info = metadata.cachedMatch(query) ?: return null
            line(metadata.storedExtras(info))
        }.getOrNull()
    }
}
