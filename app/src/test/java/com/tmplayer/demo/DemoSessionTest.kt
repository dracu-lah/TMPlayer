package com.tmplayer.demo

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.DataSandbox
import com.tmplayer.data.SettingsStore
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.runBlocking
import org.junit.After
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
}
