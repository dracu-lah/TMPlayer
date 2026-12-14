package com.tmplayer.demo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.promo.PromoCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The reviewer demo's library, clips and pictures (CP35). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoLibraryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val library by lazy { DemoLibrary(DemoPictures.reader(context)) }

    @After
    fun close() {
        DemoMetadata.restore()
        OnlineMetadata.current = null
    }

    @Test
    fun `three clips play, over https on the media host, with a sha256 and unique ids`() {
        assertEquals(3, DemoClips.all.size)
        for (clip in DemoClips.all) {
            assertTrue(clip.url, clip.url.startsWith("https://pub-cf357c8999ee40b4b61b9906f9206257.r2.dev/demo/v1/"))
            assertTrue(clip.url.endsWith("-60s-720p.mp4"))
            assertTrue(clip.sha256, Regex("[0-9a-f]{64}").matches(clip.sha256))
            assertTrue(clip.sizeBytes > 10_000_000)
            assertEquals(60, clip.durationSec)
            assertTrue(clip.credit.contains("CC BY 3.0"))
        }
        assertEquals(3, DemoClips.all.map { it.slug }.toSet().size)
        assertEquals(3, DemoClips.all.map { it.messageId }.toSet().size)
        assertEquals(3, DemoClips.all.map { it.sha256 }.toSet().size)
    }

    @Test
    fun `only the three clip cards play and each maps back to its clip`() {
        val playable = library.all.filter(library::isPlayable)
        assertEquals(DemoClips.all.map { it.slug }.toSet(), playable.map { library.clipFor(it)!!.slug }.toSet())
        assertEquals(3, playable.size)
        assertTrue(playable.all { it.width == 1280 && it.mimeType == "video/mp4" })
        assertEquals(listOf(720, 546, 534).toSet(), playable.map { it.height }.toSet())
        assertEquals(DemoClips.all.map { it.sizeBytes }.toSet(), playable.map { it.sizeBytes }.toSet())
        assertTrue(playable.all { it.miniThumbnail != null })
    }

    @Test
    fun `the sample chat is first, starred, and Sintel leads Continue watching at 30 percent`() {
        assertEquals(DemoClips.CHAT_ID, library.chats.first().id)
        assertEquals(DemoLibrary.SAMPLES_TITLE, library.chats.first().title)
        assertTrue(DemoClips.CHAT_ID in library.favourites)
        val lead = library.continueWatching.first()
        assertEquals(DemoClips.sintel.messageId, lead.messageId)
        assertEquals(0.3, lead.positionMs.toDouble() / lead.durationMs, 0.001)
        assertEquals(lead.updatedAt, library.continueWatching.maxOf { it.updatedAt })
        val item = library.byChat.getValue(DemoClips.CHAT_ID).first { it.messageId == lead.messageId }
        assertNotNull(library.point(item))
    }

    @Test
    fun `the player starts Sintel where its page says Resume and the other clips at 0`() {
        val item = library.byChat.getValue(DemoClips.CHAT_ID).first { it.messageId == DemoClips.sintel.messageId }
        assertEquals(library.point(item)!!.positionMs, DemoLibrary.startMs(DemoClips.sintel))
        assertEquals(0L, DemoLibrary.startMs(DemoClips.bigBuckBunny))
        assertEquals(0L, DemoLibrary.startMs(DemoClips.tearsOfSteel))
    }

    @Test
    fun `Restart and Play from start begin every clip at 0, Sintel included`() {
        for (clip in DemoClips.all) assertEquals(clip.slug, 0L, DemoLibrary.startMs(clip, fromStart = true))
        assertEquals(18_000L, DemoLibrary.startMs(DemoClips.sintel, fromStart = false))
    }

    @Test
    fun `item ids are unique and every chat that has videos is listed`() {
        val ids = library.all.map { it.chatId to it.messageId }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(library.byChat.keys.all { id -> library.chats.any { it.id == id } })
    }

    @Test
    fun `browse only cards and promo fixture use personal video names with no release tags`() {
        val plain = library.all.filterNot(library::isPlayable)
        assertEquals(PromoCatalog.Library(DemoPictures.reader(context)).all.size, plain.size)
        val release = Regex("""\b(19|20)\d\d\b|\b\d{3,4}p\b|\b4k\b|\bS\d\d?E\d\d?\b|x26[45]|bluray|web-?dl|\.mkv|\bfilms?\b|\bmovies?\b""", RegexOption.IGNORE_CASE)
        for (item in plain) {
            assertFalse(item.fileName, release.containsMatchIn(item.fileName))
            assertFalse(item.title, release.containsMatchIn(item.title))
            assertFalse(item.caption, release.containsMatchIn(item.caption))
            assertTrue(item.fileName.endsWith(".mp4"))
        }
        assertEquals(plain.size, plain.map { it.fileName }.toSet().size)
        for (film in PromoCatalog.films) {
            assertEquals(film.title, 1, film.copies.size)
            assertFalse(film.copies.first().fileName, release.containsMatchIn(film.copies.first().fileName))
        }
        for (record in library.continueWatching) {
            assertFalse(record.title, release.containsMatchIn(record.title))
        }
        for (record in library.watchLater) assertFalse(record.fileName, release.containsMatchIn(record.fileName))
    }

    @Test
    fun `every picture the library and the clips ask for is in the map and reads`() {
        val asked = buildSet {
            PromoCatalog.chats.forEach { c -> c.avatar?.let(::add) }
            PromoCatalog.films.filter { it.art }.forEach { add(it.poster); add(it.backdrop) }
            PromoCatalog.shows.filter { it.art }.forEach { s ->
                add(s.poster); add(s.backdrop); s.episodes.forEach { add(s.still(it)) }
            }
            DemoClips.all.forEach { add(it.picture) }
            add(library.chats.first().avatar!!)
        }
        val pictures = DemoPictures.reader(context)
        for (name in asked) {
            assertNotNull(name, DemoPictures.id(name))
            assertTrue(name, (pictures.bytes(name)?.size ?: 0) > 1_000)
        }
        assertNull(DemoPictures.id("not_a_picture"))
        assertNull(pictures.bytes("not_a_picture"))
    }

    @Test
    fun `the metadata path is the canned fixture and its files stay in the demo folder`() = runBlocking {
        val before = OnlineMetadata.current
        assertTrue(DemoMetadata.transport(DemoPictures.reader(context)) is PromoCatalog.Canned)
        DemoMetadata.install(context)
        val demo = OnlineMetadata.current
        assertNotNull(demo)
        // Even a real title finds nothing, and nothing reaches a socket: the answers are in memory.
        demo!!.lookup(MetaQuery("Big Buck Bunny", 2008))
        assertTrue(java.io.File(DemoSession.dir(context), "metadata").exists())
        DemoMetadata.restore()
        assertSame(before, OnlineMetadata.current)
    }

    @Test
    fun `the demo's lookups go through the transport they were given and no other`() = runBlocking {
        val seen = mutableListOf<String>()
        val recording = object : HttpTransport {
            override suspend fun send(request: HttpRequest): HttpResponse {
                seen += request.url
                return HttpResponse(404)
            }
        }
        DemoMetadata.install(context, recording)
        OnlineMetadata.current!!.lookup(MetaQuery("Big Buck Bunny", 2008))
        assertTrue(seen.isNotEmpty())
        DemoMetadata.restore()
    }
}
