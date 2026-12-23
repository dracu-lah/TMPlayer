package com.tmplayer.ui.online

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LogoPrefetchTest {

    @Test
    fun thePageShownThenItsNeighboursThenTheRest() {
        assertEquals(listOf(2, 3, 1, 4, 0), prefetchOrder(5, 2))
        assertEquals(listOf(0, 1, 4, 2, 3), prefetchOrder(5, 0))
        assertEquals(listOf(0, 1), prefetchOrder(2, 0))
        assertEquals(listOf(0), prefetchOrder(1, 7))
        assertEquals(emptyList<Int>(), prefetchOrder(0, 0))
    }

    @Test
    fun aSlowFirstTitleHoldsOneOfTwoPlacesForEightSecondsAtMost() = runTest {
        val started = mutableListOf<Pair<Int, Long>>()
        prefetchInTurns(listOf(0, 1, 2, 3)) { page ->
            started += page to currentTime
            delay(if (page == 0) 60_000L else 1_000L)
        }
        assertEquals(listOf(0 to 0L, 1 to 0L, 2 to 1_000L, 3 to 2_000L), started)
        assertEquals(8_000L, currentTime)
    }

    @Test
    fun anAnswerNobodyHasYetIsAskedAgainThreeTimesThenGivenUp() = runTest {
        val asked = mutableListOf<Long>()
        assertEquals(null, retried<String> { asked += currentTime; null })
        assertEquals(listOf(0L, 5_000L, 25_000L, 85_000L), asked)
        var left = 1
        assertEquals("logo", retried { if (left-- > 0) null else "logo" })
    }
}
