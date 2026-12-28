package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.tmplayer.platform.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.flow.update
import okio.Path.Companion.toPath
import java.io.File
import java.io.IOException

/**
 * How the settings, watched and bookmark stores are opened (HX10): a file that no longer parses
 * (cut short by a full disk or a power cut, or restored from an older backup) starts again empty
 * instead of throwing on every read, which on Android was a crash at every launch; and a disk that
 * cannot be read or written is logged and passed over rather than ending whatever asked. A write
 * that failed leaves the setting as it was, which is what the screen goes on showing.
 */
internal fun openSafeDataStore(file: File): DataStore<Preferences> = SafeDataStore(
    PreferenceDataStoreFactory.createWithPath(
        corruptionHandler = ReplaceFileCorruptionHandler { error ->
            Logger.w(TAG, "${file.name} could not be read, so it starts again empty", error)
            emptyPreferences()
        },
        produceFile = { file.absolutePath.toPath() },
    ),
)

/**
 * [delegate] with its disk errors caught (see [openSafeDataStore]), and its [data] subscribed again
 * after each write. DataStore counts a write before the file holds it, so a collector that starts in
 * between reads the old values under the new count and is never handed the new ones: a screen or a
 * job stayed on the old setting until the next write.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class SafeDataStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {

    private val writes = MutableStateFlow(0L)

    private val read: Flow<Preferences> = delegate.data.catch { error ->
        if (error !is IOException) throw error
        Logger.w(TAG, "settings could not be read", error)
        emit(emptyPreferences())
    }
        // A store whose scope has ended completes without a single value, and every `first()` on
        // it then threw "Expected at least one element", fatal on the Windows desktop (HX33).
        .onEmpty { emit(emptyPreferences()) }

    override val data: Flow<Preferences> = writes.flatMapLatest { read }.distinctUntilChanged()

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        try {
            delegate.updateData(transform).also { writes.update { it + 1 } }
        } catch (error: IOException) {
            Logger.w(TAG, "settings could not be written", error)
            runCatchingCancellable { delegate.data.first() }.getOrDefault(emptyPreferences())
        }
}

private const val TAG = "SafeDataStore"
