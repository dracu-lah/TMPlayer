package com.tmplayer.ui.components

import com.tmplayer.data.SettingsStore
import com.tmplayer.data.StorageChart
import com.tmplayer.ui.components.StorageNudgeFlow.Popup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Which storage popup comes, what each answer writes, and that a quiet ladder never measures. */
class StorageNudgeFlowTest {

    private val gib = 1024L * 1024 * 1024
    private val day = 24L * 60 * 60 * 1000
    private val t0 = 1_800_000_000_000L

    private fun store() = SettingsStore(SettingsStore.openDataStore(Files.createTempDirectory("tm-nudge-flow").resolve(SettingsStore.FILE_NAME).toFile()))

    private class Disk(var cache: Long, val total: Long = 64L * 1024 * 1024 * 1024, var free: Long = 5L * 1024 * 1024 * 1024) {
        var measured = 0
        val measure: suspend () -> StorageChart.Figures? = {
            measured++
            StorageChart.Figures(downloads = 40L * 1024 * 1024 * 1024, unfinished = 0, recent = cache, unmatched = 0, pictures = 0, deviceTotal = total, deviceFree = free)
        }
    }

    @Test
    fun `an install with no stored answer is asked first, once, and measures nothing`() = runBlocking {
        val settings = store()
        val disk = Disk(cache = 9 * gib)
        assertEquals(Popup.Migration(laterOffered = true), StorageNudgeFlow.next(settings, t0, disk.measure))
        assertEquals(0, disk.measured)
        StorageNudgeFlow.later(settings, t0)
        assertNull("waiting seven days", StorageNudgeFlow.next(settings, t0 + day, Disk(0).measure))
    }

    @Test
    fun `Ask me later comes back once without Ask me later, then never`() = runBlocking {
        val settings = store()
        val quiet = Disk(cache = 0)
        StorageNudgeFlow.later(settings, t0)
        assertNull(StorageNudgeFlow.next(settings, t0 + 6 * day, quiet.measure))
        assertEquals(Popup.Migration(laterOffered = false), StorageNudgeFlow.next(settings, t0 + 7 * day, quiet.measure))
        StorageNudgeFlow.later(settings, t0 + 7 * day)
        assertNull(StorageNudgeFlow.next(settings, t0 + 400 * day, quiet.measure))
    }

    @Test
    fun `Stream and Download while playing are stored answers and end the migration popup`() = runBlocking {
        val save = store()
        val some = Disk(cache = 2 * gib)
        assertTrue("the review is worth opening", StorageNudgeFlow.saveSpace(save, some.measure))
        assertTrue(save.lowStorageModeNow())
        assertFalse(save.lowStorageModeUnset())
        assertNull(StorageNudgeFlow.next(save, t0, Disk(0).measure))

        val nothing = store()
        assertFalse("nothing to clear, no review", StorageNudgeFlow.saveSpace(nothing, Disk(cache = 0).measure))

        val keep = store()
        StorageNudgeFlow.keepVideo(keep)
        assertFalse(keep.lowStorageModeNow())
        assertFalse("an explicit Download while playing is never asked about again", keep.lowStorageModeUnset())
        assertNull(StorageNudgeFlow.next(keep, t0, Disk(0).measure))
    }

    @Test
    fun `a stored answer skips the migration and a cache over the limit asks the size popup with the ladder`() = runBlocking {
        val settings = store()
        settings.setLowStorageMode(false)
        val disk = Disk(cache = 9 * gib)
        val first = StorageNudgeFlow.next(settings, t0, disk.measure)
        assertEquals(Popup.Size(cacheBytes = 9 * gib, freeBytes = disk.free, switchOffered = true), first)
        assertEquals(1, disk.measured)
        // Asked: a week of quiet that does not even measure.
        assertNull(StorageNudgeFlow.next(settings, t0 + 3 * day, disk.measure))
        assertEquals("a snoozed ladder costs no measuring", 1, disk.measured)
        assertTrue(StorageNudgeFlow.next(settings, t0 + 7 * day, disk.measure) is Popup.Size)
        assertEquals(2, settings.storageNudgeNow().sizeAsks)
    }

    @Test
    fun `under the limit nothing comes, and Stream leaves the switch out`() = runBlocking {
        val settings = store()
        settings.setLowStorageMode(true)
        // 64 GB: the limit is 6.4 GB.
        assertNull(StorageNudgeFlow.next(settings, t0, Disk(cache = 6 * gib).measure))
        val popup = StorageNudgeFlow.next(settings, t0, Disk(cache = 7 * gib).measure) as Popup.Size
        assertFalse(popup.switchOffered)
    }

    @Test
    fun `Don't ask again stops it, and a missing or unknown measurement asks nothing`() = runBlocking {
        val settings = store()
        settings.setLowStorageMode(true)
        assertNull(StorageNudgeFlow.next(settings, t0, { null }))
        assertNull(StorageNudgeFlow.next(settings, t0, { StorageChart.Figures(0, 0, 50 * gib, 0, 0, deviceTotal = 0, deviceFree = 0) }))
        StorageNudgeFlow.never(settings)
        val disk = Disk(cache = 20 * gib)
        assertNull(StorageNudgeFlow.next(settings, t0 + 100 * day, disk.measure))
        assertEquals(0, disk.measured)
        assertTrue(settings.storageNudgeNow().sizeNever)
    }

    @Test
    fun `a clean measurement starts the ladder over`() = runBlocking {
        val settings = store()
        settings.setLowStorageMode(true)
        assertTrue(StorageNudgeFlow.next(settings, t0, Disk(cache = 9 * gib).measure) is Popup.Size)
        assertNull(StorageNudgeFlow.next(settings, t0 + 8 * day, Disk(cache = 0).measure))
        assertEquals(0, settings.storageNudgeNow().sizeAsks)
        assertTrue(StorageNudgeFlow.next(settings, t0 + 9 * day, Disk(cache = 9 * gib).measure) is Popup.Size)
    }
}
