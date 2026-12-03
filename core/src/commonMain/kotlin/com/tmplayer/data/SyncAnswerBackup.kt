package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * This device's copy of the main lists from just before the viewer answered "Use this device" or
 * "Use <device>" (HX96 review): those answers take entries away from every device, so what both
 * sides held is kept here for [KEEP_MS], and Settings offers "Restore my lists from before", which
 * puts it back through the next sync ([ResumeSync.restoreBefore]).
 *
 * One file per profile ([Accounts.scopedFile]) in the app's own storage, written whole through a
 * temporary file, in the sync file's own format ([SyncDocuments.encode]), so a cut or garbage file
 * reads as no backup. Only the first try of an answer writes it: a retry after a failed write keeps
 * the copy from before anything was taken away.
 */
object SyncAnswerBackup {

    /** How long the copy is kept. */
    const val KEEP_MS = 30L * 24 * 60 * 60 * 1000

    /** Where it lives; null (a test, a build that never set it) keeps nothing. Set once at start. */
    @Volatile
    var file: File? = null
        set(value) {
            field = value
            // Read off the main thread: the app sets it as it starts.
            com.tmplayer.platform.Background.scope.launch(kotlinx.coroutines.Dispatchers.IO) { refresh() }
        }

    private val _savedAt = MutableStateFlow(0L)

    /** When the open profile's copy was taken, 0 for none: the Settings row shows while it is not 0. */
    val savedAt: StateFlow<Long> = _savedAt.asStateFlow()

    init {
        Accounts.onSwitch { com.tmplayer.platform.Background.scope.launch(kotlinx.coroutines.Dispatchers.IO) { refresh() } }
        Accounts.onPurge { folder ->
            val base = file ?: return@onPurge
            synchronized(this) { runCatching { Accounts.scopedFile(base, folder.ifEmpty { null }).delete() } }
        }
    }

    private fun target(stamp: AccountStamp = Accounts.stamp): File? = file?.let { Accounts.scopedFile(it, stamp) }

    /** The copy, or null when there is none, it is older than [KEEP_MS] (then it is deleted) or it cannot be read. */
    fun load(now: Long = System.currentTimeMillis(), stamp: AccountStamp = Accounts.stamp): SyncDocument? = synchronized(this) {
        val at = target(stamp)?.takeIf { it.isFile } ?: return null
        val bytes = runCatching { at.readBytes() }.getOrNull() ?: return null
        val doc = (SyncDocuments.decode(bytes, 0L) as? SyncRead.Ok)?.doc
        if (doc == null || !fresh(doc.updatedAt, now)) {
            runCatching { at.delete() }
            if (stamp.isCurrent) _savedAt.value = 0L
            return null
        }
        doc
    }

    /** Whether a copy taken at [savedAt] is still kept at [now]. */
    fun fresh(savedAt: Long, now: Long): Boolean = savedAt > 0 && now - savedAt in 0 until KEEP_MS

    /** Keeps [snapshot] ([SyncConflicts.snapshot]) for the profile [stamp]; true when it was written. */
    fun save(snapshot: SyncDocument, stamp: AccountStamp = Accounts.stamp): Boolean = synchronized(this) {
        val at = target(stamp) ?: return false
        val written = runCatching {
            at.parentFile?.mkdirs()
            val temp = File(at.parentFile, at.name + ".tmp")
            temp.writeBytes(SyncDocuments.encode(snapshot).bytes)
            if (!temp.renameTo(at)) {
                at.delete()
                temp.renameTo(at)
            } else {
                true
            }
        }.getOrDefault(false)
        if (written && stamp.isCurrent) _savedAt.value = snapshot.updatedAt
        written
    }

    /** Forgets the copy: put back, or no longer wanted. */
    fun clear(stamp: AccountStamp = Accounts.stamp) = synchronized(this) {
        runCatching { target(stamp)?.delete() }
        if (stamp.isCurrent) _savedAt.value = 0L
    }

    /** Reads when the open profile's copy was taken, for [savedAt]. */
    fun refresh() {
        _savedAt.value = runCatching { load()?.updatedAt }.getOrNull() ?: 0L
    }
}
