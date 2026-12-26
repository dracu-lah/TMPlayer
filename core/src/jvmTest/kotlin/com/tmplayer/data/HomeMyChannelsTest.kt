package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import java.nio.file.Files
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
    fun aStarredGroupIsListedToo_anUnstarredOneIsNot() {
        val chats = listOf(chat(1), chat(2, ChatKind.Group), chat(3, ChatKind.Group))
        val shown = HomeRows.myChannels(chats, added = null, allowed = null, starred = setOf(1, 2))
        assertEquals(listOf(1L, 2L), shown.map { it.id })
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
    fun theCarouselHasAPlace() {
        val rows = listOf("continue", "my-channels")
        assertEquals(0, HomeOrder.slot(rows, HomeOrder.CAROUSEL, emptyList()))
        // An order stored before the carousel could move leaves it at the top.
        assertEquals(0, HomeOrder.slot(rows, HomeOrder.CAROUSEL, listOf("my-channels", "continue")))
        assertEquals(1, HomeOrder.slot(rows, HomeOrder.CAROUSEL, listOf("continue", "carousel", "my-channels")))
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

    @Test
    fun anAdultChannelShowsOnlyWhenAllowedAndNeverUnderAKidsLock() {
        val chats = listOf(
            ChatSummary(1, "Plain", null, 0, ChatKind.Channel),
            ChatSummary(2, "Marked", null, 0, ChatKind.Channel, isSensitive = true),
        )
        fun ids(allowed: Set<Long>?, show: Boolean) = HomeRows.myChannels(chats, null, allowed, showSensitive = show).map { it.id }
        assertEquals(listOf(1L), ids(null, false))
        assertEquals(listOf(1L, 2L), ids(null, true))
        assertEquals(listOf(1L), ids(setOf(1L, 2L), true))
        assertTrue(ChatSnapshot.decode(ChatSnapshot.encode(chats)).last().isSensitive)
    }

    /** 1.29.11 wrote no 18+ bit, so its channels wait for Telegram before My channels shows them. */
    @Test
    fun aSnapshotWithoutTheAdultMarkStaysOffMyChannelsButNotOffTheList() {
        val old = ChatSnapshot.decode("1|Channel|7|0|0||Unknown\n2|Channel|7|1|3|4|Pinned")
        assertEquals(listOf("Unknown", "Pinned"), old.map { it.title })
        assertEquals(emptyList<ChatSummary>(), HomeRows.myChannels(old, null, null, showSensitive = true))
        // Saved again before Telegram answered, it is still unknown.
        assertEquals(old, ChatSnapshot.decode(ChatSnapshot.encode(old)))
        val read = listOf(chat(1), chat(2).copy(isSensitive = true))
        assertEquals(read, ChatSnapshot.decode(ChatSnapshot.encode(read)))
        assertEquals(listOf(1L), HomeRows.myChannels(read, null, null).map { it.id })
    }

    /** Hide watched hides videos, not channels: with every video watched the row stays, so Home is not empty. */
    @Test
    fun hideWatchedLeavesTheChannels() {
        val seen = MediaItem(
            chatId = 1, messageId = 1, fileId = 1, title = "clip.mp4", sizeBytes = 1, durationSec = 60,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "clip.mp4",
        )
        val rows = HomeRows.build(
            emptyList(), listOf(chat(1)), mapOf(1L to listOf(seen)), listOf(seen), recentMinStarred = 1,
            layout = HomeLayout(hideWatched = true), hidden = HideWatched(keys = setOf(seen.progressKey)), channels = listOf(chat(1)),
        )
        assertEquals(listOf("MyChannels"), rows.map { it::class.simpleName })
    }

    @Test
    fun laterNewsMovesNoChannel() {
        val chats = (1L..3L).map { ChatSummary(it, "C$it", null, 0, ChatKind.Channel) }
        val first = HomeRows.myChannels(chats, null, null).map { it.id }
        val later = HomeRows.myChannels(chats, null, null, newest = mapOf(3L to 100))
        assertEquals(3L, later.first().id)
        assertEquals(first, HomeRows.steadyChannels(later, first).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), HomeRows.steadyChannels(later, listOf(1L, 2L)).map { it.id })
    }

    @Test
    fun showingOneChatRowLeavesTheOtherStarredRowsOff() = runBlocking {
        val file = Files.createTempDirectory("rows").toFile().resolve(SettingsStore.FILE_NAME)
        val store = SettingsStore(SettingsStore.openDataStore(file))
        store.setHomeStarredRows(false)
        store.setHomeRowOn("chat-2", true, listOf("chat-1", "chat-2", "chat-3"))
        val layout = store.homeLayout.first()
        assertEquals(listOf(false, true, false), listOf("chat-1", "chat-2", "chat-3").map(layout::isOn))
    }
}
