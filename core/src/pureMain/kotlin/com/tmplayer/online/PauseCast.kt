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

    /** The longest synopsis the pause overlay shows, in characters. */
    const val SYNOPSIS_MAX = 220

    /** [overview] flattened to one paragraph and cut at a word near [SYNOPSIS_MAX] with an ellipsis, or null when it is blank. Pure. */
    fun synopsis(overview: String?): String? {
        val flat = overview.orEmpty().replace(Regex("\\s+"), " ").trim()
        if (flat.isEmpty()) return null
        if (flat.length <= SYNOPSIS_MAX) return flat
        val cut = flat.substring(0, SYNOPSIS_MAX)
        val at = cut.lastIndexOf(' ')
        val head = if (at > SYNOPSIS_MAX / 2) cut.substring(0, at) else cut
        return head.trimEnd(',', ';', ':', '.', ' ') + "\u2026"
    }

    /** The synopsis above the names, either alone when the other is missing, null for neither. Pure. */
    fun compose(synopsis: String?, names: String?): String? {
        val parts = listOfNotNull(synopsis?.takeIf { it.isNotBlank() }, names?.takeIf { it.isNotBlank() })
        return parts.joinToString("\n").ifEmpty { null }
    }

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

    /** [forItem] with the title's synopsis above the names, for a player with room for a short paragraph. Off the main thread. */
    fun withSynopsisForItem(metadata: OnlineMetadata?, item: MediaItem): String? {
        metadata ?: return null
        return runCatching {
            val query = VideoCorrections.queryOf(item) ?: return null
            val info = metadata.cachedMatch(query) ?: return null
            compose(synopsis(info.overview), line(metadata.storedExtras(info)))
        }.getOrNull()
    }
}
