package com.tmplayer.desktop.os

import androidx.compose.ui.graphics.ImageBitmap
import com.tmplayer.data.MemoryTrim
import com.tmplayer.data.Thumbnails
import com.tmplayer.desktop.profiles.WindowPresence
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pictures go once the window has been minimised or hidden for a while, and not sooner. */
@OptIn(ExperimentalCoroutinesApi::class)
class AwayMemoryTest {
    private var trims = 0
    private var collections = 0
    private var playing = false
    private val said = mutableListOf<String>()

    private fun TestScope.memory(give: () -> Unit = { trims++ }) =
        AwayMemory(backgroundScope, give, { collections++ }, { 100L }, { said += it }).also { it.busy = { playing } }

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `thirty seconds away gives the pictures back once`() = runTest {
        val memory = memory()
        memory.away()
        pass(MemoryTrim.AWAY_MS - 1_000)
        assertEquals(0, trims)
        pass(1_000)
        assertEquals(1, trims)
        assertEquals(1, collections)
        pass(10 * MemoryTrim.AWAY_MS)
        assertEquals(1, trims)
    }

    @Test
    fun `back before then, nothing goes`() = runTest {
        val memory = memory()
        memory.away()
        pass(10_000)
        memory.back()
        pass(MemoryTrim.AWAY_MS * 2)
        assertEquals(0, trims)
        assertEquals(0, collections)
    }

    @Test
    fun `with a video open nothing goes until it has closed`() = runTest {
        val memory = memory()
        playing = true
        memory.away()
        pass(MemoryTrim.AWAY_MS * 3)
        assertEquals(0, trims)
        assertEquals(0, collections)
        playing = false
        pass(MemoryTrim.AWAY_MS)
        assertEquals(1, trims)
    }

    @Test
    fun `each time away counts again, and a failed one does not stop the next`() = runTest {
        var calls = 0
        val memory = memory { if (++calls == 1) error("no") }
        repeat(2) {
            memory.away()
            pass(MemoryTrim.AWAY_MS)
            memory.back()
        }
        assertEquals(2, calls)
        assertEquals(1, collections)
        assertTrue(said.toString(), said.first().startsWith("could not"))
    }

    /** The window's own events reach it: minimised is away, shown again is back. */
    @Test
    fun `a minimised window is what starts the count`() = runTest {
        val memory = memory()
        val presence = WindowPresence(now = { 0L }, background = { memory.away() }, foreground = { memory.back() })
        presence.update("main", true)
        pass(MemoryTrim.AWAY_MS * 2)
        assertEquals("only shown", 0, trims)
        presence.update("main", false)
        pass(MemoryTrim.AWAY_MS)
        assertEquals(1, trims)
    }

    @Test
    fun `what it gives back is the pictures kept in memory`() {
        Thumbnails.keepBlurred("away-test", ImageBitmap(8, 8))
        assertNotNull(Thumbnails.peekBlurred("away-test"))
        AwayMemory.giveBack()
        assertNull(Thumbnails.peekBlurred("away-test"))
    }
}
