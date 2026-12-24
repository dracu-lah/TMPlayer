package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageSenderChat
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.MessageSendOptions
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** What sending one backup to the viewer's own Saved Messages came to. */
sealed interface BackupSend {
    data object Sent : BackupSend

    /** [reason] is plain words for the viewer, never a stack trace. */
    data class Failed(val reason: String) : BackupSend
}

/** What looking for a backup on Telegram came to. */
sealed interface BackupFound {
    /** The newest backup's text, not yet read: it goes the way a picked file goes. */
    data class Text(val text: String) : BackupFound

    /** No backup there, or nobody to ask (not signed in, no line, another profile by now). */
    data object None : BackupFound

    /** There is one, and it could not be fetched; [reason] is plain words for the viewer. */
    data class Failed(val reason: String) : BackupFound
}

/** What Restore offers ([text], null: nothing) and what it has to say besides. */
class RestoreChoice(val text: String?, val failure: String?) {
    companion object {
        /**
         * The newer of the [folder]'s file and the one [saved] found. A look that failed is said
         * even when the folder has a file: that one may be older than what could not be read.
         */
        fun of(folder: String?, saved: BackupFound) = RestoreChoice(
            Backups.newer(folder, (saved as? BackupFound.Text)?.text),
            (saved as? BackupFound.Failed)?.reason,
        )
    }
}

/** One look at a time: a press while one runs does nothing, [stop] drops the one under way. */
class OneLook {
    private val state = MutableStateFlow(false)
    val running: StateFlow<Boolean> = state.asStateFlow()
    private var job: Job? = null

    fun start(scope: CoroutineScope, look: suspend CoroutineScope.() -> Unit) {
        if (job?.isActive == true) return
        state.value = true
        val started = scope.launch(start = CoroutineStart.LAZY, block = look)
        job = started
        started.invokeOnCompletion { if (job === started) state.value = false }
        started.start()
    }

    fun stop() {
        job?.cancel()
        state.value = false
    }
}

/** One document in a place a backup is sent to, as far as choosing between them needs it. */
internal class BackupCandidate(
    val date: Int,
    val id: Long,
    val name: String,
    val size: Long,
    /** Posted by this account itself. */
    val own: Boolean,
    val forwarded: Boolean,
    val sending: Boolean,
    val fetch: suspend () -> BackupFound,
)

/** Where a backup goes; Telegram's Saved Messages in the app, a fake in tests. */
fun interface BackupSender {
    suspend fun send(text: String, fileName: String): BackupSend
}

/**
 * One settings backup ([Backups]) put into the viewer's own Saved Messages as a file, for the
 * moment before signing out ("Save a backup before you sign out"): the account being left is
 * the only one it is sent for, to its own chat with itself, one file, once, by the viewer's
 * own press. It is not the sync file ([ResumeSync]): that one is replaced in place and pinned;
 * this one is a dated copy the viewer can keep or delete, and a restore reads it back (Settings,
 * About and help, Restore).
 *
 * The file is waited for until Telegram has it, because signing out destroys the upload that
 * was still under way.
 */
object SavedMessagesBackup : BackupSender {

    /** The caption the file is told apart by, a hashtag so Telegram's search finds it. */
    const val TAG = "#TMPlayerBackup"

    override suspend fun send(text: String, fileName: String): BackupSend = send(text, fileName, null)

    /**
     * [settings] given, the file goes to the private channel the viewer chose for it (HX87) when
     * only they are in it, else to Saved Messages; a channel that cannot be checked right now is
     * not a reason to keep the viewer from signing out, so Saved Messages takes it then.
     */
    suspend fun send(text: String, fileName: String, settings: SettingsStore?): BackupSend {
        // The profile signing out's own client (HX88), never another's that came up meanwhile.
        val owner = kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        val session = Td.sessionFor(owner) ?: return BackupSend.Failed(L.signoutBackupOffline)
        var folder: File? = null
        return try {
            val td = session.client
            val myId = Td.myId().takeIf { it != 0L } ?: return BackupSend.Failed(L.signoutBackupOffline)
            val saved = td.createPrivateChat(myId, false).valueOrNull?.id ?: myId
            val chat = SyncDestinations.chatForBackup(settings, myId, saved, TdChannelProbe(td))
            val dir = ResumeSync.uploadDir() ?: return BackupSend.Failed(L.signoutBackupNoFolder)
            ResumeSync.sweep(dir)
            if (!ResumeSync.hasRoomFor(dir, text.toByteArray().size.toLong())) return BackupSend.Failed(L.syncchannelNoSpace)
            folder = File(dir, "$FOLDER_PREFIX${System.currentTimeMillis()}").apply { mkdirs() }
            val local = File(folder, fileName)
            local.writeText(text)
            val caption = FormattedText("$TAG\n${L.signoutBackupCaption}", emptyArray())
            val content = InputMessageDocument(InputDocument(InputFileLocal(local.absolutePath), null, true), caption)
            val options = MessageSendOptions(null, true, false, false, false, 0L, false, null, 0L, 0, false)
            // The channel is checked once more right before the post (the reads above took time and
            // somebody may have joined); not safe or not known: Saved Messages takes it.
            val target = if (chat == saved || settings == null) chat else SyncDestinations.backupChatBeforeWrite(settings, TdChannelProbe(td), chat, saved)
            // Telegram refusing the post in the channel: Saved Messages, once, and nowhere else.
            postWithFallback(target, saved, settings) { to -> post(td, to, options, content) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w("SavedMessagesBackup", "Sending the backup failed", e)
            BackupSend.Failed(Failures.humanise(e))
        } finally {
            // Sent or not, the copy of the viewer's lists made for the upload does not stay on disk.
            folder?.deleteRecursively()
        }
    }

    /**
     * The newest backup in the viewer's own Saved Messages, and in their own sync channel when
     * backups go there ([SyncDestinations.chatForBackup]). It only reads: nothing is sent,
     * changed or deleted. The text is untrusted, like a picked file's.
     */
    suspend fun newest(settings: SettingsStore?): BackupFound {
        val owner = kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        val session = Td.sessionFor(owner) ?: return BackupFound.None
        return try {
            val td = session.client
            val myId = td.getMe().valueOrNull?.id ?: return BackupFound.None
            val saved = td.createPrivateChat(myId, false).valueOrNull?.id ?: myId
            val chat = SyncDestinations.chatForBackup(settings, myId, saved, TdChannelProbe(td))
            val places = listOf(saved, chat).distinct().map { candidates(td, it, saved, myId) }
            // A place that would not answer may hold the newest one: not the same as none there.
            if (null in places) return BackupFound.Failed(Failures.DEFAULT)
            pick(places.filterNotNull().flatten()) { Accounts.stamp == owner }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG_LOG, "Looking for a backup failed", e)
            BackupFound.Failed(Failures.humanise(e))
        }
    }

    /**
     * The newest of [found] that reads as a backup, one made by a newer version included (the
     * restore says so itself): only the account's own, not forwarded, not still sending, rightly
     * named and no bigger than a backup can be. A damaged file passes to the next older one; a
     * fetch that fails does not, or an old backup would stand in for the new one unsaid. Nothing
     * once [stillOwner] says another profile is open.
     */
    internal suspend fun pick(found: List<BackupCandidate>, stillOwner: () -> Boolean): BackupFound {
        val usable = found
            .filter { it.own && !it.forwarded && !it.sending && it.size <= MAX_READ_BYTES && isBackupName(it.name) }
            .sortedWith(compareByDescending<BackupCandidate> { it.date }.thenByDescending { it.id })
        for (candidate in usable.take(MAX_TRIED)) {
            if (!stillOwner()) return BackupFound.None
            val got = candidate.fetch()
            if (!stillOwner()) return BackupFound.None
            when (got) {
                is BackupFound.Text -> if (Backups.decode(got.text) != BackupRead.NotABackup) return got
                is BackupFound.Failed -> return got
                BackupFound.None -> Unit
            }
        }
        return BackupFound.None
    }

    private fun isBackupName(name: String) = name.startsWith("tmplayer-backup-") && name.endsWith(".json")

    /** The documents in [chat] that could be backups, or null when it could not be read. */
    private suspend fun candidates(td: TdlClient, chat: Long, saved: Long, myId: Long): List<BackupCandidate>? {
        val messages = searchThenHistory(
            search = {
                answered { td.searchChatMessages(chat, null, TAG, null, 0, 0, SEARCH_LIMIT, SearchMessagesFilterDocument()) }
                    ?.valueOrNull?.messages?.toList()
            },
            history = { answered { td.getChatHistory(chat, 0, 0, SEARCH_LIMIT, false) }?.valueOrNull?.messages?.toList() },
        ) ?: return null
        return messages.filterNotNull().mapNotNull { message ->
            val document = (message.content as? MessageDocument)?.document ?: return@mapNotNull null
            val sender = message.senderId
            BackupCandidate(
                date = message.date,
                id = message.id,
                name = document.fileName,
                size = maxOf(document.document.size, document.document.expectedSize),
                // The channel is one only its owner is in (checked above), and posts carry its name.
                own = (sender is MessageSenderUser && sender.userId == myId) ||
                    (chat != saved && sender is MessageSenderChat && sender.chatId == chat),
                forwarded = message.forwardInfo != null || message.importInfo != null,
                sending = message.sendingState != null,
                fetch = { fetch(td, document.document) },
            )
        }
    }

    /**
     * The search's messages; when it finds none or does not answer, the newest messages (not
     * indexed yet). Null, for both, is "could not ask": only when neither answered.
     */
    internal suspend fun <T> searchThenHistory(search: suspend () -> List<T>?, history: suspend () -> List<T>?): List<T>? {
        val searched = search()
        return if (!searched.isNullOrEmpty()) searched else history() ?: searched
    }

    /** The file's text, TDLib's kept copy first, then fetched; as [ResumeSync] reads its own. */
    private suspend fun fetch(td: TdlClient, file: TdFile): BackupFound {
        if (file.local?.isDownloadingCompleted == true) {
            val kept = answered { td.readFilePart(file.id, 0, 0) }
            kept?.valueOrNull?.data?.let { return text(it) }
            if (Failures.isOutsideCache(kept?.errorMessage)) {
                OutsideCacheRead.fromDisk(td, file.id, MAX_READ_BYTES)?.let { return text(it) }
            }
        }
        val got = answered { td.downloadFile(file.id, DOWNLOAD_PRIORITY, 0, 0, true) }
            ?: return BackupFound.Failed(Failures.DEFAULT)
        if (got !is TdlResult.Success) return BackupFound.Failed(Failures.humanise(got.errorMessage ?: "download"))
        val data = answered { td.readFilePart(file.id, 0, 0) }
        val bytes = data?.valueOrNull?.data
            ?: (if (Failures.isOutsideCache(data?.errorMessage)) OutsideCacheRead.fromDisk(td, file.id, MAX_READ_BYTES) else null)
            ?: return BackupFound.Failed(Failures.humanise(data?.errorMessage ?: "read"))
        return text(bytes)
    }

    private fun text(bytes: ByteArray): BackupFound =
        if (bytes.size > MAX_READ_BYTES) BackupFound.None else BackupFound.Text(bytes.decodeToString())

    /** [call] with a time limit of its own on each try and a flood wait waited out; null: no answer. */
    private suspend fun <T> answered(call: suspend () -> TdlResult<T>): TdlResult<T>? =
        waitingOutFlood(3, 60, { r: TdlResult<T>? -> (r as? TdlResult.Failure)?.let { Failures.floodWaitSeconds(it.message) } }) {
            OwnedSessions.ensure()
            withTimeoutOrNull(CALL_TIMEOUT_MS) { call() }
        }

    /** One post of the file to [chat]: Telegram's own word that it arrived, [PostOutcome.raw] the error text when it did not. */
    private suspend fun post(td: TdlClient, chat: Long, options: MessageSendOptions, content: InputMessageDocument): PostOutcome =
        coroutineScope {
            // By the temporary id the send gave: no clock is compared, so a device whose clock is wrong
            // confirms like any other. Subscribed before the send, so an answer that beats the send's
            // own reply is not missed.
            val results = java.util.concurrent.ConcurrentHashMap<Long, PostOutcome>()
            val ok = launch(start = CoroutineStart.UNDISPATCHED) {
                td.messageSendSucceededUpdates.collect { results[it.oldMessageId] = PostOutcome(BackupSend.Sent) }
            }
            val failed = launch(start = CoroutineStart.UNDISPATCHED) {
                td.messageSendFailedUpdates.collect {
                    results[it.oldMessageId] = PostOutcome(BackupSend.Failed(Failures.humanise(it.error.message)), it.error.message)
                }
            }
            try {
                val sent = waitingOutFlood(3, 60, { r: TdlResult<*> -> (r as? TdlResult.Failure)?.let { Failures.floodWaitSeconds(it.message) } }) {
                    OwnedSessions.ensure()
                    td.sendMessage(chat, null, null, options, null, content)
                }
                if (sent !is TdlResult.Success) return@coroutineScope PostOutcome(BackupSend.Failed(Failures.humanise(sent.errorMessage ?: "send")), sent.errorMessage)
                val id = sent.result.id
                // Already past "sending" in the reply itself: nothing to wait for.
                if (sent.result.sendingState == null) return@coroutineScope PostOutcome(BackupSend.Sent)
                repeat(CONFIRM_TRIES) {
                    results[id]?.let { return@coroutineScope it }
                    delay(CONFIRM_STEP_MS)
                }
                results[id] ?: PostOutcome(BackupSend.Failed(L.signoutBackupSlow))
            } finally {
                ok.cancel()
                failed.cancel()
            }
        }

    /** What one post came to; [raw] is Telegram's error text (for [SyncChannelCheck.refusedPosting]), null when none. */
    internal class PostOutcome(val result: BackupSend, val raw: String? = null)

    /**
     * Posts to [chat]; when that is not Saved Messages and Telegram refuses the account a post there
     * (HX87), the refusal is noted (Saved Messages for the next hour) and the file goes ONCE to
     * [saved], the only other chat allowed. Never to anywhere else, never in a loop: the second
     * answer is final.
     */
    internal suspend fun postWithFallback(
        chat: Long,
        saved: Long,
        settings: SettingsStore?,
        post: suspend (Long) -> PostOutcome,
    ): BackupSend {
        val first = post(chat)
        if (chat == saved || first.result is BackupSend.Sent || !SyncChannelCheck.refusedPosting(first.raw)) return first.result
        if (settings != null) SyncDestinations.notePostingRefused(settings)
        return post(saved).result
    }

    /** Leftovers of an upload that never finished: gone with the account (sign out). */
    fun forgetFiles() {
        val dir = ResumeSync.uploadDir() ?: return
        dir.listFiles()?.filter { it.name.startsWith(FOLDER_PREFIX) }?.forEach { it.deleteRecursively() }
    }

    private const val FOLDER_PREFIX = "backup-"
    private const val CONFIRM_TRIES = 15
    private const val CONFIRM_STEP_MS = 2_000L
    private const val TAG_LOG = "SavedMessagesBackup"

    /** No backup comes near it. */
    internal const val MAX_READ_BYTES = 32L * 1024 * 1024
    private const val SEARCH_LIMIT = 30

    /** Damaged files read past before giving up. */
    private const val MAX_TRIED = 5
    private const val CALL_TIMEOUT_MS = 45_000L
    private const val DOWNLOAD_PRIORITY = 28
}

/**
 * The backup before signing out: builds the file, sends it, and never throws and never takes
 * longer than [timeoutMs], so a dead line cannot keep the viewer from signing out. What comes
 * back is for the dialog to show, with the way out next to it (Sign out anyway).
 */
object SignOutBackup {

    /** Forty seconds: a backup is small, and the viewer is waiting on a dialog. */
    const val TIMEOUT_MS = 40_000L

    /** Where the file goes: Telegram's Saved Messages, replaced only by a test's fake. */
    @Volatile
    var sender: BackupSender = SavedMessagesBackup

    suspend fun save(
        export: suspend () -> String,
        fileName: String,
        sender: BackupSender = this.sender,
        timeoutMs: Long = TIMEOUT_MS,
        /** The viewer's settings: where the file goes when they chose a channel (HX87). */
        settings: SettingsStore? = null,
    ): BackupSend {
        val text = try {
            export()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return BackupSend.Failed(L.backupFailed)
        }
        return try {
            withTimeoutOrNull(timeoutMs) {
                if (sender === SavedMessagesBackup) SavedMessagesBackup.send(text, fileName, settings) else sender.send(text, fileName)
            } ?: BackupSend.Failed(L.signoutBackupSlow)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupSend.Failed(Failures.humanise(e))
        }
    }
}
