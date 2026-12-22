package com.tmplayer.player

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The player list and the explicit intent (PR4): what `queryIntentActivities` finds is turned into
 * one line per app, VLC and MX first, this app left out, and an app that takes only a stream is
 * told apart from one that takes a file. The intent is aimed at the component, never implicit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InstalledPlayersTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun info(pkg: String, cls: String, label: String, exported: Boolean = true): ResolveInfo = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            packageName = pkg
            name = cls
            this.exported = exported
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg }
        }
        nonLocalizedLabel = label
    }

    private fun install(address: String, vararg infos: ResolveInfo) {
        val pm = shadowOf(context.packageManager)
        for (info in infos) pm.addResolveInfoForIntent(InstalledPlayers.probe(address), info)
    }

    @Test
    fun `players are listed with VLC and MX first and this app left out`() = runBlocking {
        val vlc = info("org.videolan.vlc", "org.videolan.vlc.gui.video.VideoPlayerActivity", "VLC")
        val mx = info("com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.ad.ActivityScreen", "MX Player")
        val just = info("com.brouken.player", "com.brouken.player.PlayerActivity", "Just Player")
        val own = info(context.packageName, "com.tmplayer.player.PlayerActivity", "TMPlayer")
        val hidden = info("some.private.app", "some.private.Activity", "Private", exported = false)
        install(InstalledPlayers.FILE_ADDRESS, just, own, mx, vlc, hidden)
        install(InstalledPlayers.STREAM_ADDRESS, vlc, just)

        val found = InstalledPlayers.find(context)
        assertEquals(listOf("VLC", "MX Player", "Just Player"), found.map { it.app.label })
        // MX takes a file but not an address; VLC and Just Player take both.
        assertTrue(found[0].app.acceptsStream)
        assertFalse(found[1].app.acceptsStream)
        assertTrue(found[1].app.acceptsFile)
    }

    @Test
    fun `an app that takes only an address is listed as a stream player`() = runBlocking {
        val mpv = info("is.xyz.mpv", "is.xyz.mpv.MPVActivity", "mpv")
        install(InstalledPlayers.STREAM_ADDRESS, mpv)
        val found = InstalledPlayers.find(context).single().app
        assertTrue(found.acceptsStream)
        assertFalse(found.acceptsFile)
    }

    @Test
    fun `an app with two activities gets the one for its address`() = runBlocking {
        val files = info("is.xyz.mpv", "is.xyz.mpv.Files", "mpv")
        val streams = info("is.xyz.mpv", "is.xyz.mpv.Streams", "mpv")
        install(InstalledPlayers.FILE_ADDRESS, files)
        install(InstalledPlayers.STREAM_ADDRESS, streams)
        val app = InstalledPlayers.find(context).single().app
        val file = ExternalPlayer.viewIntent(context, app, android.net.Uri.parse("content://a/b"), "video/mp4", "t", 0)
        val stream = ExternalPlayer.viewIntent(context, app, android.net.Uri.parse("http://127.0.0.1/v"), "application/octet-stream", "t", 0)
        assertEquals("is.xyz.mpv.Files", file.component?.className)
        assertEquals("is.xyz.mpv.Streams", stream.component?.className)
        assertEquals("video/*", stream.type)
    }

    /**
     * The filters as Nova Video Player declares them (org.courville.nova), resolved by their filters
     * rather than planted as answers: it is found, and each intent lands on a filter that takes it,
     * which Android 13 requires of an explicit one. A television player with no phone launcher is found too.
     */
    @Test
    fun `Nova and a television only player are found by their real filters`() = runBlocking {
        val pm = shadowOf(context.packageManager)
        fun filter(vararg schemes: String) = IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            schemes.forEach { addDataScheme(it) }
            addDataType("video/*")
        }
        val nova = ComponentName("org.courville.nova", "com.archos.mediacenter.video.player.PlayerActivity")
        val tv = ComponentName("org.example.tvplayer", "org.example.tvplayer.Play")
        for (component in listOf(nova, tv)) pm.addActivityIfNotPresent(component).exported = true
        pm.addIntentFilterForActivity(nova, filter())
        pm.addIntentFilterForActivity(nova, filter("file", "http", "smb"))
        pm.addIntentFilterForActivity(tv, filter("content", "http"))

        val found = InstalledPlayers.find(context).map { it.app }.associateBy { it.packageName }
        assertEquals(setOf(nova.packageName, tv.packageName), found.keys)
        for (app in found.values) {
            assertTrue(app.acceptsFile && app.acceptsStream)
            for (address in listOf("content://org.tmplayer.files/a.mkv", "http://127.0.0.1:41000/a.mkv")) {
                val intent = ExternalPlayer.viewIntent(context, app, android.net.Uri.parse(address), "video/x-matroska", "t", 0)
                val takers = context.packageManager.queryIntentActivities(Intent(intent).setComponent(null), 0)
                assertTrue("${app.packageName} $address", takers.any { it.activityInfo.name == intent.component?.className })
            }
        }
    }

    @Test
    fun `no player installed is an empty list, not an error`() = runBlocking {
        assertTrue(InstalledPlayers.find(context).isEmpty())
    }

    @Test
    fun `the intent names the app's own component and carries its extras`() {
        val vlc = ExternalApp("org.videolan.vlc", "org.videolan.vlc.gui.video.VideoPlayerActivity", "VLC")
        val uri = android.net.Uri.parse("http://127.0.0.1:5000/token/video.mkv")
        val intent = ExternalPlayer.viewIntent(context, vlc, uri, "video/x-matroska", "A video", 61_000)
        assertEquals(ComponentName(vlc.packageName, vlc.className), intent.component)
        assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
        assertEquals(uri, intent.data)
        assertEquals("video/x-matroska", intent.type)
        assertEquals(61_000L, intent.getLongExtra("position", -1))
        assertEquals("A video", intent.getStringExtra("title"))
        // An address needs no read grant; a started-from-application intent opens its own task.
        assertEquals(0, intent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertTrue(intent.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `a file handoff grants read access and an unknown app gets only the title`() {
        val other = ExternalApp("some.player", "some.player.Main", "Some")
        val uri = android.net.Uri.parse("content://com.tmplayer.test.updates/video.mp4")
        val intent = ExternalPlayer.viewIntent(context, other, uri, "", "T", 5_000)
        assertTrue(intent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("video/*", intent.type)
        assertNull(intent.extras?.get("position"))
        assertEquals("T", intent.getStringExtra("title"))
    }

    // From ExternalStreamsTest.
    // The stream handed to another app (PR4): one session on 127.0.0.1, a new video replacing the old,
    // the address dead once it is closed, and nothing to serve being an error the caller turns into
    // "play in TMPlayer".

    private fun file(bytes: ByteArray): File = File.createTempFile("video", ".mp4").apply { writeBytes(bytes); deleteOnExit() }

    private fun get(address: String, range: String? = null): Pair<Int, ByteArray> {
        val connection = URL(address).openConnection() as HttpURLConnection
        if (range != null) connection.setRequestProperty("Range", range)
        return try {
            val code = connection.responseCode
            code to (if (code < 400) connection.inputStream.readBytes() else ByteArray(0))
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `a finished file is served on loopback with ranges and the address dies on close`() = runBlocking {
        val bytes = ByteArray(10_000) { (it % 251).toByte() }
        val address = ExternalStreams.open(context, 0, 0, "video/mp4", "a b.mp4", "A video", file(bytes))
        try {
            assertTrue(address, address.startsWith("http://127.0.0.1:"))
            assertNotNull(ExternalStreams.current())
            val whole = get(address)
            assertEquals(200, whole.first)
            assertArrayEquals(bytes, whole.second)
            val tail = get(address, "bytes=9000-")
            assertEquals(206, tail.first)
            assertArrayEquals(bytes.copyOfRange(9_000, 10_000), tail.second)
            assertEquals(416, get(address, "bytes=20000-").first)
            // A guessed token reads nothing.
            assertEquals(404, get(address.replace(ExternalStreams.current()!!.token, "guess")).first)
        } finally {
            ExternalStreams.close(context)
        }
        assertNull(ExternalStreams.current())
        assertFalse(runCatching { get(address) }.map { it.first == 200 }.getOrDefault(false))
    }

    @Test
    fun `a new video replaces the old session`() = runBlocking {
        val first = ExternalStreams.open(context, 0, 0, "video/mp4", "one", "One", file(ByteArray(10) { 1 }))
        val second = ExternalStreams.open(context, 0, 0, "video/mp4", "two", "Two", file(ByteArray(10) { 2 }))
        try {
            assertFalse(first == second)
            assertFalse(runCatching { get(first) }.map { it.first == 200 }.getOrDefault(false))
            assertEquals(2.toByte(), get(second).second.first())
        } finally {
            ExternalStreams.close(context)
        }
    }

    @Test
    fun `nothing to serve is an error for the caller to turn into the built in player`() {
        val failure = runCatching { runBlocking { ExternalStreams.open(context, 0, 0, "video/mp4", "x", "X", null) } }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertNull(ExternalStreams.current())
    }

    @Test
    fun `the stream is let go only after the app returned and nothing reads it`() = runBlocking {
        ExternalStreams.open(context, 0, 0, "video/mp4", "x", "X", file(ByteArray(10)))
        try {
            // Not yet back: kept, even though nothing is reading (a file holds no window).
            assertFalse(ExternalStreams.closeIfDone(context))
            ExternalStreams.markReturned()
            assertTrue(ExternalStreams.closeIfDone(context))
            assertNull(ExternalStreams.current())
        } finally {
            ExternalStreams.close(context)
        }
    }
}
