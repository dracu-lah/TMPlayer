package com.tmplayer.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.emptyPreferences
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.BufferedSource
import okio.FileSystem
import okio.Path.Companion.toPath
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * How the settings, watched and bookmark stores are opened (HX10): a file that no longer parses
 * (cut short by a full disk or a power cut, or restored from an older backup) is copied aside and
 * starts again instead of throwing on every read, which on Android was a crash at every launch. It
 * starts empty, locked as [locks] remembers it: with a PIN nothing verifies, so the way back in is
 * the one for a forgotten PIN (end the session in Telegram and sign in again). And a disk that
 * cannot be read or written is logged and passed over rather than ending whatever asked. A write
 * that failed leaves the setting as it was, which is what the screen goes on showing.
 *
 * The file is replaced through Okio, in one atomic move. DataStore's own file storage deletes the
 * old file and then renames the new one: a read in between found no file and took the settings for
 * empty (no PIN, no kids lock), and a power cut there would have lost them.
 */
internal fun openSafeDataStore(file: File, locks: LockMemory? = null): DataStore<Preferences> {
    DamagedCopies.watch(file)
    return SafeDataStore(
        locks = locks,
        delegate = PreferenceDataStoreFactory.create(
            storage = OkioStorage(FileSystem.SYSTEM, LossAwareSerializer(locks)) { file.absolutePath.toPath() },
            corruptionHandler = ReplaceFileCorruptionHandler { error ->
                Logger.w(TAG, "${file.name} is damaged, so it starts again", error)
                setAside(file)
                locks?.standIn() ?: emptyPreferences()
            },
        ),
    )
}

/** As [PreferencesSerializer], but an empty file that held a PIN is damaged, not empty settings. */
private class LossAwareSerializer(private val locks: LockMemory?) : OkioSerializer<Preferences> by PreferencesSerializer {
    override suspend fun readFrom(source: BufferedSource): Preferences {
        if (locks != null && source.exhausted() && locks.hadPin()) throw CorruptionException("the file is empty")
        return PreferencesSerializer.readFrom(source)
    }
}

/** Keeps a copy of a damaged [file] beside it, the newest one only. */
private fun setAside(file: File) {
    runCatching {
        if (file.length() > 0) { val _ = file.copyTo(DamagedCopies.of(file), overwrite = true) }
    }.onFailure { Logger.w(TAG, "the damaged file could not be kept", it) }
}

/**
 * The copies kept of damaged files. They hold what the files held, so they go with a sign out
 * ([forget]). No log report reads them.
 */
internal object DamagedCopies {
    private const val SUFFIX = ".damaged"
    private val folders = CopyOnWriteArrayList<File>()

    fun watch(file: File) {
        val folder = file.absoluteFile.parentFile ?: return
        if (folder !in folders) folders.add(folder)
    }

    fun of(file: File): File {
        watch(file)
        return File(file.path + SUFFIX)
    }

    fun forget() {
        for (folder in folders) {
            folder.listFiles()?.filter { it.name.endsWith(SUFFIX) }?.forEach { val _ = it.delete() }
        }
    }
}

/**
 * [delegate] with its disk errors caught (see [openSafeDataStore]), and its [data] subscribed again
 * once writes have settled. DataStore 1.2.1 counts a write before the file holds it, so a collector
 * that starts in between reads the old values under the new count and is never handed the new ones:
 * a screen or a job stayed on the old setting until the next write. A new subscription is answered
 * from DataStore's cache unless a write is under way, so it rarely costs a read.
 *
 * A collector that has had a value is never handed a stand-in for a read that failed: it keeps
 * what it has. One that has had none is handed the last value this store read, or else empty
 * settings locked as [locks] remembers them, so a read that fails never turns a lock off. Either
 * way it reads again until a read works, and at once when another read or a write does.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class SafeDataStore(
    private val delegate: DataStore<Preferences>,
    private val locks: LockMemory? = null,
) : DataStore<Preferences> {

    private val writes = MutableStateFlow(0L)

    @Volatile
    private var last: Preferences? = null

    /** Writes whose new settings were made, in the order DataStore runs them. Guarded by [order]. */
    private var turns = 0L
    private val order = Any()

    /** Moves on each time settings are kept, so a collector waiting to read again does so at once. */
    private val worked = MutableStateFlow(0L)

    private fun keep(settings: Preferences) {
        last = settings
        locks?.keep(settings)
    }

    /**
     * What a read handed out is only kept before the first write: a collector can be handed an older
     * state after a newer one is on disk, which must not take a lock out of what is remembered.
     */
    private fun keepRead(settings: Preferences) {
        synchronized(order) { if (turns == 0L) keep(settings) }
        worked.update { it + 1 }
    }

    private suspend fun commit(transform: suspend (t: Preferences) -> Preferences): Preferences {
        var turn = 0L
        val written = delegate.updateData { current ->
            transform(current).also { next ->
                synchronized(order) {
                    // A lock this write turns on is remembered before the file holds it.
                    last = current
                    locks?.keepBoth(current, next)
                    turn = ++turns
                }
            }
        }
        // A later write has the newer word.
        synchronized(order) { if (turn == turns) keep(written) }
        worked.update { it + 1 }
        return written
    }

    /** The last settings read, or else made up ones marked [SETTINGS_UNREAD]. */
    private fun standIn(): Preferences = last ?: (locks?.standIn() ?: emptyPreferences()).toMutablePreferences()
        .apply { this[SETTINGS_UNREAD] = true }
        .toPreferences()

    override val data: Flow<Preferences> = flow {
        var had = false
        var failures = 0
        val start = writes.value
        // The subscription in place stays through a burst of writes; one new one follows it.
        val subscribe = merge(flowOf(start), writes.dropWhile { it == start }.debounce(SETTLE_MS))
        emitAll(
            subscribe.flatMapLatest {
                delegate.data
                    .onEach {
                        had = true
                        failures = 0
                        keepRead(it)
                    }
                    .retryWhen { error, _ ->
                        if (error !is IOException) return@retryWhen false
                        val seen = worked.value
                        // Once for a run of failures, not for each retry.
                        if (failures == 0) Logger.w(TAG, "settings could not be read", error)
                        // Again after each try: the locks it stands in with may have been released.
                        if (!had) emit(standIn())
                        val _ = withTimeoutOrNull(RETRY_MS shl failures.coerceAtMost(RETRY_DOUBLINGS)) { worked.first { it != seen } }
                        failures++
                        true
                    }
                    // A store whose scope has ended completes without a single value, and every
                    // `first()` on it then threw "Expected at least one element", fatal on the
                    // Windows desktop (HX33).
                    .onEmpty { if (!had) emit(standIn()) }
            },
        )
    }.distinctUntilChanged()

    /** Gives up the locks a stand in shows, the file left as it is: it locks again once read. */
    fun forgetLocks() {
        locks?.forget()
        worked.update { it + 1 }
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        try {
            commit(transform).also { writes.update { it + 1 } }
        } catch (cancelled: CancellationException) {
            // DataStore finishes a queued write without its caller. A write that changes nothing
            // waits behind it, and only then is it counted.
            withContext(NonCancellable) {
                val _ = runCatchingCancellable { commit { it } }
                writes.update { it + 1 }
            }
            throw cancelled
        } catch (error: IOException) {
            Logger.w(TAG, "settings could not be written", error)
            runCatchingCancellable { delegate.data.first() }.getOrElse { standIn() }
        }
}

/** Only ever on a stand-in for settings that were never read, so it is never on disk. */
internal val SETTINGS_UNREAD = booleanPreferencesKey("settings_unread")

/** How long writes have to stop before [SafeDataStore] subscribes again. */
private const val SETTLE_MS = 100L

/** The wait before a failed read is tried again, doubled each time up to [RETRY_DOUBLINGS] times. */
private const val RETRY_MS = 500L
private const val RETRY_DOUBLINGS = 6

private const val TAG = "SafeDataStore"
