package com.tmplayer.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.Profile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HotSliceCacheTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        HotSliceCache.clear()
        HotSliceCache.lowEnd = { false }
        HotSliceCache.capOverrideBytes = 0
        dir = Files.createTempDirectory("tm-hot-slice").toFile()
    }

    @After
    fun tearDown() {
        HotSliceCache.clear()
        HotSliceCache.lowEnd = { false }
        HotSliceCache.capOverrideBytes = 0
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private fun switchToProfile(id: String, folder: String?) {
        val book = Accounts.open(dir)
        book.update { current ->
            val target = Profile(id = id, folder = folder)
            val profiles = (current.profiles.filterNot { it.id == id } + target)
            current.copy(profiles = profiles, activeId = id, switchingTo = null)
        }
    }

    @Test
    fun `slice hit serves head and index bytes from memory and preserves larger covering slice`() {
        val stamp = Accounts.stamp
        val head = ByteArray(512 * 1024) { (it * 7 + 3).toByte() }
        val cues = ByteArray(48 * 1024) { (it * 13 + 9).toByte() }
        val cuesStart = 900_000_000L

        HotSliceCache.put(stamp, fileId = 42, offset = 0L, bytes = head)
        HotSliceCache.put(stamp, fileId = 42, offset = cuesStart, bytes = cues)

        assertEquals(head.size + cues.size, HotSliceCache.sizeBytes)
        assertEquals(head.size.toLong(), HotSliceCache.availableAt(stamp, 42, 0L))
        assertEquals((head.size - 1024).toLong(), HotSliceCache.availableAt(stamp, 42, 1024L))
        assertEquals(cues.size.toLong(), HotSliceCache.availableAt(stamp, 42, cuesStart))
        assertEquals(0L, HotSliceCache.availableAt(stamp, 42, 600_000L))

        val outHead = ByteArray(4096)
        assertEquals(4096, HotSliceCache.read(stamp, 42, 1024L, outHead, 0, outHead.size))
        assertArrayEquals(head.copyOfRange(1024, 1024 + 4096), outHead)

        val outCues = ByteArray(cues.size)
        assertEquals(cues.size, HotSliceCache.read(stamp, 42, cuesStart, outCues, 0, outCues.size))
        assertArrayEquals(cues, outCues)

        // A smaller subset put at offset 0 must not shrink the existing 512 KiB head slice.
        HotSliceCache.put(stamp, fileId = 42, offset = 0L, bytes = head.copyOf(4096))
        assertEquals(head.size.toLong(), HotSliceCache.availableAt(stamp, 42, 0L))
    }

    @Test
    fun `budget enforces 2 MiB on 1 GB low-end TV and 8 MiB on phone or desktop with LRU eviction`() {
        val stamp = Accounts.stamp
        HotSliceCache.lowEnd = { true }
        assertEquals(2 * 1024 * 1024, HotSliceCache.maxBytes())

        val chunk = ByteArray(512 * 1024) { it.toByte() }
        // Fill 2 MiB across 4 files.
        for (id in 1..4) {
            HotSliceCache.put(stamp, id, 0L, chunk)
        }
        assertEquals(2 * 1024 * 1024, HotSliceCache.sizeBytes)
        // Touch file 1 so file 2 becomes the least-recently-used entry.
        assertEquals(chunk.size.toLong(), HotSliceCache.availableAt(stamp, 1, 0L))

        // Adding file 5 (512 KiB) must evict file 2 to stay within 2 MiB.
        HotSliceCache.put(stamp, 5, 0L, chunk)
        assertEquals(2 * 1024 * 1024, HotSliceCache.sizeBytes)
        assertEquals(chunk.size.toLong(), HotSliceCache.availableAt(stamp, 1, 0L))
        assertEquals(0L, HotSliceCache.availableAt(stamp, 2, 0L))
        assertEquals(chunk.size.toLong(), HotSliceCache.availableAt(stamp, 5, 0L))

        // On phone/desktop (lowEnd = false), the budget expands to 8 MiB and holds up to 16 x 512 KiB.
        HotSliceCache.lowEnd = { false }
        assertEquals(8 * 1024 * 1024, HotSliceCache.maxBytes())
        for (id in 6..17) {
            HotSliceCache.put(stamp, id, 0L, chunk)
        }
        assertEquals(8 * 1024 * 1024, HotSliceCache.sizeBytes)
    }

    @Test
    fun `profile switch and purge immediately wipe slices and reject stale stamps`() {
        val firstStamp = Accounts.stamp
        val head = ByteArray(128 * 1024) { 0x5A }
        HotSliceCache.put(firstStamp, fileId = 7, offset = 0L, bytes = head)
        assertEquals(head.size, HotSliceCache.sizeBytes)

        switchToProfile(id = "second", folder = "p4k2q9")
        val secondStamp = Accounts.stamp

        // Immediately emptied on profile switch.
        assertEquals(0, HotSliceCache.sizeBytes)
        assertEquals(0L, HotSliceCache.availableAt(firstStamp, 7, 0L))
        assertEquals(0L, HotSliceCache.availableAt(secondStamp, 7, 0L))

        // A late write tagged with the previous profile's stamp is dropped.
        HotSliceCache.put(firstStamp, fileId = 7, offset = 0L, bytes = head)
        assertEquals(0, HotSliceCache.sizeBytes)

        // Writes under the new profile succeed, and a stale stamp cannot read them.
        HotSliceCache.put(secondStamp, fileId = 7, offset = 0L, bytes = head)
        assertEquals(head.size.toLong(), HotSliceCache.availableAt(secondStamp, 7, 0L))
        assertEquals(0L, HotSliceCache.availableAt(AccountStamp(firstStamp.generation, "other"), 7, 0L))

        // Profile purge also wipes memory slices immediately.
        runBlocking { Accounts.purge("p4k2q9") }
        assertEquals(0, HotSliceCache.sizeBytes)
    }
}
