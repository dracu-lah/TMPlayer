package com.tmplayer.desktop.external

import com.tmplayer.data.ChatGate
import com.tmplayer.data.GoneReason
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.desktop.player.Episodes
import com.tmplayer.desktop.player.JoinedStreamBytes
import com.tmplayer.desktop.player.LocalFileBytes
import com.tmplayer.desktop.player.LocalPlayerMedia
import com.tmplayer.desktop.player.PlayerMedia
import com.tmplayer.desktop.player.TdMediaData
import com.tmplayer.i18n.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openani.mediamp.source.MediaData
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

class ExternalPlaybackTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val said = CopyOnWriteArrayList<String>()
    private val here = CopyOnWriteArrayList<ExternalPress>()
    private val commands = CopyOnWriteArrayList<List<String>>()
    private val bytes = ByteArray(4000) { (it % 251).toByte() }

    private var choice: DesktopChoice = DesktopChoice.Known("mpv")
    private var saveable: Boolean? = true
    private var installed = true
    private var spawnFails = false

    @Volatile
    private var code: Int? = null

    @Volatile
    private var released = 0

    private val item = MediaItem(
        chatId = 5, messageId = 7, fileId = 1, title = "-clip", sizeBytes = 4000, durationSec = 10,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "clip.mkv",
    )

    @After
    fun tidy() {
        playback.close()
        scope.cancel()
        ChatGate.set(null)
    }

    /** A video in two parts, joined as the player joins them. */
    private fun media(): PlayerMedia = object : PlayerMedia {
        override val item = this@ExternalPlaybackTest.item
        override val chatTitle = ""
        override val downloaded: StateFlow<Float?> = MutableStateFlow(null)

        override suspend fun open(): MediaData {
            val parts = listOf(bytes.copyOfRange(0, 1500), bytes.copyOfRange(1500, bytes.size))
                .mapIndexed { i, part -> folder.newFile("part$i-${System.nanoTime()}").apply { writeBytes(part) } }
            val joined = JoinedStreamBytes(sizes = parts.map { it.length() }, open = { i, _ -> LocalFileBytes(parts[i]) })
            return TdMediaData(joined, "tdjoin/1/clip.mkv")
        }

        override suspend fun episodes(): Episodes = Episodes()
        override fun episode(other: MediaItem) = this
        override suspend fun tdlibVersion(): String? = null
        override fun release() {
            released++
        }
    }

    private val playback by lazy {
        ExternalPlayback(
            ExternalDeps(
                os = "linux", sandboxed = false, choice = { choice }, setChoice = { choice = it },
                detect = { if (installed) listOf(DesktopPlayer("mpv", "mpv", "/usr/bin/mpv", PlayerKind.Mpv)) else emptyList() },
                isProgram = { installed },
                lookup = { _, _ -> saveable?.let { MessageLookup.Found(item.copy(canBeSaved = it)) } ?: MessageLookup.Gone(GoneReason.Deleted) },
                casting = { false }, playAll = { false },
                media = { _, _ -> media() },
                resumeAt = { 3000L },
                spawn = { command ->
                    if (spawnFails) throw java.io.IOException("no such program")
                    commands += command
                    object : Started {
                        override fun exitCode() = code
                    }
                },
                openFile = {}, notice = { said += it }, closePlayer = {}, playHere = { here += it }, stamp = { 1 },
            ),
            scope,
        )
    }

    private fun await(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done()) {
            assertTrue("Never $what; said $said", System.currentTimeMillis() < end)
            Thread.sleep(20)
        }
    }

    private fun get(url: String, range: String? = null): Pair<Int, ByteArray> {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        range?.let { c.setRequestProperty("Range", it) }
        val status = c.responseCode
        return status to (if (status < 400) c.inputStream.use { it.readBytes() } else ByteArray(0))
    }

    @Test
    fun `a joined video is served on 127_0_0_1 with a token and ranges until the player ends`() {
        assertTrue(playback.takes(item, "chat", fromStart = false))
        await("served") { playback.servingUrl != null }
        val url = playback.servingUrl!!
        assertEquals(listOf("/usr/bin/mpv", "--force-media-title=-clip", "--start=3", "--", url), commands.single())
        assertTrue(url, url.startsWith("http://127.0.0.1:") && url.endsWith("/clip.mkv"))
        assertArrayEquals(bytes, get(url).second)
        val (status, across) = get(url, "bytes=1400-1599")
        assertEquals(206, status)
        assertArrayEquals(bytes.copyOfRange(1400, 1600), across)
        assertEquals(416, get(url, "bytes=9000-").first)
        val token = URI(url).path.split('/')[1]
        assertEquals(404, get(url.replace(token, token.reversed() + "a")).first)

        code = 0
        await("closed") { playback.servingUrl == null }
        await("released") { released == 1 }
        assertNotNull(runCatching { get(url) }.exceptionOrNull())
    }

    private fun refused(expected: String) {
        playback.takes(item, "chat", fromStart = true)
        await("fell back") { here.size == 1 }
        assertEquals(listOf(expected), said.toList())
        assertTrue(commands.isEmpty())
        assertNull(playback.servingUrl)
    }

    @Test
    fun `a protected chat is never handed out, default or asked`() {
        saveable = false
        refused(L.externalProtected)
        here.clear()
        said.clear()
        playback.openWith(item, "chat")
        await("said") { said.isNotEmpty() }
        assertEquals(listOf(L.externalProtected), said.toList())
        assertNull(playback.asking.value)
        assertTrue(here.isEmpty())
    }

    @Test
    fun `no answer from Telegram keeps the video here`() {
        saveable = null
        refused(L.externalNotChecked)
    }

    @Test
    fun `the kids lock keeps the video here`() {
        ChatGate.set(setOf(5L))
        refused(L.externalKidsLock)
    }

    @Test
    fun `a missing program is said and TMPlayer plays`() {
        installed = false
        refused(L.externalNotHanded(app = "mpv"))
    }

    @Test
    fun `a program that does not start is said and TMPlayer plays`() {
        spawnFails = true
        refused(L.externalNotHanded(app = "mpv"))
        await("released") { released == 1 }
    }

    @Test
    fun `a program that ends at once with an error plays here`() {
        code = 1
        playback.takes(item, "chat", fromStart = true)
        await("fell back") { here.size == 1 }
        assertNull(playback.servingUrl)
        assertEquals(1, released)
    }

    @Test
    fun `open in another app always asks, and Always saves the pick`() {
        choice = DesktopChoice.TmPlayer
        assertTrue(!playback.takes(item, "chat", fromStart = false))
        playback.openWith(item, "chat", atMs = 8000)
        await("asked") { playback.asking.value != null }
        val ask = playback.asking.value!!
        playback.pick(ask, ask.players.single(), always = true)
        await("served") { playback.servingUrl != null }
        assertEquals(DesktopChoice.Known("mpv"), choice)
        assertTrue("--start=8" in commands.single())
    }

    @Test
    fun `a downloaded file goes by its path`() {
        val file = folder.newFile("-a video.mkv").apply { writeBytes(bytes) }
        val local = LocalPlayerMedia(file)
        val direct = ExternalPlayback(
            ExternalDeps(
                os = "linux", sandboxed = false, choice = { DesktopChoice.Program("/opt/p") }, setChoice = {},
                detect = { emptyList() }, isProgram = { true },
                lookup = { _, _ -> MessageLookup.Found(item) }, casting = { false }, playAll = { false },
                media = { _, _ -> local }, resumeAt = { 0L },
                spawn = { commands += it; object : Started { override fun exitCode(): Int? = null } },
                openFile = {}, notice = {}, closePlayer = {}, playHere = {}, stamp = { 1 },
            ),
            scope,
        )
        direct.takes(item, "chat", fromStart = true)
        await("started") { commands.isNotEmpty() }
        assertEquals(listOf("/opt/p", file.absolutePath), commands.single())
        assertNull(direct.servingUrl)
        direct.close()
    }
}
