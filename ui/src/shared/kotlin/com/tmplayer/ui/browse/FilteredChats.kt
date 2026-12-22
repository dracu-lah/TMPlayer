package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tmplayer.data.ChatSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The last list shown, held outside snapshot state: writing it asks for no recomposition. */
private class Shown(var chats: List<ChatSummary>? = null, var of: List<Any?>? = null)

/**
 * [filterChats] for a screen. While something is typed the ranking runs off the main thread (W2):
 * the last result of the same section, filter and folder stays up meanwhile, and a newer text
 * cancels the older one. A first draw and an
 * empty search are answered at once, so no frame is empty.
 */
@Composable
fun rememberFilteredChats(
    chats: List<ChatSummary>,
    section: BrowseSection,
    favorites: Set<Long>,
    query: String,
    filter: ChatFilter,
    sort: ChatSort,
    folder: Int?,
): List<ChatSummary> {
    val shown = remember { Shown() }
    val place = listOf(section, filter, folder)
    val keys = arrayOf<Any?>(chats, section, favorites, query, filter, sort, folder)
    fun now() = filterChats(chats, section, favorites, query, filter, sort, folder)
    var ranked by remember { mutableStateOf<Pair<List<Any?>, List<ChatSummary>>?>(null) }
    if (query.isBlank()) return remember(*keys) { now() }.also {
        shown.chats = it
        shown.of = place
    }
    LaunchedEffect(*keys) {
        ranked = keys.toList() to withContext(Dispatchers.Default) { now() }
    }
    val fresh = ranked?.takeIf { it.first == keys.toList() }?.second
    val result = fresh ?: shown.chats?.takeIf { shown.of == place }?.let { last ->
        // A chat that has left the list meanwhile (locked, removed) does not linger in the old result.
        remember(last, chats) {
            val held = chats.mapTo(HashSet()) { it.id }
            last.filter { it.id in held }
        }
    } ?: remember(*keys) { now() }
    shown.chats = result
    shown.of = place
    return result
}
