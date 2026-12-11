package com.tmplayer.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.tmplayer.data.Failures
import com.tmplayer.data.Td
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.valueOrNull
import com.tmplayer.platform.Background
import com.tmplayer.platform.JobFailures
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.Chat
import dev.g000sha256.tdl.dto.ChatListArchive
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageReplyToMessage
import dev.g000sha256.tdl.dto.MessageSender
import dev.g000sha256.tdl.dto.MessageSenderChat
import dev.g000sha256.tdl.dto.MessageSenderUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debug and preview builds only: dumps the last messages of the named chats, and saves their
 * photos, image and text documents (screenshots, logs) beside them, for reading user reports off
 * a device. Declared only in the debug and preview manifests and compiled only into those builds
 * (`src/dev`), so a release has no trace of it.
 *
 * `adb shell am broadcast -n <pkg>/com.tmplayer.dev.ChatDumpReceiver -a com.tmplayer.DUMP_CHATS
 * --es chats '@name,Exact title' [--ei count 300] [--ei videoMb 0]`, then pull `files/dump/chats`
 * through [ChatDumpProvider] and remove it from the phone with `--ez clear true`. It holds other
 * people's messages, so it stays in the app's internal folder, never the shared external one. See
 * docs/BUILDING.md, "Chats dump".
 *
 * Read only. It calls getChatHistory, getUser, getChat, the chat searches and downloadFile, none
 * of which tells Telegram anything was seen: never openChat or viewMessages (those mark messages
 * read), and nothing that sends, reacts, joins or leaves. Runs under [DumpService] in the
 * foreground. Guarded by the DUMP permission, which the adb shell holds and no ordinary app does.
 */
class ChatDumpReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        DumpService.launch(context.applicationContext, intent) { app -> start(app, intent) {} }
    }

    private class Request(val chats: List<String>, val count: Int, val videoBytes: Long, val clear: Boolean)

    private class Dump(private val context: Context, private val request: Request) {

        private val senders = HashMap<Long, String>()
        private var me = 0L

        suspend fun run() {
            val dir = DumpFiles.privateDir(context, DIR)
            if (request.clear) {
                val removed = dir.deleteRecursively()
                Log.i(TAG, "chats cleared: $removed")
                return
            }
            DumpFiles.clearUnfinished(dir)
            if (request.chats.isEmpty()) {
                Log.w(TAG, "no chats named (--es chats '@name,Exact title'); nothing dumped")
                DumpFiles.writeAtomically(File(dir, "done"), "failed: no chats named\n")
                return
            }
            val session = withTimeoutOrNull(SIGN_IN_WAIT_MS) { Td.awaitAuthorizedSession() }
            if (session == null) {
                Log.w(TAG, "not signed in after ${SIGN_IN_WAIT_MS / 1000} s; nothing dumped")
                DumpFiles.writeAtomically(File(dir, "done"), "failed: not signed in\n")
                return
            }
            val client = session.client
            me = client.getMe().valueOrNull?.id ?: 0L
            Log.i(TAG, "chats start: ${request.chats.size} asked, count=${request.count}")
            val summary = StringBuilder("TMPlayer chats dump, count=${request.count}, videoMb=${request.videoBytes / MB}\n\n")
            summary.append("query\tchat\tid\ttype\tmessages\tsaved\tfile\n")
            val slugs = HashSet<String>()
            var found = 0
            for ((index, query) in request.chats.withIndex()) {
                val chat = resolve(client, query)
                if (chat == null) {
                    summary.append("$query\tNOT FOUND\n")
                    Log.w(TAG, "chat ${index + 1}/${request.chats.size}: not found")
                    continue
                }
                found++
                var slug = ChatDump.slug(chat.title, chat.id)
                if (!slugs.add(slug)) slug = "$slug-${chat.id.toString().trimStart('-')}".also { slugs.add(it) }
                val (messages, complete) = history(client, chat.id)
                val rows = JSONArray()
                var saved = 0
                // Oldest first, the order a conversation is read in.
                for (message in messages.asReversed()) {
                    val row = row(client, chat, message, dir, slug)
                    if (row.saved != null) saved++
                    rows.put(ChatDump.json(row))
                }
                val out = JSONObject()
                    .put("query", query)
                    .put("chat", JSONObject().put("id", chat.id).put("title", chat.title).put("type", chat.type.javaClass.simpleName.removePrefix("ChatType")))
                    .put("complete", complete)
                    .put("messages", rows)
                DumpFiles.writeAtomically(File(dir, "$slug.json"), out.toString(1))
                summary.append("$query\t${clean(chat.title)}\t${chat.id}\t${chat.type.javaClass.simpleName}\t${messages.size}\t$saved\t$slug.json\n")
                Log.i(TAG, "chat ${index + 1}/${request.chats.size}: messages=${messages.size} saved=$saved complete=$complete")
            }
            DumpFiles.writeAtomically(File(dir, "summary.txt"), summary.toString())
            DumpFiles.writeAtomically(File(dir, "done"), "ok asked=${request.chats.size} found=$found\n")
            Log.i(TAG, "chats done: asked=${request.chats.size} found=$found")
        }

        /**
         * `@name` through Telegram's username lookup; a title through the chat search on the
         * device, then on the server, then the main and archived lists, matched whole, any case;
         * `~text` matches a title holding those letters and digits, styled letters folded, the rest ignored.
         */
        private suspend fun resolve(client: TdlClient, query: String): Chat? {
            if (query.startsWith("@")) return client.searchPublicChat(query.removePrefix("@")).valueOrNull
            val loose = query.startsWith("~")
            val wanted = if (loose) ChatDump.letters(query) else ChatDump.title(query)
            if (wanted.isEmpty()) return null
            val search = query.removePrefix("~")
            suspend fun match(ids: LongArray?): Chat? {
                for (id in ids ?: return null) {
                    val chat = client.getChat(id).valueOrNull ?: continue
                    if (if (loose) wanted in ChatDump.letters(chat.title) else ChatDump.title(chat.title) == wanted) return chat
                }
                return null
            }
            match(client.searchChats(search, null, SEARCH_LIMIT).valueOrNull?.chatIds)?.let { return it }
            match(client.searchChatsOnServer(search, null, SEARCH_LIMIT).valueOrNull?.chatIds)?.let { return it }
            for (list in listOf(ChatListMain(), ChatListArchive())) {
                match(client.getChats(list, LIST_LIMIT).valueOrNull?.chatIds)?.let { return it }
            }
            return null
        }

        /**
         * Up to [Request.count] messages, newest first, and whether the start of the chat was
         * reached. A chat nobody opened can answer a page with nothing at first while TDLib
         * fetches it, so a few empty pages in a row are the end, not one.
         */
        private suspend fun history(client: TdlClient, chatId: Long): Pair<List<Message>, Boolean> {
            val seen = HashSet<Long>()
            val out = ArrayList<Message>()
            var from = 0L
            var empty = 0
            while (out.size < request.count) {
                val page = page(client, chatId, from, minOf(PAGE, request.count - out.size)) ?: return out to false
                val fresh = page.filter { seen.add(it.id) }
                if (fresh.isEmpty()) {
                    if (++empty >= MAX_EMPTY_PAGES) return out to true
                    delay(EMPTY_PAGE_WAIT_MS)
                    continue
                }
                empty = 0
                out += fresh
                from = fresh.minOf { it.id }
            }
            return out to false
        }

        /** One page of history, a FLOOD_WAIT waited out here, other failures tried twice more. */
        private suspend fun page(client: TdlClient, chatId: Long, from: Long, limit: Int): List<Message>? {
            var tries = 0
            while (true) {
                when (val result = client.getChatHistory(chatId, from, 0, limit, false)) {
                    is TdlResult.Success -> return result.result.messages.filterNotNull()
                    is TdlResult.Failure -> {
                        tries++
                        val wait = Failures.floodWaitSeconds(result.message)
                        Log.w(TAG, "history failed (TDLib ${result.code}: ${result.message.take(120)}), try $tries")
                        if (tries >= MAX_TRIES || (wait != null && wait > MAX_FLOOD_S)) return null
                        delay(if (wait != null) wait * 1000L + 500L else 2_000L * tries)
                    }
                }
            }
        }

        private suspend fun row(client: TdlClient, chat: Chat, message: Message, dir: File, slug: String): ChatDump.Row {
            val content = runCatching { ChatDump.content(message.content) }.getOrElse { ChatDump.Content("unreadable", "") }
            val reply = message.replyTo as? MessageReplyToMessage
            val (saved, note) = save(client, content.download, dir, slug, message.id)
            return ChatDump.Row(
                id = message.id,
                date = message.date,
                editDate = message.editDate,
                outgoing = message.isOutgoing,
                sender = sender(client, message.senderId),
                senderId = when (val sender = message.senderId) {
                    is MessageSenderUser -> sender.userId
                    is MessageSenderChat -> sender.chatId
                    else -> 0L
                },
                replyTo = reply?.messageId ?: 0L,
                replyChat = reply?.chatId?.takeIf { it != 0L && it != chat.id } ?: 0L,
                replyQuote = reply?.quote?.text?.text.orEmpty(),
                forwarded = message.forwardInfo != null,
                albumId = message.mediaAlbumId,
                content = content,
                saved = saved,
                note = note,
            )
        }

        /** A user's name with their @username, "(me)" for the signed-in account; a chat's title. */
        private suspend fun sender(client: TdlClient, sender: MessageSender?): String = when (sender) {
            is MessageSenderUser -> senders.getOrPut(sender.userId) {
                val user = client.getUser(sender.userId).valueOrNull
                val name = listOfNotNull(user?.firstName, user?.lastName).joinToString(" ").trim()
                val handle = user?.usernames?.activeUsernames?.firstOrNull()?.let { " @$it" }.orEmpty()
                (name.ifEmpty { "user ${sender.userId}" } + handle + if (sender.userId == me) " (me)" else "")
            }
            is MessageSenderChat -> senders.getOrPut(sender.chatId) {
                client.getChat(sender.chatId).valueOrNull?.title ?: "chat ${sender.chatId}"
            }
            else -> ""
        }

        /** Downloads [download] and copies it beside the dump; the saved name, or why not. */
        private suspend fun save(client: TdlClient, download: ChatDump.Download?, dir: File, slug: String, messageId: Long): Pair<String?, String?> {
            download ?: return null to null
            val limit = if (download.video) request.videoBytes else MAX_IMAGE_BYTES
            if (limit <= 0L) return null to null
            if (download.sizeBytes > limit) return null to "not saved: ${download.sizeBytes / MB} MB, over ${limit / MB} MB"
            val result = withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) { client.downloadFile(download.fileId, PRIORITY, 0, 0, true) }
                ?: return null to "not saved: download timed out"
            val file = when (result) {
                is TdlResult.Success -> result.result
                is TdlResult.Failure -> return null to "not saved: TDLib ${result.code} ${result.message.take(80)}"
            }
            val local = file.local.path.takeIf { file.local.isDownloadingCompleted && it.isNotEmpty() }
                ?: return null to "not saved: download did not complete"
            val name = ChatDump.savedName(slug, messageId, download.extension)
            return runCatchingCancellable {
                val temp = File(dir, "$name.tmp")
                File(local).copyTo(temp, overwrite = true)
                DumpFiles.moveInto(temp, File(dir, name))
                name
            }.fold({ it to null }, { null to "not saved: ${it.javaClass.simpleName}" })
        }

        private fun clean(title: String): String = title.replace(Regex("[\\t\\r\\n]+"), " ")
    }

    companion object {
        const val ACTION = "com.tmplayer.DUMP_CHATS"
        private const val DIR = "chats"
        private const val TAG = NameDumpReceiver.TAG
        private const val DEFAULT_COUNT = 300
        private const val MAX_COUNT = 3_000
        private const val MAX_CHATS = 40
        private const val PAGE = 100
        private const val MAX_EMPTY_PAGES = 3
        private const val EMPTY_PAGE_WAIT_MS = 1_500L
        private const val MAX_TRIES = 3
        private const val MAX_FLOOD_S = 300
        private const val SEARCH_LIMIT = 50
        private const val LIST_LIMIT = 2_000
        private const val PRIORITY = 1
        private const val MB = 1024L * 1024L
        private const val MAX_IMAGE_BYTES = 30 * MB
        private const val MAX_VIDEO_MB = 500
        private const val DOWNLOAD_TIMEOUT_MS = 120_000L
        private const val SIGN_IN_WAIT_MS = 120_000L
        private const val WAKE_MS = 60 * 60 * 1000L

        private val running = AtomicBoolean(false)

        /**
         * Starts a dump of the chats [intent]'s extras name on the app-wide scope, unless one is
         * running already: then it does nothing and answers false. [finished] is called once it is over.
         */
        fun start(app: Context, intent: Intent?, finished: () -> Unit): Boolean {
            val request = Request(
                chats = intent?.getStringExtra("chats")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.take(MAX_CHATS).orEmpty(),
                count = (intent?.getIntExtra("count", DEFAULT_COUNT) ?: DEFAULT_COUNT).coerceIn(1, MAX_COUNT),
                videoBytes = (intent?.getIntExtra("videoMb", 0) ?: 0).coerceIn(0, MAX_VIDEO_MB) * MB,
                clear = intent?.getBooleanExtra("clear", false) ?: false,
            )
            if (!running.compareAndSet(false, true)) {
                Log.w(TAG, "a chats dump is already running; ignored")
                return false
            }
            Background.scope.launch {
                // The wake lock keeps the CPU on with the screen off.
                val lock = runCatching {
                    (app.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tmplayer:chatdump")
                        ?.apply { acquire(WAKE_MS) }
                }.getOrNull()
                try {
                    Dump(app, request).run()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    JobFailures.handle("ChatDump", e)
                    val _ = runCatching { DumpFiles.writeAtomically(File(DumpFiles.privateDir(app, DIR), "done"), "failed: ${e.javaClass.simpleName}\n") }
                } finally {
                    val _ = runCatching { if (lock?.isHeld == true) lock.release() }
                    running.set(false)
                    val _ = runCatching { finished() }
                }
            }
            return true
        }
    }
}
