package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * In-memory live playback resume overlay paired with a fixed 24-byte per-profile crash recovery
 * record (`last-position.bin`).
 *
 * Active playback ticks every 10 s update the in-memory [MutableStateFlow] overlay and write the
 * 24-byte crash file (`header+checksum16`, `chatId`, `messageId`, `positionMs32`) scoped to the
 * owning profile via [Accounts.scopedFile], avoiding full DataStore protobuf rewrites and flow
 * wakeups every 10 s. Full DataStore flushes happen only on pause, player stop/close, item switch,
 * profile switch, or every [FLUSH_INTERVAL_MS].
 */
object LiveResumeHeartbeat {

    /** Fixed size of `last-position.bin`: 4-byte magic+checksum, 8-byte chatId, 8-byte messageId, 4-byte positionMs. */
    const val RECORD_BYTES = 24

    /** Base crash file name next to `tmplayer.preferences_pb`; scoped per profile via [Accounts.scopedFile]. */
    const val FILE_NAME = "last-position.bin"

    /** Periodic full DataStore flush cadence during continuous active playback. */
    const val FLUSH_INTERVAL_MS = 60_000L

    private const val MAGIC_16 = 0x5450 // "TP"
    private const val FORMAT_VERSION = 1
    private const val MAX_TRACKERS = 16
    private const val MAX_SEALS = 32

    /** One 24-byte crash-recovery record. */
    data class Record(
        val chatId: Long,
        val messageId: Long,
        val positionMs: Long,
    )

    /** Live un-flushed playback state held in memory for one profile folder (`null` for the adopted profile). */
    data class LiveOverlay(
        val chatId: Long,
        val messageId: Long,
        val positionMs: Long,
        val durationMs: Long,
        val description: String?,
        val updatedAt: Long,
        val dirtySinceMs: Long,
        val recoveredFromCrash: Boolean = false,
        val sessionAt: Long = updatedAt,
    )

    /** Encodes [record] into a fixed [RECORD_BYTES] (24-byte) frame with magic and 16-bit FNV-1a checksum. */
    fun encodeRecord(record: Record): ByteArray {
        val pos32 = record.positionMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val buf = ByteBuffer.allocate(RECORD_BYTES)
        buf.putInt(0)
        buf.putLong(record.chatId)
        buf.putLong(record.messageId)
        buf.putInt(pos32)
        val raw = buf.array()
        val sum = checksum16(raw, 4, RECORD_BYTES)
        val header = (MAGIC_16 shl 16) or sum
        buf.putInt(0, header)
        return raw
    }

    /**
     * Decodes a [RECORD_BYTES] (24-byte) crash record, returning null on any wrong length, magic,
     * checksum mismatch, zero chat/message id, or non-positive position. Never throws on garbage.
     */
    fun decodeRecord(bytes: ByteArray): Record? {
        if (bytes.size != RECORD_BYTES) return null
        return runCatching {
            val buf = ByteBuffer.wrap(bytes)
            val header = buf.getInt(0)
            val magic = (header ushr 16) and 0xFFFF
            if (magic != MAGIC_16) return null
            val expected = header and 0xFFFF
            if (expected != checksum16(bytes, 4, RECORD_BYTES)) return null
            val chatId = buf.getLong(4)
            val messageId = buf.getLong(12)
            val pos32 = buf.getInt(20)
            if (chatId == 0L || messageId == 0L || pos32 <= 0) return null
            Record(chatId = chatId, messageId = messageId, positionMs = pos32.toLong())
        }.getOrNull()
    }

    private fun checksum16(bytes: ByteArray, from: Int, to: Int): Int {
        var h = (-0x7ee3623b xor FORMAT_VERSION) * 0x01000193
        for (i in from until to) {
            h = (h xor (bytes[i].toInt() and 0xFF)) * 0x01000193
        }
        h = h xor (h ushr 16)
        return h and 0xFFFF
    }

    /**
     * Held across every write and delete of a crash file, so a heartbeat that checked it is still
     * wanted cannot write after a save cleared it, and two writes never share the temporary name.
     */
    private val fileLock = Any()

    /** Writes [record] for [folder] when [stillWanted], asked under [fileLock]. */
    internal fun writeCrashFile(baseFile: File, folder: String?, record: Record, stillWanted: () -> Boolean = { true }): Boolean = synchronized(fileLock) {
        if (!stillWanted()) return@synchronized false
        val target = Accounts.scopedFile(baseFile, folder)
        val bytes = encodeRecord(record)
        runCatching {
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.writeBytes(bytes)
            temp.renameTo(target) || run {
                val _ = target.delete()
                temp.renameTo(target)
            }
        }.getOrDefault(false)
    }

    internal fun readCrashFile(baseFile: File, folder: String?): Pair<Record, Long>? {
        val target = Accounts.scopedFile(baseFile, folder)
        if (!runCatching { target.exists() }.getOrDefault(false)) return null
        if (!runCatching { target.isFile }.getOrDefault(false)) return null
        val len = runCatching { target.length() }.getOrDefault(-1L)
        if (len != RECORD_BYTES.toLong()) {
            val _ = runCatching { target.delete() }
            return null
        }
        val modifiedAt = runCatching { target.lastModified() }.getOrDefault(0L)
            .takeIf { it > 0L } ?: System.currentTimeMillis()
        val bytes = runCatching { target.readBytes() }.getOrNull() ?: return null
        val decoded = decodeRecord(bytes)
        if (decoded == null) {
            val _ = runCatching { target.delete() }
            return null
        }
        return decoded to modifiedAt
    }

    internal fun deleteCrashFile(baseFile: File, folder: String?) {
        synchronized(fileLock) {
            val target = Accounts.scopedFile(baseFile, folder)
            val _ = runCatching { target.delete() }
            val _ = runCatching { File(target.parentFile, target.name + ".tmp").delete() }
        }
    }

    private val registryLock = Any()
    private val trackers = ArrayList<Tracker>(4)

    init {
        Accounts.onSwitch {
            val active = synchronized(registryLock) { trackers.toList() }
            for (tracker in active) tracker.onProfileSwitch()
        }
        Accounts.onPurge { folder ->
            val active = synchronized(registryLock) { trackers.toList() }
            for (tracker in active) tracker.onProfilePurge(folder)
        }
    }

    /**
     * Binds [crashBaseFile] (typically `File(datastoreDir, FILE_NAME)`) to [store] so heartbeats on
     * [store] persist 24-byte crash records per profile and fold any leftover crash record on start.
     * Unbound stores (such as Demo mode's in-memory `DataSandbox` stores) never touch the disk.
     */
    fun bindCrashFile(store: DataStore<Preferences>, crashBaseFile: File) {
        forStore(store).bindFile(crashBaseFile)
    }

    internal fun forStore(store: DataStore<Preferences>): Tracker = synchronized(registryLock) {
        val index = trackers.indexOfFirst { it.store === store }
        if (index >= 0) {
            val found = trackers.removeAt(index)
            trackers += found
            return@synchronized found
        }
        val evicted = if (trackers.size >= MAX_TRACKERS) trackers.removeAt(0) else null
        Tracker(store).also {
            trackers += it
            evicted?.close()
        }
    }

    internal class Tracker(val store: DataStore<Preferences>) {
        private val lock = Any()
        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var crashBaseFile: File? = null

        @Volatile
        private var foldHandler: (suspend (folder: String?, record: Record, modifiedAt: Long) -> Unit)? = null

        @Volatile
        private var switchFlushHandler: (suspend (folder: String?, overlay: LiveOverlay) -> Unit)? = null

        private val _overlays = MutableStateFlow<Map<String?, LiveOverlay>>(emptyMap())
        private val checkedFolders = HashSet<String?>()
        private val pendingFolds = HashMap<String?, CompletableDeferred<Unit>>()

        /** When each video's place was last saved whole, per folder: a heartbeat stamped no later is late. */
        private val sealedAt = HashMap<String?, LinkedHashMap<String, Long>>()

        /** When a folder's places were cleared together (history cleared, signed out). */
        private val folderSealedAt = HashMap<String?, Long>()

        /**
         * Notes that the place of `(chatId, messageId)` in [folder] was saved or cleared at [at]. A
         * heartbeat taken at or before it (a tick that was still on its way) is dropped, so it can
         * never bring back an older place over the one just saved.
         */
        fun seal(folder: String?, chatId: Long, messageId: Long, at: Long) {
            synchronized(lock) {
                val items = sealedAt.getOrPut(folder) { LinkedHashMap() }
                val key = SettingsStore.progressKey(chatId, messageId)
                val before = items.remove(key) ?: Long.MIN_VALUE
                items[key] = maxOf(before, at)
                while (items.size > MAX_SEALS) items.remove(items.keys.first())
            }
        }

        /** Whether a heartbeat for `(chatId, messageId)` taken at [at] came after its place was last saved. */
        fun isLate(folder: String?, chatId: Long, messageId: Long, at: Long): Boolean = synchronized(lock) { lateLocked(folder, chatId, messageId, at) }

        private fun lateLocked(folder: String?, chatId: Long, messageId: Long, at: Long): Boolean {
            val item = sealedAt[folder]?.get(SettingsStore.progressKey(chatId, messageId)) ?: Long.MIN_VALUE
            val whole = folderSealedAt[folder] ?: Long.MIN_VALUE
            return at <= maxOf(item, whole)
        }

        @Volatile
        private var lastKnownFolder: String? = Accounts.activeFolder.value

        /** Live overlay for the currently active profile, re-emitting on heartbeat or profile switch. */
        val activeOverlayFlow: Flow<LiveOverlay?> =
            combine(_overlays, Accounts.activeFolder) { map, folder -> map[folder] }
                .distinctUntilChanged()

        fun attachHandlers(
            onFold: suspend (folder: String?, record: Record, modifiedAt: Long) -> Unit,
            onSwitchFlush: suspend (folder: String?, overlay: LiveOverlay) -> Unit,
        ) {
            val startFolder = synchronized(lock) {
                if (foldHandler == null) foldHandler = onFold
                if (switchFlushHandler == null) switchFlushHandler = onSwitchFlush
                Accounts.activeFolder.value
            }
            ensureFolderChecked(startFolder)
        }

        fun bindFile(baseFile: File) {
            val activeFolder = synchronized(lock) {
                if (crashBaseFile != baseFile) {
                    crashBaseFile = baseFile
                    checkedFolders.clear()
                }
                Accounts.activeFolder.value
            }
            ensureFolderChecked(activeFolder)
        }

        /** Immediate in-memory overlay for [stamp], or null when none or [stamp] is no longer current. */
        fun overlayFor(stamp: AccountStamp = Accounts.stamp): LiveOverlay? {
            if (Accounts.stamp != stamp || Accounts.activeFolder.value != stamp.folder) return null
            ensureFolderChecked(stamp.folder)
            return _overlays.value[stamp.folder]
        }

        /** Awaits any in-flight startup crash-file fold for [folder]; a zero-cost no-op on normal runs. */
        suspend fun awaitFolded(folder: String? = Accounts.activeFolder.value) {
            ensureFolderChecked(folder)
            val deferred = synchronized(lock) { pendingFolds[folder] } ?: return
            deferred.await()
        }

        /** Records a 10 s heartbeat overlay in memory and writes the 24-byte crash file off-thread if bound. */
        suspend fun recordHeartbeat(stamp: AccountStamp, overlay: LiveOverlay) {
            val base = synchronized(lock) {
                if (Accounts.stamp != stamp || Accounts.activeFolder.value != stamp.folder) return
                if (lateLocked(stamp.folder, overlay.chatId, overlay.messageId, overlay.updatedAt)) return
                lastKnownFolder = stamp.folder
                _overlays.value = _overlays.value + (stamp.folder to overlay)
                crashBaseFile
            }
            if (base != null) {
                withContext(Dispatchers.IO) {
                    // Checked again under the file lock: a save, a clear or a purge since then has
                    // already taken this overlay out, and its file must not come back.
                    val _ = writeCrashFile(base, stamp.folder, Record(overlay.chatId, overlay.messageId, overlay.positionMs)) {
                        synchronized(lock) { _overlays.value[stamp.folder] === overlay && crashBaseFile == base }
                    }
                }
            }
        }

        /** Clears the overlay and crash file for [folder] when it matches `(chatId, messageId)`. */
        suspend fun clearIfMatches(folder: String?, chatId: Long, messageId: Long) {
            val base = synchronized(lock) {
                val cur = _overlays.value[folder]
                if (cur != null && cur.chatId == chatId && cur.messageId == messageId) {
                    _overlays.value = _overlays.value - folder
                    crashBaseFile
                } else {
                    null
                }
            }
            if (base != null) {
                withContext(Dispatchers.IO) { deleteCrashFile(base, folder) }
            }
        }

        /** Clears the overlay and crash file for [folder] when [predicate] matches its active entry. */
        suspend fun clearMatching(folder: String?, predicate: (LiveOverlay) -> Boolean) {
            val base = synchronized(lock) {
                val cur = _overlays.value[folder]
                if (cur != null && predicate(cur)) {
                    _overlays.value = _overlays.value - folder
                    crashBaseFile
                } else {
                    null
                }
            }
            if (base != null) {
                withContext(Dispatchers.IO) { deleteCrashFile(base, folder) }
            }
        }

        /** Clears any overlay and crash file for [folder] (e.g., `clearWatchHistory`, sign-out). */
        suspend fun clearFolder(folder: String?, at: Long = System.currentTimeMillis()) {
            val base = synchronized(lock) {
                folderSealedAt[folder] = maxOf(folderSealedAt[folder] ?: Long.MIN_VALUE, at)
                _overlays.value = _overlays.value - folder
                crashBaseFile
            }
            if (base != null) {
                withContext(Dispatchers.IO) { deleteCrashFile(base, folder) }
            }
        }

        fun onProfileSwitch() {
            val nextFolder = Accounts.activeFolder.value
            val trashed = Accounts.book?.list?.value?.trash.orEmpty()
            val flushJob: (() -> Unit)? = synchronized(lock) {
                val prev = lastKnownFolder
                lastKnownFolder = nextFolder
                if (prev == nextFolder) return@synchronized null
                val dirty = _overlays.value[prev]?.takeIf { !it.recoveredFromCrash } ?: return@synchronized null
                val trashKey = prev ?: ""
                if (trashKey in trashed) {
                    _overlays.value = _overlays.value - prev
                    return@synchronized null
                }
                val handler = switchFlushHandler ?: return@synchronized null
                val base = crashBaseFile
                val gate = CompletableDeferred<Unit>()
                val priorGate = pendingFolds.put(prev, gate)
                val action: () -> Unit = {
                    ioScope.launch {
                        try {
                            priorGate?.await()
                            val stillAlive = synchronized(lock) {
                                (prev ?: "") !in Accounts.book?.list?.value?.trash.orEmpty()
                            }
                            if (stillAlive) {
                                handler(prev, dirty)
                                if (base != null) deleteCrashFile(base, prev)
                            }
                            synchronized(lock) {
                                val cur = _overlays.value[prev]
                                if (cur === dirty) _overlays.value = _overlays.value - prev
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Leave last-position.bin intact so next open of prev recovers it.
                        } finally {
                            synchronized(lock) {
                                if (pendingFolds[prev] === gate) pendingFolds.remove(prev)
                            }
                            gate.complete(Unit)
                        }
                    }
                }
                action
            }
            flushJob?.invoke()
            ensureFolderChecked(nextFolder)
        }

        suspend fun onProfilePurge(rawFolder: String) {
            val normalized = rawFolder.ifEmpty { null }
            val base = synchronized(lock) {
                _overlays.value = _overlays.value - normalized
                checkedFolders.remove(normalized)
                pendingFolds.remove(normalized)?.complete(Unit)
                crashBaseFile
            }
            if (base != null) {
                withContext(Dispatchers.IO) { deleteCrashFile(base, normalized) }
            }
        }

        fun close() {
            synchronized(lock) {
                pendingFolds.values.forEach { it.complete(Unit) }
                pendingFolds.clear()
                _overlays.value = emptyMap()
            }
        }

        /** Folds a crash record left for [folder] by a killed process, once per folder and bound file. */
        private fun ensureFolderChecked(folder: String?) {
            synchronized(lock) {
                val base = crashBaseFile ?: return
                val handler = foldHandler ?: return
                if (!checkedFolders.add(folder)) return
                val found = readCrashFile(base, folder) ?: return
                val (record, modifiedAt) = found
                // Make the crash-recovered position visible immediately in memory before async DataStore fold finishes.
                if (_overlays.value[folder] == null) {
                    _overlays.value = _overlays.value + (
                        folder to LiveOverlay(
                            chatId = record.chatId,
                            messageId = record.messageId,
                            positionMs = record.positionMs,
                            durationMs = 0L,
                            description = null,
                            updatedAt = modifiedAt,
                            dirtySinceMs = 0L,
                            recoveredFromCrash = true,
                        )
                        )
                }
                val gate = CompletableDeferred<Unit>()
                pendingFolds[folder] = gate
                ioScope.launch {
                    try {
                        handler(folder, record, modifiedAt)
                        deleteCrashFile(base, folder)
                        synchronized(lock) {
                            val cur = _overlays.value[folder]
                            if (cur != null && cur.recoveredFromCrash && cur.chatId == record.chatId && cur.messageId == record.messageId) {
                                _overlays.value = _overlays.value - folder
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // The fold failed: the file stays, and the next start tries it again.
                    } finally {
                        synchronized(lock) { pendingFolds.remove(folder) }
                        gate.complete(Unit)
                    }
                }
            }
        }
    }
}
