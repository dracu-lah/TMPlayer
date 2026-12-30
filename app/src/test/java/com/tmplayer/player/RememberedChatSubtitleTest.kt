package com.tmplayer.player

import android.net.Uri
import android.os.Looper
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.ChatSubtitleCalls
import com.tmplayer.data.ChatSubtitleDocs
import com.tmplayer.data.ChatSubtitleFetch
import com.tmplayer.data.ChatSubtitleLoaded
import com.tmplayer.data.ChatSubtitleVideo
import com.tmplayer.online.FileSubtitlePicks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory

/** A subtitle picked from the chat comes back with the video, offline from its copy, else fetched again. */
@RunWith(RobolectricTestRunner::class)
class RememberedChatSubtitleTest {

    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHola\n"
    private val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build()
        .apply { setMediaItem(MediaItem.fromUri(Uri.parse("file:///video.mkv"))) }
    private val controller = Robolectric.buildActivity(FragmentActivity::class.java)
    private val files = SubtitleFiles(controller.get(), { player }, {}).also { controller.setup() }
    private val handedOver = mutableListOf<File>().also { list -> files.onAttached = { list += it } }
    private val chat = FileSubtitlePicks.ChatFile(5L, 77L)

    @After
    fun release() {
        player.release()
    }

    private class Calls(private val doc: ChatSubtitles.Doc?, private val bytes: ByteArray) : ChatSubtitleCalls {
        var asked = 0
        var never = false
        var whileFetching: () -> Unit = {}
        override suspend fun video(chatId: Long, messageId: Long): ChatSubtitleVideo? = null
        override suspend fun documents(chatId: Long, topicId: Int, fromMessageId: Long, offset: Int, limit: Int): ChatSubtitleDocs {
            asked++
            if (never) awaitCancellation()
            return doc?.let { ChatSubtitleDocs.Found(listOf(it)) } ?: ChatSubtitleDocs.Failed("offline")
        }
        override suspend fun fetch(chatId: Long, doc: ChatSubtitles.Doc, maxBytes: Long): ChatSubtitleFetch {
            whileFetching()
            return ChatSubtitleFetch.Bytes(bytes)
        }
    }

    private val posted = ChatSubtitles.Doc(messageId = 77L, fileId = 3, fileName = "Night Sky.es.srt", size = 40, canBeSaved = false)

    private fun pick(kept: File?) = FileSubtitlePicks.Pick("Night Sky.es.srt", kept, 1, chat)

    private fun restore(pick: FileSubtitlePicks.Pick, calls: Calls, kids: Set<Long>? = null, wanted: Boolean = true) {
        // On the main dispatcher as the player calls it, and never blocking it: restore hops to IO and back.
        val job = CoroutineScope(Dispatchers.Main).launch {
            ChatSubtitleLoader(files, calls = calls, kids = { kids }).restore(pick, "Night Sky.mkv", "", handover = true) { wanted }
        }
        await(job)
    }

    /** Runs the main looper until [job] ends, and fails rather than hang when it does not. */
    private fun await(job: Job) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!job.isCompleted && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("restore did not end", job.isCompleted)
    }

    @Test
    fun aSignOutDuringAFetchWritesAndOffersNothing() {
        val dir = createTempDirectory("picks").toFile()
        val state = File(dir, "file-picks.json")
        val picks = FileSubtitlePicks(state)
        val folder = File(controller.get().cacheDir, "subtitles").apply { deleteRecursively() }
        val calls = Calls(posted, srt.toByteArray()).apply { whileFetching = { FileSubtitlePicks.wipe(state) } }
        val loader = ChatSubtitleLoader(files, calls = calls, kids = { null }, picks = { picks })
        val hit = ChatSubtitles.Hit(posted, ChatSubtitles.Relation.Name, ChatSubtitles.NameMatch.Exact, "es", false, false, false)
        var chosen = false
        files.onChatPicked = { _, _, _, _ -> chosen = true }
        await(CoroutineScope(Dispatchers.Main).launch { loader.restore(pick(null), "Night Sky.mkv", "", handover = true) { true } })
        var said: String? = "unset"
        await(CoroutineScope(Dispatchers.Main).launch { said = loader.attach(5L, 1L, hit, "Night Sky.mkv", "", handover = true) })
        assertNull(said)
        assertEquals(false, chosen)
        assertEquals(emptyList<String>(), labels())
        assertTrue(folder.listFiles().isNullOrEmpty())
        dir.deleteRecursively()
    }

    @Test
    fun aSearchThatNeverAnswersIsGivenUp() {
        val calls = Calls(posted, srt.toByteArray()).apply { never = true }
        val job = CoroutineScope(Dispatchers.Main).launch {
            ChatSubtitleLoader(files, calls = calls, kids = { null }).restore(pick(null), "Night Sky.mkv", "", handover = true) { true }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(job.isCompleted)
        shadowOf(Looper.getMainLooper()).idleFor(ChatSubtitleLoader.RESTORE_TIMEOUT_MS + 1_000, TimeUnit.MILLISECONDS)
        await(job)
        assertEquals(emptyList<String>(), labels())
    }

    private fun labels() = files.files.map { it.label }

    @Test
    fun theKeptCopyComesBackWithoutAskingTelegram() {
        val copy = File.createTempFile("kept", ".srt").apply { writeText(srt) }
        val calls = Calls(null, ByteArray(0))
        restore(pick(copy), calls)
        assertEquals(listOf("Night Sky.es"), labels())
        assertEquals(0, calls.asked)
    }

    @Test
    fun aMicroDvdCopyADownloadBroughtIsLaidOver() {
        val copy = File.createTempFile("kept", ".sub").apply { writeText("{24}{48}Hola\n") }
        restore(pick(copy), Calls(null, ByteArray(0)))
        assertEquals(listOf("Night Sky.es"), labels())
    }

    @Test
    fun aRestrictedChatsFileIsFetchedAgainAndNeverHandedOn() {
        restore(pick(null), Calls(posted, srt.toByteArray()))
        assertEquals(listOf("Night Sky.es"), labels())
        assertTrue(handedOver.isEmpty())
    }

    @Test
    fun offlineGoneKidsLockedOrOvertakenSaysNothingAndAddsNothing() {
        restore(pick(null), Calls(null, ByteArray(0)))
        restore(pick(null), Calls(posted.copy(messageId = 78L), srt.toByteArray()))
        val locked = Calls(posted, srt.toByteArray())
        restore(pick(null), locked, kids = setOf(9L))
        assertEquals(0, locked.asked)
        restore(pick(null), Calls(posted, srt.toByteArray()), wanted = false)
        assertEquals(emptyList<String>(), labels())
    }

    @Test
    fun aPickFromARestrictedChatIsRememberedWithoutACopy() {
        var copy: File? = File("unset")
        var name = ""
        files.onChatPicked = { file, posted, _, _ -> copy = file; name = posted }
        val hit = ChatSubtitles.Hit(posted, ChatSubtitles.Relation.Name, ChatSubtitles.NameMatch.Exact, "es", false, false, false)
        val loaded = ChatSubtitleLoaded.Ready("srt", srt, "Night Sky.es", "es")
        assertTrue(files.attachChat(loaded, 5L, hit, handover = false))
        assertNull(copy)
        assertEquals("Night Sky.es.srt", name)
        assertTrue(files.attachChat(loaded, 5L, hit, handover = true))
        assertNotNull(copy)
    }
}
