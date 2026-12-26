package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceOrderTest {

    private fun video(id: Long, chat: Long = 1) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = "Video $id", sizeBytes = id * 1000,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    /** Largest first: not the order the messages were posted in. */
    private val bySize = listOf(video(2), video(9, chat = 2), video(5))

    @Test
    fun theNextVideoIsTheNextInTheListNotTheNextMessage() {
        SourceOrder.arm(bySize[0], bySize)
        val order = SourceOrder.take(1, 2)
        val steps = SourceOrder.steps(order, bySize[0])
        assertNull(steps?.previous)
        assertEquals(9L, steps?.next?.messageId)
        val middle = SourceOrder.steps(order, bySize[1])
        assertEquals(2L, middle?.previous?.messageId)
        assertEquals(5L, middle?.next?.messageId)
        assertNull(SourceOrder.steps(order, bySize[2])?.next)
    }

    @Test
    fun aPressIsTakenOnceAndByItsOwnVideoOnly() {
        SourceOrder.arm(bySize[0], bySize)
        assertTrue(SourceOrder.take(1, 5).isEmpty())
        assertEquals(3, SourceOrder.take(1, 2).size)
        assertTrue(SourceOrder.take(1, 2).isEmpty())
    }

    @Test
    fun aVideoNotInTheListClearsWhatWasArmed() {
        SourceOrder.arm(bySize[0], bySize)
        SourceOrder.arm(video(77), bySize)
        assertTrue(SourceOrder.take(1, 2).isEmpty())
        assertTrue(SourceOrder.take(1, 77).isEmpty())
    }

    @Test
    fun aVideoOutsideTheOrderHasNoStepsOfIt() {
        assertNull(SourceOrder.steps(emptyList(), video(2)))
        assertNull(SourceOrder.steps(bySize, video(77)))
    }

    @Test
    fun theWayForwardCanSkipWatchedVideos() {
        val steps = SourceOrder.steps(bySize, bySize[0]) { it.messageId != 9L }
        assertEquals(5L, steps?.next?.messageId)
    }

    @Test
    fun aSearchResultPlaysInTheOrderOfTheResultsWithTheCopyPressed() {
        val small = video(3)
        val copy = video(4)
        val groups = listOf(
            ResultGroup("a", listOf(video(8))),
            ResultGroup("b", listOf(small, copy)),
            ResultGroup("c", listOf(video(1))),
        )
        SourceOrder.armResults(copy, groups)
        assertEquals(listOf(8L, 4L, 1L), SourceOrder.take(1, 4).map { it.messageId })
    }

    @Test
    fun aPressOutsideTheResultsLeavesTheArmedListAlone() {
        SourceOrder.arm(bySize[0], bySize)
        SourceOrder.armResults(video(77), listOf(ResultGroup("a", listOf(video(8)))))
        assertEquals(3, SourceOrder.take(1, 2).size)
    }

    @Test
    fun onlyAnOrderThatIsNotTheChatsTimelineIsCarried() {
        assertFalse(SourceOrder.ownOrder(VideoSort.Newest, "", filtered = false))
        assertFalse(SourceOrder.ownOrder(VideoSort.Oldest, " ", filtered = false))
        assertTrue(SourceOrder.ownOrder(VideoSort.Size, "", filtered = false))
        assertTrue(SourceOrder.ownOrder(VideoSort.Newest, "holiday", filtered = false))
        assertTrue(SourceOrder.ownOrder(VideoSort.Newest, "", filtered = true))
    }
}
