package com.tmplayer.data

import com.tmplayer.json.JSONObject
import com.tmplayer.online.Genre
import com.tmplayer.online.GenreBook
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LibraryGenreTest {

    private val comedy = 1L shl Genre.Comedy.bit

    @Before
    fun fresh() {
        PlayPolicy.storeBuild = false
        LibraryIndex.genresOn = true
        ChatGate.set(null)
        AddedChats.set(AddedChoice(AddedMode.All))
        LibraryIndex.switchTo(Accounts.stamp)
        LibraryIndex.clear()
        LibraryIndex.loader = null
        LibraryIndex.note(
            listOf(
                MediaItem(
                    chatId = 1, messageId = 1, fileId = 1, title = "clip.mp4", sizeBytes = 1, durationSec = 600,
                    mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "clip.mp4",
                ),
            ),
        )
    }

    @After
    fun tidy() = fresh()

    private fun ask(query: LibraryQuery = LibraryQuery()) = runBlocking { LibraryIndex.query(query) }

    @Test
    fun `ids and names of every provider land on one bit, unknown ones are skipped`() {
        assertEquals(comedy, GenreBook.ofTmdb(listOf(35, 10770, -1)))
        assertEquals(comedy, GenreBook.ofNames(listOf(" Comedy ", "Slice of Life", "")))
        assertEquals((1L shl Genre.Action.bit) or (1L shl Genre.Adventure.bit), GenreBook.ofTmdb(listOf(10759)))
        assertEquals(0L, GenreBook.ofNames(emptyList()))
    }

    @Test
    fun `a kept answer carries its genres, and one kept before them has none`() {
        val info = MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Film, "Harbour Notes", genreMask = comedy)
        assertEquals(comedy, MetaInfo.fromJson(info.toJson())?.genreMask)
        val old = JSONObject("""{"provider":"Tmdb","id":"1","kind":"Film","title":"Harbour Notes"}""")
        assertEquals(0L, MetaInfo.fromJson(old)?.genreMask)
    }

    @Test
    fun `the Play build has no genre in it`() {
        LibraryIndex.setGenres(mapOf("1:1" to comedy), 100)
        assertEquals(mapOf(Genre.Comedy.bit to 1), ask().genres)
        PlayPolicy.storeBuild = true
        LibraryIndex.setGenres(mapOf("1:1" to comedy), 100)
        val result = ask(LibraryQuery(genre = Genre.Comedy.bit))
        assertEquals(emptyMap<Int, Int>(), result.genres)
        assertEquals(0, result.withGenre)
        assertEquals(0L, result.hits.single().entry.genres)
    }

    @Test
    fun `the Play build keeps no genre words and no genre bits from any answer`() {
        val info = MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Film, "Harbour Notes", genreMask = comedy)
        val extras = MetaExtras(genres = listOf("Comedy"))
        val storedInfo = info.toJson()
        val storedExtras = extras.toJson()
        PlayPolicy.storeBuild = true
        assertEquals(0L, MetaInfo.fromJson(storedInfo)?.genreMask)
        assertEquals(emptyList<String>(), MetaExtras.fromJson(storedExtras)?.genres)
        assertEquals(0L, GenreBook.ofTmdb(listOf(35)))
        assertEquals(0L, GenreBook.ofNames(listOf("Comedy")))
        assertEquals(emptyList<String>(), GenreBook.words(listOf("Comedy")))
        LibraryIndex.setGenres(mapOf("1:1" to comedy), 100)
        PlayPolicy.storeBuild = false
        assertEquals("nothing was stored while it was the Play build", 0, ask().withGenre)
    }

    private val now = (System.currentTimeMillis() / 1000).toInt()
    private val day = 86_400

    /** Saved, forgotten and left to be read again, as at the next start. */
    private fun restart(disk: LibraryIndexDisk) {
        runBlocking { disk.save() }
        LibraryIndex.clear()
        LibraryIndex.loader = disk::load
    }

    private fun online(dir: File) =
        OnlineMetadata("build-key", MetadataStore(File(dir, "metadata.properties")), MetadataCache(File(dir, "cache")), "test")

    @Test
    fun `genres older than 180 days are dropped when the file is read`() {
        val disk = LibraryIndexDisk(File(Files.createTempDirectory("genres").toFile(), "index"))
        LibraryIndex.setGenres(mapOf("1:1" to comedy), now - 181 * day)
        restart(disk)
        assertEquals(0, ask().withGenre)
        assertEquals(1, ask().known)
    }

    @Test
    fun `the same genres learnt again move their date`() {
        val disk = LibraryIndexDisk(File(Files.createTempDirectory("genres").toFile(), "index"))
        LibraryIndex.setGenres(mapOf("1:1" to comedy), now - 181 * day)
        LibraryIndex.setGenres(mapOf("1:1" to comedy), now)
        restart(disk)
        assertEquals(1, ask().withGenre)
    }

    @Test
    fun `purging the online answers drops the genres of a file not read yet`() {
        val dir = Files.createTempDirectory("genres").toFile()
        val disk = LibraryIndexDisk(File(dir, "index"))
        LibraryIndex.setGenres(mapOf("1:1" to comedy), now)
        restart(disk)
        online(dir).purge()
        assertEquals(0, ask().withGenre)
        assertEquals(1, ask().known)
    }

    @Test
    fun `a title the viewer picked that has no genres takes the old ones off`() {
        val dir = Files.createTempDirectory("genres").toFile()
        val item = MediaItem(
            chatId = 1, messageId = 1, fileId = 1, title = "clip.mp4", sizeBytes = 1, durationSec = 600,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "clip.mp4",
        )
        val online = online(dir).apply { setEnabled(true) }
        val info = MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Film, "Harbour Notes")
        LibraryIndex.setGenres(mapOf("1:1" to comedy), now)
        online.noteGenres(item, info)
        assertEquals("an answer that says nothing leaves them", 1, ask().withGenre)
        online.noteGenres(item, info, replaces = true)
        assertEquals(0, ask().withGenre)
    }

    @Test
    fun `a damaged genre value from outside is ignored`() {
        val broken = JSONObject("""{"provider":"Tmdb","id":"1","kind":"Film","title":"Harbour Notes","genreMask":"nonsense"}""")
        assertEquals(0L, MetaInfo.fromJson(broken)?.genreMask)
        assertEquals(0L, GenreBook.clean(1L shl 63))
        assertEquals(comedy, GenreBook.clean(comedy or (1L shl 40)))
        LibraryIndex.setGenres(mapOf("1:1" to (1L shl 50)), 100)
        assertEquals(0, ask().withGenre)
        val entry = LibraryEntry(1, 1, "", 0, 0, 60, 1, 0, emptyList(), false, genres = comedy, genresAt = 100)
        val text = LibraryCodec.encode(LibraryFile(listOf(entry), false))
        val damaged = LibraryCodec.decode(text.replace("\t$comedy\t100\t", "\tbroken\tbroken\t"))
        assertEquals(1, damaged?.entries?.size)
        assertEquals(0L, damaged?.entries?.single()?.genres)
    }

    @Test
    fun `turning Posters and details off by any road drops the genres`() {
        val file = File.createTempFile("meta", ".properties").apply { delete() }
        val store = MetadataStore(file)
        LibraryIndex.setGenres(mapOf("1:1" to comedy), 100)
        store.update { it.copy(enabled = false) }
        assertEquals(0, ask().withGenre)
        store.update { it.copy(enabled = true) }
        assertEquals(0, ask().withGenre)
        file.delete()
    }

    @Test
    fun `turning Posters and details off drops the genres for good`() {
        LibraryIndex.setGenres(mapOf("1:1" to comedy), 100)
        LibraryIndex.genresOn = false
        assertEquals(0, ask().withGenre)
        LibraryIndex.genresOn = true
        assertEquals(0, ask().withGenre)
        assertEquals(1, ask().known)
    }
}
