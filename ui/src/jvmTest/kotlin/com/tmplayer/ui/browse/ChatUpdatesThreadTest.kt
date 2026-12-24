package com.tmplayer.ui.browse

import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** The chat list's update streams are picked out of TDLib's one firehose away from the main thread. */
class ChatUpdatesThreadTest {

    @Test
    fun `no update is examined on the collecting thread`() {
        val main = Executors.newSingleThreadExecutor { Thread(it, "fake-main") }.asCoroutineDispatcher()
        main.use {
            runBlocking {
                val updates = MutableSharedFlow<Int>(extraBufferCapacity = Int.MAX_VALUE)
                var onMain = 0
                var seen = 0
                val job = launch(main) {
                    updates
                        .filter { if (Thread.currentThread().name.startsWith("fake-main")) onMain++; it < 0 }
                        .readOffCaller()
                        .first()
                        .also { seen = it }
                }
                withTimeout(10_000) {
                    updates.subscriptionCount.first { it == 1 }
                    repeat(1_000) { updates.emit(it) }
                    updates.emit(-1)
                    job.join()
                }
                assertEquals(-1, seen)
                assertEquals(0, onMain)
            }
        }
    }
}
