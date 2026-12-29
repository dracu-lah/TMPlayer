package com.tmplayer.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeStepsTest {

    private var nextId = 1L
    private val mb = 1024L * 1024

    private fun video(fileName: String, caption: String = "", size: Long = 1) = MediaItem(
        chatId = 7,
        messageId = nextId++,
        fileId = 0,
        title = fileName.ifBlank { caption.lineSequence().firstOrNull().orEmpty() },
        sizeBytes = size,
        durationSec = 60,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = nextId.toInt(),
        fileName = fileName,
        caption = caption,
    )

    /** A chat answered forty at a time, newest first, as the lookup reads it. */
    private fun pages(all: List<MediaItem>, size: Int = 40): suspend (String, MediaCursors) -> MediaPage? = { query, cursors ->
        val matching = all.filter { query.isBlank() || it.fileName.contains(query.replace(' ', '.'), ignoreCase = true) }
        val from = cursors.video.toInt()
        val until = minOf(from + size, matching.size)
        MediaPage(matching.subList(from, until), MediaCursors(video = until.toLong()), endReached = until >= matching.size)
    }

    @Test
    fun `the lookup keeps reading pages until both neighbours are found`() = kotlinx.coroutines.test.runTest {
        // E05 playing, E04 the newest post, E06 posted a hundred videos further back.
        val e04 = video("Harbour.Notes.S01E04.mkv")
        val e05 = video("Harbour.Notes.S01E05.mkv")
        val filler = (1..100).map { video("Unrelated.Clip.$it.mkv") }
        val e06 = video("Harbour.Notes.S01E06.mkv")
        val chat = listOf(e04, e05) + filler + e06
        // The plain listing, as for a chat that names its files so the search misses them.
        var reads = 0
        val plain: suspend (String, MediaCursors) -> MediaPage? = { query, cursors ->
            if (query.isNotBlank()) MediaPage(emptyList(), MediaCursors(), endReached = true) else { reads++; pages(chat)(query, cursors) }
        }
        val steps = EpisodeNeighbours.lookUp(e05, "Harbour Notes", fetch = plain)
        assertEquals(e04.id, steps.previous?.id)
        assertEquals(e06.id, steps.next?.id)
        assertEquals(3, reads)
    }

    @Test
    fun `the lookup stops at the end of the results, with the one neighbour there is`() = kotlinx.coroutines.test.runTest {
        val e01 = video("Harbour.Notes.S01E01.mkv")
        val e02 = video("Harbour.Notes.S01E02.mkv")
        val steps = EpisodeNeighbours.lookUp(e01, "Harbour Notes", fetch = pages(listOf(e02, e01)))
        assertNull(steps.previous)
        assertEquals(e02.id, steps.next?.id)
    }

    @Test
    fun `a split film plays on from one piece to the next`() {
        com.tmplayer.i18n.Translator.use(com.tmplayer.i18n.Languages.ENGLISH)
        val cd2 = video("Coast Run 2014 720p CD2.avi", size = 700 * mb)
        val cd1 = video("Coast Run 2014 720p CD1.avi", size = 700 * mb)
        val items = listOf(cd2, cd1)
        val first = EpisodeNeighbours.around(cd1, items)
        assertEquals(cd2.id, first.next?.id)
        assertEquals("Part 2", first.nextTag?.code)
        assertNull(first.previous)
        val second = EpisodeNeighbours.around(cd2, items)
        assertEquals(cd1.id, second.previous?.id)
        assertNull(second.next)
    }

    @Test
    fun `the last episode of a season leads into the next season`() {
        val items = listOf(
            video("Harbour.Notes.S02E01.1080p.mkv"),
            video("Harbour.Notes.S01E03.1080p.mkv"),
            video("Harbour.Notes.S01E02.1080p.mkv"),
            video("Harbour.Notes.S01E01.1080p.mkv"),
        )
        val end = EpisodeNeighbours.around(items[1], items)
        assertEquals(items[0].id, end.next?.id)
        assertEquals("S02E01", end.nextTag?.code)
        assertEquals(items[2].id, end.previous?.id)
        assertEquals("S01E02", end.previousTag?.code)
        assertEquals("S01E03", end.current?.code)

        val start = EpisodeNeighbours.around(items[0], items)
        assertEquals(items[1].id, start.previous?.id)
        assertEquals("S01E03", start.previousTag?.code)
    }

    @Test
    fun `nothing before the first episode and nothing after the last`() {
        val items = listOf(video("Show S01E01 720p.mkv"), video("Show S01E02 720p.mkv"))
        val first = EpisodeNeighbours.around(items[0], items)
        assertNull(first.previous)
        assertNull(first.previousTag)
        assertEquals(items[1].id, first.next?.id)
        val last = EpisodeNeighbours.around(items[1], items)
        assertNull(last.next)
        assertNull(last.nextTag)
        assertEquals(items[0].id, last.previous?.id)
    }

    @Test
    fun `an episode named only in the caption, or as a bare E5, is a step like any other`() {
        val show = (1..4).map { video("Family_Full_House_With_Rohit_Sharma_S01E0${it}_Mumbai_Punters_vs_Team.mp4") }
        val captionOnly = video("", caption = "Family Full House With Rohit Sharma E05")
        val items = show + captionOnly
        val fromFour = EpisodeNeighbours.around(show[3], items)
        assertEquals(captionOnly.id, fromFour.next?.id)
        assertEquals("S01E05", fromFour.nextTag?.code)

        val fromFive = EpisodeNeighbours.around(captionOnly, items)
        assertEquals(show[3].id, fromFive.previous?.id)
        assertNull(fromFive.next)
        assertEquals("S01E05", fromFive.current?.code)

        val bare = video("Family Full House With Rohit Sharma \u2014 E5. Vlog.mp4")
        val withBare = EpisodeNeighbours.around(bare, show)
        assertEquals(show[3].id, withBare.previous?.id)
        assertEquals("Vlog", withBare.current?.name)
    }

    @Test
    fun `of several copies the step is the one closest to the copy playing`() {
        val sizes = listOf(354L, 599L, 1_843L)
        val items = (1..3).flatMap { n -> sizes.map { video("Show_S01E0${n}.mp4", size = it * mb + n) } }
        val smallTwo = items.single { it.fileName.contains("E02") && it.sizeBytes / mb == 354L }
        val steps = EpisodeNeighbours.around(smallTwo, items)
        assertEquals(354L, steps.next!!.sizeBytes / mb)
        assertEquals(354L, steps.previous!!.sizeBytes / mb)
        assertEquals("S01E03", steps.nextTag?.code)

        val bigTwo = items.single { it.fileName.contains("E02") && it.sizeBytes / mb == 1_843L }
        assertEquals(1_843L, EpisodeNeighbours.around(bigTwo, items).next!!.sizeBytes / mb)
    }

    @Test
    fun `the playing file is grouped even when the search left it out`() {
        val one = video("Show S01E01 720p.mkv")
        val two = video("Show S01E02 720p.mkv")
        assertEquals(two.id, EpisodeNeighbours.around(one, listOf(two)).next?.id)
    }

    @Test
    fun `a film has no steps and no tag`() {
        val items = listOf(
            video("City.Archive.1999.1080p.BluRay.mkv"),
            video("Harbour.Notes.S01E01.mkv"),
            video("Harbour.Notes.S01E02.mkv"),
        )
        val film = EpisodeNeighbours.around(items[0], items)
        assertNull(film.previous)
        assertNull(film.next)
        assertNull(film.current)
    }

    @Test
    fun `a lone episode is tagged but has no steps`() {
        val lone = video("Harbour.Notes.S01E04.The.Lighthouse.1080p.mkv")
        val steps = EpisodeNeighbours.around(lone, listOf(lone))
        assertNull(steps.next)
        assertEquals("S01E04", steps.current?.code)
        assertEquals("S01E04  ·  The Lighthouse", steps.current?.label)
    }

    @Test
    fun `the episode name is what follows the code, never the release tags`() {
        assertEquals("The Lighthouse", MediaName.episodeName("Harbour.Notes.S01E04.The.Lighthouse.1080p.WEB-DL.mkv"))
        assertEquals("Mumbai Punters vs Team", MediaName.episodeName("Family_Full_House_With_Rohit_Sharma_S01E01_Mumbai_Punters_vs_Team.mp4"))
        assertEquals("Pilot", MediaName.episodeName("Show S01E01-E02 Pilot 720p.mkv"))
        assertNull(MediaName.episodeName("Harbour.Notes.S01E04.1080p.WEB-DL.mkv"))
        assertNull(MediaName.episodeName("Show S01E04 Malayalam 720p.mkv"))
        assertNull(MediaName.episodeName("[SubsPlease] Show - 04 [1080p].mkv"))
        assertNull(MediaName.episodeName("City.Archive.1999.1080p.BluRay.mkv"))
    }

    @Test
    fun `episodes step by their numbers whatever order they were posted in`() {
        // Posted out of order: E01, then E03, then E02 (dates follow the list).
        val items = listOf(
            video("Harbour.Notes.S01E01.mkv"),
            video("Harbour.Notes.S01E03.mkv"),
            video("Harbour.Notes.S01E02.mkv"),
        )
        val byNumber = EpisodeNeighbours.around(items[1], items)
        assertEquals("S01E02", byNumber.previousTag?.code)
        assertNull(byNumber.next)
        // The series view's grouping comes along for the episode list.
        assertEquals(listOf("S01E01", "S01E02", "S01E03"), byNumber.series?.episodes?.map { it.code })
    }

    @Test
    fun `a film carries no series`() {
        val film = video("Night.Train.2019.1080p.mkv")
        assertNull(EpisodeNeighbours.around(film, listOf(film)).series)
        assertNull(EpisodeNeighbours.showOf(film))
        assertEquals("Harbour Notes", EpisodeNeighbours.showOf(video("Harbour.Notes.S01E02.mkv")))
    }

    @Test
    fun `with no chat to ask the kept episodes of the same show are the neighbours`() {
        val e04 = video("Harbour.Notes.S01E04.mkv")
        val e05 = video("Harbour.Notes.S01E05.mkv")
        val e06 = video("Harbour.Notes.S01E06.mkv")
        val other = video("Other.Show.S01E06.mkv")
        val steps = EpisodeNeighbours.amongKept(e05, "Harbour Notes", listOf(e04, e06, other))
        assertEquals(e04.id, steps?.previous?.id)
        assertEquals(e06.id, steps?.next?.id)
    }

    @Test
    fun `kept videos of another show or none at all leave the steps unchanged`() {
        val e05 = video("Harbour.Notes.S01E05.mkv")
        val other = video("Other.Show.S01E06.mkv")
        assertNull(EpisodeNeighbours.amongKept(e05, "Harbour Notes", listOf(other)))
        assertNull(EpisodeNeighbours.amongKept(e05, "Harbour Notes", emptyList()))
        // Only itself kept: nothing to step to.
        assertNull(EpisodeNeighbours.amongKept(e05, "Harbour Notes", listOf(e05)))
    }

    @Test
    fun `a single kept episode after the current one is a next and has no previous`() {
        val e05 = video("Harbour.Notes.S01E05.mkv")
        val e06 = video("Harbour.Notes.S01E06.mkv")
        val steps = EpisodeNeighbours.amongKept(e05, "Harbour Notes", listOf(e06))
        assertNull(steps?.previous)
        assertEquals(e06.id, steps?.next?.id)
    }

    /**
     * A chat as Telegram answers it: a search finds only the spelling asked for, newest first, and
     * the chat can be read around any post. [failAt] is the number of the one read that fails.
     */
    private inner class Chat(val posts: List<MediaItem>, var failAt: Int = 0) {
        val searches = mutableListOf<String>()
        var windows = 0
        val reads get() = searches.size + windows

        val fetch: suspend (String, MediaCursors) -> MediaPage? = { query, cursors ->
            searches += query
            if (reads == failAt) {
                null
            } else {
                val matching = posts.filter { query.isBlank() || it.fileName.contains(query, ignoreCase = true) }
                    .sortedByDescending { it.messageId }
                val from = cursors.video.toInt()
                val until = minOf(from + 40, matching.size)
                MediaPage(matching.subList(from, until), MediaCursors(video = until.toLong()), endReached = until >= matching.size)
            }
        }

        val window: suspend (Long, Boolean) -> ChatOrder.Window? = { anchor, newer ->
            windows++
            if (reads == failAt) {
                null
            } else {
                val side = if (newer) {
                    posts.filter { it.messageId >= anchor }.sortedBy { it.messageId }
                } else {
                    posts.filter { it.messageId <= anchor }.sortedByDescending { it.messageId }
                }.take(40)
                ChatOrder.Window(side, if (side.size < 40) 0L else side.last().messageId)
            }
        }

        suspend fun lookUp(current: MediaItem, around: Boolean = true) =
            EpisodeNeighbours.lookUp(current, "Harbour Notes", window = window.takeIf { around }, fetch = fetch)
    }

    private fun others(count: Int) = (1..count).map { video("Unrelated.Clip.$it.mkv") }

    @Test
    fun `a next episode written another way is found beside a spaced previous one`() = kotlinx.coroutines.test.runTest {
        for (name in listOf("Harbour.Notes.4X10.mkv", "Harbour_Notes_4x10.mkv", "HarbourNotes 4X10.mkv")) {
            val e08 = video("Harbour Notes 4x08.mkv")
            val e09 = video("Harbour Notes 4X09.mkv")
            val e10 = video(name)
            val steps = Chat(listOf(e08, e09, e10)).lookUp(e09)
            assertEquals(name, e10.id, steps.next?.id)
            assertEquals(name, e08.id, steps.previous?.id)
        }
    }

    @Test
    fun `a later spaced episode does not stand in for a dotted one in between`() = kotlinx.coroutines.test.runTest {
        val e08 = video("Harbour Notes 4X08.mkv")
        val e09 = video("Harbour Notes 4x09.mkv")
        val e10 = video("Harbour.Notes.4X10.mkv")
        val e11 = video("Harbour Notes 4x11.mkv")
        val steps = Chat(listOf(e08, e09, e10, e11)).lookUp(e09)
        assertEquals(e10.id, steps.next?.id)
    }

    @Test
    fun `a dotted season under 400 newer videos is read around the episode playing`() = kotlinx.coroutines.test.runTest {
        val season = (8..10).map { video("Harbour.Notes.4X%02d.mkv".format(it)) }
        val chat = Chat(season + others(400))
        // The newest dotted match is enough here, so the season is made longer than a page.
        val later = (11..60).map { video("Harbour.Notes.4X%02d.mkv".format(it)) }
        val long = Chat(season + others(400) + later)
        assertEquals(season[2].id, chat.lookUp(season[1]).next?.id)
        val steps = long.lookUp(season[1])
        assertEquals(season[2].id, steps.next?.id)
        assertEquals(season[0].id, steps.previous?.id)
    }

    @Test
    fun `in a chat of thousands the reads stay capped`() = kotlinx.coroutines.test.runTest {
        val older = others(2_000)
        val e09 = video("Harbour Notes 4X09.mkv")
        val chat = Chat(older + e09 + (1..3_000).map { video("Harbour Notes interview.mkv") })
        val steps = chat.lookUp(e09)
        assertNull(steps.next)
        assertEquals(EpisodeNeighbours.MAX_PAGES + 2, chat.searches.size)
        assertEquals(2 * EpisodeNeighbours.WINDOW_PAGES, chat.windows)
    }

    @Test
    fun `the true last episode ends with no next after the capped reads`() = kotlinx.coroutines.test.runTest {
        val e08 = video("Harbour Notes 4X08.mkv")
        val e09 = video("Harbour Notes 4X09.mkv")
        val chat = Chat(listOf(e08, e09))
        val steps = chat.lookUp(e09)
        assertNull(steps.next)
        assertEquals(e08.id, steps.previous?.id)
        assertEquals(false, steps.unread)
        assertEquals(3, chat.searches.size)
        assertEquals(2, chat.windows)
    }

    @Test
    fun `a first episode with its next beside it reads nothing around`() = kotlinx.coroutines.test.runTest {
        val e01 = video("Harbour Notes 4X01.mkv")
        val e02 = video("Harbour Notes 4X02.mkv")
        val chat = Chat(listOf(e01, e02))
        assertEquals(e02.id, chat.lookUp(e01).next?.id)
        assertEquals(listOf("Harbour Notes"), chat.searches)
        assertEquals(0, chat.windows)
    }

    @Test
    fun `an empty chat answers nothing and ends`() = kotlinx.coroutines.test.runTest {
        val e09 = video("Harbour Notes 4X09.mkv")
        val chat = Chat(emptyList())
        val steps = chat.lookUp(e09)
        assertNull(steps.next)
        assertNull(steps.previous)
        assertEquals("S04E09", steps.current?.code)
    }

    @Test
    fun `a failed read ends the lookup unread, keeps the previous one and works the second time`() = kotlinx.coroutines.test.runTest {
        val e08 = video("Harbour Notes 4X08.mkv")
        val e09 = video("Harbour Notes 4X09.mkv")
        val e10 = video("Harbour.Notes.4X10.mkv")
        // The second read is the underscored spelling: the dotted one is never asked.
        val chat = Chat(listOf(e08, e09, e10), failAt = 2)
        val first = chat.lookUp(e09)
        assertEquals(e08.id, first.previous?.id)
        assertNull(first.next)
        assertEquals(true, first.unread)
        assertEquals(2, chat.reads)
        val again = chat.lookUp(e09)
        assertEquals(e10.id, again.next?.id)
        assertEquals(false, again.unread)
    }

    @Test
    fun `a failed window read is unread too`() = kotlinx.coroutines.test.runTest {
        val e09 = video("Harbour Notes 4X09.mkv")
        val chat = Chat(listOf(e09), failAt = 4)
        assertEquals(true, chat.lookUp(e09).unread)
        assertEquals(4, chat.reads)
    }

    @Test
    fun `without a window the plain listing is read as before`() = kotlinx.coroutines.test.runTest {
        val e09 = video("Harbour Notes 4X09.mkv")
        val e10 = video("HarbourNotes 4X10.mkv")
        val chat = Chat(listOf(e09, e10))
        assertEquals(e10.id, chat.lookUp(e09, around = false).next?.id)
        assertEquals("", chat.searches.last())
        assertEquals(0, chat.windows)
    }

    @Test
    fun `a second ask adds the next one and another failure changes nothing`() {
        val e08 = video("Harbour Notes 4X08.mkv")
        val e10 = video("Harbour Notes 4X10.mkv")
        val first = EpisodeSteps(previous = e08, unread = true)
        assertEquals(first, first.askedAgain(EpisodeSteps(unread = true)))
        val partial = first.askedAgain(EpisodeSteps(next = e10, unread = true))
        assertEquals(e08.id, partial.previous?.id)
        assertEquals(e10.id, partial.next?.id)
        assertEquals(EpisodeSteps(), first.askedAgain(EpisodeSteps()))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `a lookup whose player closes asks nothing more`() = kotlinx.coroutines.test.runTest {
        val e09 = video("Harbour Notes 4X09.mkv")
        var asked = 0
        val job = launch {
            EpisodeNeighbours.lookUp(e09, "Harbour Notes") { _, _ ->
                asked++
                kotlinx.coroutines.awaitCancellation()
            }
        }
        runCurrent()
        job.cancel()
        job.join()
        assertEquals(1, asked)
    }
}
