package com.tmplayer.data

import com.tmplayer.data.CustomPosters.Put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The store of the viewers' own pictures (issue 37): kept, replaced, removed, capped, never evicted. */
class CustomPostersTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var dir: File

    @Before
    fun open() {
        dir = temp.newFolder("posters")
        CustomPosters.init(dir)
    }

    @After
    fun close() = CustomPosters.reset()

    /** A tiny file that reads as a JPEG header of a 500 by 750 picture; [tag] is its last byte. */
    private fun jpeg(tag: Int = 0): ByteArray = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xC0.toByte(), 0, 17, 8, 0x02, 0xEE.toByte(), 0x01, 0xF4.toByte(), 3,
        0, 0, 0, 0, 0, 0, 0, 0, 0, tag.toByte(),
    )

    @Test
    fun `a picture is kept for every copy of a tile and drawn by an address with a version`() {
        assertEquals(Put.Done, CustomPosters.put(listOf("-1:10", "-1:11"), jpeg()))
        assertTrue(CustomPosters.has("-1:10") && CustomPosters.has("-1:11"))
        assertEquals(2, CustomPosters.count)
        val url = CustomPosters.urlOf("-1:10")!!
        assertEquals("-1:10", CustomPoster.idOf(url))
        assertTrue(CustomPosters.fileOf(url)!!.isFile)
        assertNull(CustomPosters.urlOf("-1:12"))
        assertNull(CustomPosters.fileOf("https://example.org/x.jpg"))
    }

    @Test
    fun `a replaced picture gets a new address so no cache serves the old one`() {
        CustomPosters.put(listOf("-1:10"), jpeg(1))
        val first = CustomPosters.urlOf("-1:10")
        CustomPosters.put(listOf("-1:10"), jpeg(2))
        assertNotEquals(first, CustomPosters.urlOf("-1:10"))
        assertEquals(2, CustomPosters.fileOf(CustomPosters.urlOf("-1:10")!!)!!.readBytes().last().toInt())
    }

    @Test
    fun `a file that is not our own small jpeg is refused and nothing is written`() {
        assertEquals(Put.Refused, CustomPosters.put(listOf("-1:10"), ByteArray(0)))
        assertEquals(Put.Refused, CustomPosters.put(listOf("-1:10"), "not a picture at all".toByteArray()))
        assertEquals(Put.Refused, CustomPosters.put(listOf("-1:10"), jpeg() + ByteArray(CustomPoster.MAX_STORED_BYTES)))
        assertEquals(Put.Failed, CustomPosters.put(listOf("evil:1"), jpeg()))
        assertEquals(Put.Failed, CustomPosters.put(emptyList(), jpeg()))
        assertEquals(0, CustomPosters.count)
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test
    fun `the limit is by count, tells the viewer, evicts nothing, and a replacement does not count twice`() {
        for (i in 1..CustomPoster.MAX_COUNT) assertEquals(Put.Done, CustomPosters.put(listOf("-1:$i"), jpeg()))
        assertEquals(CustomPoster.MAX_COUNT, CustomPosters.count)
        assertFalse(CustomPosters.fits(listOf("-1:9999")))
        assertEquals(Put.Full, CustomPosters.put(listOf("-1:9999"), jpeg()))
        // Nothing went to make room.
        assertEquals(CustomPoster.MAX_COUNT, CustomPosters.count)
        assertTrue(CustomPosters.has("-1:1"))
        // A picture already held is replaced in place at the limit.
        assertTrue(CustomPosters.fits(listOf("-1:1")))
        assertEquals(Put.Done, CustomPosters.put(listOf("-1:1"), jpeg(7)))
        // Two copies where one is new: all or none.
        assertEquals(Put.Full, CustomPosters.put(listOf("-1:1", "-1:9999"), jpeg()))
        assertFalse(CustomPosters.has("-1:9999"))
        // Removing one makes room again.
        CustomPosters.remove(listOf("-1:2"))
        assertEquals(Put.Done, CustomPosters.put(listOf("-1:9999"), jpeg()))
    }

    @Test
    fun `remove takes the file away and sweep removes what no correction asks for, and cut off writes`() {
        CustomPosters.put(listOf("-1:1", "-1:2", "-1:3"), jpeg())
        File(dir, "-1_3.jpg.tmp").writeBytes(ByteArray(10))
        CustomPosters.remove(listOf("-1:1", "-1:404"))
        assertFalse(CustomPosters.has("-1:1"))
        assertFalse(File(dir, "-1_1.jpg").exists())
        assertEquals(1, CustomPosters.sweep(keep = setOf("-1:3")))
        assertEquals(listOf("-1_3.jpg"), dir.list()!!.toList())
    }

    @Test
    fun `a new process finds the pictures that are there and ignores other files`() {
        CustomPosters.put(listOf("-1:1"), jpeg())
        File(dir, "notes.txt").writeText("x")
        File(dir, "1_2.jpg").writeBytes(ByteArray(0))
        File(dir, "a_b.jpg").writeBytes(jpeg())
        CustomPosters.reset()
        CustomPosters.init(dir)
        assertEquals(setOf("-1:1"), CustomPosters.state.value.keys)
    }

    @Test
    fun `before it is opened the store holds nothing and writes nothing`() {
        CustomPosters.reset()
        assertEquals(Put.Failed, CustomPosters.put(listOf("-1:1"), jpeg()))
        assertNull(CustomPosters.urlOf("-1:1"))
        CustomPosters.remove(listOf("-1:1"))
    }
}
