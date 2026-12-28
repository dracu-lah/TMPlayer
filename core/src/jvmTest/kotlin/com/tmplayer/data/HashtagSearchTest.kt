package com.tmplayer.data

import dev.g000sha256.tdl.dto.Chat
import dev.g000sha256.tdl.dto.ChatPosition
import dev.g000sha256.tdl.dto.ChatTypeSupergroup
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.FoundChatMessages
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageContent
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.Messages
import dev.g000sha256.tdl.dto.Photo
import dev.g000sha256.tdl.dto.PhotoSize
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.Video
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A hashtag search finds every video it should, on made-up posts: Telegram's answer is real messages
 * through the real [ChatRepository] and [ChatSearchRun], TDLib's client alone stood in for ([FakeTelegram]).
 */
class HashtagSearchTest {

    private val chat = 7L
    private val tag = "#harbour"

    private fun file(id: Int) = File(id, 900_000_000, 900_000_000, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$id", "u$id", false, true, 900_000_000))

    private fun message(id: Long, album: Long, content: MessageContent) = Message(
        id = id, senderId = MessageSenderUser(1), receiverId = null, chatId = chat, sendingState = null, schedulingState = null,
        isOutgoing = false, isPinned = false, isFromOffline = false, canBeSaved = true, hasTimestampedMedia = false,
        isChannelPost = true, isPaidStarSuggestedPost = false, isPaidGramSuggestedPost = false, containsUnreadMention = false,
        containsUnreadPollVotes = false, date = 1_700_000_000, editDate = 0, forwardInfo = null, importInfo = null,
        interactionInfo = null, unreadReactions = emptyArray(), factCheck = null, suggestedPostInfo = null, replyTo = null,
        topicId = null, selfDestructType = null, selfDestructIn = 0.0, autoDeleteIn = 0.0, viaBotUserId = 0,
        guestBotCallerId = null, senderBusinessBotUserId = 0, senderBoostCount = 0, senderTag = "", paidMessageStarCount = 0,
        authorSignature = "", mediaAlbumId = album, effectId = 0, restrictionInfo = null, summaryLanguageCode = "",
        content = content, ephemeralContent = null, replyMarkup = null, ephemeralMessageId = 0, chatInstance = 0,
    )

    private fun text(s: String) = FormattedText(s, emptyArray())

    private fun video(id: Long, caption: String, album: Long = 0) = message(
        id, album,
        MessageVideo(Video(60, 1920, 1080, "Clip $id.mkv", "video/x-matroska", false, true, null, null, file(id.toInt())), emptyArray(), emptyArray(), null, 0, text(caption), false, false, false),
    )

    private fun photo(id: Long, caption: String, album: Long = 0) = message(
        id, album, MessagePhoto(Photo(false, null, arrayOf(PhotoSize("x", file(id.toInt()), 800, 1200, IntArray(0)))), null, text(caption), false, false, false),
    )

    /** [posts] as Telegram searches them: every word of the query is a word of the caption, tags included. */
    private inner class Posts(posts: List<Message>) {
        val newestFirst = posts.sortedByDescending { it.id }
        val telegram = FakeTelegram().apply { answering = ::answer }

        private fun captionOf(m: Message) = (m.content as? MessageVideo)?.caption?.text ?: (m.content as? MessagePhoto)?.caption?.text.orEmpty()

        private fun answer(method: String, args: Array<Any?>): Any? = when (method) {
            "getChat" -> td
            "searchChatMessages" -> {
                val words = (args[2] as String).lowercase().split(' ')
                val from = args[4] as Long
                val limit = args[6] as Int
                val kind = args[7]!!::class.simpleName!!
                val hits = newestFirst.filter { m ->
                    (from == 0L || m.id < from) && kind.endsWith(m.content::class.simpleName!!.removePrefix("Message")) &&
                        captionOf(m).lowercase().split(Regex("\\s+")).let { said -> words.all { w -> said.any { it == w || it == "#$w" } } }
                }
                FoundChatMessages(hits.size, hits.take(limit).toTypedArray(), if (hits.size > limit) hits[limit - 1].id else 0L)
            }
            "getChatHistory" -> {
                val from = args[1] as Long
                val offset = args[2] as Int
                val limit = args[3] as Int
                val at = if (from == 0L) 0 else newestFirst.indexOfFirst { it.id < from }.let { if (it < 0) newestFirst.size else it }
                val start = (at + offset).coerceAtLeast(0)
                val page = newestFirst.subList(start.coerceAtMost(newestFirst.size), (start + limit).coerceAtMost(newestFirst.size))
                Messages(page.size, page.toTypedArray())
            }
            else -> null
        }

        /** Only what a search reads of a chat: `Chat` takes 45 arguments. */
        private val td: Chat by lazy {
            val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
            val made = unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Chat::class.java) as Chat
            fun set(name: String, value: Any) = Chat::class.java.getDeclaredField(name).apply { isAccessible = true }.set(made, value)
            set("id", chat)
            set("type", ChatTypeSupergroup(7, true))
            set("title", "Harbour")
            set("positions", emptyArray<ChatPosition>())
            made
        }
    }

    private fun <T> asked(posts: List<Message>, block: suspend (ChatRepository, FakeTelegram) -> T): T {
        val served = Posts(posts)
        served.telegram.install()
        return try {
            runBlocking { block(ChatRepository(served.telegram.client), served.telegram) }
        } finally {
            served.telegram.uninstall()
        }
    }

    /** What a search of the chat came to, scrolled to its end. */
    private class Read(val first: Int, val end: Int, val pages: Int, val emptyPages: Int, val history: Int)

    private fun inChat(posts: List<Message>): Read = asked(posts) { repo, telegram ->
        val source = object : ChatSearchSource {
            override suspend fun search(query: String, cursors: MediaCursors, limit: Int) = repo.chatPage(chat, cursors, query, limit)
            override suspend fun history(fromMessageId: Long, limit: Int, onlyLocal: Boolean) = repo.historyPage(chat, fromMessageId, limit, onlyLocal)
            override suspend fun online() = true
        }
        val run = ChatSearchRun(source, tag, emptyList(), chat)
        var answer = run.first()
        val first = answer.items.size
        var pages = 1
        var empty = 0
        while (!answer.endReached && pages < 2_000) {
            val before = answer.items.size
            answer = run.more()
            pages++
            if (answer.items.size == before) empty++
        }
        Read(first, answer.items.size, pages, empty, telegram.calls.count { it == "getChatHistory" })
    }

    /** Six hundred posts newer than every hit, so the newest 500 the history half reads hold none of them. */
    private fun newer() = (1L..600L).map { photo(10_000 + it, "Good morning") }

    // The five below failed before private/plans/search-captions-2026-12-28.md.

    /** Today 7 of 1,359, 21 of the 28 pages adding nothing: `MediaText.captionOf` cuts a line of tags, and `ChatSearch.rank` then drops the video Telegram found by it. */
    @Test
    fun aTagOnALineOfItsOwnUnderTheVideoFindsEveryVideo() {
        val read = inChat((1L..POSTS).map { video(it, if (it % 194 == 0L) "Quiet evening $tag" else "Quiet evening\n$tag #boats") } + newer())
        assertEquals(POSTS.toInt(), read.end)
        assertTrue(read.first >= ChatSearch.PAGE, "first ${read.first}")
        assertEquals(0, read.emptyPages)
    }

    /** Today 6 of 1,359 and the end: six albums of the fifty photos found are read, the rest never. */
    @Test
    fun aTagOnAnAlbumsPictureFindsEveryAlbum() = everyAlbum { "Quiet evening $tag" }

    /** Today none: the picture's caption is nothing but the tag, which reads as no caption. */
    @Test
    fun aPictureThatSaysOnlyTheTagFindsItsAlbum() = everyAlbum { tag }

    private fun everyAlbum(caption: (Long) -> String) {
        val read = inChat((1L..POSTS).flatMap { listOf(photo(it * 2, caption(it), it), video(it * 2 + 1, "", it)) } + newer())
        assertEquals(POSTS.toInt(), read.end)
        // Seven calls at most of the history half, and never more than six albums a page.
        assertTrue(read.history <= 7 + read.pages * AlbumPosts.ALBUMS_PER_PAGE, "${read.history} history calls in ${read.pages} pages")
    }

    /** Today 6: the search across chats reads six albums of the thirty photos found. */
    @Test
    fun acrossChatsNoPictureFoundIsLeftUnread() {
        val posts = (1L..20L).flatMap { listOf(photo(it * 2, "Quiet evening $tag", it), video(it * 2 + 1, "", it)) }
        assertEquals(20, readAcross(posts))
    }

    /** Today 30: a chat gives its newest thirty and scrolling on never asks it for more. */
    @Test
    fun acrossChatsScrollingOnReadsAChatToItsEnd() = assertEquals(200, readAcross((1L..200L).map { video(it, "Quiet evening $tag") }))

    /** One chat of the search across chats, page after page to its end. */
    private fun readAcross(posts: List<Message>): Int = asked(posts) { repo, _ ->
        val found = HashSet<Long>()
        var from = MediaCursors()
        for (read in 1..1_000) {
            val page = repo.searchAddedChat(tag, chat, from = from) ?: break
            found += page.items.map { it.messageId }
            from = page.next ?: break
        }
        found.size
    }

    private companion object {
        const val POSTS = 1_359L
    }
}
