package com.tmplayer.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The copy of a file this device sent, read from the disk when TDLib refuses it (TMP-8H4B, T2). */
class OutsideCacheReadTest {

    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `a file on the disk is read whole`() {
        val file = folder.newFile("tmplayer-sync.json.gz").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertArrayEquals(byteArrayOf(1, 2, 3), OutsideCacheRead.fromDisk(file.path, 10))
    }

    @Test
    fun `a swept copy, a folder, a missing path and a too big file give nothing`() {
        val big = folder.newFile("big").apply { writeBytes(ByteArray(11)) }
        assertNull(OutsideCacheRead.fromDisk(big.path, 10))
        assertNull(OutsideCacheRead.fromDisk(folder.root.path, 10))
        assertNull(OutsideCacheRead.fromDisk(folder.root.path + "/gone", 10))
        assertNull(OutsideCacheRead.fromDisk(null, 10))
        assertNull(OutsideCacheRead.fromDisk("", 10))
    }

    @Test
    fun `a garbage path is nothing, never a throw`() {
        assertNull(OutsideCacheRead.fromDisk("\u0000not/a\u0000path", 10))
    }
}
