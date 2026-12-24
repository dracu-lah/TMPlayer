package com.tmplayer.data

import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageContent
import dev.g000sha256.tdl.dto.MessagePoll
import dev.g000sha256.tdl.dto.MessageRichMessage
import dev.g000sha256.tdl.dto.MessageSelfDestructTypeImmediately
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.MessageUnsupported
import dev.g000sha256.tdl.dto.PageBlock
import dev.g000sha256.tdl.dto.PageBlockCollage
import dev.g000sha256.tdl.dto.PageBlockDetails
import dev.g000sha256.tdl.dto.PageBlockList
import dev.g000sha256.tdl.dto.PageBlockListItem
import dev.g000sha256.tdl.dto.PageBlockVideo
import dev.g000sha256.tdl.dto.Poll
import dev.g000sha256.tdl.dto.PollMedia
import dev.g000sha256.tdl.dto.PollMediaVideo
import dev.g000sha256.tdl.dto.PollOption
import dev.g000sha256.tdl.dto.PollTypeRegular
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.RichMessage
import dev.g000sha256.tdl.dto.RichTextPlain
import dev.g000sha256.tdl.dto.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A rich message (up to 50 media in one post) and a poll can carry videos. The first one is listed
 * like any other video, with the same saving rules; a kind nobody knows is skipped.
 */
class RichAndPollVideoTest {

    private fun file(id: Int) = File(id, 1_000_000, 1_000_000, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$id", "u$id", false, true, 1_000_000))

    private fun message(content: MessageContent, canBeSaved: Boolean = true, timer: Boolean = false) = Message(
        id = 9, senderId = MessageSenderUser(1), receiverId = null, chatId = 7, sendingState = null, schedulingState = null,
        isOutgoing = false, isPinned = false, isFromOffline = false, canBeSaved = canBeSaved, hasTimestampedMedia = false,
        isChannelPost = true, isPaidStarSuggestedPost = false, isPaidGramSuggestedPost = false, containsUnreadMention = false,
        containsUnreadPollVotes = false, date = 1_700_000_000, editDate = 0, forwardInfo = null, importInfo = null,
        interactionInfo = null, unreadReactions = emptyArray(), factCheck = null, suggestedPostInfo = null, replyTo = null,
        topicId = null, selfDestructType = if (timer) MessageSelfDestructTypeImmediately() else null, selfDestructIn = 0.0,
        autoDeleteIn = 0.0, viaBotUserId = 0, guestBotCallerId = null, senderBusinessBotUserId = 0, senderBoostCount = 0,
        senderTag = "", paidMessageStarCount = 0, authorSignature = "", mediaAlbumId = 0, effectId = 0, restrictionInfo = null,
        summaryLanguageCode = "", content = content, ephemeralContent = null, replyMarkup = null, ephemeralMessageId = 0,
        chatInstance = 0,
    )

    private fun video(id: Int, name: String = "Clip$id.mp4") = Video(60, 1280, 720, name, "video/mp4", false, true, null, null, file(id))

    private fun block(id: Int) = PageBlockVideo(video(id), null, false, false, false)

    private fun rich(vararg blocks: PageBlock) = MessageRichMessage(RichMessage(arrayOf(*blocks), false, true))

    private fun media(id: Int) = PollMediaVideo(video(id), emptyArray(), emptyArray(), null, 0)

    private fun poll(media: PollMedia?, vararg options: PollMedia?): MessagePoll {
        val text = FormattedText("Which one?", emptyArray())
        val list = options.mapIndexed { i, m -> PollOption("$i", text, m, 0, 0, emptyArray(), false, false, null, 0) }
        val poll = Poll(
            1, text, list.toTypedArray(), 0, emptyArray(), false, false, true, false, false, false,
            emptyArray(), IntArray(0), PollTypeRegular(), 0, 0, false, null,
        )
        return MessagePoll(poll, FormattedText("", emptyArray()), media, false)
    }

    private fun map(message: Message) = MediaMapper.fromMessage(message, chatProtected = false, chatSensitive = false)

    @Test
    fun `a rich message with one video or three lists the first`() {
        assertEquals(11, map(message(rich(block(11))))!!.fileId)
        assertEquals(11, map(message(rich(block(11), block(12), block(13))))!!.fileId)
        assertEquals("Clip11.mp4", map(message(rich(block(11))))!!.fileName)
        assertTrue(MediaMapper.isVideoContent(rich(block(11))))
    }

    @Test
    fun `a video nested inside other blocks is found, in reading order`() {
        val list = PageBlockList(arrayOf(PageBlockListItem("1", arrayOf(block(21)), false, false, 0, "")))
        val details = PageBlockDetails(RichTextPlain("more"), arrayOf(PageBlockCollage(arrayOf(list), null)), false)
        assertEquals(21, map(message(rich(details, block(22))))!!.fileId)
    }

    @Test
    fun `a rich message with no video is not listed`() {
        assertNull(map(message(rich())))
        assertNull(map(message(rich(PageBlockVideo(null, null, false, false, false)))))
        assertNull(map(message(rich(PageBlockCollage(emptyArray(), null)))))
        assertFalse(MediaMapper.isVideoContent(rich()))
    }

    @Test
    fun `blocks nested without end are cut off rather than followed`() {
        var deep: PageBlock = block(31)
        repeat(5_000) { deep = PageBlockCollage(arrayOf(deep), null) }
        assertNull(map(message(rich(deep))))
    }

    @Test
    fun `a poll's video is listed, the question's before an option's`() {
        assertEquals(41, map(message(poll(media(41), media(42))))!!.fileId)
        assertEquals(42, map(message(poll(null, null, media(42), media(43))))!!.fileId)
        assertNull(map(message(poll(null, null))))
        assertTrue(MediaMapper.isVideoContent(poll(null, media(42))))
        assertFalse(MediaMapper.isVideoContent(poll(null, null)))
    }

    @Test
    fun `protection and timers apply as to any video`() {
        for (content in listOf(rich(block(51)), poll(media(51)))) {
            assertFalse(map(message(content, canBeSaved = false))!!.canBeSaved)
            assertFalse(MediaMapper.fromMessage(message(content), chatProtected = true, chatSensitive = false)!!.canBeSaved)
            assertNull(map(message(content, timer = true)))
        }
    }

    @Test
    fun `an unknown kind of message is skipped`() {
        assertNull(map(message(MessageUnsupported())))
        assertFalse(MediaMapper.isVideoContent(MessageUnsupported()))
    }
}
