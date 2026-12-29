package com.tmplayer.data

import dev.g000sha256.tdl.dto.Document
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.FoundChatMessages
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterVideo
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** PDFs, subtitles and other files newer than a chat's videos do not keep them off its first page. */
class OtherFilesHoldNothingBackTest {

    private val big = 1L shl 30

    private val telegram = FakeTelegram()

    /** The document searches asked, as their limits; the video searches, counted. */
    private val documentLimits = mutableListOf<Int>()
    private var videoSearches = 0

    @After
    fun tearDown() = telegram.uninstall()

    private fun message(id: Long, name: String, mime: String) = Message(
        id = id, senderId = MessageSenderUser(1), receiverId = null, chatId = 5L, sendingState = null,
        schedulingState = null, isOutgoing = false, isPinned = false, isFromOffline = false, canBeSaved = true,
        hasTimestampedMedia = false, isChannelPost = true, isPaidStarSuggestedPost = false,
        isPaidGramSuggestedPost = false, containsUnreadMention = false, containsUnreadPollVotes = false,
        date = id.toInt(), editDate = 0, forwardInfo = null, importInfo = null, interactionInfo = null,
        unreadReactions = emptyArray(), factCheck = null, suggestedPostInfo = null, replyTo = null,
        topicId = null, selfDestructType = null, selfDestructIn = 0.0, autoDeleteIn = 0.0, viaBotUserId = 0,
        guestBotCallerId = null, senderBusinessBotUserId = 0, senderBoostCount = 0, senderTag = "",
        paidMessageStarCount = 0, authorSignature = "", mediaAlbumId = 0, effectId = 0, restrictionInfo = null,
        summaryLanguageCode = "",
        content = MessageDocument(
            Document(name, mime, null, null, TdFile(id.toInt(), big, big, LocalFile("", true, true, false, false, 0, 0, 0), RemoteFile("", "", false, true, big))),
            FormattedText("", emptyArray()),
        ),
        ephemeralContent = null, replyMarkup = null, ephemeralMessageId = 0, chatInstance = 0,
    )

    private fun video(id: Long) = message(id, "Harbour.Walk.$id.1080p.mkv", "video/x-matroska")

    private fun pdf(id: Long) = message(id, "Notes.$id.pdf", "application/pdf")

    /** A chat answering its searches from [videos] and [files], newest first; [floodAt] is the document search that is refused. */
    private fun chat(videos: List<Message>, files: List<Message>, floodAt: Int = 0) {
        telegram.answering = { method, args ->
            if (method != "searchChatMessages") {
                null
            } else {
                val from = args[4] as Long
                val limit = args[6] as Int
                val all = when (args[7]) {
                    is SearchMessagesFilterVideo -> videos.also { videoSearches++ }
                    is SearchMessagesFilterDocument -> files.also { documentLimits += limit }
                    else -> emptyList()
                }
                if (args[7] is SearchMessagesFilterDocument && documentLimits.size == floodAt) error("FLOOD_WAIT_20")
                val older = all.filter { from == 0L || it.id < from }.sortedByDescending { it.id }
                val page = older.take(limit)
                val next = if (older.size > page.size) page.last().id else 0L
                FoundChatMessages(all.size, page.toTypedArray(), next)
            }
        }
        telegram.install()
    }

    private val videos = (1L..200L).map(::video)

    private fun firstPage(size: Int = ChatRepository.PAGE_SIZE) = runBlocking { ChatRepository(telegram.client).mediaPage(5L, pageSize = size) }

    @Test
    fun `120 PDFs in front leave Home's first read with videos`() {
        chat(videos, (201L..320L).map(::pdf))
        val page = firstPage(50)
        assertTrue(page.items.isNotEmpty())
        assertEquals(200L, page.items.first().messageId)
        // 50 and one more of 100, beside the one video search.
        assertEquals(listOf(50, 100), documentLimits)
        assertEquals(1, videoSearches)
    }

    @Test
    fun `400 PDFs in front are read through, four times more`() {
        chat(videos, (201L..600L).map(::pdf))
        assertEquals((161L..200L).reversed().toList(), firstPage().items.map { it.messageId })
        assertEquals(listOf(40, 100, 100, 100, 100), documentLimits)
    }

    @Test
    fun `it stops at five more and lists nothing out of order`() {
        chat(videos, (201L..2200L).map(::pdf))
        val page = firstPage()
        assertTrue(page.items.isEmpty())
        assertEquals(6, documentLimits.size)
        // The next page goes on from where the files were left.
        assertEquals(1661L, page.cursors.document)
    }

    @Test
    fun `a chat with few other files asks three searches as before`() {
        chat(videos, listOf(pdf(201), pdf(150)))
        assertEquals(40, firstPage().items.size)
        assertEquals(listOf(40), documentLimits)
    }

    @Test
    fun `videos posted as files are not read on past`() {
        chat(videos, (201L..400L).map(::video))
        assertEquals(400L, firstPage().items.first().messageId)
        assertEquals(listOf(40), documentLimits)
    }

    @Test
    fun `a flood wait ends the reading at once`() {
        chat(videos, (201L..600L).map(::pdf), floodAt = 3)
        val page = firstPage()
        assertEquals(3, documentLimits.size)
        assertTrue(page.items.isEmpty())
        assertEquals(461L, page.cursors.document)
    }
}
