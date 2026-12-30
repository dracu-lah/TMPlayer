package com.tmplayer.desktop.player

import com.tmplayer.data.ChatSubtitleCalls
import com.tmplayer.data.ChatSubtitleDocs
import com.tmplayer.data.ChatSubtitleFetch
import com.tmplayer.data.ChatSubtitleVideo
import com.tmplayer.data.SettingsStore
import com.tmplayer.online.FileSubtitlePicks
import com.tmplayer.player.ChatSubtitles
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChatSubtitleMemoryTest {

    private val dir = Files.createTempDirectory("tm-chat-subtitle").toFile()
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
    private val source = File(dir, "source.srt").apply { writeText(srt) }
    private val doc = ChatSubtitles.Doc(55L, 7, "Night.Train.en.srt", 40, 1_000)
    private val hit = ChatSubtitles.Hit(
        doc = doc,
        relation = ChatSubtitles.Relation.Name,
        nameMatch = ChatSubtitles.NameMatch.None,
        language = "en",
        forced = false,
        hearing = false,
        archive = false,
    )
    private val keys = listOf("msg:5:9")

    /** Telegram as it answers: [docs] null is offline. */
    private class Calls(var docs: List<ChatSubtitles.Doc>?, private val bytes: ByteArray) : ChatSubtitleCalls {
        var asked = 0
        override suspend fun video(chatId: Long, messageId: Long): ChatSubtitleVideo? = null
        override suspend fun documents(chatId: Long, topicId: Int, fromMessageId: Long, offset: Int, limit: Int): ChatSubtitleDocs {
            asked++
            return docs?.let { ChatSubtitleDocs.Found(it) } ?: ChatSubtitleDocs.Failed("offline")
        }
        override suspend fun fetch(chatId: Long, doc: ChatSubtitles.Doc, maxBytes: Long) = ChatSubtitleFetch.Bytes(bytes)
    }

    private val calls = Calls(listOf(doc), srt.toByteArray())
    private var kids: Set<Long>? = null
    private fun memory() = ChatSubtitleMemory(FileSubtitlePicks(File(dir, "file-subtitle-picks.json"), owner = { "" }), File(dir, "fetched"), calls) { kids }

    private fun restore(memory: ChatSubtitleMemory = memory()) = runBlocking { memory.restore(keys, "Night Train.mkv", "") }

    private fun remember(keepCopy: Boolean) = runBlocking { memory().remember(keys, 5L, hit, source, keepCopy) }

    @Test
    fun `a kept copy comes back without asking Telegram`() {
        remember(keepCopy = true)
        calls.docs = null
        val restored = restore()!!
        assertEquals(srt, restored.file.readText())
        assertEquals("Night.Train.en", restored.label)
        assertEquals(0, calls.asked)
    }

    @Test
    fun `a chat that restricts saving keeps no copy and is asked again`() {
        remember(keepCopy = false)
        assertEquals(0, File(dir, "picked-files").listFiles()?.size ?: 0)
        assertEquals(srt, restore()!!.file.readText())
        assertEquals(1, calls.asked)
    }

    @Test
    fun `offline or a file that is gone says nothing`() {
        remember(keepCopy = false)
        calls.docs = null
        assertNull(restore())
        calls.docs = emptyList()
        assertNull(restore())
    }

    @Test
    fun `forgotten stays forgotten, and the kids lock is asked`() {
        remember(keepCopy = true)
        kids = setOf(99L)
        assertNull(restore())
        kids = null
        assertNotNull(restore())
        memory().forget(keys)
        assertNull(restore())
    }

    @Test
    fun `after a sign out the next account gets nothing and nothing of the last one stays on disk`() {
        val memory = memory()
        runBlocking { memory.remember(keys, 5L, hit, source, keepCopy = true) }
        assertNotNull(restore(memory))
        ChatSubtitleMemory.current = memory
        val before = memory.mark()
        runBlocking {
            com.tmplayer.desktop.profiles.desktopForgetProfile(
                settings(), null, null, deleteDownloads = false, last = true,
                moves = {}, subtitlePicks = { File(dir, "online.json") },
            )
        }
        assertNull(restore(memory))
        runBlocking { memory.remember(keys, 5L, hit, source, keepCopy = true, mark = before) }
        assertNull(restore(memory))
        assertFalse(File(dir, "picked-files").exists())
        assertFalse(File(dir, "file-subtitle-picks.json").exists())
        assertFalse(File(dir, "fetched").exists())
    }

    @After
    fun tearDown() {
        ChatSubtitleMemory.current = null
    }

    private fun settings() = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
}

