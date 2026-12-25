package com.tmplayer.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** An upgraded group and the group it was upgraded from as one list ([ChatTimeline]). */
class ChatTimelineTest {

    private val supergroup = 55L
    private val chat = -1_000_000_000_000L - supergroup
    private val basic = 77L
    private val older = -basic

    private fun video(chatId: Long, id: Long) = MediaItem(
        chatId = chatId, messageId = id, fileId = id.toInt(), title = "v$id", sizeBytes = 1_000, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 10, fileName = "v$id.mp4",
    )

    private fun videos(chatId: Long, ids: LongProgression) = ids.map { video(chatId, it) }

    private fun archive(chatId: Long, id: Long) = ArchiveFile(chatId, id, 1, "s$id.zip", 10, 1, ArchiveKind.Zip)

    private fun ids(items: List<MediaItem>) = items.map { it.chatId to it.messageId }

    private fun end(older: Long = 0) =
        MediaCursors(videoDone = true, documentDone = true, animationDone = true, older = older)

    @Test
    fun theOldGroupFollowsTheNewChatThoughItsIdsAreHigherAndSomeAreTheSame() {
        for (news in listOf(0, 1, 200)) for (olds in listOf(0, 1, 200)) {
            val new = videos(chat, news.toLong() downTo 1L)
            val old = videos(older, (olds + 1_000L) downTo 1_001L)
            val shared = videos(older, news.toLong() downTo 1L)
            val listed = PageHorizon.append(PageHorizon.append(new, old), shared)
            assertEquals(ids(new + old + shared), ids(listed))
            // Out of order, the same list comes back.
            assertEquals(ids(listed), ids(PageHorizon.append(shared + old, new)))
        }
    }

    @Test
    fun aListOfOneChatIsOrderedAsMessageIdsAloneOrderedIt() {
        val random = Random(1)
        repeat(1_000) {
            val id = listOf(chat, older, 42L)[random.nextInt(3)]
            fun some() = List(random.nextInt(12)) { video(id, random.nextLong(1, 30)) }
            val a = some()
            val b = some()
            val before = if (b.isEmpty()) a else (a + b).distinctBy { it.messageId }
                .sortedByDescending { it.messageId }
            val now = PageHorizon.append(a, b)
            // [append] leaves a listing alone when nothing is added, as it always did.
            assertEquals(ids(before), ids(now))
            val files = a.map { archive(id, it.messageId) }
            val more = b.map { archive(id, it.messageId) }
            val wanted = if (more.isEmpty()) files else (files + more).distinctBy { it.messageId }.sortedByDescending { it.messageId }
            assertEquals(wanted, Archives.merge(files, more))
            val merged = ChatSearch.merge(a, b)
            val seen = a.mapTo(HashSet()) { it.messageId }
            assertEquals(ids(a + b.filter { seen.add(it.messageId) }), ids(merged))
        }
    }

    @Test
    fun aDeletionInTheNewChatLeavesTheOldVideoWithTheSameNumber() {
        val listed = listOf(video(chat, 5), video(older, 5))
        val batch = VideoBatch(chat, emptyList(), emptySet(), setOf(5L))
        assertEquals(ids(listOf(video(older, 5))), ids(VideoChanges.merge(listed, batch)))
    }

    private inner class Calls(
        var allowed: Boolean = true,
        var failAt: Int = 0,
        var failure: String = "CHAT_NOT_FOUND",
        val from: Long = basic,
    ) : ChatTimeline.OlderGroupCalls {
        val made = mutableListOf<String>()
        private fun call(name: String, step: Int) {
            made += name
            if (failAt == step) throw IllegalStateException(failure)
        }
        override suspend fun supergroupOf(chatId: Long): Long {
            call("chat", 1)
            return if (chatId == chat) supergroup else 0
        }
        override suspend fun upgradedFrom(supergroupId: Long): Long {
            call("full", 2)
            return from
        }
        override suspend fun open(basicGroupId: Long) {
            assertEquals(basic, basicGroupId)
            call("open", 3)
        }
        override suspend fun allowed(chatId: Long): Boolean = allowed
    }

    private val pages = mutableListOf<Pair<Long, MediaCursors>>()

    private fun reader(new: List<MediaItem>, old: List<MediaItem>): suspend (Long, MediaCursors) -> MediaPage = { id, from ->
        pages += id to from
        MediaPage(if (id == chat) new else old, end(), endReached = true)
    }

    @Test
    fun theEndOfTheNewChatLeadsToTheOldGroupAndItsEndIsTheEnd() = runTest {
        val calls = Calls()
        val read = reader(listOf(video(chat, 2)), listOf(video(older, 9)))
        val first = ChatTimeline.page(chat, MediaCursors(), 0, calls, read)
        assertEquals(MediaCursors(older = older), first.cursors)
        assertFalse(first.endReached)
        val second = ChatTimeline.page(chat, first.cursors, 0, calls, read)
        assertEquals(older, second.cursors.older)
        assertTrue(second.endReached)
        // Opened again before the old chat is read: kept cursors may be all there is after a restart.
        assertEquals(listOf("chat", "full", "open", "open"), calls.made)
        // The old group is read from its own start.
        assertEquals(older to MediaCursors(), pages.last())
    }

    @Test
    fun anEmptyNewChatAnswersWithTheOldGroupAtOnce() = runTest {
        val page = ChatTimeline.page(chat, MediaCursors(), 0, Calls(), reader(emptyList(), listOf(video(older, 9))))
        assertEquals(ids(listOf(video(older, 9))), ids(page.items))
        assertEquals(older, page.cursors.older)
    }

    @Test
    fun aTopicAnUnfinishedChatAndAChannelNeverChain() = runTest {
        val calls = Calls()
        val read = reader(listOf(video(chat, 2)), emptyList())
        assertTrue(ChatTimeline.page(chat, MediaCursors(), 3, calls, read).endReached)
        ChatTimeline.page(chat, MediaCursors(), 0, calls) { _, _ -> MediaPage(emptyList(), MediaCursors(video = 4), false) }
        assertEquals(emptyList<String>(), calls.made)
        assertTrue(ChatTimeline.page(-9, MediaCursors(), 0, calls, read).endReached)
        assertEquals(listOf("chat"), calls.made)
    }

    @Test
    fun aFailedLookupEndsTheListAndADroppedLineAsksAgain() = runTest {
        val read = reader(listOf(video(chat, 2)), emptyList())
        for (step in 1..3) {
            val ended = ChatTimeline.page(chat, MediaCursors(), 0, Calls(failAt = step), read)
            assertTrue(ended.endReached)
            assertEquals(0L, ended.cursors.older)
            val calls = Calls(failAt = step, failure = "Request timeout")
            val dropped = ChatTimeline.page(chat, MediaCursors(), 0, calls, read)
            assertFalse(dropped.endReached)
            assertTrue(dropped.partial)
            calls.failAt = 0
            assertEquals(older, ChatTimeline.page(chat, dropped.cursors, 0, calls, read).cursors.older)
        }
    }

    @Test
    fun aFloodWaitWithNothingNewThrowsSoNothingSpins() = runTest {
        val calls = Calls(failAt = 2, failure = "Too Many Requests: retry after 30")
        val read = reader(listOf(video(chat, 2)), emptyList())
        val first = ChatTimeline.page(chat, MediaCursors(), 0, calls, read)
        assertTrue(first.partial)
        // The next page has nothing new of the chat: the wait comes out, once per call.
        val nothing: suspend (Long, MediaCursors) -> MediaPage = { _, from -> MediaPage(emptyList(), from, endReached = true) }
        repeat(2) {
            val failed = runCatching { ChatTimeline.page(chat, end(), 0, calls, nothing) }
            assertEquals(30, Failures.floodWaitSeconds(failed.exceptionOrNull()?.message))
        }
        assertEquals(3, calls.made.count { it == "full" })
        val offline = Calls(failAt = 2, failure = "Request timeout")
        assertTrue(runCatching { ChatTimeline.page(chat, MediaCursors(), 0, offline, reader(emptyList(), emptyList())) }.isFailure)
    }

    @Test
    fun aSearchMatchesAndScansTheOldGroupToo() = runTest {
        fun named(chatId: Long, id: Long) = video(chatId, id).copy(title = "Harbour", fileName = "Harbour.$id.mp4")
        val asked = mutableListOf<String>()
        val source = object : ChatSearchSource {
            override suspend fun search(query: String, cursors: MediaCursors, limit: Int) = MediaPage(emptyList(), end(), true)
            override suspend fun history(fromMessageId: Long, limit: Int, onlyLocal: Boolean): ChatHistoryPage {
                asked += "new $fromMessageId"
                return ChatHistoryPage(listOf(named(chat, 2)), 1, 0L)
            }
            override suspend fun olderHistory(chatId: Long, fromMessageId: Long, limit: Int, onlyLocal: Boolean): ChatHistoryPage {
                asked += "old $fromMessageId"
                return ChatHistoryPage(listOf(named(chatId, 90)), 1, 0L)
            }
            override suspend fun online() = false
        }
        val run = ChatSearchRun(source, "harbour", listOf(named(older, 40), named(-5, 1)), chat, older = older)
        assertEquals(ids(listOf(video(older, 40))), ids(run.local().items))
        val answer = run.first()
        assertEquals(ids(listOf(video(older, 40), video(chat, 2), video(older, 90))), ids(answer.items))
        assertEquals(listOf("new 0", "old 0"), asked)
        assertFalse(answer.canGoDeeper)
        // Without an old group the chat's start is the end.
        asked.clear()
        ChatSearchRun(source, "harbour", emptyList(), chat).first()
        assertEquals(listOf("new 0"), asked)
    }

    @Test
    fun aHiddenOldGroupIsNeverReadAndALockTurnedOnMidwayStopsIt() = runTest {
        val calls = Calls(allowed = false)
        val read = reader(listOf(video(chat, 2)), listOf(video(older, 9)))
        val page = ChatTimeline.page(chat, MediaCursors(), 0, calls, read)
        assertTrue(page.endReached)
        assertEquals(ids(listOf(video(chat, 2))), ids(page.items))
        // Not even opened.
        assertEquals(listOf("chat", "full"), calls.made)
        val next = ChatTimeline.page(chat, MediaCursors(older = older), 0, calls, read)
        assertTrue(next.endReached && next.items.isEmpty())
        assertEquals(listOf(chat), pages.map { it.first })
    }

    private fun grid(items: List<MediaItem>, cursors: MediaCursors, ended: Boolean, archives: List<ArchiveFile> = emptyList()) =
        ChatGrid(items, cursors, ended, archives)

    @Test
    fun aRefreshThatEndsTheNewChatKeepsTheOldGroupsPages() {
        val old = grid(listOf(video(chat, 2), video(chat, 1), video(older, 90)), MediaCursors(video = 90, older = older), false)
        val fresh = MediaPage(listOf(video(chat, 3), video(chat, 2)), MediaCursors(older = older), false)
        val now = ChatGrid.refreshed(old, fresh)
        assertEquals(ids(listOf(video(chat, 3), video(chat, 2), video(older, 90))), ids(now.items))
        assertEquals(old.cursors, now.cursors)
        // The lookup dropped: the same.
        val dropped = MediaPage(fresh.items, end(), endReached = false, partial = true)
        assertEquals(ids(now.items), ids(ChatGrid.refreshed(old, dropped).items))
        // The old group may no longer be read: it goes.
        val alone = MediaPage(fresh.items, end(), endReached = true)
        assertEquals(ids(fresh.items), ids(ChatGrid.refreshed(old, alone).items))
    }

    @Test
    fun aRefreshThatDoesNotEndTheNewChatKeepsEverythingBelow() {
        val old = grid(listOf(video(chat, 20), video(chat, 10), video(older, 90)), MediaCursors(video = 90, older = older), false)
        val fresh = MediaPage(listOf(video(chat, 30), video(chat, 20)), MediaCursors(video = 20, document = 20, animation = 20), false)
        val now = ChatGrid.refreshed(old, fresh)
        assertEquals(ids(listOf(video(chat, 30), video(chat, 20), video(chat, 10), video(older, 90))), ids(now.items))
        assertEquals(old.cursors, now.cursors)
    }

    @Test
    fun aCutListingCarriesOnInTheChatItWasCutIn() {
        val full = grid(
            listOf(video(chat, 2), video(chat, 1), video(older, 90), video(older, 80)),
            MediaCursors(video = 5, older = older), true, listOf(archive(chat, 1), archive(older, 95), archive(older, 3)),
        )
        val inNew = full.trimmedTo(2)
        assertEquals(MediaCursors(video = 1, document = 1, animation = 1), inNew.cursors)
        assertEquals(listOf(archive(chat, 1)), inNew.archives)
        val inOld = full.trimmedTo(3)
        assertEquals(MediaCursors(video = 90, document = 90, animation = 90, older = older), inOld.cursors)
        assertEquals(listOf(archive(chat, 1), archive(older, 95)), inOld.archives)
    }

    @Test
    fun aHiddenOldGroupLeavesAKeptListing() {
        val full = grid(listOf(video(chat, 2), video(older, 90)), MediaCursors(older = older), true, listOf(archive(older, 3)))
        assertSame(full, full.shownTo(chat, null))
        assertSame(full, full.shownTo(chat, setOf(chat, older)))
        val hidden = full.shownTo(chat, setOf(chat))
        assertEquals(ids(listOf(video(chat, 2))), ids(hidden.items))
        assertTrue(hidden.archives.isEmpty())
        assertEquals(end(), hidden.cursors)
        assertFalse(hidden.endReached)
        // The open chat's own videos stay whatever the gate says about it.
        assertEquals(ids(listOf(video(chat, 2))), ids(full.shownTo(chat, emptySet()).items))
    }

    @Test
    fun theDiskKeepsTheOldGroupAndReadsAnythingOddAsNone() {
        val saved = grid(listOf(video(chat, 2), video(older, 90)), MediaCursors(video = 90, older = older), false)
        val text = ChatGridDisk.encode(listOf(SavedGrid(chat, 0, saved, 1)))
        val back = ChatGridDisk.decode(text).single().grid
        assertEquals(saved.cursors, back.cursors)
        assertEquals(ids(saved.items), ids(back.items))
        val field = "\"older\":$older"
        assertTrue(field in text)
        for (odd in listOf("\"older\":\"x\"", "\"older\":[1]", "\"older\":12", "\"older\":$chat", "\"was\":1")) {
            assertEquals(odd, 0L, ChatGridDisk.decode(text.replace(field, odd)).single().grid.cursors.older)
        }
    }
}
