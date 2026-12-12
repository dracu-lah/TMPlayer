package com.tmplayer.player

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The subtitle handed to VLC or MX Player with a video: what is picked, what is skipped, and the address it goes out at. */
@RunWith(RobolectricTestRunner::class)
class ExternalSubtitleFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun file(name: String, text: String = "1\n00:00:01,000 --> 00:00:02,000\nHi\n"): File =
        File(folder.root, name).apply { writeText(text) }

    @Test
    fun `a file that is gone, empty or not a subtitle is skipped`() {
        assertFalse(ExternalSubtitleFile.usable(null))
        assertFalse(ExternalSubtitleFile.usable(File(folder.root, "gone.srt")))
        assertFalse(ExternalSubtitleFile.usable(file("empty.srt", "")))
        assertFalse(ExternalSubtitleFile.usable(file("pic.sub")))
        assertFalse(ExternalSubtitleFile.usable(file("notes.txt")))
        assertTrue(ExternalSubtitleFile.usable(file("ok.srt")))
        assertTrue(ExternalSubtitleFile.usable(file("ok.ass")))
        assertTrue(ExternalSubtitleFile.usable(file("ok.VTT")))
    }

    @Test
    fun `a file over the size limit is skipped`() {
        val big = File(folder.root, "big.srt")
        java.io.RandomAccessFile(big, "rw").use { it.setLength(ExternalSubtitle.MAX_BYTES + 1) }
        assertFalse(ExternalSubtitleFile.usable(big))
    }

    @Test
    fun `the remembered file wins, and a remembered file that is gone falls back to a sidecar`() {
        val video = file("Film.mkv", "x")
        val side = file("Film.srt")
        val remembered = file("fetched.srt")
        assertEquals(remembered, ExternalSubtitleFile.pick(remembered, ExternalSubtitleFile.sidecarsOf(video)))
        remembered.delete()
        assertEquals(side, ExternalSubtitleFile.pick(remembered, ExternalSubtitleFile.sidecarsOf(video)))
        side.delete()
        assertNull(ExternalSubtitleFile.pick(remembered, ExternalSubtitleFile.sidecarsOf(video)))
    }

    @Test
    fun `sidecars are the files named as the video, the preferred language first, and never another video's`() {
        val video = file("Film.2019.mkv", "x")
        file("Film.2019.srt")
        file("Film.2019.fr.srt")
        file("Film.2019.en.srt")
        file("Film.2019.en.extra.srt")
        file("Other.srt")
        file("Film.20190.srt")
        val names = ExternalSubtitleFile.sidecarsOf(video, "en").map { it.name }
        // The preferred language, then the plain name, then the other languages.
        assertEquals(listOf("Film.2019.en.srt", "Film.2019.srt", "Film.2019.fr.srt"), names)
        assertEquals("Film.2019.en.srt", names.first())
        assertFalse(names.contains("Other.srt"))
        assertFalse(names.contains("Film.20190.srt"))
        assertFalse(names.contains("Film.2019.en.extra.srt"))
    }

    @Test
    fun `a video with no folder or no name has no sidecars`() {
        assertTrue(ExternalSubtitleFile.sidecarsOf(File("/")).isEmpty())
        assertTrue(ExternalSubtitleFile.sidecarsOf(File(folder.root, ".mkv")).isEmpty())
    }

    @Test
    fun `the memory keeps a video's file, bounds itself and reads garbage as empty`() {
        val store = File(folder.root, "memory.json")
        val memory = SubtitleMemory(store, max = 3)
        memory.remember("1:1", "/a.srt")
        memory.remember("1:2", "/b.srt")
        memory.remember("1:3", "/c.srt")
        memory.remember("1:4", "/d.srt")
        assertNull("the oldest went", memory.recall("1:1"))
        assertEquals("/d.srt", memory.recall("1:4"))
        // A new instance reads it back.
        assertEquals("/c.srt", SubtitleMemory(store, max = 3).recall("1:3"))
        memory.forget("1:3")
        assertNull(SubtitleMemory(store, max = 3).recall("1:3"))
        store.writeText("{not json")
        assertNull(SubtitleMemory(store).recall("1:4"))
        // A blank key or an overlong path is not stored.
        memory.remember("", "/x.srt")
        memory.remember("1:9", "p".repeat(1000))
        assertNull(memory.recall("1:9"))
    }

    @Test
    fun `the provider serves the two cache folders the subtitles live in, and a file elsewhere gets no address`() {
        // Robolectric's provider is built over a different cache directory than the test's, so the
        // address itself is checked on a device; here, that the folders are listed and that a file
        // outside every listed folder is not offered.
        val xml = context.resources.getXml(com.tmplayer.R.xml.update_paths)
        val roots = mutableListOf<Pair<String, String>>()
        while (xml.eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && xml.name == "cache-path") {
                roots += (xml.getAttributeValue(null, "name") ?: "") to (xml.getAttributeValue(null, "path") ?: "")
            }
            xml.next()
        }
        assertTrue(roots.contains("subtitles" to "subtitles/"))
        assertTrue(roots.contains("online_subtitles" to "online-subtitles/files/"))
        assertNull(ExternalSubtitleFile.handoutUri(context, file("elsewhere.srt")))
    }

    @Test
    fun `forVideo gives nothing once the remembered file is gone, and nothing for a video never remembered`() {
        val cached = File(context.cacheDir, "subtitles").apply { mkdirs() }.let { File(it, "2-1.srt").apply { writeText("x") } }
        val key = SubtitleMemory.keyOf(-100123L, 77L)
        SubtitleMemory.at(context).remember(key, cached.absolutePath)
        cached.delete()
        assertNull(ExternalSubtitleFile.forVideo(context, key, null))
        assertNull(ExternalSubtitleFile.forVideo(context, SubtitleMemory.keyOf(5L, 5L), null))
    }

    // From DocumentPickerAvailableTest.
    // WP-81: the television's "Load a subtitle file" line is offered only where a document picker answers.

    private val contextDocumentPickerAvailable: Context get() = ApplicationProvider.getApplicationContext()

    private fun openDocument() = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")

    @Test
    fun `no document picker installed, the line is left out`() {
        assertFalse(documentPickerAvailable(contextDocumentPickerAvailable))
    }

    @Test
    fun `a document picker that answers the open document intent, the line is shown`() {
        val info = ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = "com.android.documentsui"
                name = "com.android.documentsui.picker.PickActivity"
            }
        }
        shadowOf(contextDocumentPickerAvailable.packageManager).addResolveInfoForIntent(openDocument(), info)
        assertTrue(documentPickerAvailable(contextDocumentPickerAvailable))
    }

    @Test
    fun `the TV framework stubs that only say no app can do it count as no picker (PB2-08)`() {
        val info = ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = "com.android.tv.frameworkpackagestubs"
                name = "com.android.tv.frameworkpackagestubs.Stubs\$DocumentsStub"
            }
        }
        shadowOf(contextDocumentPickerAvailable.packageManager).addResolveInfoForIntent(openDocument(), info)
        assertFalse(documentPickerAvailable(contextDocumentPickerAvailable))
    }

    private fun answer(intent: Intent, pkg: String, system: Boolean = false) {
        val info = ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = pkg
                name = "$pkg.Main"
                applicationInfo = android.content.pm.ApplicationInfo().apply {
                    flags = if (system) android.content.pm.ApplicationInfo.FLAG_SYSTEM else 0
                }
            }
        }
        shadowOf(contextDocumentPickerAvailable.packageManager).addResolveInfoForIntent(intent, info)
    }

    private val stub = "com.android.tv.frameworkpackagestubs"
    private val save get() = createDocumentIntent("application/json")
    private fun route(intent: Intent) = documentRoute(contextDocumentPickerAvailable, intent)

    @Test
    @Config(sdk = [30])
    fun `a stub alone, or nothing, gives no route`() {
        assertEquals(DocumentRoute.None, route(save))
        answer(save, stub)
        answer(openDocumentIntent(), stub)
        assertEquals(DocumentRoute.None, route(save))
        assertEquals(DocumentRoute.None, route(openDocumentIntent()))
    }

    @Test
    @Config(sdk = [30])
    fun `a system handler beats a third-party one that only borrows the documentsui name`() {
        answer(save, stub)
        answer(save, "com.evil.documentsui")
        answer(save, "com.vendor.picker", system = true)
        assertEquals(DocumentRoute.Pinned("com.vendor.picker"), route(save))
    }

    @Test
    @Config(sdk = [30])
    fun `one third-party handler beside the stub is pinned`() {
        answer(save, stub)
        answer(save, "com.example.files")
        assertEquals(DocumentRoute.Pinned("com.example.files"), route(save))
    }

    @Test
    @Config(sdk = [30])
    fun `two third-party handlers get a chooser that leaves the stub out`() {
        answer(save, stub)
        answer(save, "com.example.files")
        answer(save, "com.example.other")
        val chosen = route(save) as DocumentRoute.Choose
        assertEquals(listOf(android.content.ComponentName(stub, "$stub.Main")), chosen.excluded)
        val intent = routed(save, chosen)
        assertEquals(Intent.ACTION_CHOOSER, intent.action)
        @Suppress("DEPRECATION")
        val excluded = intent.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)!!.toList()
        assertEquals(chosen.excluded, excluded)
    }

    @Test
    @Config(sdk = [30])
    fun `the contracts send by their route, and unchanged with none`() {
        val create = DocumentCreate("text/plain")
        assertNull(create.createIntent(contextDocumentPickerAvailable, "a.txt").`package`)
        create.route = DocumentRoute.Pinned("com.example.files")
        val pinned = create.createIntent(contextDocumentPickerAvailable, "a.txt")
        assertEquals("com.example.files", pinned.`package`)
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, pinned.action)
        val open = DocumentOpen().apply { route = DocumentRoute.Pinned("com.example.files") }
        assertEquals("com.example.files", open.createIntent(contextDocumentPickerAvailable, arrayOf("text/*")).`package`)
    }

    @Test
    @Config(sdk = [30])
    fun `with no real handler on Android 11, the fallback is the MediaStore Download folder`() {
        answer(save, stub)
        answer(openDocumentIntent(), stub)
        // What Back up, Restore and Save logs check before going to SharedDownloads.
        assertEquals(DocumentRoute.None, route(save))
        assertEquals(DocumentRoute.None, route(openDocumentIntent()))
        // From Android 10 the folder is reached through MediaStore, by its public name.
        assertEquals(android.os.Environment.DIRECTORY_DOWNLOADS, com.tmplayer.ui.settings.SharedDownloads.place(context))
    }
}
