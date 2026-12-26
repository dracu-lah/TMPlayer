package com.tmplayer.ui.browse

import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
                    // Counted before the collecting thread is done subscribing: an update posted now could
                    // still be read by it. One turn on that thread waits for it to step aside.
                    withContext(main) {}
                    repeat(1_000) { updates.emit(it) }
                    updates.emit(-1)
                    job.join()
                }
                assertEquals(-1, seen)
                assertEquals(0, onMain)
            }
        }
    }

    @Test
    fun `it listens as soon as it is collected, and keeps the order`() {
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        main.use {
            runBlocking {
                val updates = MutableSharedFlow<Int>(extraBufferCapacity = Int.MAX_VALUE)
                val got = mutableListOf<Int>()
                val listening = CompletableDeferred<Int>()
                val job = launch(main) {
                    val collecting = launch(start = CoroutineStart.UNDISPATCHED) {
                        updates.readOffCaller().take(500).toList(got)
                    }
                    // Nothing has been dispatched since: an update posted now must not be missed.
                    listening.complete(updates.subscriptionCount.value)
                    collecting.join()
                }
                withTimeout(10_000) {
                    assertEquals(1, listening.await())
                    repeat(500) { updates.emit(it) }
                    job.join()
                }
                assertEquals((0 until 500).toList(), got)
            }
        }
    }

    @Test
    fun `sources read together all listen as soon as they are collected`() {
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        main.use {
            runBlocking {
                val sources = List(3) { MutableSharedFlow<Int>(extraBufferCapacity = 8) }
                val got = mutableListOf<Int>()
                val job = launch(main) {
                    val collecting = launch(start = CoroutineStart.UNDISPATCHED) {
                        readTogether(*sources.toTypedArray()).take(3).toList(got)
                    }
                    // Nothing has been dispatched since: a change posted now must not be missed.
                    sources.forEachIndexed { at, source -> source.tryEmit(at) }
                    collecting.join()
                }
                withTimeout(10_000) { job.join() }
                assertEquals(listOf(0, 1, 2), got.sorted())
            }
        }
    }
}
