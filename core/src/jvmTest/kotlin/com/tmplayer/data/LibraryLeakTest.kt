package com.tmplayer.data

import com.tmplayer.online.Genre
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** DSC-H: one marked video in each hidden place is in no row, count, choice or placeholder. */
class LibraryLeakTest {

    private val comedy = 1L shl Genre.Comedy.bit

    private fun video(chat: Long, year: Int, sensitive: Boolean = false) = MediaItem(
        chatId = chat, messageId = 1, fileId = chat.toInt(), title = "Clip $chat", sizeBytes = 1, durationSec = 600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = chat.toInt(), fileName = "Clip.$year.mp4",
        sensitive = sensitive,
    )

    // Chat 1 is shown, 2 is outside the kids lock, 3 is not added, 4 is 18+.
    private val all = listOf(video(1, 2001), video(2, 2002), video(3, 2003), video(4, 2004, sensitive = true))

    @Before
    fun fresh() {
        PlayPolicy.storeBuild = false
        LibraryIndex.genresOn = true
        LibraryIndex.loader = null
        LibraryIndex.switchTo(Accounts.stamp)
        LibraryIndex.clear()
        ChatGate.set(setOf(1L, 3L, 4L))
        AddedChats.set(AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "a"), AddedChat(2, "b"), AddedChat(4, "d"))))
        LibraryIndex.note(all)
        LibraryIndex.setGenres(all.associate { it.id to comedy }, 100)
    }

    @After
    fun tidy() {
        LibraryIndex.clear()
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
    }

    @Test
    fun `a hidden video is in no card, count or choice`() = runBlocking {
        for (query in listOf(LibraryQuery(), LibraryQuery(unwatched = true), LibraryQuery(genre = Genre.Comedy.bit))) {
            val result = LibraryIndex.query(query)
            assertEquals(listOf("1:1"), result.hits.map { it.entry.id })
            assertEquals(1, result.cards)
            assertEquals(1, result.videos)
            assertEquals(1, result.known)
            assertEquals(listOf(2001), result.years)
            assertEquals(mapOf(Genre.Comedy.bit to 1), result.genres)
        }
        assertEquals(0 to emptyMap<String, Long>(), LibraryIndex.chatGenres(2))
        assertEquals(0 to emptyMap<String, Long>(), LibraryIndex.chatGenres(3))
    }

    @Test
    fun `the Unwatched row draws no 18 plus video`() {
        val rows = HomeRows.build(
            continueWatching = emptyList(), favourites = emptyList(), loaded = emptyMap(), recent = emptyList(),
            autoFill = true, layout = HomeLayout(added = setOf(HomeOrder.UNWATCHED)), unwatched = listOf(all[3], all[0]),
        )
        val entries = rows.filterIsInstance<HomeRow.Unwatched>().single().entries
        assertEquals(listOf("1:1"), entries.map { (it as ShelfEntry.File).item.id })
    }

    @Test
    fun `another profile starts with nothing of this one`() = runBlocking {
        LibraryIndex.switchTo(AccountStamp(Accounts.stamp.generation + 1, "other"))
        assertEquals(0, LibraryIndex.query(LibraryQuery()).known)
        LibraryIndex.switchTo(Accounts.stamp)
    }
}
