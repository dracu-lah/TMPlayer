package com.tmplayer.demo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.BookmarkStore
import com.tmplayer.data.DataSandbox
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedRecord
import com.tmplayer.data.WatchedStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The reviewer demo's stores (CP35): a copy of the device's settings and nothing of an account's,
 * writes that never reach the files, and no store built inside the demo that keeps the copy after.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoSandboxTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun file(name: String) = File(context.filesDir, "datastore/$name")

    private fun record(messageId: Long) = WatchedRecord(
        chatId = 7L, messageId = messageId, fileId = 1, title = "Sample", chatTitle = "Samples",
        sizeBytes = 1_000L, durationSec = 60, watchedAt = 1L, manual = true,
    )

    @After
    fun close() {
        DataSandbox.clear()
    }

    @Test
    fun `the demo starts from this device's settings and none of the account's`() = runBlocking {
        val real = SettingsStore(context)
        real.setLanguage("de")
        real.toggleFavorite(42L)
        DataSandbox.fill(context)
        val demo = SettingsStore(context)
        assertEquals("de", demo.language.first())
        assertTrue(demo.favorites.first().isEmpty())
        assertEquals(setOf(42L), real.favorites.first())
    }

    @Test
    fun `writes inside the demo never reach the files`() = runBlocking {
        val real = SettingsStore(context)
        val realWatched = WatchedStore(context)
        real.setBackgroundAudio(false)
        realWatched.markWatched(record(1L))
        BookmarkStore(context).add(7L, 1L, 5_000L)
        val watchedBefore = realWatched.watched.first().keys
        val settingsBytes = file(SettingsStore.FILE_NAME).readBytes()

        DataSandbox.fill(context)
        SettingsStore(context).setBackgroundAudio(true)
        SettingsStore(context).toggleFavorite(9L)
        WatchedStore(context).markWatched(record(2L))
        BookmarkStore(context).add(7L, 2L, 9_000L)
        assertTrue(SettingsStore(context).backgroundAudio.first())
        assertEquals(listOf(2L), WatchedStore(context).watched.first().values.map { it.messageId })
        assertTrue(BookmarkStore(context).bookmarksNow(7L, 1L).isEmpty())
        // A store built before the demo opened stays on the files.
        assertFalse(real.backgroundAudio.first())
        assertEquals(watchedBefore, realWatched.watched.first().keys)
        assertArrayEquals(settingsBytes, file(SettingsStore.FILE_NAME).readBytes())

        DataSandbox.clear()
        assertFalse(SettingsStore(context).backgroundAudio.first())
        assertTrue(SettingsStore(context).favorites.first().isEmpty())
        assertEquals(watchedBefore, WatchedStore(context).watched.first().keys)
        assertEquals(1, BookmarkStore(context).bookmarksNow(7L, 1L).size)
        assertTrue(BookmarkStore(context).bookmarksNow(7L, 2L).isEmpty())
    }

    @Test
    fun `a store first built inside the demo is on the files once the demo is left`() = runBlocking {
        SettingsStore(context).setBackgroundAudio(false)
        // The watched list is opened once per process, so an earlier test's marks may be in it.
        val watchedBefore = WatchedStore(context).watched.first().keys
        DataSandbox.fill(context)
        // As a singleton first built while the demo is open would hold them.
        val settings = SettingsStore(context)
        val watched = WatchedStore(context)
        settings.setBackgroundAudio(true)
        watched.markWatched(record(3L))
        DataSandbox.clear()

        assertFalse(settings.backgroundAudio.first())
        assertEquals(watchedBefore, watched.watched.first().keys)
        settings.setBackgroundAudio(true)
        watched.markWatched(record(4L))
        assertTrue(SettingsStore(context).backgroundAudio.first())
        assertEquals(watchedBefore + record(4L).key, WatchedStore(context).watched.first().keys)
    }
}
