package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.tmplayer.data.AddedChats
import com.tmplayer.data.ChatGate
import com.tmplayer.data.HomeRows
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.LibraryQuery
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaName
import com.tmplayer.data.ProgressKeys
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.WatchedRecord
import com.tmplayer.online.KnownMedia
import com.tmplayer.platform.nowMillis
import kotlinx.coroutines.delay

/** The first read waits this long, so it takes no part in the start. */
internal const val UNWATCHED_AFTER_MS = 3_000L
private const val DAY_MS = 86_400_000L
private const val SPARE = 2

/** What the row was read for: it is read again when any of these differs. */
internal fun unwatchedKey(seen: Set<String>, allowed: Set<Long>?, added: Any?, removals: Int, day: Long): List<Any?> =
    listOf(seen, allowed, added, removals, day)

/**
 * The videos for Home's Unwatched row, newest first, one per show, from the library on the device.
 * Nothing is read while the row is off. It is read again after watching, when the kids lock or
 * the added chats change, and otherwise once a day, so it never changes under the finger.
 */
@Composable
internal fun rememberUnwatched(
    model: HomeViewModel,
    on: Boolean,
    continueWatching: List<ResumeRecord>,
    watched: Collection<WatchedRecord>,
): List<MediaItem> {
    val allowed by ChatGate.allowed.collectAsState()
    val added by AddedChats.ids.collectAsState()
    val items by model.unwatched.collectAsState()
    // A video deleted from its chat leaves the row: the index counts its removals.
    val removals by LibraryIndex.removals.collectAsState()
    val seen = remember(continueWatching, watched) {
        continueWatching.mapTo(HashSet()) { ProgressKeys.of(it.chatId, it.messageId) }
            .also { keys -> watched.forEach { keys.add(ProgressKeys.of(it.chatId, it.messageId)) } }
    }
    val key: List<Any?> = unwatchedKey(seen, allowed, added, removals, nowMillis() / DAY_MS)
    LaunchedEffect(model, on, key) {
        if (!on || model.unwatchedKey == key) return@LaunchedEffect
        if (model.unwatchedKey == null) delay(UNWATCHED_AFTER_MS)
        val busyShows = continueWatching.mapNotNullTo(HashSet()) { record ->
            record.fileName?.let { LibraryIndex.showKeyOf(MediaName.parse(it)) }?.ifEmpty { null }
        }
        val hits = LibraryIndex.query(LibraryQuery(unwatched = true, seen = seen)).hits
        val known = KnownMedia.all().associateBy { it.id }
        val found = ArrayList<MediaItem>()
        for (hit in hits.asSequence().filter { it.entry.showKey !in busyShows }.take(HomeRows.LIMIT * SPARE)) {
            val item = known[hit.entry.id] ?: RecordItems.lookup(hit.entry.chatId, hit.entry.messageId) ?: continue
            found.add(item)
            if (found.size == HomeRows.LIMIT) break
        }
        // An empty answer before the kept file or the gates are read is asked again next time.
        model.unwatchedKey = key.takeIf { hits.isNotEmpty() }
        model.unwatched.value = found
    }
    // Asked as it is drawn: the kids lock can go on over a row already up.
    return remember(on, items, allowed, added) { if (on) items.filter { LibraryIndex.shows(it.chatId) } else emptyList() }
}
