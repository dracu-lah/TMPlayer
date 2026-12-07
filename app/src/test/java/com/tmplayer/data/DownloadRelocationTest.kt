package com.tmplayer.data

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Moving the downloads folder to another volume, or back to internal storage (HX26): the file
 * lands, the record's path follows it, a crash mid move is picked up again, and a cancel leaves
 * nothing half written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadRelocationTest {

    /**
     * The move runs on a real background thread of its own, but posts its result to the main
     * thread, which Robolectric only runs when its looper is idled; a plain [CountDownLatch.await]
     * on its own never sees that fire.
     */
    private fun awaitOnMain(latch: CountDownLatch) {
        var waited = 0
        while (latch.count > 0 && waited < 100) {
            shadowOf(Looper.getMainLooper()).idle()
            if (latch.await(50, TimeUnit.MILLISECONDS)) return
            waited++
        }
        assertTrue("timed out waiting for the move to finish", latch.count == 0L)
    }

    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val settings by lazy { SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}"))) }
    private val internalDownloads by lazy { File(context.filesDir, AndroidPaths.DOWNLOADS).apply { mkdirs() } }

    private fun download(fileId: Long, file: File, bytes: Int = 64): Unit = runBlocking {
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(bytes) { it.toByte() })
        val request = DownloadRequest(
            fileId = fileId.toInt(),
            title = "Episode $fileId",
            sizeBytes = bytes.toLong(),
            chatId = -100L,
            messageId = fileId,
            chatTitle = "Chat",
            durationSec = 60,
            mimeType = "video/x-matroska",
            fileName = file.name,
        )
        settings.noteDownload(request.item(), "Chat", file.absolutePath)
    }

    @Test
    fun `a chosen volume with nothing to move only changes where new downloads go`() = runBlocking {
        AndroidStorage.currentRoot = ""
        val card = folder.newFolder("card")

        DownloadRelocation.useWithoutMoving(settings, card)

        assertEquals(card.path, settings.downloadRootNow())
        assertEquals(card.path, AndroidStorage.currentRoot)
        assertEquals(AndroidStorage.downloadsDirOf(card), AndroidStorage.downloadsDir(context))
    }

    @Test
    fun `moving takes every download into the new folder and updates its record`() {
        val src = File(internalDownloads, "Episode 1.mkv")
        download(1, src)
        val card = folder.newFolder("card")
        AndroidStorage.currentRoot = ""

        val latch = CountDownLatch(1)
        var outcome: DownloadRelocation.Outcome? = null
        DownloadRelocation.start(
            context = context,
            settings = settings,
            root = card,
            label = "Card",
            onOutcome = { outcome = it; latch.countDown() },
            onCancelled = { latch.countDown() },
        )
        awaitOnMain(latch)

        val moved = File(AndroidStorage.downloadsDirOf(card), "Episode 1.mkv")
        assertTrue(moved.isFile)
        assertFalse(src.exists())
        assertEquals(1, outcome?.movedCount)
        assertTrue(outcome?.failed.orEmpty().isEmpty())
        val record = runBlocking { settings.downloadRecord(-100L, 1L) }
        assertEquals(moved.absolutePath, record?.localPath)
        assertEquals(card.path, runBlocking { settings.downloadRootNow() })
        assertEquals("", runBlocking { settings.downloadRootPendingNow() })
    }

    @Test
    fun `an unfinished move is written down and resumed on the next launch`() = runBlocking {
        val src = File(internalDownloads, "Episode 2.mkv")
        download(2, src)
        val card = folder.newFolder("card2")
        AndroidStorage.currentRoot = ""
        // What a kill mid move leaves behind: the new root and a pending note, nothing moved yet.
        settings.setDownloadRoot(card.path)
        settings.setDownloadRootPending(
            StorageRelocationPlan.Pending(root = card.path, oldCache = "", oldDownloads = internalDownloads.path).encode(),
        )

        DownloadRelocation.resumePending(context, settings)

        val moved = File(AndroidStorage.downloadsDirOf(card), "Episode 2.mkv")
        assertTrue(moved.isFile)
        assertFalse(src.exists())
        assertEquals(moved.absolutePath, settings.downloadRecord(-100L, 2L)?.localPath)
        assertEquals("", settings.downloadRootPendingNow())
    }

    @Test
    fun `switching back to internal storage moves a download off the card`() {
        val card = folder.newFolder("card3")
        val cardDownloads = AndroidStorage.downloadsDirOf(card)
        val src = File(cardDownloads, "Episode 3.mkv")
        download(3, src)
        AndroidStorage.currentRoot = card.path
        runBlocking { settings.setDownloadRoot(card.path) }

        val latch = CountDownLatch(1)
        var outcome: DownloadRelocation.Outcome? = null
        DownloadRelocation.start(
            context = context,
            settings = settings,
            root = null,
            label = "Internal storage",
            onOutcome = { outcome = it; latch.countDown() },
            onCancelled = { latch.countDown() },
        )
        awaitOnMain(latch)

        val moved = File(internalDownloads, "Episode 3.mkv")
        assertTrue(moved.isFile)
        assertFalse(src.exists())
        assertEquals(1, outcome?.movedCount)
        assertEquals("", runBlocking { settings.downloadRootNow() })
    }

    @Test
    fun `a folder that cannot be written to is refused before anything moves`() {
        val blocked = File(folder.root, "blocked").apply { writeText("not a folder") }

        val candidate = AndroidStorage.inspect(context, blocked)

        assertFalse(candidate.writable)
    }

    @Test
    fun `volumes always offers the internal default`() {
        val volumes = AndroidStorage.volumes(context)

        assertTrue(volumes.isNotEmpty())
        assertNull(volumes.first().root)
    }

    @Test
    fun `a card that goes away stops the move at the first file and says so`() {
        val first = File(internalDownloads, "Episode 4.mkv")
        val second = File(internalDownloads, "Episode 5.mkv")
        download(4, first)
        download(5, second)
        // A "card" that cannot be written to: its folder is a plain file, so nothing can land.
        val gone = File(folder.root, "gone").apply { writeText("not a folder") }
        AndroidStorage.currentRoot = ""

        val latch = CountDownLatch(1)
        var outcome: DownloadRelocation.Outcome? = null
        DownloadRelocation.start(
            context = context,
            settings = settings,
            root = gone,
            label = "SD card",
            onOutcome = { outcome = it; latch.countDown() },
            onCancelled = { latch.countDown() },
        )
        awaitOnMain(latch)

        assertEquals(DownloadRelocation.Stop.VolumeGone, outcome?.stoppedBy)
        assertEquals(1, outcome?.failed?.size)
        assertEquals(0, outcome?.movedCount)
        assertTrue(first.isFile && second.isFile)
        assertTrue(outcome?.message.orEmpty().contains("SD card"))
        assertTrue(runBlocking { settings.downloadRootPendingNow() }.isNotEmpty())
    }

    @Test
    fun `a full disk is recognised from the file system's own words`() {
        assertTrue(DownloadRelocation.isNoSpace(java.io.IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(DownloadRelocation.isNoSpace(java.io.IOException("x", java.io.IOException("No space left on device"))))
        assertFalse(DownloadRelocation.isNoSpace(java.io.IOException("Permission denied")))
        val outcome = DownloadRelocation.Outcome(0, listOf("a.mkv"), folder.root, "SD card", DownloadRelocation.Stop.NoSpace(5L * 1024 * 1024 * 1024))
        assertTrue(outcome.message.contains("full"))
    }

    @Test
    fun `a pending move whose card is gone waits and can be forgotten`() = runBlocking {
        val gone = File(folder.root, "gone2").apply { writeText("not a folder") }
        settings.setDownloadRootPending(
            StorageRelocationPlan.Pending(root = gone.path, oldCache = "", oldDownloads = internalDownloads.path).encode(),
        )

        DownloadRelocation.resumePending(context, settings)

        // Nothing was tried and nothing was dropped: the row can name what it is waiting for.
        assertTrue(settings.downloadRootPendingNow().isNotEmpty())
        assertTrue(DownloadRelocation.waitingFor(context, settings) != null)

        DownloadRelocation.forgetPending(settings)

        assertEquals("", settings.downloadRootPendingNow())
        assertNull(DownloadRelocation.waitingFor(context, settings))
    }

    // Merged in from DownloadTreeTest (tests moved unchanged).
    // "Other folder" (HX57): a folder picked through the system picker takes a download whole, is
    // read back as a [LocalVideo], and reads as missing (never a crash) once its grant is gone. The
    // provider is [FakeTreeProvider], a plain folder served the way the device's own storage is.

    private val contextDownloadTree = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var tree: Uri

    @Before
    fun setUp() {
        FakeTreeProvider.base = folder.newFolder("storage")
        FakeTreeProvider.revoked = false
        FakeTreeProvider.full = false
        File(FakeTreeProvider.base, "TMPlayer").mkdirs()
        Robolectric.setupContentProvider(FakeTreeProvider::class.java, StoredLocation.LOCAL_PROVIDER)
        tree = DocumentsContract.buildTreeDocumentUri(StoredLocation.LOCAL_PROVIDER, "primary:TMPlayer")
        AndroidStorage.appContext = contextDownloadTree
    }

    @After
    fun tearDown() {
        FakeTreeProvider.revoked = false
        FakeTreeProvider.full = false
        AndroidStorage.currentRoot = ""
    }

    private fun record(path: String, size: Long) = ResumeRecord(
        chatId = 1, messageId = 1, fileId = 1, title = "t", chatTitle = "c", sizeBytes = size,
        durationSec = 0, positionMs = 0, durationMs = 0, updatedAt = 0, localPath = path,
    )

    private fun source(name: String, bytes: Int): File =
        folder.newFile(name).apply { writeBytes(ByteArray(bytes) { (it % 251).toByte() }) }

    @Test
    fun `a picked local folder parses and a cloud or garbage one does not`() {
        assertNotNull(DownloadTree.parse(tree.toString()))
        assertNull(DownloadTree.parse("content://com.google.android.apps.docs.storage/tree/abc"))
        assertNull(DownloadTree.parse("content://"))
        assertNull(DownloadTree.parse("/storage/1A2B-3C4D"))
        assertNull(DownloadTree.parse(""))
        assertNull(DownloadTree.parse(null))
    }

    @Test
    fun `the grant is kept and checked before the folder counts as usable`() {
        assertFalse(DownloadTree.usable(contextDownloadTree, tree))

        assertTrue(DownloadTree.take(contextDownloadTree, tree))

        assertTrue(DownloadTree.hasGrant(contextDownloadTree, tree))
        assertTrue(DownloadTree.usable(contextDownloadTree, tree))

        DownloadTree.release(contextDownloadTree, tree)

        assertFalse(DownloadTree.usable(contextDownloadTree, tree))
    }

    @Test
    fun `a video is copied in whole, named free, and read back as a document`() = runBlocking {
        DownloadTree.take(contextDownloadTree, tree)
        val file = source("a.mkv", 5_000)

        val first = DownloadTree.putFile(contextDownloadTree, tree, file, "Show.mkv")
        val second = DownloadTree.putFile(contextDownloadTree, tree, file, "Show.mkv")

        assertTrue(StoredLocation.documentIsIn(tree.toString(), first.toString()))
        assertEquals(setOf("Show.mkv", "Show (2).mkv"), File(FakeTreeProvider.base, "TMPlayer").list()!!.toSet())
        val video = LocalVideo.of(contextDownloadTree, first.toString())
        assertTrue(video is LocalVideo.InTree)
        assertEquals(5_000L, video!!.length())
        assertEquals("Show.mkv", video.name())
        assertEquals(file.readBytes().toList().subList(100, 200), video.readAt(100, 100)!!.toList())
        assertNull(video.readAt(5_000, 10))
        assertTrue(second.toString() != first.toString())
    }

    @Test
    fun `a full folder leaves no partial copy`() = runBlocking {
        DownloadTree.take(contextDownloadTree, tree)
        FakeTreeProvider.full = true
        val file = source("b.mkv", 5_000)

        val failure = runCatching { DownloadTree.putFile(contextDownloadTree, tree, file, "Full.mkv") }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(DownloadRelocation.isNoSpace(failure!!))
        assertEquals(emptyList<String>(), File(FakeTreeProvider.base, "TMPlayer").list()!!.toList())
        assertTrue(file.isFile)
    }

    @Test
    fun `a taken back grant reads as missing and never throws`() = runBlocking {
        DownloadTree.take(contextDownloadTree, tree)
        val document = DownloadTree.putFile(contextDownloadTree, tree, source("c.mkv", 2_000), "Gone.mkv")
        FakeTreeProvider.revoked = true
        DownloadTree.release(contextDownloadTree, tree)

        val video = LocalVideo.of(contextDownloadTree, document.toString())

        assertNull(video!!.length())
        assertFalse(video.exists())
        assertNull(video.readAt(0, 10))
        assertFalse(DownloadTree.usable(contextDownloadTree, tree))
        assertEquals(LocalDownloads.FileState.Missing, LocalDownloads.stateOf(record(document.toString(), 2_000)))
        val failure = runCatching { DownloadTree.putFile(contextDownloadTree, tree, source("d.mkv", 10), "X.mkv") }.exceptionOrNull()
        assertTrue(failure is IOException)
    }

    @Test
    fun `a garbage document string is a video that is not there`() {
        listOf("content://", "content://x/y", "content:///", "content://com.android.externalstorage.documents/tree/x/document/").forEach {
            val video = LocalVideo.of(contextDownloadTree, it)
            assertNull(video?.length())
            assertFalse(video?.exists() ?: false)
        }
    }

    @Test
    fun `pull brings a document out as a whole file with no part left`() = runBlocking {
        DownloadTree.take(contextDownloadTree, tree)
        val file = source("e.mkv", 70_000)
        val document = DownloadTree.putFile(contextDownloadTree, tree, file, "Out.mkv")
        val dir = folder.newFolder("out")

        val pulled = DownloadTree.pull(LocalVideo.of(contextDownloadTree, document.toString()) as LocalVideo.InTree, dir, "Out.mkv")

        assertEquals(file.readBytes().toList(), pulled.readBytes().toList())
        assertEquals(listOf("Out.mkv"), dir.list()!!.toList())
    }

    @Test
    fun `an unused grant is given back and one holding a download is kept`() = runBlocking {
        val other = DocumentsContract.buildTreeDocumentUri(StoredLocation.LOCAL_PROVIDER, "primary:Other")
        File(FakeTreeProvider.base, "Other").mkdirs()
        DownloadTree.take(contextDownloadTree, tree)
        DownloadTree.take(contextDownloadTree, other)
        val settings = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
        settings.setDownloadRoot(tree.toString())

        DownloadTree.releaseUnused(contextDownloadTree, settings)

        assertTrue(DownloadTree.hasGrant(contextDownloadTree, tree))
        assertFalse(DownloadTree.hasGrant(contextDownloadTree, other))
    }
}
