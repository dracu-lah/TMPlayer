package com.tmplayer.data

import dev.g000sha256.tdl.dto.Document
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageContent
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.Thumbnail
import dev.g000sha256.tdl.dto.ThumbnailFormatJpeg
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * Protected content (2026-12-08): the picture of a video that may not be saved is never written to
 * Home's disk cache nor looked up there, so [MediaItem.thumbnailKey] is empty whenever
 * [MediaItem.canBeSaved] is false: from the mapper, from a saved Home row, and after any `copy`.
 */
class ProtectedThumbnailKeyTest {

    private lateinit var dir: java.io.File

    @Before
    fun open() {
        dir = Files.createTempDirectory("tm-protected-thumbs").toFile()
        HomeThumbs.dir = dir
        HomeThumbs.resetForTest()
    }

    @After
    fun close() {
        HomeThumbs.dir = null
        HomeThumbs.resetForTest()
        dir.deleteRecursively()
    }

    private val caption = FormattedText("", emptyArray())

    private fun file(id: Int, unique: String) =
        File(id, 1_000_000, 1_000_000, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$id", unique, false, true, 1_000_000))

    private fun message(canBeSaved: Boolean, content: MessageContent) = Message(
        id = 9, senderId = MessageSenderUser(1), receiverId = null, chatId = 7, sendingState = null, schedulingState = null,
        isOutgoing = false, isPinned = false, isFromOffline = false, canBeSaved = canBeSaved, hasTimestampedMedia = false,
        isChannelPost = true, isPaidStarSuggestedPost = false, isPaidGramSuggestedPost = false, containsUnreadMention = false,
        containsUnreadPollVotes = false, date = 1_700_000_000, editDate = 0, forwardInfo = null, importInfo = null,
        interactionInfo = null, unreadReactions = emptyArray(), factCheck = null, suggestedPostInfo = null, replyTo = null,
        topicId = null, selfDestructType = null, selfDestructIn = 0.0, autoDeleteIn = 0.0, viaBotUserId = 0,
        guestBotCallerId = null, senderBusinessBotUserId = 0, senderBoostCount = 0, senderTag = "", paidMessageStarCount = 0,
        authorSignature = "", mediaAlbumId = 0, effectId = 0, restrictionInfo = null, summaryLanguageCode = "",
        content = content, ephemeralContent = null, replyMarkup = null, ephemeralMessageId = 0, chatInstance = 0,
    )

    private fun clip() = MessageDocument(
        Document("Clip.mp4", "video/mp4", null, Thumbnail(ThumbnailFormatJpeg(), 320, 180, file(21, KEY)), file(20, "AQADvideo")),
        caption,
    )

    private fun png(): java.io.File {
        val image = java.awt.image.BufferedImage(64, 36, java.awt.image.BufferedImage.TYPE_INT_RGB)
        return java.io.File(dir, "src.png").also { javax.imageio.ImageIO.write(image, "png", it) }
    }

    @Test
    fun `a savable video keeps its picture key`() {
        val item = MediaMapper.fromMessage(message(canBeSaved = true, clip()), chatProtected = false, chatSensitive = false)!!
        assertEquals(KEY, item.thumbnailKey)
        assertEquals(21, item.thumbnailFileId)
    }

    /**
     * TV pass 2 (2026-12-08) suspected the protected-content getter emptied every key on Home, so
     * no cold start drew from the disk. It does not: an ordinary video's key survives the mapper
     * and a whole saved Home written and read back (another client, so no file ids), and the copy
     * kept under it is found by the read-back item.
     */
    @Test
    fun `an ordinary video keeps its key through a whole saved Home and finds its kept copy`() {
        val mapped = MediaMapper.fromMessage(message(canBeSaved = true, clip()), chatProtected = false, chatSensitive = false)!!
        assertEquals(true, mapped.canBeSaved)
        HomeThumbs.keep(mapped.thumbnailKey, png())
        val text = HomeCache.encode(HomeCache.Snapshot(mapOf(7L to listOf(mapped)), listOf(mapped), emptySet(), mapOf("a" to mapped), 1L))
        // Read by the next process: Telegram's file ids are another client's and are dropped.
        val back = HomeCache.decode(text.replace("\"ids\":\"${FileIdScope.token}\"", "\"ids\":\"another\""))!!
        for (item in listOf(back.loaded.getValue(7L).single(), back.recent!!.single(), back.art.getValue("a"))) {
            assertEquals(0, item.thumbnailFileId)
            assertEquals(KEY, item.thumbnailKey)
            assertNotNull(HomeThumbs.find(item.thumbnailKey))
        }
    }

    @Test
    fun `a protected video has no key after a saved Home round trip either`() {
        val mapped = MediaMapper.fromMessage(message(canBeSaved = true, clip()), chatProtected = true, chatSensitive = false)!!
        val back = HomeCache.decode(HomeCache.encode(HomeCache.Snapshot(mapOf(7L to listOf(mapped)), null, emptySet(), emptyMap(), 1L)))!!
        val item = back.loaded.getValue(7L).single()
        assertEquals(false, item.canBeSaved)
        assertEquals("", item.thumbnailKey)
    }

    @Test
    fun `a protected message has no picture key, by its own flag or by its chat`() {
        assertEquals("", MediaMapper.fromMessage(message(canBeSaved = false, clip()), chatProtected = false, chatSensitive = false)!!.thumbnailKey)
        val byChat = MediaMapper.fromMessage(message(canBeSaved = true, clip()), chatProtected = true, chatSensitive = false)!!
        assertEquals(false, byChat.canBeSaved)
        assertEquals("", byChat.thumbnailKey)
        // The file id still draws it for the session.
        assertEquals(21, byChat.thumbnailFileId)
    }

    @Test
    fun `a copy cannot give a protected video a key, and one made protected loses it`() {
        val savable = MediaMapper.fromMessage(message(canBeSaved = true, clip()), chatProtected = false, chatSensitive = false)!!
        assertEquals("", savable.copy(canBeSaved = false).thumbnailKey)
        assertEquals(KEY, savable.copy(canBeSaved = false).copy(canBeSaved = true).thumbnailKey)
        assertEquals("", savable.copy(canBeSaved = false, pictureKey = "AQADother").thumbnailKey)
        assertEquals("", HomeCache.itemJson(savable.copy(canBeSaved = false)).optString("tk"))
    }

    @Test
    fun `a protected video's earlier disk copy is removed when it is mapped`() {
        HomeThumbs.keep(KEY, png())
        assertNotNull(HomeThumbs.find(KEY))
        MediaMapper.fromMessage(message(canBeSaved = true, clip()), chatProtected = false, chatSensitive = false)
        assertNotNull("a savable video's copy stays", HomeThumbs.find(KEY))
        MediaMapper.fromMessage(message(canBeSaved = false, clip()), chatProtected = false, chatSensitive = false)
        assertNull(HomeThumbs.find(KEY))
    }

    @Test
    fun `a saved Home row with save false drops its key, however it was written`() {
        val json = org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"save\":false,\"tk\":\"$KEY\"}")
        assertEquals("", HomeCache.itemOf(json, keepIds = false)!!.thumbnailKey)
        val savable = org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"save\":true,\"tk\":\"$KEY\"}")
        assertEquals(KEY, HomeCache.itemOf(savable, keepIds = false)!!.thumbnailKey)
        val unmarked = org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"tk\":\"$KEY\"}")
        assertEquals(KEY, HomeCache.itemOf(unmarked, keepIds = false)!!.thumbnailKey)
    }

    @Test
    fun `a saved Home row of a protected video forgets the copy kept before the fix`() {
        HomeThumbs.keep(KEY, png())
        HomeCache.itemOf(org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"save\":false,\"tk\":\"$KEY\"}"), keepIds = false)
        assertNull(HomeThumbs.find(KEY))
    }

    @Test
    fun `garbage keys and ids on a protected row change nothing`() {
        for (tk in listOf("\"../../x\"", "5", "null", "\"\"", "[]", "\"" + "A".repeat(500) + "\"")) {
            val json = org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"save\":false,\"tk\":$tk}")
            assertEquals(tk, "", HomeCache.itemOf(json, keepIds = false)?.thumbnailKey)
        }
        // A garbled flag reads as savable or not, never throws.
        for (save in listOf("5", "\"no\"", "null", "[]")) {
            val json = org.json.JSONObject("{\"c\":1,\"m\":2,\"f\":3,\"save\":$save,\"tk\":\"$KEY\"}")
            assertNotNull(save, HomeCache.itemOf(json, keepIds = false))
        }
        HomeThumbs.forget("../../x")
        HomeThumbs.forget("")
    }

    private companion object {
        const val KEY = "AQADFAADprot1"
    }
}
