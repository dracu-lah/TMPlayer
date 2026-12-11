package com.tmplayer.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A chat's listing reads the album of a video that would show as nothing (Q6, Tyciol 2026-12-10):
 * a 3.9 GB mp4 with no name and no caption, posted under a poster photo whose caption names it,
 * listed as "Video" on a black tile because only a search read albums.
 */
class AlbumListingTest {

    private val chat = 840_121_961L

    // The album as Telegram sent it (private/issues/2026-12-11-chats/tyciol-album.json), its caption cut short.
    private val album = 14_375_426_182_474_020L
    private val posterId = 40_496_005_120L
    private val videoId = 40_497_053_696L
    private val caption = "\u2B50\uFE0FPODRÓŻ DO NOWEJ ZIEMI\n\u25B6\uFE0FThe New World\n\n\u23FATechnika Lokalizacji:\n- Lektor PL/1080p/3.99GB\n" +
        "\u23FAGatunek/Kraj/Rok/Czas:\n- Dramat/Historyczny\n  /Melodramat/USA/Wielka\n  Brytania/2005r./136 min."

    private fun video(
        message: Long,
        album: Long,
        name: String = "",
        caption: String = "",
        frame: Int = 0,
        chatId: Long = chat,
    ) = MediaItem(
        chatId = chatId, messageId = message, fileId = (message % 100_000).toInt() + 1,
        title = MediaText.displayTitle(name, caption, "Video"), sizeBytes = 4_187_431_359L, durationSec = 8_127,
        mimeType = "video/mp4", thumbnailFileId = frame, miniThumbnail = null, date = 1_796_928_272,
        fileName = name, caption = caption, albumId = album,
    )

    private fun photo(message: Long, album: Long, caption: String = "", file: Int = 501, chatId: Long = chat) =
        AlbumPhoto(chatId, album, message, file, byteArrayOf(9), MediaText.captionOf(caption), key = "AQADp$file")

    /** A `getChatHistory` window: the photos and videos of every album in it, as ChatRepository's reader answers. */
    private fun window(photos: List<AlbumPhoto>, videos: List<MediaItem>, anchorAlbum: Long): AlbumWindow {
        val picked = AlbumPosts.pick(photos)
        return AlbumWindow(AlbumPosts.fold(videos, picked), picked[anchorAlbum], picked)
    }

    private class Reader(val answer: (Long) -> AlbumWindow) : AlbumReader {
        val reads = ArrayList<Long>()
        var failing: Exception? = null
        override suspend fun read(chatId: Long, anchorMessageId: Long): AlbumWindow {
            reads += anchorMessageId
            failing?.let { throw it }
            return answer(anchorMessageId)
        }
    }

    private val tyciolWindow get() = window(listOf(photo(posterId, album, caption)), listOf(video(videoId, album)), album)

    @Test
    fun theCaptionlessAlbumVideoTakesThePostersCaptionAndPicture() = runBlocking {
        val page = listOf(video(videoId, album))
        assertEquals("Video", page.single().title)
        val reader = Reader { tyciolWindow }
        val out = AlbumPosts.complete(page, reader, AlbumMemo(), "client 1")
        val item = out.single()
        assertEquals(listOf(videoId), reader.reads)
        assertEquals(MediaText.captionOf(caption), item.caption)
        assertNotEquals("Video", item.title)
        assertEquals(501, item.thumbnailFileId)
        assertEquals(501, item.albumPhotoFileId)
        assertEquals("AQADp501", item.thumbnailKey)
        // The caption's first line names it. (Its "2005r." gives no year yet: a MediaName matter.)
        assertEquals("PODRÓŻ DO NOWEJ ZIEMI", item.parsedName.title)
    }

    @Test
    fun theNextPageARefreshAndHomeDoNotReadItAgain() = runBlocking {
        val memo = AlbumMemo()
        val reader = Reader { tyciolWindow }
        val first = AlbumPosts.complete(listOf(video(videoId, album)), reader, memo, "client 1")
        val again = AlbumPosts.complete(listOf(video(videoId, album)), reader, memo, "client 1")
        assertEquals(1, reader.reads.size)
        assertEquals(first, again)
    }

    @Test
    fun anotherClientsFileIdsAreNotReused() = runBlocking {
        val memo = AlbumMemo()
        val reader = Reader { tyciolWindow }
        AlbumPosts.complete(listOf(video(videoId, album)), reader, memo, "client 1")
        AlbumPosts.complete(listOf(video(videoId, album)), reader, memo, "client 2")
        assertEquals(2, reader.reads.size)
    }

    @Test
    fun aNamedVideoWithAFrameCostsNoRead() = runBlocking {
        val page = listOf(
            video(11, 7, name = "The.New.World.2005.1080p.mkv", frame = 900),
            video(21, 8, caption = "Night Lantern 2022", frame = 901),
            video(31, 0),
        )
        val reader = Reader { error("no read expected") }
        val out = AlbumPosts.complete(page, reader, AlbumMemo(), "client 1")
        assertEquals(page, out)
        assertEquals(emptyList(), reader.reads)
    }

    @Test
    fun aVideoWithANameButNoPictureIsRead() = runBlocking {
        val page = listOf(video(11, 7, name = "The.New.World.2005.1080p.mkv"))
        val reader = Reader { window(listOf(photo(10, 7, caption)), page, 7) }
        val out = AlbumPosts.complete(page, reader, AlbumMemo(), "client 1")
        assertEquals(501, out.single().thumbnailFileId)
        // Its own name stays its name: the caption is a second source.
        assertEquals("The.New.World.2005.1080p.mkv", out.single().title)
    }

    @Test
    fun aCaptionAnotherVideoOfTheAlbumHasOnThePageNeedsNoRead() = runBlocking {
        val page = listOf(video(12, 7, frame = 900), video(11, 7, caption = "Harbour Notes S01", frame = 901))
        val reader = Reader { error("no read expected") }
        AlbumPosts.complete(page, reader, AlbumMemo(), "client 1")
        assertEquals(emptyList(), reader.reads)
    }

    @Test
    fun theCaptionOnAVideoOfTheAlbumOffThePageStillNamesIt() = runBlocking {
        // The page cut the album: its captioned first video is on the next page, and it has no photo.
        val page = listOf(video(12, 7, frame = 900))
        val reader = Reader { window(emptyList(), listOf(video(11, 7, caption = "Harbour Notes S01E01", frame = 901), video(12, 7, frame = 900)), 7) }
        val out = AlbumPosts.complete(page, reader, AlbumMemo(), "client 1")
        assertEquals("Harbour Notes S01E01", out.single().caption)
        assertEquals(900, out.single().thumbnailFileId)
    }

    @Test
    fun aChannelOfPosterAlbumsIsReadInAFewWindowsNotOnePerPost() = runBlocking {
        // Forty posts, each a poster photo with the caption and a captionless video: a page of forty videos.
        val posts = (0 until 40).map { i -> 1_000L + i * 2 }
        val videos = posts.map { video(it + 1, album = 50_000L + it, frame = 0) }
        val photos = posts.map { photo(it, album = 50_000L + it, caption = "Title $it 2001") }
        // Each window holds the ten messages either side of its anchor, so about ten posts.
        val reader = Reader { anchor ->
            val near = { id: Long -> id in (anchor - AlbumPosts.MAX_MEMBERS)..(anchor + AlbumPosts.MAX_MEMBERS) }
            window(photos.filter { near(it.messageId) }, videos.filter { near(it.messageId) }, videos.first { it.messageId == anchor }.albumId)
        }
        val out = AlbumPosts.complete(videos.sortedByDescending { it.messageId }, reader, AlbumMemo(), "client 1")
        assertTrue(reader.reads.size <= AlbumPosts.ALBUMS_PER_PAGE, "reads ${reader.reads.size}")
        assertTrue(out.count { it.caption.startsWith("Title") } >= 30, "named ${out.count { it.caption.isNotEmpty() }}")
        // Newest first: the posts on screen come first.
        assertEquals(videos.maxOf { it.messageId }, reader.reads.first())
    }

    @Test
    fun anAlbumThatSaysNothingIsRememberedAsSuch() = runBlocking {
        val memo = AlbumMemo()
        val page = listOf(video(12, 7), video(11, 7))
        val reader = Reader { window(emptyList(), page, 7) }
        assertEquals(page, AlbumPosts.complete(page, reader, memo, "client 1"))
        assertEquals(page, AlbumPosts.complete(page, reader, memo, "client 1"))
        assertEquals(1, reader.reads.size)
    }

    @Test
    fun aFailedReadLeavesThePageAsItWasAndIsAskedAgainLater() = runBlocking {
        val memo = AlbumMemo()
        val page = listOf(video(videoId, album))
        val reader = Reader { tyciolWindow }
        reader.failing = IllegalStateException("Request aborted")
        assertEquals(page, AlbumPosts.complete(page, reader, memo, "client 1"))
        reader.failing = null
        assertEquals(MediaText.captionOf(caption), AlbumPosts.complete(page, reader, memo, "client 1").single().caption)
        assertEquals(2, reader.reads.size)
    }

    @Test
    fun aFloodWaitIsWaitedOutOnce() = runBlocking {
        val waits = ArrayList<Long>()
        var calls = 0
        val reader = AlbumReader { _, _ ->
            calls++
            if (calls == 1) throw IllegalStateException("FLOOD_WAIT_3") else tyciolWindow
        }
        val out = AlbumPosts.complete(listOf(video(videoId, album)), reader, AlbumMemo(), "client 1") { waits += it }
        assertEquals(MediaText.captionOf(caption), out.single().caption)
        assertEquals(1, waits.size)
    }

    @Test
    fun theMemoIsBounded() = runBlocking {
        val memo = AlbumMemo(capacity = 3)
        // A memo keeps only the client it was last asked for.
        memo.recall("client 1", emptyList())
        for (a in 1L..10L) memo.remember("client 1", chat to a, photo(a, a, "Title $a"))
        val known = memo.recall("client 1", (1L..10L).map { chat to it })
        assertEquals(setOf(8L, 9L, 10L), known.keys.map { it.second }.toSet())
    }

    @Test
    fun aWindowOfAnotherChatOrAlbumSaysNothingOfThisOne() {
        val w = window(listOf(photo(10, 7, caption, chatId = 99)), listOf(video(11, 7, caption = "x", chatId = 99)), 7)
        assertEquals(null, AlbumPosts.said(w, chat, 7))
        assertEquals(null, AlbumPosts.said(w, 99, 8))
        assertEquals(null, AlbumPosts.said(w, 99, 0))
    }

    @Test
    fun garbageWindowsNeverThrow() = runBlocking {
        val texts = listOf("", " ", "\u0000", "😀".repeat(3_000), "x".repeat(70_000), "\n".repeat(5_000))
        for (text in texts) {
            val windows = listOf(
                AlbumWindow(emptyList(), null),
                AlbumWindow(emptyList(), photo(-1, album, text, file = Int.MIN_VALUE)),
                AlbumWindow(listOf(video(Long.MAX_VALUE, album, text, text), video(Long.MIN_VALUE, 0, text)), null, mapOf(0L to photo(0, 0, text))),
                AlbumWindow(List(500) { video(it.toLong(), album, caption = text) }, photo(1, album + 1, text), mapOf(album to photo(1, album + 1, text))),
            )
            for (w in windows) {
                val page = listOf(video(videoId, album, text), video(videoId - 1, album), video(5, -album))
                val out = AlbumPosts.complete(page, Reader { w }, AlbumMemo(), "client 1")
                assertEquals(page.map { it.messageId }, out.map { it.messageId })
                out.forEach { it.searchText; it.parsedName }
            }
        }
    }

    @Test
    fun aNeighbourCutAtTheWindowsEdgeIsUsedOnThisPageButNotRemembered() = runBlocking {
        val memo = AlbumMemo()
        // Album 7 is whole in the window; album 8's caption is in it, its photo just past the edge.
        val page = listOf(video(21, 7), video(31, 8, frame = 900), video(41, 9, frame = 901))
        val reader = Reader {
            window(
                listOf(photo(20, 7, "Harbour Notes S01"), photo(40, 9, "Night Lantern 2022", file = 509)),
                listOf(video(21, 7), video(30, 8, caption = "Quiet Fields 2019", frame = 902), video(31, 8, frame = 900), video(41, 9, frame = 901)),
                7,
            )
        }
        val out = AlbumPosts.complete(page, reader, memo, "client 1")
        assertEquals("Quiet Fields 2019", out.first { it.albumId == 8L }.caption)
        val known = memo.recall("client 1", listOf(chat to 7L, chat to 8L, chat to 9L))
        // The anchor's own album and a whole neighbour are kept; the cut one is not.
        assertEquals(setOf(7L, 9L), known.keys.map { it.second }.toSet())
    }

    @Test
    fun anAlbumThatSaidNothingOrNoPictureIsAskedAgainAfterAWhile() = runBlocking {
        var clock = 0L
        val memo = AlbumMemo(now = { clock })
        memo.recall("client 1", emptyList())
        memo.remember("client 1", chat to 7L, null)
        memo.remember("client 1", chat to 8L, photo(30, 8, "Caption only", file = 0))
        memo.remember("client 1", chat to 9L, photo(40, 9, "Whole"))
        val keys = listOf(chat to 7L, chat to 8L, chat to 9L)
        clock = AlbumMemo.PARTIAL_MS - 1
        assertEquals(3, memo.recall("client 1", keys).size)
        clock = AlbumMemo.PARTIAL_MS + 1
        assertEquals(setOf(9L), memo.recall("client 1", keys).keys.map { it.second }.toSet())
    }

    @Test
    fun aReadForTheClientBeforeIsDroppedWhenTheClientChangesMidRead() = runBlocking {
        val memo = AlbumMemo()
        memo.recall("client 2", emptyList())
        memo.remember("client 2", chat to 99L, photo(5, 99, "Client two's"))
        val reader = AlbumReader { _, _ ->
            // A profile switch while the read is out.
            memo.recall("client 2", emptyList())
            tyciolWindow
        }
        AlbumPosts.complete(listOf(video(videoId, album)), reader, memo, "client 1")
        val known = memo.recall("client 2", listOf(chat to album))
        assertTrue(known.isEmpty(), "client 1's read kept for client 2")
    }

    @Test
    fun cancellingMidRoundRemembersNothingAndCancels() = runBlocking {
        val memo = AlbumMemo()
        val entered = CompletableDeferred<Unit>()
        val reader = AlbumReader { _, _ ->
            entered.complete(Unit)
            awaitCancellation()
        }
        val job = launch { AlbumPosts.complete(listOf(video(videoId, album), video(1_000, 7)), reader, memo, "client 1") }
        entered.await()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(memo.recall("client 1", listOf(chat to album, chat to 7L)).isEmpty())
    }

    @Test
    fun withNoReadsOnlyWhatTheMemoKnowsIsFolded() = runBlocking {
        val memo = AlbumMemo()
        AlbumPosts.complete(listOf(video(videoId, album)), Reader { tyciolWindow }, memo, "client 1")
        val none = Reader { error("no read expected") }
        val known = AlbumPosts.complete(listOf(video(videoId, album)), none, memo, "client 1", maxReads = 0)
        assertEquals(501, known.single().thumbnailFileId)
        val unknown = listOf(video(11, 7))
        assertEquals(unknown, AlbumPosts.complete(unknown, none, memo, "client 1", maxReads = 0))
    }
}
