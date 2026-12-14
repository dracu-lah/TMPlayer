package com.tmplayer.demo

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.DataSandbox
import com.tmplayer.data.SettingsStore
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** The reviewer demo's way in and out (CP35): nothing of it is left once it is left. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoSessionTest {

    @get:Rule
    val dir = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun metadata() = OnlineMetadata(
        buildKey = "test-key",
        store = MetadataStore(dir.newFile()),
        cache = MetadataCache(dir.newFolder()),
        appVersion = "test",
    )

    @After
    fun close() {
        DemoSession.leave(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
        OnlineMetadata.current = null
    }

    @Test
    fun `entering opens the copy with background audio on and leaves the files alone`() = runBlocking {
        val real = SettingsStore(context)
        real.setBackgroundAudio(false)
        DemoSession.enter(context)
        assertTrue(DemoSession.active.value)
        assertTrue(DataSandbox.active)
        assertTrue(SettingsStore(context).backgroundAudioNow())
        assertFalse(real.backgroundAudioNow())
    }

    @Test
    fun `a launcher tap on the sign in brings an open demo back, and does nothing when none is open`() = runBlocking {
        val signIn = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val shadow = shadowOf(signIn)

        assertFalse(DemoSession.bringBack(signIn))
        assertNull("no demo, nothing started", shadow.nextStartedActivity)

        DemoSession.enter(context)
        assertTrue(DemoSession.bringBack(signIn))
        val started = shadow.nextStartedActivity
        assertEquals(DemoActivity::class.java.name, started.component?.className)
        assertTrue("the demo stays open", DemoSession.active.value)
        assertFalse("the sign in was not touched", signIn.isFinishing)

        DemoSession.leave(signIn)
        assertFalse(DemoSession.bringBack(Robolectric.buildActivity(ComponentActivity::class.java).setup().get()))
    }

    @Test
    fun `leaving stops the services, puts the metadata back, deletes the folder and closes the screens`() = runBlocking {
        val before = metadata()
        OnlineMetadata.current = before
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        DemoSession.enter(context)
        DemoSession.attach(screen)
        // What the demo's own metadata and downloads put in place while it was open.
        OnlineMetadata.current = metadata()
        val clip = File(DemoDownloads.dir(context), "sintel.mp4").apply { parentFile?.mkdirs(); writeText("clip") }
        context.startService(Intent(context, DemoDownloadService::class.java))

        DemoSession.leave(screen)

        assertFalse(DemoSession.active.value)
        assertFalse(DataSandbox.active)
        assertFalse(SettingsStore(context).backgroundAudioNow())
        assertSame(before, OnlineMetadata.current)
        assertFalse(clip.exists())
        assertFalse(DemoSession.dir(context).exists())
        assertTrue(screen.isFinishing)
        val app = shadowOf(context as Application)
        val stopped = generateSequence { app.nextStoppedService }.map { it.component?.className }.toList()
        assertTrue(stopped.toString(), DemoDownloadService::class.java.name in stopped)
        assertTrue(DemoDownloads.state.value.isEmpty())
    }

    @Test
    fun `leaving twice is harmless and keeps the metadata it put back`() = runBlocking {
        val before = metadata()
        OnlineMetadata.current = before
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        DemoSession.enter(context)
        DemoSession.leave(screen)
        DemoSession.leave(screen)
        assertSame(before, OnlineMetadata.current)
        assertFalse(DemoSession.active.value)
    }

    @Test
    fun `a demo that cannot open leaves nothing open`() = runBlocking {
        val opened = DemoSession.enter(context) { throw IOException("disk full") }
        assertFalse(opened)
        assertFalse(DemoSession.active.value)
        assertFalse(DataSandbox.active)
        // The next try starts clean.
        assertTrue(DemoSession.enter(context))
        assertTrue(DemoSession.active.value)
    }

    @Test
    fun `a demo cancelled while it opens is closed and the cancellation goes on`() = runBlocking {
        val thrown = runCatching { DemoSession.enter(context) { throw CancellationException("screen gone") } }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        assertFalse(DemoSession.active.value)
        assertFalse(DataSandbox.active)
    }

    @Test
    fun `the demo screen starts only once the copy is open`() {
        val signIn = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        DemoSession.open(signIn)
        // The copy is read off the main thread, so wait for the screen to be started.
        var started: Intent? = null
        repeat(500) {
            if (started != null) return@repeat
            shadowOf(Looper.getMainLooper()).idle()
            started = shadowOf(signIn).nextStartedActivity ?: run { Thread.sleep(10); null }
        }
        assertEquals(DemoActivity::class.java.name, started?.component?.className)
        assertTrue(DataSandbox.active)
        val settingsFile = File(context.filesDir, "datastore/${SettingsStore.FILE_NAME}")
        val settingsBytes = settingsFile.takeIf { it.exists() }?.readBytes()
        runBlocking { SettingsStore(context).toggleFavorite(9L) }
        assertArrayEquals(settingsBytes, settingsFile.takeIf { it.exists() }?.readBytes())
    }

    @Test
    fun `a demo screen still closing after the demo was left never writes to the files`() = runBlocking {
        val real = SettingsStore(context)
        real.setBackgroundAudio(false)
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        DemoSession.enter(context)
        val late = SettingsStore(context)
        DemoSession.leave(screen)
        val settingsBytes = File(context.filesDir, "datastore/${SettingsStore.FILE_NAME}").readBytes()

        late.setBackgroundAudio(true)
        late.toggleFavorite(9L)

        assertArrayEquals(settingsBytes, File(context.filesDir, "datastore/${SettingsStore.FILE_NAME}").readBytes())
        assertFalse(SettingsStore(context).backgroundAudioNow())
        assertTrue(SettingsStore(context).favorites.first().isEmpty())
    }

    @Test
    fun `a demo the process ended inside is swept at the next start`() {
        val left = File(DemoSession.dir(context), "downloads/sintel.mp4.part").apply { parentFile?.mkdirs(); writeText("half") }
        DemoSession.sweep(context)
        assertFalse(left.exists())
        assertFalse(DemoSession.dir(context).exists())
        // Nothing there: nothing to do.
        DemoSession.sweep(context)
        assertNull(DemoDownloads.fileFor(context, "sintel"))
    }

    @Test
    fun `a finished download is found by its slug`() {
        val done = File(DemoDownloads.dir(context), "sintel.mp4").apply { parentFile?.mkdirs(); writeText("clip") }
        assertEquals(done, DemoDownloads.fileFor(context, "sintel"))
        assertNull(DemoDownloads.fileFor(context, "tears-of-steel"))
    }

    @Test
    fun `leaving the demo resets the notification question`() {
        DemoSession.askedNotifications = true
        DemoSession.leave(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
        assertFalse(DemoSession.askedNotifications)
    }
}
