package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArchiveSniffRouteTest {
    private fun source(bytes: ByteArray, fails: Boolean = false) = object : ZipSource {
        override val size: Long = bytes.size.toLong()
        override suspend fun read(offset: Long, length: Int): ByteArray? =
            if (fails) null else bytes.copyOfRange(offset.toInt(), minOf(bytes.size, offset.toInt() + length))
    }

    private fun route(name: String, bytes: ByteArray, fails: Boolean = false) =
        runBlocking { ArchiveSniff.takesArchivePath(name, source(bytes, fails)) }

    @Test fun `a video named like a video but holding a ZIP takes the archive path`() {
        assertTrue(route("Movie.mkv.001", byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 0, 9)))
    }

    @Test fun `a RAR head takes it under a video name`() {
        assertTrue(route("Movie.mp4", "Rar!".toByteArray() + byteArrayOf(0x1A, 7, 1, 0)))
    }

    @Test fun `a name that says archive takes it whatever the bytes`() {
        assertTrue(route("Movie_zip.001", ByteArray(16) { 7 }))
        assertEquals(Archives.opensAsContainer("Movie_zip.001"), true)
    }

    @Test fun `garbage heads and failed reads stay with the player`() {
        assertFalse(route("Movie.mkv", ByteArray(4096) { (it * 31).toByte() }))
        assertFalse(route("Movie.mkv", ByteArray(2)))
        assertFalse(route("Movie.mkv", ByteArray(0)))
        assertFalse(route("Movie.mkv", byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 1, 2, 3, 4), fails = true))
        assertFalse(route("Movie.mkv", byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 1, 2, 3, 4)))
    }
}
