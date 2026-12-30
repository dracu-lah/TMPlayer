package com.tmplayer.data

import com.tmplayer.online.FileSubtitlePicks
import com.tmplayer.player.ChatSubtitles
import com.tmplayer.player.SubtitlePlan
import com.tmplayer.player.TrackPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A downloaded video brings its chat subtitle along. */
class DownloadSubtitlesTest {

    private val dir: File = Files.createTempDirectory("tm-download-subs").toFile()
    private val stateFile = File(dir, "file-picks.json")
    private val copies = File(dir, "picked-files")
    private var clock = 1_000L
    private val picks = FileSubtitlePicks(stateFile, now = { clock }, maxEntries = 3, owner = { "a" })
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHola\n"

    private var records = emptyList<ResumeRecord>()
    private var account = 1
    private val calls = Calls()

    private inner class Calls : ChatSubtitleCalls {
        var names = mutableMapOf<Long, String>()
        var docs = listOf(doc(50, "Night.Sky.S01E02.en.srt"))
        var answer: () -> ChatSubtitleFetch = { ChatSubtitleFetch.Bytes(srt.toByteArray()) }
        var offline = false
        var asked = 0

        override suspend fun video(chatId: Long, messageId: Long): ChatSubtitleVideo? =
            if (offline) null else ChatSubtitleVideo(date = 100, fileName = names[messageId] ?: "Night.Sky.S01E02.mkv")

        override suspend fun documents(chatId: Long, topicId: Int, fromMessageId: Long, offset: Int, limit: Int): ChatSubtitleDocs {
            asked++
            return ChatSubtitleDocs.Found(docs)
        }

        override suspend fun fetch(chatId: Long, doc: ChatSubtitles.Doc, maxBytes: Long): ChatSubtitleFetch = answer()
    }

    private fun doc(id: Long, name: String, saved: Boolean = true, size: Long = 40) =
        ChatSubtitles.Doc(messageId = id, fileId = id.toInt(), fileName = name, size = size, date = 101, canBeSaved = saved)

    private fun record(message: Long, at: Long = 2_000L) = ResumeRecord(
        chatId = 1, messageId = message, fileId = message.toInt(), title = "Night Sky", chatTitle = "c",
        sizeBytes = 900, durationSec = 60, positionMs = 0, durationMs = 0, updatedAt = at,
    )

    private var online = false
    private var prefs = TrackPreferences()

    private val subject = DownloadSubtitles(
        picks = picks,
        records = { records },
        preferences = { prefs },
        uiLanguage = { "en" },
        online = { online },
        calls = calls,
        kids = { null },
        stamp = { account },
    )

    private fun sweep() = runBlocking { subject.sweep() }

    private fun kept(message: Long) = picks.recall(listOf("msg:1:$message"))

    private fun copyCount() = copies.listFiles()?.size ?: 0

    private fun download(vararg messages: Long) {
        picks.since()
        records = messages.map { record(it) }
    }

    @Test
    fun aFinishedDownloadKeepsItsSubtitleAndRemovingItDeletesIt() {
        download(10)
        assertFalse(sweep())
        val pick = kept(10)
        assertNotNull(pick)
        assertTrue(pick!!.auto)
        assertEquals(srt, pick.kept!!.readText())
        // Once: the next pass asks for nothing.
        sweep()
        assertEquals(1, calls.asked)
        records = emptyList()
        sweep()
        assertNull(kept(10))
        assertEquals(0, copyCount())
    }

    @Test
    fun aDownloadFromBeforeIsLeftAlone() {
        picks.since()
        records = listOf(record(10, at = 500L))
        assertFalse(sweep())
        assertNull(kept(10))
        assertEquals(0, calls.asked)
    }

    @Test
    fun noNetworkKeepsNothingAndTriesAgainLater() {
        download(10)
        calls.offline = true
        assertTrue(sweep())
        calls.offline = false
        calls.answer = { ChatSubtitleFetch.Offline }
        assertTrue(sweep())
        assertNull(kept(10))
        calls.answer = { ChatSubtitleFetch.Bytes(srt.toByteArray()) }
        assertFalse(sweep())
        assertNotNull(kept(10))
    }

    @Test
    fun aChatThatDoesNotAllowSavingKeepsNothing() {
        download(10)
        calls.docs = listOf(doc(50, "Night.Sky.S01E02.en.srt", saved = false))
        assertFalse(sweep())
        assertNull(kept(10))
        assertEquals(0, copyCount())
    }

    @Test
    fun garbageAndAVeryLargeFileAreRefusedOnce() {
        download(10)
        calls.answer = { ChatSubtitleFetch.Bytes(ByteArray(5 * 1024 * 1024) { 7 }) }
        assertFalse(sweep())
        records = listOf(record(10), record(11))
        calls.answer = { ChatSubtitleFetch.Bytes(ByteArray(200) { it.toByte() }) }
        assertFalse(sweep())
        assertNull(kept(10))
        assertNull(kept(11))
        assertEquals(0, copyCount())
    }

    @Test
    fun anotherLanguageOrSubtitlesOffFetchesNothing() {
        download(10)
        calls.docs = listOf(doc(50, "Night.Sky.S01E02.fr.srt"))
        assertFalse(sweep())
        assertNull(kept(10))
        records = listOf(record(11))
        calls.docs = listOf(doc(50, "Night.Sky.S01E02.en.srt"))
        prefs = TrackPreferences(subtitlesOff = true)
        assertFalse(sweep())
        assertNull(kept(11))
    }

    @Test
    fun anOnlinePickStandsAndNothingIsFetched() {
        download(10)
        online = true
        assertFalse(sweep())
        assertEquals(0, calls.asked)
    }

    @Test
    fun twoVideosSharingOneSubtitleKeepItUntilBothAreGone() {
        download(10, 11)
        calls.names[11] = "Night.Sky.S01E02.720p.mkv"
        sweep()
        assertEquals(1, copyCount())
        records = listOf(record(11))
        sweep()
        assertNull(kept(10))
        assertNotNull(kept(11)!!.kept)
        records = emptyList()
        sweep()
        assertEquals(0, copyCount())
    }

    @Test
    fun theViewersOwnPickIsHeldAndOutlivesTheDownload() {
        val own = File(dir, "own.srt").also { it.writeText(srt) }
        picks.rememberChat(listOf("msg:1:10"), "mine.es.srt", FileSubtitlePicks.ChatFile(1, 60), own)
        download(10)
        sweep()
        assertEquals(0, calls.asked)
        // Newer picks do not push out what a download holds.
        for (message in 20L..30L) picks.remember(listOf("msg:1:$message"), "x.srt", own)
        assertEquals("mine.es.srt", kept(10)!!.name)
        records = emptyList()
        sweep()
        assertFalse(kept(10)!!.auto)
    }

    @Test
    fun aVideoInPartsLooksOnceUnderItsWholeName() {
        download(10, 11)
        calls.names[10] = "Night.Sky.S01E02.mkv.001"
        calls.names[11] = "Night.Sky.S01E02.mkv.002"
        assertFalse(sweep())
        assertEquals(1, calls.asked)
        assertNotNull(kept(10))
        assertNull(kept(11))
    }

    @Test
    fun aSignOutDuringTheFetchWritesNothing() {
        download(10)
        calls.answer = {
            picks.clear()
            ChatSubtitleFetch.Bytes(srt.toByteArray())
        }
        sweep()
        assertNull(kept(10))
        assertEquals(0, copyCount())
        assertFalse(stateFile.exists())
    }

    @Test
    fun aProfileSwitchDuringTheFetchWritesNothing() {
        download(10)
        calls.answer = {
            account = 2
            ChatSubtitleFetch.Bytes(srt.toByteArray())
        }
        assertTrue(sweep())
        assertNull(kept(10))
    }

    @Test
    fun aDiskThatTakesNoCopyIsTriedAgain() {
        download(10)
        copies.writeText("a file where the folder goes")
        assertTrue(sweep())
        assertNull(kept(10))
        copies.delete()
        assertFalse(sweep())
        assertNotNull(kept(10)!!.kept)
    }

    @Test
    fun anotherInstanceSeesWhatWasWritten() {
        val player = FileSubtitlePicks(stateFile, owner = { "a" })
        assertNull(player.recall(listOf("msg:1:10")))
        download(10)
        sweep()
        assertNotNull(player.recall(listOf("msg:1:10")))
    }

    /** A greyed out Download: its chat does not allow saving. */
    @Test
    fun aVideoThatMayNotBeSavedStartsNoDownloadAndNoSubtitleFetch() {
        var started = 0
        val runner = object : DownloadRunner {
            override fun download(request: DownloadRequest) {
                started++
            }
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        }
        picks.since()
        OfflineDownloads.start(runner, record(10).toMediaItem().copy(canBeSaved = false), "c")
        assertEquals(0, started)
        assertFalse(sweep())
        assertEquals(0, calls.asked)
        assertEquals(0, copyCount())
        // Downloaded before the chat turned saving off: its subtitle file may not be saved either.
        calls.docs = listOf(doc(50, "Night.Sky.S01E02.en.srt", saved = false))
        records = listOf(record(10))
        assertFalse(sweep())
        assertNull(kept(10))
        assertEquals(0, copyCount())
    }

    @Test
    fun whereTheDownloadedSubtitleGoesOverTheVideo() {
        val on = SubtitlePlan.On("en")
        assertTrue(DownloadSubtitles.applies(on, "en", listOf("fr"), "a.en.srt"))
        assertFalse(DownloadSubtitles.applies(on, "en", listOf("eng"), "a.en.srt"))
        assertFalse(DownloadSubtitles.applies(SubtitlePlan.Off(), "ja", emptyList(), "a.en.srt"))
        assertTrue(DownloadSubtitles.applies(SubtitlePlan.FileDefault, null, emptyList(), "a.srt"))
        assertFalse(DownloadSubtitles.applies(SubtitlePlan.FileDefault, null, listOf("fr"), "a.srt"))
        val foreign = SubtitlePlan.IfForeignAudio("en", setOf("en"))
        assertTrue(DownloadSubtitles.applies(foreign, "ja", emptyList(), "a.en.srt"))
        assertFalse(DownloadSubtitles.applies(foreign, "en", emptyList(), "a.en.srt"))
        assertFalse(DownloadSubtitles.applies(foreign, null, emptyList(), "a.en.srt"))
    }
}
