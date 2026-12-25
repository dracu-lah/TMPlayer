package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.Td
import com.tmplayer.data.VideoCopies
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.platform.PlainLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * More versions of the film a video page shows, from its own chat: one bounded search by title
 * ([VideoCopies.searchVersions]), only for a name with a year, asked once for a video and kept for
 * the process, so a turn of the screen, a copy picked or the page opened again asks nothing.
 */
object ChatVersions {
    private data class Key(val stamp: AccountStamp, val chatId: Long, val video: String)

    private const val KEPT = 64

    /** Long enough for the page's own opening to be over, and for a page passed through to ask nothing. */
    private const val SETTLE_MS = 500L

    /** Each video's versions as found, the one asked about included; oldest first, [KEPT] at most. */
    private val kept = LinkedHashMap<Key, List<MediaItem>>()

    private fun keyOf(item: MediaItem): Key? {
        if (item.chatId == 0L || item.messageId <= 0L) return null
        val name = SeriesShelf.episodeOf(item)
        if (name.year == null || name.episode != null) return null
        val video = VideoCopies.keyOf(VideoCopies.whole(item)) ?: return null
        return Key(Accounts.stamp, item.chatId, video)
    }

    private val lock = PlainLock()

    private fun peek(key: Key): List<MediaItem>? = lock.locked { kept[key] }

    /** [item] with [found] among its versions; [item] itself where they add no other file. */
    fun merged(item: MediaItem, found: List<MediaItem>): MediaItem {
        val own = item.versions.ifEmpty { listOf(item) }
        val all = (own + found).distinctBy { it.id }
        if (VideoCopies.distinctFiles(all).size <= VideoCopies.distinctFiles(own).size) return item
        return item.copy(versions = all)
    }

    /** What is already known about [item], without asking. */
    fun known(item: MediaItem): MediaItem = keyOf(item)?.let { peek(it) }?.let { merged(item, it) } ?: item

    /** [known], after asking the chat through [fetch] if it was never asked about this video. */
    suspend fun find(item: MediaItem, fetch: suspend (title: String, MediaCursors) -> MediaPage?): MediaItem {
        val key = keyOf(item) ?: return item
        peek(key)?.let { return merged(item, it) }
        val title = SeriesShelf.episodeOf(item).title.ifBlank { return item }
        var answered = false
        val found = VideoCopies.searchVersions(item) { cursors -> fetch(title, cursors)?.also { answered = true } }
        // No answer at all (no line) is not "there are none": the next visit asks again.
        if (!answered) return item
        lock.locked {
            kept[key] = listOf(item) + found
            while (kept.size > KEPT) kept.remove(kept.keys.first())
        }
        return merged(item, found)
    }

    /** [find] over Telegram, after the page has settled. */
    suspend fun search(item: MediaItem): MediaItem {
        // The asking is for this profile: a switch during the wait must not ask the next one's client.
        val owner = keyOf(item)?.stamp ?: return item
        delay(SETTLE_MS)
        return withContext(Dispatchers.Default) {
            runCatchingCancellable {
                val session = Td.sessionFor(owner) ?: return@runCatchingCancellable item
                val repository = ChatRepository(session.client)
                find(item) { title, cursors ->
                    runCatchingCancellable { repository.mediaPage(item.chatId, cursors, query = title) }.getOrNull()
                }
            }.getOrDefault(item)
        }
    }

    internal fun clearForTest() = lock.locked { kept.clear() }
}

/**
 * [item] with the other versions its chat holds, which arrive after the page is up. Only the
 * versions list reads it: the page's facts and actions stay on [item], so nothing else moves.
 */
@Composable
internal fun rememberChatVersions(item: MediaItem): MediaItem {
    val known = remember(item) { ChatVersions.known(item) }
    val found by produceState(known, item) {
        value = known
        value = ChatVersions.search(item)
    }
    return if (found.id == item.id) found else known
}
