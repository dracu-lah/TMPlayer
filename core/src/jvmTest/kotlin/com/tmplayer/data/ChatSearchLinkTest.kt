package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A post link typed into one chat's search box (a group report, 11-15 to 12-04: pasting a post link
 * found nothing, since the box tidied the link away to an empty word): it opens that post's video
 * when it is in this chat, through the read-only link lookup, and says so when it is not.
 */
class ChatSearchLinkTest {

    private val channel = 2_055_810_877L
    private val chatId = -(1_000_000_000_000L + channel)
    private val link = "https://t.me/c/$channel/67302"

    private fun video(chat: Long, serverId: Long, topic: Int = 0, caption: String = "") = MediaItem(
        chatId = chat, messageId = serverId shl 20, fileId = 1, title = "[title]", sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000,
        fileName = "[title].mp4", caption = caption, topicId = topic,
    )

    /** Counts what was asked; the lookup answers [answer] or throws [failure]. */
    private class Source(
        var answer: ResolvedPost? = null,
        var failure: Exception? = null,
        var online: Boolean = true,
    ) : ChatSearchSource {
        var searches = 0
        var histories = 0
        var lookups = 0
        override suspend fun search(query: String, cursors: MediaCursors, limit: Int): MediaPage {
            searches++
            return MediaPage(emptyList(), cursors, true)
        }

        override suspend fun history(fromMessageId: Long, limit: Int, onlyLocal: Boolean): ChatHistoryPage {
            histories++
            return ChatHistoryPage(emptyList(), 0, 0)
        }

        override suspend fun online() = online
        override suspend fun post(link: TgLink.Post): ResolvedPost? {
            lookups++
            failure?.let { throw it }
            return answer
        }
    }

    private fun run(typed: String, known: List<MediaItem> = emptyList(), source: Source = Source(), topic: Int = 0) =
        ChatSearchRun(source, typed, known, chatId, topic) to source

    @Test
    fun `a post link is read, words and other links are not`() {
        assertEquals(67302L, ChatSearch.linkIn(link)?.messageId)
        assertEquals(67302L, ChatSearch.linkIn("  t.me/c/$channel/67302  ")?.messageId)
        assertNotNull(ChatSearch.linkIn("https://t.me/somechannel/12"))
        assertNull(ChatSearch.linkIn("resident evil"))
        assertNull(ChatSearch.linkIn("https://t.me/+AbCdEfGhIjKl"))
        assertNull(ChatSearch.linkIn("https://t.me/somechannel"))
        assertNull(ChatSearch.linkIn("see $link now"))
    }

    @Test
    fun `a private channel link names its chat, a public one does not`() {
        assertEquals(chatId, ChatSearch.chatOf(ChatSearch.linkIn(link)!!))
        assertNull(ChatSearch.chatOf(ChatSearch.linkIn("https://t.me/somechannel/12")!!))
        assertNull(ChatSearch.chatOf(TgLink.Post(null, 0L, 5)))
        assertNull(ChatSearch.chatOf(TgLink.Post(null, 1_000_000_000_000L, 5)))
        assertNull(ChatSearch.chatOf(TgLink.Post(null, Long.MAX_VALUE, 5)))
    }

    @Test
    fun `a link finds the loaded video by Telegram's number or TDLib's`() {
        val post = ChatSearch.linkIn(link)!!
        val held = video(chatId, 67302)
        assertEquals(listOf(held), ChatSearch.byLink(listOf(video(chatId, 5), held), chatId, post))
        assertEquals(emptyList<MediaItem>(), ChatSearch.byLink(listOf(video(chatId, 67303)), chatId, post))
        // The same post number in another chat is not it.
        assertEquals(emptyList<MediaItem>(), ChatSearch.byLink(listOf(video(chatId - 1, 67302)), chatId, post))
        // A public link names no chat here, so no number is matched.
        assertEquals(emptyList<MediaItem>(), ChatSearch.byLink(listOf(held), chatId, ChatSearch.linkIn("https://t.me/somechannel/67302")!!))
        // Inside a topic only that topic's post.
        assertEquals(emptyList<MediaItem>(), ChatSearch.byLink(listOf(video(chatId, 67302, topic = 3)), chatId, post, topicId = 4))
    }

    @Test
    fun `a link to a video the chat holds lists it at once and asks Telegram nothing`() = runBlocking {
        val held = video(chatId, 67302)
        val (search, source) = run(link, known = listOf(held))
        assertEquals(listOf(held), search.local().items)
        val answer = search.first()
        assertEquals(listOf(held), answer.items)
        assertEquals(ChatSearchLink.None, answer.link)
        assertEquals(0, source.lookups + source.searches + source.histories)
    }

    @Test
    fun `a link the chat does not hold yet is looked up once, never searched as words`() = runBlocking {
        val post = video(chatId, 67302)
        val (search, source) = run(link, source = Source(answer = ResolvedPost(chatId, post)))
        val answer = search.first()
        assertEquals(listOf(post), answer.items)
        assertEquals(1, source.lookups)
        assertEquals(0, source.searches + source.histories)
        assertTrue(answer.endReached)
    }

    @Test
    fun `a link to another chat lists nothing and says so`() = runBlocking {
        val (private, privateSource) = run("https://t.me/c/999/5")
        val priv = private.first()
        assertEquals(emptyList<MediaItem>(), priv.items)
        assertEquals(ChatSearchLink.OtherChat, priv.link)
        assertEquals(0, privateSource.lookups)

        val (public, publicSource) = run("https://t.me/somechannel/5", source = Source(answer = ResolvedPost(chatId - 7, video(chatId - 7, 5))))
        val pub = public.first()
        assertEquals(emptyList<MediaItem>(), pub.items)
        assertEquals(ChatSearchLink.OtherChat, pub.link)
        assertEquals(1, publicSource.lookups)
    }

    @Test
    fun `a post that is gone, has no video or is not in a topic says not found`() = runBlocking {
        assertEquals(ChatSearchLink.NotFound, run(link, source = Source(answer = null)).first.first().link)
        assertEquals(ChatSearchLink.NotFound, run(link, source = Source(answer = ResolvedPost(0L, null))).first.first().link)
        assertEquals(ChatSearchLink.NotFound, run(link, source = Source(answer = ResolvedPost(chatId, null))).first.first().link)
        val wrongTopic = ResolvedPost(chatId, video(chatId, 67302, topic = 3))
        assertEquals(ChatSearchLink.NotFound, run(link, source = Source(answer = wrongTopic), topic = 4).first.first().link)
    }

    @Test
    fun `a failed lookup is a failure to retry, offline is said, nothing throws`() = runBlocking {
        val failed = run(link, source = Source(failure = IllegalStateException("FLOOD_WAIT_60"))).first.first()
        assertNotNull(failed.failed)
        assertEquals(emptyList<MediaItem>(), failed.items)
        val offline = run(link, source = Source(online = false))
        val answer = offline.first.first()
        assertNotNull(answer.failed)
        assertEquals(0, offline.second.lookups)
    }

    @Test
    fun `garbage in the box never throws and never asks Telegram for a link`() = runBlocking {
        val garbage = listOf(
            "", "   ", "...", "____", "https://", "t.me/", "t.me/c/", "t.me/c/abc/def", "tg://privatepost?channel=0&post=0",
            "https://t.me/c/-5/-9", "https://t.me/c/99999999999999999999/1", "\u0000\u0001", "‮evil", "🎬🎬",
            "https://t.me/c/$channel/" + "9".repeat(5_000), "x".repeat(100_000), "https://t.me/" + "a".repeat(100_000),
            "https://t.me/c/$channel/0", "https://t.me/c/$channel/9223372036854775807",
        )
        for (text in garbage) {
            val (search, source) = run(text)
            search.local()
            val answer = search.first()
            assertTrue(answer.items.size <= 1, text.take(30))
            assertTrue(source.lookups <= 1, text.take(30))
        }
    }

    @Test
    fun `a title only in the caption is matched, whatever the case, accents, dots or underscores`() {
        val named = video(chatId, 1, caption = "Réunion.Des_Héros (2021)\nNo cover text")
        val plain = MediaItem(
            chatId = chatId, messageId = 2L shl 20, fileId = 2, title = "VID_0001", sizeBytes = 1, durationSec = 60,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "VID_0001.mp4",
        )
        for (typed in listOf("reunion des heros", "RÉUNION", "des_heros 2021", "heros.reunion", "  reunion   heros ")) {
            assertEquals(listOf(named), ChatSearch.local(listOf(plain, named), chatId, typed), typed)
        }
        assertEquals(emptyList<MediaItem>(), ChatSearch.local(listOf(plain, named), chatId, "...", ))
        assertEquals(emptyList<MediaItem>(), ChatSearch.local(listOf(plain, named), chatId, "x".repeat(50_000)))
    }

    @Test
    fun `the search across chats knows a pasted link from words, so no empty Nothing found sits beside Open this post`() {
        assertTrue(GlobalSearch.isLinkOnly(link))
        assertTrue(GlobalSearch.isLinkOnly("https://t.me/+AbCdEfGhIjKl"))
        assertEquals(false, GlobalSearch.isLinkOnly("resident evil"))
        assertEquals(false, GlobalSearch.isLinkOnly("resident $link"))
        assertEquals(false, GlobalSearch.isLinkOnly(""))
        assertEquals(false, GlobalSearch.isLinkOnly("https://example.com/page"))
        assertEquals(false, GlobalSearch.isLinkOnly("https://t.me/c/$channel/" + "9".repeat(10_000)))
    }

    @Test
    fun `words with the link around them are searched as words, not opened`() = runBlocking {
        val (search, source) = run("resident evil $link")
        search.first()
        assertEquals(0, source.lookups)
        assertTrue(source.searches > 0)
    }
}
