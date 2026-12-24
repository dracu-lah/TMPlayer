package com.tmplayer.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A change to what the sync file holds asks for a write; anything else, or what the file already has, does not. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncWatchTest {

    @Test
    fun onlyANewChangeTheFileDoesNotHoldAsks() = runTest {
        val store = MutableStateFlow(0)
        var lists = "a"
        var file = "a"
        var playing = false
        var asked = 0
        var fail = false
        val watch = SyncWatch(
            playing = { playing },
            local = { if (fail) error("unreadable") else lists },
            covered = { lists == file },
            ask = { asked++ },
        )
        backgroundScope.launch { watch.watch(store) }
        advanceTimeBy(5_000)
        fun write() = store.value++
        suspend fun settle() = advanceTimeBy(5_000)

        write(); settle()
        assertEquals("a setting that is not in the file", 0, asked)
        lists = "ab"; write(); settle()
        assertEquals("a mark", 1, asked)
        // Another device's file taken in: it holds that already.
        lists = "abc"; file = "abc"; write(); settle()
        assertEquals(1, asked)
        playing = true; lists = "abcd"; write(); settle()
        assertEquals("nothing while a video is up", 1, asked)
        playing = false; write(); settle()
        assertEquals(2, asked)
        fail = true; write(); settle()
        fail = false; lists = "abcde"; write(); settle()
        assertEquals("a store that failed once is looked at again", 3, asked)
    }
}
