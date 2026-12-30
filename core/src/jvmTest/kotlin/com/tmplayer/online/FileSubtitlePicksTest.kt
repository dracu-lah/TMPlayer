package com.tmplayer.online

import com.tmplayer.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The subtitle file a viewer loaded from their device is remembered per video, locally. */
class FileSubtitlePicksTest {

    private val dir: File = Files.createTempDirectory("tm-file-picks").toFile()
    private val stateFile = File(dir, "file-picks.json")
    private val picks = FileSubtitlePicks(stateFile)
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHola\n"

    private fun video(chat: Long, message: Long, name: String) = MediaItem(
        chatId = chat, messageId = message, fileId = message.toInt(), title = name, sizeBytes = 900L shl 20,
        durationSec = 2_700, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = name,
    )

    private fun source(name: String = "loaded.srt", text: String = srt): File = File(dir, name).also { it.writeText(text) }

    @Test
    fun aPickSurvivesARestartAndKeepsItsOwnCopy() {
        val keys = listOf("msg:1:10", "video:night sky|s01e02")
        val original = source()
        assertTrue(picks.remember(keys, "Night Sky.es.srt", original))
        original.delete()
        val again = FileSubtitlePicks(stateFile).recall(keys)
        assertNotNull(again)
        assertEquals("Night Sky.es.srt", again!!.name)
        assertEquals(srt, again.kept!!.readText())
    }

    @Test
    fun aRepostFindsThePickByTheVideosOwnKeyAndAnotherEpisodeDoesNot() {
        val first = video(1, 10, "Night.Sky.S01E02.1080p.WEB.mkv")
        picks.remember(SubtitlePicks.keysOf(first), "a.srt", source())
        assertNotNull(picks.recall(SubtitlePicks.keysOf(video(2, 99, "Night.Sky.S01E02.720p.mkv"))))
        assertNull(picks.recall(SubtitlePicks.keysOf(video(1, 11, "Night.Sky.S01E03.1080p.mkv"))))
    }

    @Test
    fun forgetAndClearDropThePickAndItsCopy() {
        val keys = listOf("msg:1:10")
        picks.remember(keys, "a.srt", source())
        picks.forget(keys)
        assertNull(picks.recall(keys))
        assertEquals(0, File(dir, "picked-files").listFiles()?.size ?: 0)
        picks.remember(keys, "a.srt", source())
        picks.clear()
        assertEquals(0, picks.size())
        assertFalse(File(dir, "picked-files").exists())
    }

    @Test
    fun nothingIsKeptForNoKeysAnEmptyOrAHugeFile() {
        assertFalse(picks.remember(emptyList(), "a.srt", source()))
        assertFalse(picks.remember(listOf("msg:1:1"), "a.srt", source("empty.srt", "")))
        assertFalse(picks.remember(listOf("msg:1:1"), "a.srt", File(dir, "missing.srt")))
        val huge = File(dir, "huge.srt")
        java.io.RandomAccessFile(huge, "rw").use { it.setLength(FileSubtitlePicks.MAX_FILE_BYTES + 1) }
        assertFalse(picks.remember(listOf("msg:1:1"), "a.srt", huge))
        assertEquals(0, picks.size())
    }

    @Test
    fun theOldestPickGoesFirstAndItsCopyWithIt() {
        var clock = 0L
        val small = FileSubtitlePicks(stateFile, now = { clock++ }, maxEntries = 2)
        small.remember(listOf("a"), "1.srt", source("1.srt", srt + "1"))
        small.remember(listOf("b"), "2.srt", source("2.srt", srt + "22"))
        small.remember(listOf("c"), "3.srt", source("3.srt", srt + "333"))
        assertNull(small.recall(listOf("a")))
        assertNotNull(small.recall(listOf("c")))
        assertEquals(2, File(dir, "picked-files").listFiles()!!.size)
    }

    @Test
    fun aCopyThatWasDeletedIsNoPick() {
        val keys = listOf("msg:1:10")
        picks.remember(keys, "a.srt", source())
        File(dir, "picked-files").listFiles()!!.forEach { it.delete() }
        assertNull(FileSubtitlePicks(stateFile).recall(keys))
    }

    @Test
    fun aStateFileThatIsGarbageIsNoPicksAndAPathInItIsRefused() {
        for (text in listOf("", "{", "[]", "null", "{\"picks\":3}", "{\"picks\":[null,1,{}]}", "\u0000\u0001")) {
            stateFile.writeText(text)
            assertNull(text, FileSubtitlePicks(stateFile).recall(listOf("msg:1:1")))
        }
        stateFile.writeText("""{"v":1,"picks":[{"key":"msg:1:1","at":1,"name":"x","kept":"../../etc/passwd"},{"key":"msg:1:2","kept":"a\\b"}]}""")
        val read = FileSubtitlePicks(stateFile)
        assertNull(read.recall(listOf("msg:1:1")))
        assertNull(read.recall(listOf("msg:1:2")))
    }

    @Test
    fun aChatPickKeepsWhereItWasPostedAndACopyOnlyWhereSavingIsAllowed() {
        val file = FileSubtitlePicks.ChatFile(-100L, 55L)
        assertTrue(picks.rememberChat(listOf("msg:1:1"), "Night Sky.es.zip", file, source()))
        assertTrue(picks.rememberChat(listOf("msg:1:2"), "Night Sky.fr.srt", file, null))
        val again = FileSubtitlePicks(stateFile)
        val copied = again.recall(listOf("msg:1:1"))!!
        assertEquals(file, copied.chat)
        assertEquals("Night Sky.es.zip", copied.name)
        assertEquals(srt, copied.kept!!.readText())
        val restricted = again.recall(listOf("msg:1:2"))!!
        assertEquals(file, restricted.chat)
        assertNull(restricted.kept)
        assertEquals(1, File(dir, "picked-files").listFiles()!!.size)
    }

    @Test
    fun aChatPickBelongsToTheProfileThatMadeIt() {
        var profile = "a"
        val mine = FileSubtitlePicks(stateFile, owner = { profile })
        mine.rememberChat(listOf("msg:1:1"), "a.srt", FileSubtitlePicks.ChatFile(1, 2), source())
        profile = "b"
        assertNull(mine.recall(listOf("msg:1:1")))
        profile = "a"
        assertNotNull(mine.recall(listOf("msg:1:1")))
    }

    @Test
    fun dataWrittenBeforeChatPicksStillLoads() {
        File(dir, "picked-files").mkdirs()
        File(dir, "picked-files/abc.srt").writeText(srt)
        stateFile.writeText("""{"v":1,"picks":[{"key":"msg:1:1","at":1,"name":"Old.srt","kept":"abc.srt"}]}""")
        val pick = picks.recall(listOf("msg:1:1"))!!
        assertEquals("Old.srt", pick.name)
        assertNull(pick.chat)
    }

    @Test
    fun aChatPickWithWrongTypesIsNoPick() {
        stateFile.writeText("""{"v":1,"picks":[{"key":"msg:1:1","name":"x","chat":"y","message":{}},{"key":"msg:1:2","chat":5,"message":6}]}""")
        val read = FileSubtitlePicks(stateFile)
        assertNull(read.recall(listOf("msg:1:1")))
        assertNull(read.recall(listOf("msg:1:2")))
        assertFalse(read.rememberChat(listOf("msg:1:1"), "a.srt", FileSubtitlePicks.ChatFile(0, 1), null))
    }

    @Test
    fun aMicroDvdFileKeepsItsOwnExtension() {
        picks.remember(listOf("msg:1:1"), "a.sub", source("a.sub", "{1}{50}Hola\n"))
        assertEquals("sub", FileSubtitlePicks(stateFile).recall(listOf("msg:1:1"))!!.kept!!.extension)
    }

    @Test
    fun wipeRemovesTheStateAndTheCopiesByPath() {
        picks.remember(listOf("msg:1:1"), "a.srt", source())
        FileSubtitlePicks.wipe(stateFile)
        assertFalse(stateFile.exists())
        assertFalse(File(dir, "picked-files").exists())
    }

    @Test
    fun aLiveInstanceHoldsNothingAfterAWipeAndAWriteAskedForBeforeItIsRefused() {
        val keys = listOf("msg:1:1")
        picks.rememberChat(keys, "a.srt", FileSubtitlePicks.ChatFile(5, 6), source())
        val before = picks.mark()
        FileSubtitlePicks.wipe(stateFile)
        assertFalse(picks.rememberChat(keys, "a.srt", FileSubtitlePicks.ChatFile(5, 6), source(), before))
        assertFalse(picks.remember(keys, "a.srt", source(), before))
        assertNull(picks.recall(keys))
        assertFalse(stateFile.exists())
        assertFalse(File(dir, "picked-files").exists())
        picks.remember(listOf("msg:2:2"), "b.srt", source())
        assertFalse(stateFile.readText().contains("a.srt"))
    }

    @Test
    fun oneProfilesPickOffAndSignOutNeverTouchAnothers() {
        var who = "a"
        val shared = FileSubtitlePicks(stateFile, owner = { who })
        val keys = listOf("msg:1:1")
        shared.rememberChat(keys, "A.srt", FileSubtitlePicks.ChatFile(5, 6), source("a.srt", srt + "a"))
        who = "b"
        assertNull(shared.recall(keys))
        shared.forget(keys)
        shared.remember(keys, "B.srt", source("b.srt", srt + "b"))
        assertEquals("B.srt", shared.recall(keys)!!.name)
        who = "a"
        assertEquals("A.srt", shared.recall(keys)!!.name)
        FileSubtitlePicks(stateFile).forgetOwner("a")
        assertNull(shared.recall(keys))
        assertFalse(stateFile.readText().contains("A.srt"))
        assertEquals(1, File(dir, "picked-files").listFiles()!!.size)
        who = "b"
        assertEquals("B.srt", shared.recall(keys)!!.name)
    }
}
