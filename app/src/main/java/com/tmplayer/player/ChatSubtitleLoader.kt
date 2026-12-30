package com.tmplayer.player

import com.tmplayer.data.ChatSubtitleCalls
import com.tmplayer.data.ChatSubtitleFinder
import com.tmplayer.data.ChatSubtitleFound
import com.tmplayer.data.ChatSubtitleLoad
import com.tmplayer.data.ChatSubtitleLoaded
import com.tmplayer.data.ChatSubtitleWords
import com.tmplayer.data.ChatGate
import com.tmplayer.data.KidsLock
import com.tmplayer.data.LiveChatSubtitleCalls
import com.tmplayer.i18n.L
import com.tmplayer.online.FileSubtitlePicks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "In this chat" for the player (EG-F48): the subtitle files posted next to the video, found with
 * one search ([ChatSubtitleFinder]) and laid over the video through [SubtitleFiles], the path a
 * picked or online subtitle takes. The track picker asks [find] when it opens for subtitles and
 * [attach] when a file is chosen; a failure of any kind is a sentence, never an exception.
 */
class ChatSubtitleLoader(
    private val files: SubtitleFiles,
    private val finder: ChatSubtitleFinder = ChatSubtitleFinder.shared,
    private val calls: ChatSubtitleCalls = LiveChatSubtitleCalls,
    private val kids: suspend () -> Set<Long>? = { ChatGate.awaitReady() },
) {

    /**
     * Lays a chat file remembered for the video ([pick]) over it again: its kept copy, offline too,
     * else the file fetched again. Says nothing when it cannot: the kids lock leaves its chat out,
     * no connection, or the file is gone. [stillWanted] is asked after the wait, so a choice the
     * viewer made meanwhile is not overwritten. Given up after [RESTORE_TIMEOUT_MS]: a search that
     * never answers must not lay a file over a video much later.
     */
    suspend fun restore(pick: FileSubtitlePicks.Pick, video: String, caption: String, handover: Boolean, stillWanted: suspend () -> Boolean) {
        val _ = withTimeoutOrNull(RESTORE_TIMEOUT_MS) { putBack(pick, video, caption, handover, stillWanted) }
    }

    private suspend fun putBack(pick: FileSubtitlePicks.Pick, video: String, caption: String, handover: Boolean, stillWanted: suspend () -> Boolean) {
        val chat = pick.chat ?: return
        if (!KidsLock.allows(kids(), chat.chatId)) return
        val kept = pick.kept
        if (kept != null) {
            if (stillWanted()) files.attachFile(kept, ChatSubtitleLoad.label(pick.name))
            return
        }
        val hit = ChatSubtitleLoad.again(calls, chat, kids) ?: return
        // Read and unpacked off the main thread.
        val loaded = withContext(Dispatchers.IO) { ChatSubtitleLoad.load(calls, chat.chatId, hit, video, caption, java.util.Locale.getDefault().language) }
        if (loaded !is ChatSubtitleLoaded.Ready) return
        withContext(Dispatchers.Main) {
            if (stillWanted()) { val _ = files.attachChat(loaded, chat.chatId, hit, handover && hit.doc.canBeSaved, chosen = false) }
        }
    }

    /** The files to offer for the video, best first; empty offline, under a kids lock that leaves the chat out, or with none. */
    suspend fun find(chatId: Long, messageId: Long, fileName: String, caption: String, preferred: List<String>): List<ChatSubtitles.Hit> =
        (finder.find(chatId, messageId, fileName, caption, preferred) as? ChatSubtitleFound.Hits)?.hits.orEmpty()

    /**
     * Downloads [hit] and lays it over the video. Null when done, else the sentence to show. A file
     * that is gone makes the finder forget this video, so the next open lists what is still there.
     */
    suspend fun attach(chatId: Long, messageId: Long, hit: ChatSubtitles.Hit, video: String, caption: String, handover: Boolean): String? {
        val loaded = ChatSubtitleLoad.load(calls, chatId, hit, video, caption, java.util.Locale.getDefault().language)
        return when (loaded) {
            is ChatSubtitleLoaded.Refused -> {
                if (loaded.reason == L.tracksInChatGone) finder.forget(chatId, messageId)
                loaded.reason
            }
            is ChatSubtitleLoaded.Ready -> withContext(Dispatchers.Main) {
                if (files.attachChat(loaded, chatId, hit, handover && hit.doc.canBeSaved)) null else L.tracksFileUnreadable(loaded.label)
            }
        }
    }

    companion object {
        const val RESTORE_TIMEOUT_MS = 30_000L

        fun title(hit: ChatSubtitles.Hit): String = ChatSubtitleWords.title(hit)

        fun detail(hit: ChatSubtitles.Hit): String? = ChatSubtitleWords.detail(hit)
    }
}
