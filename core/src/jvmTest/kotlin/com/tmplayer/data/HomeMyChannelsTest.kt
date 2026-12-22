package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Home's My channels row (HM-1) and Edit Home's switches, order and name. */
class HomeMyChannelsTest {

    private fun chat(id: Long, kind: ChatKind = ChatKind.Channel, archived: Boolean = false) =
        ChatSummary(id, "Chat $id", miniThumbnail = null, photoFileId = 0, kind = kind, isArchived = archived)

    private fun build(channels: List<ChatSummary>, layout: HomeLayout = HomeLayout()) =
        HomeRows.build(emptyList(), emptyList(), emptyMap(), emptyList(), layout = layout, channels = channels)

    private fun mine(rows: List<HomeRow>) = rows.filterIsInstance<HomeRow.MyChannels>().singleOrNull()

    @Test
    fun noChannelNoRow_oneAndSixtyShow() {
        assertNull(mine(build(emptyList())))
        assertEquals(1, mine(build(listOf(chat(1))))?.channels?.size)
        assertEquals(60, mine(build((1L..60L).map { chat(it) }))?.channels?.size)
    }

    @Test
    fun onlyAddedUnlockedChannels_newestVideoFirst() {
        val chats = listOf(chat(1), chat(2, ChatKind.Group), chat(3, archived = true), chat(4), chat(5), chat(6))
        val shown = HomeRows.myChannels(chats, added = setOf(1, 2, 3, 4, 5), allowed = setOf(1, 2, 3, 4, 6), newest = mapOf(4L to 9))
        assertEquals(listOf(4L, 1L), shown.map { it.id })
    }

    @Test
    fun viewersOrderAndLeftOut_newChannelsShow() {
        val layout = HomeLayout.of(null, null, null, null, channelOrder = "chat-3,chat-1", channelsOff = "chat-2", channelsName = "  Mine\n ")
        val row = mine(build((1L..4L).map { chat(it) }, layout))!!
        assertEquals(listOf(3L, 4L, 1L), row.channels.map { it.id })
        assertEquals("Mine", row.name)
    }

    @Test
    fun garbageIsDefault_longNameCut() {
        val layout = HomeLayout.of(null, null, null, null, off = ",,UPPER,  ,${"x".repeat(500)}", channelOrder = "????", channelsName = " ".repeat(9))
        assertTrue(layout.off.isEmpty() && layout.channelOrder.isEmpty())
        assertNull(layout.channelsName)
        assertEquals(HomeLayout.NAME_MAX, HomeLayout.rowName("n".repeat(100_000))?.length)
    }

    @Test
    fun rowOffByKey_unknownKeysKept() {
        val layout = HomeLayout.of(null, null, null, null, off = "my-channels,future-row,folder-3")
        assertNull(mine(build(listOf(chat(1)), layout)))
        assertFalse(layout.isOn(HomeOrder.MY_CHANNELS))
        assertTrue("future-row" in layout.off && "folder-3" in layout.off)
        assertEquals(listOf("recent", "continue", "future-row"), HomeOrder.merge(listOf("continue", "future-row", "recent"), listOf("recent", "continue")))
    }

    @Test
    fun carouselAndHintsHaveAPlace() {
        val rows = listOf("continue", "my-channels")
        assertEquals(0, HomeOrder.slot(rows, HomeOrder.CAROUSEL, emptyList()))
        // An order stored before the carousel could move leaves it at the top.
        assertEquals(0, HomeOrder.slot(rows, HomeOrder.CAROUSEL, listOf("my-channels", "continue")))
        assertEquals(1, HomeOrder.slot(rows, HomeOrder.CAROUSEL, listOf("continue", "carousel", "my-channels")))
        assertEquals(2, HomeOrder.slot(rows, HomeOrder.HINTS, emptyList(), atEnd = true))
    }

    @Test
    fun anOlderOrderPlacesMyChannelsAfterRecent() {
        val keys = HomeOrder.editorRows(emptyList(), listOf("recent", "continue")).map { it.key }
        assertEquals("my-channels", keys[keys.indexOf("recent") + 1])
    }

    @Test
    fun ownedChannelsLead_andSurviveTheDisk() {
        val mine = chat(2).copy(isOwned = true)
        val shown = HomeRows.myChannels(listOf(chat(1), mine), null, null, newest = mapOf(1L to 9))
        assertEquals(listOf(2L, 1L), shown.map { it.id })
        assertTrue(ChatSnapshot.decode(ChatSnapshot.encode(shown)).first().isOwned)
    }
}
