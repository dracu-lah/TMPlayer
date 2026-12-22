package com.tmplayer.data

import com.tmplayer.online.KnownMedia
import com.tmplayer.platform.Background
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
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
    private var written: Pair<File, String>? = null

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
                runCatching { save() }.onFailure { Logger.w(TAG, "the video index was not saved", it) }
            }
        }
        scope.launch {
            Td.videoChanges.collect { if (it is VideoChange.Removed) LibraryIndex.remove(it.chatId, it.messageIds) }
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
            val at = LibraryIndex.epoch()
            val file = Accounts.scopedFile(base)
            val kept = runCatching {
                if (!file.isFile) return@runCatching null
                val decoded = if (file.length() > MAX_BYTES) null else LibraryCodec.decode(file.readText())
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
            val stamp = Accounts.stamp
            val (at, snapshot) = LibraryIndex.snapshot()
            val text = LibraryCodec.encode(snapshot)
            val file = Accounts.scopedFile(base, stamp)
            synchronized(lock) {
                // Signed out or switched since the snapshot: it is nobody's to write.
                if (at != LibraryIndex.epoch() || !stamp.isCurrent || written == (file to text)) return@synchronized
                file.parentFile?.mkdirs()
                val temp = File(file.path + ".tmp")
                temp.writeText(text)
                if (!temp.renameTo(file)) {
                    file.delete()
                    if (!temp.renameTo(file)) return@synchronized
                }
                written = file to text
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

    private companion object {
        const val SAVE_SETTLE_MS = 5_000L

        /** 20,000 videos take about a fifth of this; anything bigger is not ours. */
        const val MAX_BYTES = 8L * 1024 * 1024
    }
}
