package com.tmplayer.data

import com.tmplayer.online.KnownMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LibraryIndexTest {

    private val dir: File = Files.createTempDirectory("library").toFile()
    private val file = File(dir, "library-index.txt")
    private val disk = LibraryIndexDisk(file)

    @Before
    fun fresh() {
        LibraryIndex.genresOn = true
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
        LibraryIndex.limit = LibraryIndex.MAX
        LibraryIndex.switchTo(Accounts.stamp)
        LibraryIndex.clear()
        LibraryIndex.loader = null
        VideoCorrections.set(emptyMap())
    }

    @After
    fun tidy() {
        fresh()
        dir.deleteRecursively()
    }

    private fun video(
        id: Long,
        name: String = "clip $id.mp4",
        chat: Long = 1,
        seconds: Int = 600,
        sensitive: Boolean = false,
    ) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 1, durationSec = seconds,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
        sensitive = sensitive,
    )

    private fun episode(id: Long, number: Int, chat: Long = 1) =
        video(id, "Harbour.Notes.S01E${number.toString().padStart(2, '0')}.720p.mkv", chat)

    private fun ask(query: LibraryQuery = LibraryQuery()): LibraryResult = runBlocking { LibraryIndex.query(query) }

    private fun ids(result: LibraryResult) = result.hits.map { it.entry.messageId }

    @Test
    fun `a row kept under a title cut at its decade is read again from its name`() {
        fun now(id: Long, name: String) = LibraryIndex.entryOf(video(id, name))
        fun cutAt1970(id: Long, name: String) =
            now(id, name).let { it.copy(year = 1970, showKey = if (it.showKey.isEmpty()) "" else "harbour lights in the") }

        val episode = "Harbour_Lights_in_the_1970s_S01E01.mkv"
        val single = "Harbour.Lights.of.the.1970s.1080p.mkv"
        val dated = "Harbour Notes (1970) x264.mkv"
        val kept = listOf(cutAt1970(1, episode), cutAt1970(2, single), now(3, dated))
        LibraryIndex.load(LibraryIndex.epoch(), LibraryFile(kept, false))

        val read = LibraryIndex.snapshot().file.entries.associateBy { it.messageId }
        assertEquals(now(1, episode), read[1L])
        assertEquals(0, read.getValue(2).year)
        assertEquals(now(3, dated), read[3L])
    }

    @Test
    fun `a listed video is found, through KnownMedia`() {
        KnownMedia.note(listOf(video(1), video(2)))
        assertEquals(listOf(2L, 1L), ids(ask()))
        KnownMedia.clear()
    }

    @Test
    fun `the kids lock and the added chats hide videos and their counts`() {
        LibraryIndex.note(listOf(video(1), video(2, "Film.2019.Hindi.mp4", chat = 2), video(3, chat = 3)))
        ChatGate.set(setOf(1L, 3L))
        AddedChats.set(AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "a"), AddedChat(2, "b"))))
        val seen = ask()
        assertEquals(listOf(1L), ids(seen))
        assertEquals(1, seen.known)
        assertEquals(emptyList<String>(), seen.languages)
        assertEquals(emptyList<Int>(), seen.years)
        assertTrue(LibraryIndex.shows(1))
        assertFalse(LibraryIndex.shows(3))
    }

    @Test
    fun `the kids lock turned on during a read reaches the next answer at once`() = runBlocking {
        LibraryIndex.note(listOf(video(1), video(2, chat = 2)))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val answers = java.util.concurrent.CopyOnWriteArrayList<List<Long>>()
        scope.launch { LibraryIndex.results(LibraryQuery()).collect { answers.add(ids(it)) } }
        withTimeout(5_000) { LibraryIndex.results(LibraryQuery()).first { it.cards == 2 } }
        ChatGate.set(setOf(1L))
        withTimeout(5_000) { while (answers.lastOrNull() != listOf(1L)) kotlinx.coroutines.delay(5) }
        assertFalse(LibraryIndex.shows(2))
        scope.cancel()
    }

    @Test
    fun `nothing is answered before the lock has been read`() {
        LibraryIndex.note(listOf(video(1)))
        ChatGate.unreadForTest()
        assertEquals(LibraryResult.NONE, ask())
        assertFalse(LibraryIndex.shows(1))
    }

    @Test
    fun `18 plus videos are left out unless asked for, and then marked`() {
        LibraryIndex.note(listOf(video(1), video(2, sensitive = true)))
        assertEquals(listOf(1L), ids(ask()))
        val all = ask(LibraryQuery(includeSensitive = true))
        assertEquals(listOf(true, false), all.hits.map { it.entry.sensitive })
    }

    @Test
    fun `a show is counted once and stands at its first unwatched episode`() {
        LibraryIndex.note(listOf(episode(1, 1), episode(2, 2), episode(3, 3), episode(4, 2, chat = 2), video(5)))
        val all = ask()
        assertEquals(2, all.cards)
        assertEquals(5, all.videos)
        assertEquals(3, all.hits.single { it.isShow }.episodes)
        // Episode 2 was watched in the other chat's copy.
        val unseen = ask(LibraryQuery(unwatched = true, seen = setOf(ProgressKeys.of(1, 1), ProgressKeys.of(2, 4), ProgressKeys.of(1, 5))))
        assertEquals(listOf(3L), ids(unseen))
        assertEquals(listOf(5L), ids(ask(LibraryQuery(kind = LibraryQuery.Kind.Singles))))
        assertEquals(1, ask(LibraryQuery(kind = LibraryQuery.Kind.Shows)).cards)
    }

    @Test
    fun `the viewer's own title is what a video is filed under, and undoing it goes back`() {
        LibraryIndex.note(listOf(video(1, "Film.2019.English.720p.mp4"), episode(2, 1), video(3, "Untitled clip.mp4")))
        VideoCorrections.set(
            mapOf(
                "1:1" to VideoCorrection(title = "Harbour Notes S01E02"),
                "1:3" to VideoCorrection(title = "Salt Road (1987)"),
            ),
        )
        val fixed = ask()
        assertEquals(2, fixed.cards)
        assertEquals(2, fixed.hits.single { it.isShow }.episodes)
        assertEquals(listOf(1987), fixed.years)
        assertEquals(listOf("en"), fixed.languages)
        VideoCorrections.set(emptyMap())
        assertEquals(listOf(2019), ask().years)
        assertEquals(3, ask().cards)
    }

    @Test
    fun `a title corrected while a list is shown reaches it`() = runBlocking {
        LibraryIndex.note(listOf(video(1, "Untitled clip.mp4")))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val answers = java.util.concurrent.CopyOnWriteArrayList<List<Int>>()
        scope.launch { LibraryIndex.results(LibraryQuery()).collect { answers.add(it.years) } }
        withTimeout(5_000) { while (answers.isEmpty()) delay(5) }
        VideoCorrections.set(mapOf("1:1" to VideoCorrection(title = "Salt Road (1987)")))
        withTimeout(5_000) { while (answers.last() != listOf(1987)) delay(5) }
        scope.cancel()
    }

    @Test
    fun `length, language, year and genre narrow, unknown length stays last`() {
        LibraryIndex.note(
            listOf(
                video(1, "Harbour.2019.Hindi.mp4", seconds = 4_000),
                video(2, seconds = 100),
                video(3, seconds = 0),
            ),
        )
        val long = ask(LibraryQuery(length = VideoFacets.Length.Long))
        assertEquals(listOf(1L, 3L), ids(long))
        assertEquals(1, long.unknownLength)
        assertEquals(listOf(1L), ids(ask(LibraryQuery(language = "hi"))))
        assertEquals(listOf(1L), ids(ask(LibraryQuery(year = 2019))))
        LibraryIndex.setGenres(mapOf("1:2" to (1L shl 3)), at = 50)
        val genre = ask(LibraryQuery(genre = 3))
        assertEquals(listOf(2L), ids(genre))
        assertEquals(mapOf(3 to 1), genre.genres)
        assertEquals(1, genre.withGenre)
        LibraryIndex.purgeGenres()
        assertEquals(0, ask().withGenre)
    }

    @Test
    fun `a deleted message goes, also when it was deleted before the file was read`() = runBlocking {
        LibraryIndex.note(listOf(video(1), video(2)))
        disk.save()
        LibraryIndex.clear()
        LibraryIndex.remove(1, listOf(1L))
        LibraryIndex.loader = disk::load
        assertEquals(listOf(2L), ids(ask()))
        LibraryIndex.remove(1, listOf(2L))
        assertEquals(emptyList<Long>(), ids(ask()))
    }

    @Test
    fun `listing the same page again changes nothing and keeps the genres`() = runBlocking {
        val page = listOf(video(1), episode(2, 1))
        LibraryIndex.note(page)
        LibraryIndex.setGenres(mapOf("1:1" to 4L), at = (System.currentTimeMillis() / 1000).toInt())
        disk.save()
        val first = file.readText()
        LibraryIndex.clear()
        LibraryIndex.loader = disk::load
        LibraryIndex.note(page)
        LibraryIndex.note(page)
        disk.save()
        assertEquals(first.lines().sorted(), file.readText().lines().sorted())
    }

    @Test
    fun `a garbage, cut or newer file is dropped and filled again`() = runBlocking {
        LibraryIndex.note(listOf(video(1), video(2)))
        disk.save()
        val whole = file.readText()
        val bad = listOf("", "nonsense", whole.dropLast(20), whole.replaceFirst("TMLI\t3", "TMLI\t9"), whole.replaceFirst("\t2\t0", "\t900000000\t0"))
        for (text in bad) {
            assertNull(LibraryCodec.decode(text))
            LibraryIndex.clear()
            file.writeText(text)
            disk.load()
            assertFalse(file.exists())
            assertEquals(0, ask().cards)
        }
        LibraryIndex.note(listOf(video(3)))
        disk.save()
        assertEquals(1, LibraryCodec.decode(file.readText())!!.entries.size)
    }

    private fun search(words: String, everyChat: Boolean = false): List<Long> =
        runBlocking { LibraryIndex.search(GlobalSearch.parse(words), everyChat).map { it.messageId } }

    /** The app closed and opened again: nothing in memory, the file on the disk. */
    private fun restart() {
        runBlocking { disk.save() }
        LibraryIndex.clear()
        LibraryIndex.loader = disk::load
    }

    @Test
    fun `half a word finds one video of 20,000 after a restart`() {
        LibraryIndex.loader = disk::load
        LibraryIndex.note((1L..19_999L).map { video(it) } + video(20_000, "Harbour.Notes.S01E05.1080p.mkv"))
        restart()
        val found = runBlocking { LibraryIndex.search(GlobalSearch.parse("harb")) }
        assertEquals(listOf(20_000L), found.map { it.messageId })
        val card = found.single()
        assertEquals("Harbour.Notes.S01E05.1080p.mkv", card.fileName)
        assertEquals(0, card.fileId)
        assertEquals(1L, card.sizeBytes)
        assertFalse(card.canBeSaved)
    }

    @Test
    fun `names in every script are kept and found`() {
        LibraryIndex.loader = disk::load
        val names = listOf("Тихая гавань.mkv", "नीली नदी भाग 2.mp4", "静かな港の記録.mp4", "ليلة القطار.mp4", "Ünlü Bahçe.mkv")
        LibraryIndex.note(names.mapIndexed { i, name -> video(i + 1L, name) })
        restart()
        assertEquals(listOf(1L), search("гаван"))
        assertEquals(listOf(2L), search("नदी"))
        assertEquals(listOf(3L), search("静かな"))
        assertEquals(listOf(4L), search("القطار"))
        assertEquals(listOf(5L), search("unlu bah"))
    }

    @Test
    fun `search shows nothing the kids lock or the added chats hide`() {
        LibraryIndex.note(listOf(video(1, "Harbour one.mp4"), video(2, "Harbour two.mp4", chat = 2), video(3, "Harbour three.mp4", chat = 3)))
        ChatGate.set(setOf(1L, 3L))
        AddedChats.set(AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "a"), AddedChat(2, "b"))))
        assertEquals(listOf(1L), search("harbour"))
        // The one-off search of every chat is still under the kids lock.
        assertEquals(listOf(3L, 1L), search("harbour", everyChat = true))
    }

    @Test
    fun `a deleted video, a left chat and a sign out are not searched`() {
        LibraryIndex.loader = disk::load
        LibraryIndex.note(listOf(video(1, "Harbour one.mp4"), video(2, "Harbour two.mp4"), video(3, "Harbour three.mp4", chat = 2)))
        restart()
        LibraryIndex.remove(1, listOf(1))
        LibraryIndex.removeChat(2)
        assertEquals(listOf(2L), search("harbour"))
        runBlocking { disk.save() }
        assertFalse(file.readText().contains("Harbour one"))
        disk.clear()
        assertFalse(file.exists())
        assertEquals(emptyList<Long>(), search("harbour"))
    }

    @Test
    fun `the viewer's own title is searched`() {
        LibraryIndex.note(listOf(video(1, "clip_0001.mp4")))
        VideoCorrections.set(mapOf("1:1" to VideoCorrection(title = "Garden lesson")))
        assertEquals(listOf(1L), search("garden"))
        assertEquals(listOf(1L), search("clip 0001"))
        VideoCorrections.set(emptyMap())
        assertEquals(emptyList<Long>(), search("garden"))
    }

    @Test
    fun `a file kept before names is read, and named as its videos are listed again`() {
        file.writeText("TMLI\t1\t1\t0\n1\t7\t0\t0\t600\t100\t0\t\t0\t0\t0\t\nend\n")
        LibraryIndex.loader = disk::load
        assertEquals(listOf(7L), ids(ask()))
        assertEquals(emptyList<Long>(), search("harbour"))
        LibraryIndex.note(listOf(video(7, "Harbour.mp4")))
        assertEquals(listOf(7L), search("harbour"))
    }

    @Test
    fun `a name with tabs and lines stays one line of the file`() {
        LibraryIndex.loader = disk::load
        LibraryIndex.note(listOf(video(1, "Harbour\tnotes\nend\n" + "x".repeat(500))))
        restart()
        assertEquals(listOf(1L), search("harbour notes"))
    }

    @Test
    fun `two threads note, read and save at once`() = runBlocking {
        LibraryIndex.loader = disk::load
        withContext(Dispatchers.Default) {
            (0 until 8).map { t ->
                async {
                    repeat(30) { i ->
                        LibraryIndex.note(listOf(video(t * 100L + i + 1)))
                        if (i % 7 == 0) disk.save()
                        LibraryIndex.query(LibraryQuery())
                    }
                }
            }.awaitAll()
        }
        disk.save()
        assertEquals(240, ask().cards)
        assertEquals(240, LibraryCodec.decode(file.readText())!!.entries.size)
    }

    @Test
    fun `sign out during a write leaves no file`() = runBlocking {
        LibraryIndex.loader = disk::load
        repeat(40) { round ->
            LibraryIndex.note((1L..200L).map { video(it + round * 1_000L) })
            withContext(Dispatchers.Default) {
                val save = async { disk.save() }
                val out = async { disk.clear() }
                listOf(save, out).awaitAll()
            }
            // The save may have started after the sign out, and then holds nothing.
            val left = if (file.exists()) LibraryCodec.decode(file.readText())!!.entries else emptyList()
            assertEquals(emptyList<LibraryEntry>(), left)
        }
    }

    @Test
    fun `a profile switch keeps each profile's videos apart`() = runBlocking {
        Accounts.resetForTest()
        val book = Accounts.open(dir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            disk.install(scope = scope)
            ChatGate.set(null)
            val first = Accounts.stamp
            LibraryIndex.note(listOf(video(1)), first)
            disk.save()
            book.update { it.copy(profiles = it.profiles + Profile("b", "bbbbbb"), activeId = "b") }
            assertEquals(0, ask().cards)
            // The new profile's lock and chats are read again, as the followed stores do.
            ChatGate.set(null)
            AddedChats.set(AddedChoice(AddedMode.All))
            // A page of the first profile answering late is dropped.
            LibraryIndex.note(listOf(video(2)), first)
            LibraryIndex.note(listOf(video(3)), Accounts.stamp)
            disk.save()
            assertEquals(listOf(3L), ids(ask()))
            assertEquals(listOf(1L), LibraryCodec.decode(file.readText())!!.entries.map { it.messageId })
            val second = File(dir, "library-index-bbbbbb.txt")
            assertTrue(second.exists())
            Accounts.purge("bbbbbb")
            assertFalse(second.exists())
            assertTrue(file.exists())
        } finally {
            scope.cancel()
            Accounts.resetForTest()
        }
    }

    /** The stamp as a switch moves it first, before the index, the stores and the gates hear of it. */
    private fun switched(block: (before: AccountStamp, next: AccountStamp) -> Unit) {
        val before = ProfileTurn.now
        val next = AccountStamp(before.generation + 1, "cccccc")
        ProfileTurn.now = next
        try {
            block(before, next)
        } finally {
            ProfileTurn.now = before
        }
    }

    @Test
    fun `nothing is answered while either gate lags the switch`() {
        LibraryIndex.note(listOf(video(1)))
        switched { _, next ->
            assertEquals(LibraryResult.NONE, ask())
            assertFalse(LibraryIndex.shows(1))
            LibraryIndex.switchTo(next)
            LibraryIndex.note(listOf(video(2, chat = 2), video(3, chat = 3)), next)
            // Both gates still hold the last profile's "everything".
            assertEquals(LibraryResult.NONE, ask())
            assertFalse(LibraryIndex.shows(3))
            ChatGate.set(setOf(2L))
            assertEquals(LibraryResult.NONE, ask())
            assertFalse(LibraryIndex.shows(2))
            AddedChats.set(AddedChoice(AddedMode.All))
            assertEquals(listOf(2L), ids(ask()))
            assertTrue(LibraryIndex.shows(2))
            assertFalse(LibraryIndex.shows(3))
        }
    }

    @Test
    fun `a switch in the middle of a save writes nothing of the last profile's`() = runBlocking {
        val other = File(dir, "library-index-cccccc.txt")
        LibraryIndex.note(listOf(video(1)))
        switched { _, _ ->
            runBlocking { disk.save() }
            assertFalse(other.exists())
            assertFalse(file.exists())
        }
    }

    @Test
    fun `a late page of the last profile reaches neither KnownMedia nor the index`() {
        KnownMedia.clear()
        switched { before, next ->
            KnownMedia.note(listOf(video(1)), before)
            LibraryIndex.switchTo(next)
            KnownMedia.clear()
            KnownMedia.note(listOf(video(2)), before)
            assertEquals(emptyList<MediaItem>(), KnownMedia.all())
            ChatGate.set(null)
            AddedChats.set(AddedChoice(AddedMode.All))
            assertEquals(0, ask().cards)
            KnownMedia.note(listOf(video(3)), next)
            assertEquals(listOf(3L), KnownMedia.all().map { it.messageId })
            KnownMedia.clear()
        }
    }

    @Test
    fun `a left chat goes, also when it was left before the file was read`() = runBlocking {
        LibraryIndex.note(listOf(video(1), video(2, chat = 2), video(3, chat = 3)))
        disk.save()
        LibraryIndex.removeChat(3)
        assertEquals(listOf(2L, 1L), ids(ask()))
        LibraryIndex.clear()
        LibraryIndex.removeChat(2)
        LibraryIndex.loader = disk::load
        assertEquals(listOf(3L, 1L), ids(ask()))
    }

    @Test
    fun `only a chat in neither list counts as left`() = runBlocking {
        val left = mutableListOf<Long>()
        LibraryIndexDisk.followLeftChats(
            dropped = kotlinx.coroutines.flow.flowOf(1L, 2L, 3L),
            stillListed = { if (it == 3L) null else it == 2L },
            left = { left.add(it) },
            settleMs = 0,
        )
        assertEquals(listOf(1L), left)
    }

    @Test
    fun `only the newest are kept`() {
        LibraryIndex.limit = 3
        LibraryIndex.note((1L..5L).map { video(it) })
        val result = ask()
        assertEquals(listOf(5L, 4L, 3L), ids(result))
        assertTrue(result.truncated)
    }

    private class FakeGates : AllowedChatsSource, AddedChatsSource {
        val kids = mapOf<String?, MutableStateFlow<Set<Long>?>>(null to MutableStateFlow(setOf(1L)), "bbbbbb" to MutableStateFlow(null))
        override val kidsAllowedChats = Accounts.activeFolder.flatMapLatest { kids.getValue(it).filterNotNull() }
        override val addedChats = Accounts.activeFolder.map { AddedChoice(AddedMode.All) }
    }

    @Test
    fun `followed gates answer only for the profile open after a real switch`() = runBlocking {
        Accounts.resetForTest()
        val book = Accounts.open(dir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = FakeGates()
        try {
            disk.install(scope = scope)
            ChatGate.follow(source)
            AddedChats.follow(source)
            LibraryIndex.note(listOf(video(1), video(2, chat = 2)), Accounts.stamp)
            withTimeout(5_000) { LibraryIndex.results(LibraryQuery()).first { it.cards == 1 } }
            disk.save()
            // A list on screen all through both switches (O-27): it is never handed the other's videos.
            val seen = java.util.concurrent.CopyOnWriteArrayList<List<Long>>()
            scope.launch { LibraryIndex.results(LibraryQuery()).collect { seen += ids(it) } }
            withTimeout(5_000) { while (listOf(1L) !in seen) delay(10) }
            book.update { it.copy(profiles = it.profiles + Profile("b", "bbbbbb"), activeId = "b") }
            LibraryIndex.note(listOf(video(3, chat = 3), video(4, chat = 1)), Accounts.stamp)
            // The new profile's lock is not read: nothing is answered.
            assertFalse(LibraryIndex.shows(3))
            assertFalse(LibraryIndex.shows(1))
            source.kids.getValue("bbbbbb").value = setOf(3L)
            withTimeout(5_000) { LibraryIndex.results(LibraryQuery()).first { ids(it) == listOf(3L) } }
            assertFalse(LibraryIndex.shows(1))
            // Back to the first: its own videos under its own lock, none of the second's.
            book.update { it.copy(activeId = AccountRules.ADOPTED_ID) }
            withTimeout(5_000) { LibraryIndex.results(LibraryQuery()).first { ids(it) == listOf(1L) } }
            assertFalse(LibraryIndex.shows(3))
            assertTrue("$seen", seen.all { it.isEmpty() || it == listOf(1L) || it == listOf(3L) })
        } finally {
            scope.cancel()
            ChatGate.unfollowForTest()
            AddedChats.unfollowForTest()
            Accounts.resetForTest()
        }
    }

    @Test
    fun `a removal is written at once, without waiting for the save to settle`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            disk.install(scope = scope)
            LibraryIndex.note(listOf(video(1), video(2, chat = 2), video(3, chat = 3)))
            disk.save()
            fun kept() = LibraryCodec.decode(file.readText())!!.entries.map { it.messageId }.sorted()
            LibraryIndex.remove(1, listOf(1))
            // Well inside the five seconds the other changes wait.
            withTimeout(2_000) { while (kept() != listOf(2L, 3L)) delay(5) }
            LibraryIndex.removeChat(3)
            withTimeout(2_000) { while (kept() != listOf(2L)) delay(5) }
        } finally {
            scope.cancel()
        }
    }

    private fun many(count: Int) = (1L..count).map {
        val name = if (it % 3 == 0L) "Harbour.Notes.${it / 60}.S01E${it % 20 + 1}.Hindi.1080p.mkv" else "Some.Longer.Video.Name.$it.2019.English.720p.mp4"
        video(it, name, chat = -1001234567000L - it % 40, seconds = (it % 7_000).toInt()).copy(messageId = it shl 20, date = 1_700_000_000 + it.toInt())
    }

    @Test
    fun `5000 videos fit the file and filter quickly`() = runBlocking {
        LibraryIndex.note(many(5_000))
        disk.save()
        val query = LibraryQuery(length = VideoFacets.Length.Long, unwatched = true)
        repeat(5) { LibraryIndex.query(query) }
        val times = (1..15).map {
            val start = System.nanoTime()
            LibraryIndex.query(query)
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        println("LIBRARY 5000: file ${file.length()} bytes, filter median ${times[7]} ms, worst ${times.last()} ms")
        assertTrue(file.length() <= 1_500_000)
        assertTrue(times[7] < 100)
    }

    @Test
    fun `20000 videos are held and no more`() = runBlocking {
        LibraryIndex.note(many(20_500))
        val start = System.nanoTime()
        val result = LibraryIndex.query(LibraryQuery())
        val ms = (System.nanoTime() - start) / 1_000_000
        disk.save()
        println("LIBRARY 20000: file ${file.length()} bytes, first query $ms ms")
        assertEquals(20_000, result.known)
        assertTrue(result.truncated)
        assertTrue(file.length() < 6_000_000)
        LibraryIndex.clear()
        disk.load()
        assertEquals(20_000, LibraryIndex.query(LibraryQuery()).known)
    }

    /** A chat list of a main list and an archive, [whole] once the archive has been read to its end. */
    private class Lists(private val main: List<Long>, private val archive: List<Long>, private val whole: ChatLoad) : ChatListCalls {
        override suspend fun loadChats(list: ChatListRef, limit: Int) = if (list == ChatListRef.Archive) whole else ChatLoad.AllLoaded
        override suspend fun chatIds(list: ChatListRef, limit: Int) = if (list == ChatListRef.Archive) archive else main
        override suspend fun summary(chatId: Long, myId: Long): ChatSummary? = null
        override suspend fun myId() = 0L
        override fun folders() = emptyList<Int>()
    }

    private suspend fun sweep(lists: Lists, gone: Set<Long>) = LibraryIndexDisk.sweepLeftChats(
        held = { LibraryIndex.chatIds() },
        listed = { ChatListLoad.everyListed(lists) },
        gone = { it in gone },
        left = { LibraryIndex.removeChat(it) },
    )

    @Test
    fun `a half loaded chat list keeps the index`() = runBlocking {
        LibraryIndex.note(listOf(video(1), video(2, chat = 2)))
        for (half in listOf(ChatLoad.Loaded, ChatLoad.Failed("offline"))) {
            sweep(Lists(listOf(1L), emptyList(), half), gone = setOf(1L, 2L))
            assertEquals(setOf(1L, 2L), LibraryIndex.chatIds())
        }
    }

    @Test
    fun `complete lists take out a left chat, not one Telegram still has us in`() = runBlocking {
        LibraryIndex.note(listOf(video(1), video(2, chat = 2), video(3, chat = 3), video(4, chat = 4)))
        sweep(Lists(listOf(1L), listOf(4L), ChatLoad.AllLoaded), gone = setOf(2L, 4L))
        assertEquals(setOf(1L, 3L, 4L), LibraryIndex.chatIds())
    }

    @Test
    fun `the first part of a cut video is not offered as the video`() = runBlocking {
        LibraryIndex.note(listOf(video(1, "Harbour.Lights.mkv.001"), video(2, "Harbour.Rain.mkv")))
        assertEquals(listOf(2L), LibraryIndex.search(GlobalSearch.parse("harbour")).map { it.messageId })
    }

    @Test
    fun `callers who arrive together read the file once`() = runBlocking {
        LibraryIndex.note(many(5_000))
        disk.save()
        LibraryIndex.clear()
        val before = disk.reads
        kotlinx.coroutines.coroutineScope { repeat(4) { launch(Dispatchers.Default) { disk.load() } } }
        assertEquals(1, disk.reads - before)
    }
}
