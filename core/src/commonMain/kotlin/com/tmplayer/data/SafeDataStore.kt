package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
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
 * once writes have settled. DataStore 1.2.1 counts a write before the file holds it, so a collector
 * that starts in between reads the old values under the new count and is never handed the new ones:
 * a screen or a job stayed on the old setting until the next write. A new subscription is answered
 * from DataStore's cache unless a write is under way, so it rarely costs a read.
 *
 * A collector that has had a value is never handed the empty stand-in for a read that failed: that
 * would turn the kids lock off and lose every resume place until the next write. It keeps what it
 * has and reads again.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class SafeDataStore(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {

    private val writes = MutableStateFlow(0L)

    override val data: Flow<Preferences> = flow {
        var had = false
        val start = writes.value
        // The subscription in place stays through a burst of writes; one new one follows it.
        val subscribe = merge(flowOf(start), writes.dropWhile { it == start }.debounce(SETTLE_MS))
        emitAll(
            subscribe.flatMapLatest {
                delegate.data
                    .onEach { had = true }
                    .retryWhen { error, attempt ->
                        val again = had && error is IOException
                        if (again) {
                            Logger.w(TAG, "settings could not be read, so they stay as they were", error)
                            delay(RETRY_MS shl attempt.coerceAtMost(RETRY_DOUBLINGS).toInt())
                        }
                        again
                    }
                    .catch { error ->
                        if (error !is IOException) throw error
                        Logger.w(TAG, "settings could not be read", error)
                        emit(emptyPreferences())
                    }
                    // A store whose scope has ended completes without a single value, and every
                    // `first()` on it then threw "Expected at least one element", fatal on the
                    // Windows desktop (HX33).
                    .onEmpty { if (!had) emit(emptyPreferences()) }
            },
        )
    }.distinctUntilChanged()

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        try {
            delegate.updateData(transform).also { writes.update { it + 1 } }
        } catch (cancelled: CancellationException) {
            // DataStore finishes a queued write without its caller. A write that changes nothing
            // waits behind it, and only then is it counted.
            withContext(NonCancellable) {
                val _ = runCatchingCancellable { delegate.updateData { it } }
                writes.update { it + 1 }
            }
            throw cancelled
        } catch (error: IOException) {
            Logger.w(TAG, "settings could not be written", error)
            runCatchingCancellable { delegate.data.first() }.getOrDefault(emptyPreferences())
        }
}

/** How long writes have to stop before [SafeDataStore] subscribes again. */
private const val SETTLE_MS = 100L

/** The wait before a failed read is tried again, doubled each time up to [RETRY_DOUBLINGS] times. */
private const val RETRY_MS = 500L
private const val RETRY_DOUBLINGS = 6L

private const val TAG = "SafeDataStore"
