package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalPlatformPrefetchScheduler
import androidx.compose.ui.platform.PlatformPrefetchRequest
import androidx.compose.ui.platform.PlatformPrefetchRequestScope
import androidx.compose.ui.platform.PlatformPrefetchScheduler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.rememberJumpAheadListState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The series page's list, shaped as it is (a tall hero, the season picker, then episode rows):
 * the rows under the screen run their effects, which ask for their stills, with no scroll. The
 * test hands in a prefetch scheduler, since the desktop's own does nothing.
 */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class SeriesAheadTest {

    private class Queue : PlatformPrefetchScheduler {
        private val waiting = ArrayDeque<PlatformPrefetchRequest>()
        var scheduled = 0
        private val endless = object : PlatformPrefetchRequestScope {
            override fun availableTimeNanos() = Long.MAX_VALUE
        }

        override fun scheduleHighPriorityPrefetch(request: PlatformPrefetchRequest) = add(request)
        override fun scheduleLowPriorityPrefetch(request: PlatformPrefetchRequest) = add(request)

        private fun add(request: PlatformPrefetchRequest) {
            scheduled++
            waiting.addLast(request)
        }

        fun drain() {
            while (waiting.isNotEmpty()) {
                val request = waiting.removeFirst()
                if (with(request) { endless.execute() }) waiting.addFirst(request)
            }
        }
    }

    private val queue = Queue()
    private val started = HashSet<String>()
    private val season = mutableIntStateOf(1)
    private lateinit var list: LazyListState
    private lateinit var scope: CoroutineScope

    private fun ComposeUiTest.page() {
        setContent {
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalPlatformPrefetchScheduler provides queue) {
                val shown = season.intValue
                list = rememberJumpAheadListState(enabled = true, atLeast = 6, contents = shown)
                LazyColumn(state = list, modifier = Modifier.size(300.dp, 600.dp)) {
                    item(key = "hero") { Box(Modifier.fillMaxWidth().height(500.dp)) }
                    item(key = "seasons") { Box(Modifier.fillMaxWidth().height(90.dp)) }
                    items((0 until 100).toList(), key = { "$shown/$it" }) { row ->
                        LaunchedEffect(Unit) { started += "$shown/$row" }
                        Box(Modifier.fillMaxWidth().height(100.dp))
                    }
                }
            }
        }
        settle()
    }

    private fun ComposeUiTest.settle() {
        repeat(3) {
            waitForIdle()
            queue.drain()
        }
        waitForIdle()
    }

    private fun rows(season: Int, range: IntRange) = range.map { "$season/$it" }

    @Test
    fun `the rows under the screen are ready before any scroll`() = runComposeUiTest {
        page()
        assertTrue("started: $started", started.containsAll(rows(1, 0..5)))
        val before = queue.scheduled
        settle()
        assertEquals("a list at rest schedules nothing", before, queue.scheduled)
    }

    @Test
    fun `a jump into a long season has the rows past it ready`() = runComposeUiTest {
        page()
        runOnIdle { scope.launch { list.scrollToItem(57) } }
        settle()
        val last = runOnIdle { list.layoutInfo.visibleItemsInfo.last().index - 2 }
        assertTrue("past $last: $started", started.containsAll(rows(1, last + 1..last + 6)))
    }

    @Test
    fun `another season has its own rows ready`() = runComposeUiTest {
        page()
        runOnIdle { season.intValue = 2 }
        settle()
        assertTrue("started: $started", started.containsAll(rows(2, 0..5)))
    }
}
