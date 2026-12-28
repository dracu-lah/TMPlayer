package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Test

/** The launch snapshot's collector can be handed an emission read before a write that has since landed. */
class WarmLaunchStaleSnapshotTest {

    /** Holds back the empty first emission until [release], as a slow reader thread would. */
    private class LateFirstRead(private val real: DataStore<Preferences>) : DataStore<Preferences> by real {
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override val data: Flow<Preferences> = flow {
            real.data.collect { prefs ->
                if (prefs.asMap().isEmpty()) {
                    holding.complete(Unit)
                    release.await()
                    // Its own read of the file, so not the instance the write started from.
                    emit(prefs.toPreferences())
                } else {
                    emit(prefs)
                }
            }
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
        // The collector resumes on this thread (it is unconfined), so it has published by the next line.
        store.release.complete(Unit)
        assertEquals(listOf(11), settings.cachedVideosNow().map { it.fileId })
    }
}
