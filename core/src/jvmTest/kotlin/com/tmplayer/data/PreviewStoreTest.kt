package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Our own storyboard's frames on the disk (TP1): per video and per profile, capped at 20 MB with
 * the least recently used going first, and gone with the watch cache, Free up space and sign out.
 */
class PreviewStoreTest {

    private lateinit var dir: File
    private val capBefore = PreviewStore.capBytes

    @Before
    fun open() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("tm-preview-frames").toFile()
        PreviewStore.dir = dir
        PreviewStore.resetForTest()
    }

    @After
    fun close() {
        PreviewStore.dir = null
        PreviewStore.capBytes = capBefore
        PreviewStore.resetForTest()
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private fun jpeg(size: Int) = ByteArray(size) { (it % 251).toByte() }

    private val key = PreviewStore.videoKey(-1001234567890, 42, 734_003_200)!!

    @Test
    fun `the cap is twenty megabytes`() {
        assertEquals(20L * 1024 * 1024, PreviewFrames.DISK_CAP_BYTES)
        assertEquals(PreviewFrames.DISK_CAP_BYTES, capBefore)
    }

    @Test
    fun `a video's key needs a message and a size, and is never a path`() {
        assertEquals("n1001234567890_42_734003200", key)
        assertEquals("77_5_100", PreviewStore.videoKey(77, 5, 100))
        assertNull(PreviewStore.videoKey(0, 0, 100))
        assertNull(PreviewStore.videoKey(77, 5, 0))
        assertNull(PreviewStore.videoKey(77, -5, 100))
        assertNull(PreviewStore.videoKey(Long.MIN_VALUE, 5, 100))
        for (bad in listOf("", "../x", "a_b_c", "1_2", "1_2_3/../4", "n1_2_3\u0000")) {
            PreviewStore.keep(bad, 0, jpeg(100))
            assertNull(PreviewStore.read(bad, 0))
            assertTrue(PreviewStore.slots(bad).isEmpty())
        }
        assertTrue(dir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `a frame is found again by its video and slot, and only by its own profile`() {
        PreviewStore.keep(key, 10_000, jpeg(3_000))
        PreviewStore.keep(key, 20_000, jpeg(2_000))
        PreviewStore.keep(PreviewStore.videoKey(1, 2, 3)!!, 10_000, jpeg(1_000))
        assertEquals(setOf(10_000L, 20_000L), PreviewStore.slots(key))
        assertArrayEquals(jpeg(3_000), PreviewStore.read(key, 10_000))
        assertNull(PreviewStore.read(key, 30_000))
        assertNull(PreviewStore.read(key, -10_000))
        val here = Accounts.stamp
        val other = AccountStamp(here.generation, "p4k2q9")
        assertNull(PreviewStore.read(key, 10_000, other))
        assertTrue(PreviewStore.slots(key, other).isEmpty())
        // A write for a profile no longer open (a switch came while the frame was made) is dropped.
        PreviewStore.keep(key, 40_000, jpeg(100), AccountStamp(here.generation + 1, "zz9"))
        assertNull(PreviewStore.read(key, 40_000, AccountStamp(here.generation + 1, "zz9")))
        assertEquals(6_000L, PreviewStore.bytes())
    }

    @Test
    fun `nothing that is not a small frame is kept, and strangers in the folder are skipped`() {
        PreviewStore.keep(key, 0, ByteArray(0))
        PreviewStore.keep(key, 10_000, jpeg((PreviewStore.MAX_FILE_BYTES + 1).toInt()))
        assertTrue(PreviewStore.slots(key).isEmpty())
        val folder = File(dir, "preview-frames").apply { mkdirs() }
        File(folder, "${key}_abc.jpg").writeBytes(jpeg(10))
        File(folder, "${key}_20000.jpg.x.tmp").writeBytes(jpeg(10))
        File(folder, "notes.txt").writeBytes(jpeg(10))
        File(folder, "${key}_99999999999999999999.jpg").writeBytes(jpeg(10))
        assertTrue(PreviewStore.slots(key).isEmpty())
    }

    @Test
    fun `past the cap the least recently used frames go first`() {
        PreviewStore.capBytes = 10_000
        val folder = File(dir, "preview-frames")
        (0..2).forEach { i ->
            PreviewStore.keep(key, i * 10_000L, jpeg(3_000))
            File(folder, "${key}_${i * 10_000}.jpg").setLastModified(1_000_000_000L + i * 60_000L)
        }
        // The first one read again just now: no longer the oldest.
        assertNotNull(PreviewStore.read(key, 0))
        PreviewStore.keep(key, 30_000, jpeg(3_000))
        assertTrue("under the cap: ${PreviewStore.bytes()}", PreviewStore.bytes() <= 10_000)
        assertEquals(setOf(0L, 30_000L), PreviewStore.slots(key))
    }

    @Test
    fun `the watch cache's clear, sign out and Free up space empty them`() {
        PreviewStore.keep(key, 0, jpeg(2_000))
        val other = File(dir, "preview-frames-p4k2q9").apply { mkdirs() }
        File(other, "${key}_0.jpg").writeBytes(jpeg(700))
        assertEquals(2_700L, PreviewStore.bytes())
        PreviewStore.clear(Accounts.stamp.folder)
        assertTrue("the open profile's are gone", PreviewStore.slots(key).isEmpty())
        assertEquals(700L, PreviewStore.bytes())
        PreviewStore.keep(key, 0, jpeg(2_000))
        HomeCache.clear()
        assertTrue("sign out takes them too", PreviewStore.slots(key).isEmpty())
        PreviewStore.clearAll()
        assertEquals(0L, PreviewStore.bytes())
    }

    @Test
    fun `a frame that did not decode is forgotten`() {
        PreviewStore.keep(key, 0, jpeg(500))
        PreviewStore.forget(key, 0)
        assertNull(PreviewStore.read(key, 0))
    }

    @Test
    fun `a protected video, or one not checked yet, or one joined from pieces has no key, so nothing on the disk`() {
        assertNull(PreviewStore.keyIfSavable(null, joined = false, 77, 5, 100))
        assertNull(PreviewStore.keyIfSavable(false, joined = false, 77, 5, 100))
        assertNull(PreviewStore.keyIfSavable(true, joined = true, 77, 5, 100))
        assertEquals("77_5_100", PreviewStore.keyIfSavable(true, joined = false, 77, 5, 100))
    }

    @Test
    fun `a deleted or newly protected message takes its frames with it, and only its own`() {
        val a = PreviewStore.videoKey(-100123, 5, 100)!!
        val b = PreviewStore.videoKey(-100123, 55, 100)!!
        val other = PreviewStore.videoKey(-100123, 6, 100)!!
        for (key in listOf(a, b, other)) PreviewStore.keep(key, 0, jpeg(200))
        PreviewStore.keep(a, 10_000, jpeg(200))
        PreviewStore.forgetMessages(-100123, listOf(5L))
        assertTrue(PreviewStore.slots(a).isEmpty())
        assertEquals("message 55 shares only a prefix of digits", setOf(0L), PreviewStore.slots(b))
        assertEquals(setOf(0L), PreviewStore.slots(other))
        PreviewStore.forgetMessages(-100123, emptyList())
        PreviewStore.forgetMessages(0, listOf(6L))
        assertEquals(setOf(0L), PreviewStore.slots(other))
        assertEquals(400L, PreviewStore.bytes())
    }
}
