package com.tmplayer.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** A head is read off the disk first, and a running download is left as it is. */
@OptIn(ExperimentalCoroutinesApi::class)
class HeadReadTest {

    private val bytes = byteArrayOf(1, 2, 3)

    @Test
    fun `bytes on disk are read with no download`() = runTest {
        var fetched = 0
        assertArrayEquals(bytes, HeadRead.read({ bytes }, { false }, { fetched++ }))
        assertEquals(0, fetched)
    }

    @Test
    fun `a running download is waited for, never changed`() = runTest {
        var reads = 0
        var fetched = 0
        assertArrayEquals(bytes, HeadRead.read({ bytes.takeIf { ++reads > 3 } }, { true }, { fetched++ }))
        assertEquals(0, fetched)
    }

    @Test
    fun `an idle file is fetched once`() = runTest {
        var fetched = 0
        assertArrayEquals(bytes, HeadRead.read({ bytes.takeIf { fetched > 0 } }, { false }, { fetched++ }))
        assertEquals(1, fetched)
    }
}
