package com.tmplayer.data

import com.tmplayer.online.KnownMedia
import com.tmplayer.platform.Background
import com.tmplayer.platform.Logger
import dev.g000sha256.tdl.dto.ChatList
import dev.g000sha256.tdl.dto.ChatListArchive
import dev.g000sha256.tdl.dto.ChatListMain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "LibraryIndex"

/**
 * [LibraryIndex] between launches: one file per profile ([Accounts.scopedFile]), written whole
 * through a temporary file, deleted on sign out and with a removed profile. [install] reads and
 * writes nothing: the file is read by the first query, or before the first save.
 */
class LibraryIndexDisk(private val base: File) {
    private val lock = Any()
    private var written: Pair<File, LibraryFile>? = null

    /** Once per process, before [Accounts.storesRegistered]. */
    @OptIn(FlowPreview::class)
    fun install(limit: Int = LibraryIndex.MAX, scope: CoroutineScope = Background.scope) {
        LibraryIndex.limit = limit
        LibraryIndex.switchTo(Accounts.stamp)
        LibraryIndex.loader = ::load
        Accounts.onSwitch {
            LibraryIndex.switchTo(Accounts.stamp)
            // The session's listed videos are the last profile's too.
            KnownMedia.clear()
        }
        Accounts.onPurge { folder -> delete(Accounts.scopedFile(base, folder.ifEmpty { null })) }
        scope.launch {
            LibraryIndex.version.drop(1).debounce(SAVE_SETTLE_MS).collect {
                runCatchingCancellable { save() }.onFailure { Logger.w(TAG, "the video index was not saved", it) }
            }
        }
        // A removal does not wait out the settle: a switch within it would leave the file as it was.
        val seen = LibraryIndex.removals.value
        scope.launch {
            LibraryIndex.removals.collect {
                if (it != seen) runCatchingCancellable { save() }.onFailure { e -> Logger.w(TAG, "the video index was not saved", e) }
            }
        }
        scope.launch {
            Td.videoChanges.collect { if (it is VideoChange.Removed) LibraryIndex.remove(it.chatId, it.messageIds) }
        }
        scope.launch {
            Td.sessions.collectLatest { session ->
                if (session == null) return@collectLatest
                followLeftChats(
                    dropped = session.client.chatPositionUpdates.mapNotNull { update ->
                        update.chatId.takeIf { isChatList(update.position.list) && update.position.order == 0L }
                    },
                    stillListed = { chatId ->
                        session.client.getChat(chatId).valueOrNull?.positions?.any { isChatList(it.list) && it.order != 0L }
                    },
                    left = { LibraryIndex.removeChat(it, session.owner) },
                )
            }
        }
        scope.launch {
            Td.auth.collect { state ->
                when (state) {
                    AuthState.Ready, AuthState.Connecting, is AuthState.Failed -> Unit
                    else -> clear()
                }
            }
        }
    }

    /** Reads the open profile's file into the index, once; a file that does not read is deleted. */
    suspend fun load() {
        if (LibraryIndex.isRead()) return
        withContext(Dispatchers.IO) {
            val (owner, at) = LibraryIndex.turn()
            val file = Accounts.scopedFile(base, owner)
            val kept = runCatching {
                if (!file.isFile) return@runCatching null
                val decoded = if (file.length() > MAX_BYTES) null else file.bufferedReader().useLines(LibraryCodec::decode)
                if (decoded == null) {
                    Logger.w(TAG, "the video index could not be read; starting again")
                    delete(file)
                }
                decoded
            }.getOrNull()
            LibraryIndex.load(at, kept)
        }
    }

    suspend fun save() {
        load()
        withContext(Dispatchers.IO) {
            // The snapshot is taken inside the lock: of two saves the later one is the newer.
            synchronized(lock) {
                // The entries' own profile, not the open one: a switch moves the stamp before the index.
                val (owner, at, snapshot) = LibraryIndex.snapshot()
                val file = Accounts.scopedFile(base, owner)
                // Signed out or switched since the snapshot: it is nobody's to write.
                if (at != LibraryIndex.epoch() || !owner.isCurrent || written == (file to snapshot)) return@synchronized
                file.parentFile?.mkdirs()
                val temp = File(file.path + ".tmp")
                temp.bufferedWriter().use { out -> LibraryCodec.encodeTo(snapshot) { out.write(it) } }
                if (!temp.renameTo(file)) {
                    file.delete()
                    if (!temp.renameTo(file)) return@synchronized
                }
                written = file to snapshot
            }
        }
    }

    /** Sign out: the open profile's index, in memory and on the disk. */
    fun clear() {
        synchronized(lock) {
            LibraryIndex.clear()
            delete(Accounts.scopedFile(base))
        }
    }

    private fun delete(file: File) {
        synchronized(lock) {
            val _ = runCatching { file.delete() }
            val _ = runCatching { File(file.path + ".tmp").delete() }
            written = null
        }
    }

    private fun isChatList(list: ChatList): Boolean = list is ChatListMain || list is ChatListArchive

    internal companion object {
        private const val SAVE_SETTLE_MS = 5_000L

        /** 20,000 videos with the longest names in any script take under this; anything bigger is not ours. */
        private const val MAX_BYTES = 24L * 1024 * 1024

        /** Long enough for a chat moved between the main list and the archive to be in the other. */
        private const val LEFT_SETTLE_MS = 2_000L

        /**
         * Calls [left] for each chat [dropped] from a list that, once settled, is in neither
         * ([stillListed] null: Telegram could not say, so the chat stays).
         */
        suspend fun followLeftChats(
            dropped: Flow<Long>,
            stillListed: suspend (Long) -> Boolean?,
            left: (Long) -> Unit,
            settleMs: Long = LEFT_SETTLE_MS,
        ): Unit = coroutineScope {
            dropped.collect { chatId ->
                launch {
                    delay(settleMs)
                    if (stillListed(chatId) == false) left(chatId)
                }
            }
        }
    }
}
