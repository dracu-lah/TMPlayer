package com.tmplayer.desktop.player

import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatSubtitleCalls
import com.tmplayer.data.ChatSubtitleLoad
import com.tmplayer.data.ChatSubtitleLoaded
import com.tmplayer.data.KidsLock
import com.tmplayer.data.LiveChatSubtitleCalls
import com.tmplayer.online.FileSubtitlePicks
import com.tmplayer.player.ChatSubtitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * The subtitle picked from the chat for a video, kept so that opening the video again brings it
 * back: from its copy, offline too, or where the chat restricts saving (no copy) from the chat.
 */
class ChatSubtitleMemory(
    private val picks: FileSubtitlePicks,
    /** Where a file fetched again is written for mpv to read. */
    private val folder: File,
    private val calls: ChatSubtitleCalls = LiveChatSubtitleCalls,
    private val kids: suspend () -> Set<Long>? = { ChatGate.awaitReady() },
) {
    /** A file to lay over the video, and the track's name. */
    class Restored(
        val file: File,
        val label: String,
        /** Brought by a download, never picked: laid over only where the subtitle settings ask ([name]'s language). */
        val auto: Boolean = false,
        val name: String = "",
    )

    /** Taken when the viewer picks: a sign out after it wins over what that pick still writes. */
    fun mark(): FileSubtitlePicks.Mark = picks.mark()

    /** [loaded] written for mpv to read; null when it cannot be, or there was a sign out since [mark]. */
    fun write(mark: FileSubtitlePicks.Mark, chatId: Long, hit: ChatSubtitles.Hit, loaded: ChatSubtitleLoaded.Ready): File? =
        picks.unlessWiped(mark) { ChatSubtitleLoad.write(folder, chatId, hit, loaded) }

    /** [file] is what mpv was given; a copy of it is kept only when [keepCopy]. */
    suspend fun remember(keys: List<String>, chatId: Long, hit: ChatSubtitles.Hit, file: File, keepCopy: Boolean, mark: FileSubtitlePicks.Mark = mark()) {
        withContext(Dispatchers.IO) {
            picks.rememberChat(keys, hit.doc.fileName, FileSubtitlePicks.ChatFile(chatId, hit.doc.messageId), file.takeIf { keepCopy }, mark)
        }
    }

    /** The viewer chose something else, or Off. */
    fun forget(keys: List<String>) = picks.forget(keys)

    /** Sign out of the last profile: every pick, every copy and every file fetched again. */
    fun clear() {
        picks.clear()
        val _ = runCatching { folder.deleteRecursively() }
    }

    /** Sign out of one profile: its picks and copies. The fetched files are only a cache, and go too. */
    fun forgetOwner(owner: String) {
        picks.forgetOwner(owner)
        val _ = runCatching { folder.deleteRecursively() }
    }

    /**
     * The file remembered under [keys], or null without a word: none, the kids lock leaves its chat
     * out, it is gone or out of reach, or the viewer chose something else while it was fetched.
     * [video] and [caption] pick the entry of a season zip.
     */
    suspend fun restore(keys: List<String>, video: String, caption: String): Restored? {
        val mark = picks.mark()
        val pick = withContext(Dispatchers.IO) { picks.recall(keys) } ?: return null
        val chat = pick.chat ?: return null
        if (!KidsLock.allows(kids(), chat.chatId)) return null
        pick.kept?.let { return Restored(it, ChatSubtitleLoad.label(pick.name), pick.auto, pick.name) }
        val hit = ChatSubtitleLoad.again(calls, chat, kids) ?: return null
        val loaded = ChatSubtitleLoad.load(calls, chat.chatId, hit, video, caption, Locale.getDefault().language)
        if (loaded !is ChatSubtitleLoaded.Ready) return null
        return withContext(Dispatchers.IO) {
            if (picks.recall(keys)?.chat != chat) return@withContext null
            write(mark, chat.chatId, hit, loaded)?.let { Restored(it, loaded.label) }
        }
    }

    companion object {
        /** The app's own, set once at the start; null in tests and the dev harness, which keep nothing. */
        var current: ChatSubtitleMemory? = null
    }
}
