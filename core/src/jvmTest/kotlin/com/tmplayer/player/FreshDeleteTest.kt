package com.tmplayer.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The order a Low storage restart deletes in: see [FreshDelete]. */
class FreshDeleteTest {

    @Test
    fun `the running download is cancelled before the file is deleted`() = runBlocking {
        val steps = mutableListOf<String>()
        FreshDelete.run(cancel = { steps += "cancel" }, delete = { steps += "delete" })
        assertEquals(listOf("cancel", "delete"), steps)
    }

    @Test
    fun `a cancel that fails still deletes`() = runBlocking {
        val steps = mutableListOf<String>()
        FreshDelete.run(cancel = { error("nothing running") }, delete = { steps += "delete" })
        assertEquals(listOf("delete"), steps)
    }

    @Test
    fun `a delete that fails does not fail the restart`() = runBlocking {
        val steps = mutableListOf<String>()
        FreshDelete.run(cancel = { steps += "cancel" }, delete = { throw java.io.IOException("busy") })
        assertEquals(listOf("cancel"), steps)
    }

    @Test
    fun `a cancelled coroutine is not swallowed`() {
        assertThrows(CancellationException::class.java) {
            runBlocking { FreshDelete.run(cancel = { throw CancellationException("gone") }, delete = {}) }
        }
    }
}
