package com.tmplayer.data

import com.tmplayer.online.MetadataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/** The order of Recently added's See all: kept, carried by a backup, and nothing else read from it. */
class RecentSortTest {

    private class Device {
        val dir = Files.createTempDirectory("tm-recent-sort").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME)))
        val metadata = MetadataStore(dir.resolve("metadata.properties"))
        val bookmarks = BookmarkStore(BookmarkStore.openDataStore(dir.resolve(BookmarkStore.FILE_NAME)))
        val service = BackupService(settings, watched, metadata, "1.23.0", now = { 1_000L }, bookmarks = bookmarks)

        suspend fun restore(text: String) = service.restore((service.read(text) as BackupRead.Ok).backup)
        suspend fun sort() = settings.recentSort.first()
    }

    @Test
    fun `only the page's own two orders are read`() {
        assertEquals(VideoSort.Released, VideoSort.decodeRecent("Released"))
        for (name in listOf(null, "", "released", "Name", "Oldest", "Released ", "null", "x".repeat(10_000))) {
            assertEquals(name, VideoSort.Newest, VideoSort.decodeRecent(name))
        }
    }

    @Test
    fun `the order travels in a backup`() = runBlocking {
        val old = Device()
        old.settings.setRecentSort(VideoSort.Released)
        val fresh = Device()
        fresh.restore(old.service.export())
        assertEquals(VideoSort.Released, fresh.sort())
    }

    @Test
    fun `an old backup opens, and garbage reads as Newest added`() = runBlocking {
        val plain = Device().also { it.settings.setAutoplayNext(false) }.service.export()
        val fresh = Device()
        fresh.restore(plain)
        assertEquals(VideoSort.Newest, fresh.sort())

        val old = Device()
        old.settings.setRecentSort(VideoSort.Released)
        val other = Device()
        other.restore(old.service.export().replace("Released", "Sideways"))
        assertEquals(VideoSort.Newest, other.sort())
    }
}
