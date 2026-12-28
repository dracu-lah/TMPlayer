package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Test

/** The launch snapshot's collector can be handed an emission read before a write that has since landed. */
class WarmLaunchStaleSnapshotTest {

    /**
     * The first collector as DataStore leaves it when it read the file while a write was under way:
     * handed the values from before, held until [release] as a slow reader thread would, and never
     * the new ones. Later ones read the store as it is.
     */
    private class LateFirstRead(private val real: DataStore<Preferences>) : DataStore<Preferences> by real {
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        /** Done once the collector is through with the stale values, on whichever thread. */
        val handled = CompletableDeferred<Unit>()
        private val collectors = AtomicInteger()

        override val data: Flow<Preferences> = flow {
            if (collectors.getAndIncrement() == 0) {
                val before = real.data.first()
                holding.complete(Unit)
                release.await()
                emit(before.toPreferences())
                handled.complete(Unit)
                awaitCancellation()
            }
            emitAll(real.data)
        }
    }

    @Test
    fun `an emission from before a write does not take the video it recorded back out`() = runBlocking {
        val file = Files.createTempDirectory("tm-warm").toFile().apply { deleteOnExit() }.resolve("s.preferences_pb")
        val store = LateFirstRead(PreferenceDataStoreFactory.createWithPath { file.absolutePath.toPath() })
        val settings = SettingsStore(store)
        withTimeout(30_000) { store.holding.await() }
        val item = MediaItem(
            chatId = 100L, messageId = 200L, fileId = 11, title = "Sample", sizeBytes = 1024L, durationSec = 1,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "sample.mp4",
        )
        settings.rememberCachedVideo(item, "Chat")
        store.release.complete(Unit)
        withTimeout(30_000) { store.handled.await() }
        assertEquals(listOf(11), settings.cachedVideosNow().map { it.fileId })
    }
}
