package com.tmplayer.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.tmplayer.cast.Cast
import com.tmplayer.cast.CastSessionState
import com.tmplayer.data.AccountOwner
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.AppLockSession
import com.tmplayer.data.Archives
import com.tmplayer.data.ChatGate
import com.tmplayer.data.DiskSpace
import com.tmplayer.data.GoneVideos
import com.tmplayer.data.KidsLock
import com.tmplayer.data.LocalDownloads
import com.tmplayer.data.LocalFileAvailability
import com.tmplayer.data.LocalVideo
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.PlayAll
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.RoomOnDisk
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.Td
import com.tmplayer.data.WatchedRecord
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.valueOrNull
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.platform.JobFailures
import com.tmplayer.ui.components.showMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a press on a video can go to another app instead of TMPlayer's player (PR4): the one
 * place that reads the Default player setting, checks it against what is installed, and either
 * opens the app, asks with [ExternalChooserSheet], or lets TMPlayer's own player go on.
 *
 * Called from the one place a video starts ([take], from the main screen's `playNow`), and from the
 * video menu's "Open in another app" ([take] with `forceAsk`). The screens it needs (the chooser,
 * the "closed right away" offer) are state here that [ExternalPlayHost] draws, so no caller owns a
 * dialog. The pure decisions are [ExternalPlay]'s and tested there; this is the Android glue.
 *
 * A press never ends in silence: when the chosen player cannot have the video, TMPlayer's player
 * says why as it opens ([takeNote]), or a window says it when nothing plays yet ([noRoom]).
 *
 * What it never does: open an app while the kids lock is on or a cast is running; start a stream
 * the disk has no room for; keep a stream open once the other app has come back and stopped
 * reading it.
 */
object ExternalPlayRouter {

    private const val TAG = "ExternalPlayRouter"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + JobFailures.handler(TAG))

    /** What the chooser is for. [forced] is the viewer's own "Open in another app", never a press on Play. */
    data class Chooser(
        val item: MediaItem,
        val chatTitle: String,
        val apps: List<InstalledPlayers.Found>,
        val gone: PlayerChoice.App?,
        val forced: Boolean,
    )

    /** The app that closed right away, for the offer to play the video in TMPlayer. */
    data class Closed(val item: MediaItem, val chatTitle: String, val appLabel: String)

    private class Sent(
        val item: MediaItem,
        val chatTitle: String,
        val app: ExternalApp,
        val at: Long,
        val durationMs: Long,
        val owner: AccountStamp = Accounts.stamp,
        var stopped: Boolean = false,
        var reportedMs: Long? = null,
    )

    /** No room to stream the video: said in a window with "Play in TMPlayer", reachable by remote. */
    data class NoRoom(val item: MediaItem, val chatTitle: String, val text: String)

    private val _noRoom = MutableStateFlow<NoRoom?>(null)
    val noRoom: StateFlow<NoRoom?> = _noRoom

    /** A video pressed on the home screen, with the profile that pressed it. */
    data class HomePress(
        val item: MediaItem,
        val chatTitle: String,
        val owner: AccountStamp = Accounts.stamp,
        val at: Long = SystemClock.elapsedRealtime(),
    )

    /** A home screen press older than this is not played: the viewer has long moved on. */
    private const val HOME_PRESS_STALE_MS = 60_000L

    /** A video pressed on the home screen (Play next, the widget, a channel card), waiting for the shell to play it. */
    val asked = MutableStateFlow<HomePress?>(null)

    /**
     * A tap on the home screen: true when the shell has to play it (another player, or a question),
     * false when TMPlayer's player can open at once.
     */
    suspend fun homeTap(settings: SettingsStore, item: MediaItem, chatTitle: String): Boolean {
        val choice = runCatchingCancellable { settings.defaultPlayerNow() }.getOrDefault(PlayerChoice.TmPlayer)
        if (choice == PlayerChoice.TmPlayer) return false
        asked.value = HomePress(item, chatTitle)
        return true
    }

    /**
     * Whether a waiting [press] may still play: recent, the same profile's, and past that profile's
     * app lock and kids lock as they are now (a picker or a pad may have stood between).
     */
    suspend fun mayStillPlay(settings: SettingsStore, press: HomePress): Boolean {
        if (press.owner != Accounts.stamp || SystemClock.elapsedRealtime() - press.at >= HOME_PRESS_STALE_MS) return false
        val lock = runCatchingCancellable { settings.appLock.first() }.getOrNull()
        if (lock?.onOpen == true && !AppLockSession.unlocked.value) return false
        return KidsLock.allows(ChatGate.awaitReady(), press.item.chatId)
    }

    private val _chooser = MutableStateFlow<Chooser?>(null)
    val chooser: StateFlow<Chooser?> = _chooser

    private val _closed = MutableStateFlow<Closed?>(null)
    val closed: StateFlow<Closed?> = _closed

    /** Set by [ExternalPlayHost]: starts an intent for a result, and plays a video in TMPlayer's own player. */
    @Volatile
    var launcher: ((Intent) -> Unit)? = null

    @Volatile
    var playBuiltIn: ((MediaItem, String) -> Unit)? = null

    /** Videos whose next press goes to TMPlayer's player, with when that was asked. */
    private val bypass = ConcurrentHashMap<String, Long>()
    /** Long enough for a slow look up of the video between the press and [take] on a weak stick. */
    private const val BYPASS_MS = 30_000L

    private class Note(val key: String, val text: String, val at: Long)

    @Volatile
    private var note: Note? = null
    private const val NOTE_STALE_MS = 60_000L

    /** Chats already told that they do not let videos out: once a run. */
    private val toldProtected = ConcurrentHashMap.newKeySet<Long>()

    // What a test stands in for: Telegram, the disk, and the stream that needs a session.
    internal var lookup: suspend (Long, Long) -> MessageLookup = { chat, message -> Td.lookupMedia(chat, message) }
    internal var freeBytes: (Context) -> Long = { DiskSpace.read(it).freeBytes }
    internal var makeRoom: suspend (Context, MediaItem, Long) -> Unit = { context, item, need ->
        // The same decision the built-in player makes: the last watched video is given up first.
        RoomOnDisk.decide(context, item.copy(sizeBytes = need), alreadyCached = false, partialBytes = 0L, lowStorageAllowed = false)
            .evict(context)
    }
    internal var openStream: suspend (Context, MediaItem, String, String, File?) -> String = { context, item, mime, name, file ->
        ExternalStreams.open(context, item.fileId, item.sizeBytes, mime, name, item.title, file)
    }

    /** The line TMPlayer's player shows as this video opens, once; null when there is none. */
    fun takeNote(chatId: Long, messageId: Long): String? {
        val waiting = note ?: return null
        if (waiting.key != "$chatId:$messageId") return null
        note = null
        return waiting.text.takeIf { SystemClock.elapsedRealtime() - waiting.at < NOTE_STALE_MS }
    }

    private fun leave(item: MediaItem, text: String) {
        note = Note(key(item), text, SystemClock.elapsedRealtime())
    }

    internal fun reset() {
        bypass.clear()
        toldProtected.clear()
        note = null
        sent = null
        _chooser.value = null
        _closed.value = null
        _noRoom.value = null
        asked.value = null
    }

    @Volatile
    private var sent: Sent? = null

    private fun key(item: MediaItem) = "${item.chatId}:${item.messageId}"

    /** The next [take] for this video lets TMPlayer's player have it ("Play in TMPlayer"). */
    fun bypassNext(item: MediaItem) {
        // Every copy: the press may go on with another one than the page showed (copyToPlay).
        (item.versions + item).forEach { bypass[key(it)] = SystemClock.elapsedRealtime() }
    }

    /** Plays [item] in TMPlayer's own player whatever the default says. */
    fun playHere(item: MediaItem, chatTitle: String) {
        bypassNext(item)
        playBuiltIn?.invoke(item, chatTitle)
    }

    /**
     * True when this press was taken over (the chooser is up or another app is opening) and
     * TMPlayer's player must not start; false to carry on as always. Never throws: whatever fails
     * here is a reason to play in TMPlayer.
     */
    suspend fun take(
        context: Context,
        settings: SettingsStore,
        item: MediaItem,
        chatTitle: String,
        forceAsk: Boolean = false,
    ): Boolean {
        val skip = bypass.remove(key(item))
        // Used up, for all its copies. A press on another video means the one asked for never got
        // here: its wish goes with it too.
        bypass.clear()
        if (!forceAsk && skip != null && SystemClock.elapsedRealtime() - skip < BYPASS_MS) return false
        return try {
            takeNow(context, settings, item, chatTitle, forceAsk)
        } catch (e: CancellationException) {
            // The screen left while this ran: the press is abandoned, so TMPlayer's player must not start for it.
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not route the press", e)
            false
        }
    }

    private suspend fun takeNow(context: Context, settings: SettingsStore, item: MediaItem, chatTitle: String, forceAsk: Boolean): Boolean {
        val choice = settings.defaultPlayerNow()
        // The common case, a viewer who never changed it: no package query, no cost.
        if (choice == PlayerChoice.TmPlayer && !forceAsk) return false

        // Play all and Shuffle go from one video to the next, which only TMPlayer's player does.
        if (!forceAsk && PlayAll.isArmed(item.chatId, item.messageId)) {
            Log.i(TAG, "choice=${choiceName(choice)} plan=BuiltIn(PlayAll)")
            leave(item, L.externalPlayAll)
            return false
        }

        // Fails closed: a video Telegram does not mark as savable, or has not answered for, stays here.
        val answer = answerFor(item)
        val savable = (answer as? MessageLookup.Found)?.item?.canBeSaved
        val readiness = readiness(settings, item)
        val installed = InstalledPlayers.find(context)
        val plan = ExternalPlay.plan(
            choice = choice,
            installed = installed.map { it.app },
            kidsLocked = ChatGate.allowed.value != null,
            casting = Cast.existing()?.session?.value.let { it != null && it !is CastSessionState.Idle },
            forceAsk = forceAsk,
            needsStream = !readiness.complete,
            // Joined from pieces: another app would get the first piece alone, downloaded or not.
            cannotHand = item.isJoined || SplitPieces.pieceOf(item.fileName) != null,
            protectedVideo = savable == false,
            unchecked = savable == null,
            archive = Archives.kindOf(item.fileName, item.mimeType) != null,
        )
        Log.i(TAG, "choice=${choiceName(choice)} plan=" + when (plan) {
            is ExternalPlay.Plan.BuiltIn -> "BuiltIn(${plan.why})"
            is ExternalPlay.Plan.Launch -> "Launch(${plan.app.packageName})"
            is ExternalPlay.Plan.Ask -> "Ask(${plan.apps.size})"
        })
        return when (plan) {
            is ExternalPlay.Plan.BuiltIn -> {
                // A press on Play plays here and says why there; the menu's "Open in another app" says it where it is.
                val gone = (answer as? MessageLookup.Gone)?.takeIf { plan.why == ExternalPlay.BuiltInWhy.NotChecked }
                // Deleted from its chat (a download still plays): no line on Play, and the menu says it is gone.
                if (gone == null) {
                    if (forceAsk) tell(context, plan.why) else explain(item, plan.why)
                } else if (forceAsk) {
                    showMessage(context, GoneVideos.openMessage(gone.reason))
                }
                forceAsk
            }
            is ExternalPlay.Plan.Launch -> {
                val found = installed.first { it.app.packageName == plan.app.packageName }
                launch(context, settings, item, chatTitle, found.app, viaDefault = true, fallback = true)
            }
            is ExternalPlay.Plan.Ask -> {
                val apps = plan.apps.mapNotNull { app -> installed.firstOrNull { it.app.packageName == app.packageName } }
                _chooser.value = Chooser(item, chatTitle, apps, plan.gone, forced = forceAsk)
                true
            }
        }
    }

    private fun choiceName(choice: PlayerChoice) = when (choice) {
        PlayerChoice.TmPlayer -> PlayerChoice.TMPLAYER
        PlayerChoice.Ask -> PlayerChoice.ASK
        is PlayerChoice.App -> choice.packageName
    }

    /** What Telegram says of the video now, asked once more when it did not answer. */
    private suspend fun answerFor(item: MediaItem): MessageLookup {
        if (item.chatId == 0L || item.messageId == 0L) return MessageLookup.Found(item.copy(canBeSaved = true))
        val answer = lookup(item.chatId, item.messageId)
        return if (answer == MessageLookup.Unreachable) lookup(item.chatId, item.messageId) else answer
    }

    private fun line(why: ExternalPlay.BuiltInWhy): String? = when (why) {
        ExternalPlay.BuiltInWhy.KidsLock -> L.externalKidsLock
        ExternalPlay.BuiltInWhy.Casting -> L.externalCasting
        ExternalPlay.BuiltInWhy.NoApps -> L.externalNoApps
        ExternalPlay.BuiltInWhy.CannotHand -> L.externalCannotHand
        ExternalPlay.BuiltInWhy.Protected -> L.externalProtected
        ExternalPlay.BuiltInWhy.NotChecked -> L.externalNotChecked
        ExternalPlay.BuiltInWhy.Archive -> L.externalArchive
        ExternalPlay.BuiltInWhy.NeedsWhole -> L.externalNeedDownload
        ExternalPlay.BuiltInWhy.Chosen -> null
    }

    private fun tell(context: Context, why: ExternalPlay.BuiltInWhy) {
        showMessage(context, line(why) ?: return)
    }

    /** The line for a press that plays here. A series from one chat is not told the same thing on every episode. */
    private fun explain(item: MediaItem, why: ExternalPlay.BuiltInWhy) {
        if (why == ExternalPlay.BuiltInWhy.Protected && !toldProtected.add(item.chatId)) return
        leave(item, line(why) ?: return)
    }

    /** The viewer's answer in the chooser: [always] also stores it as the default player. */
    fun chosen(context: Context, settings: SettingsStore, request: Chooser, choice: PlayerChoice, always: Boolean) {
        _chooser.value = null
        scope.launch {
            if (always) { val _ = runCatchingCancellable { settings.setDefaultPlayer(choice) }.logFailure("ExternalPlayRouter", "settings.setDefaultPlayer") }
            when (choice) {
                is PlayerChoice.App -> {
                    val app = request.apps.firstOrNull { it.app.packageName == choice.packageName }?.app
                    if (app == null) playHere(request.item, request.chatTitle)
                    else if (!launch(context, settings, request.item, request.chatTitle, app, viaDefault = always, fallback = !request.forced)) {
                        // The chooser was the press: TMPlayer's player is started for it here.
                        playHere(request.item, request.chatTitle)
                    }
                }
                else -> playHere(request.item, request.chatTitle)
            }
        }
    }

    fun dismissChooser() {
        _chooser.value = null
    }

    fun dismissClosed() {
        _closed.value = null
    }

    fun dismissNoRoom() {
        _noRoom.value = null
    }

    fun playHereFromNoRoom() {
        val r = _noRoom.value ?: return
        _noRoom.value = null
        playHere(r.item, r.chatTitle)
    }

    fun playHereFromClosed() {
        val c = _closed.value ?: return
        _closed.value = null
        playHere(c.item, c.chatTitle)
    }

    // ---- handover -------------------------------------------------------------------------------

    private class Readiness(val complete: Boolean, val local: LocalVideo?, val file: File?)

    private suspend fun readiness(settings: SettingsStore, item: MediaItem): Readiness {
        LocalDownloads.videoFor(settings, item.chatId, item.messageId)?.let { return Readiness(true, it, it.file) }
        if (item.fileId <= 0) return Readiness(false, null, null)
        val availability = runCatchingCancellable { Td.localFileAvailability(item.fileId) }.getOrDefault(LocalFileAvailability.Missing)
        if (availability != LocalFileAvailability.Complete) return Readiness(false, null, null)
        val path = runCatchingCancellable {
            Td.awaitAuthorizedSession().client.getFile(item.fileId).valueOrNull?.local?.path
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return Readiness(false, null, null)
        return Readiness(true, LocalVideo.of(null, path), File(path))
    }

    /**
     * Opens [app]. True when the press is used up (the app is opening, or a window or a line says
     * why not); false when the caller's press must go on into TMPlayer's player ([fallback]).
     */
    private suspend fun launch(
        context: Context,
        settings: SettingsStore,
        item: MediaItem,
        chatTitle: String,
        app: ExternalApp,
        viaDefault: Boolean,
        fallback: Boolean,
    ): Boolean {
        val owner = Accounts.stamp
        val prepared = runCatchingCancellable { prepare(context, settings, item, app) }
            .onFailure { Log.w(TAG, "Could not prepare ${app.packageName}", it) }
            .getOrNull()
        val intent = prepared?.intent
        if (intent == null) {
            prepared?.noRoom?.let {
                _noRoom.value = NoRoom(item, chatTitle, it)
                return true
            }
            return failed(context, item, prepared?.problem ?: L.externalNotHanded(app = app.label), fallback)
        }
        val record = Sent(item, chatTitle, app, SystemClock.elapsedRealtime(), item.durationSec * 1000L, owner = owner)
        sent = record
        val started = runCatching {
            val start = launcher
            if (start != null) start(intent) else context.startActivity(intent)
        }
        if (started.isFailure) {
            // The app was removed or updated since the list was made, or would not take the address.
            Log.w(TAG, "${app.packageName} would not open", started.exceptionOrNull())
            sent = null
            ExternalStreams.close(context)
            return failed(context, item, L.externalNotHanded(app = app.label), fallback)
        }
        com.tmplayer.ui.browse.ChatPageVisit.app.handedOver()
        Log.i(TAG, "launch pkg=${app.packageName} ok")
        if (viaDefault && !runCatchingCancellable { settings.externalHintSeenNow() }.getOrDefault(true)) {
            val _ = runCatchingCancellable { settings.markExternalHintSeen() }.logFailure("ExternalPlayRouter", "settings.markExternalHintSeen")
            showMessage(context, L.externalHint(app = app.label))
        }
        return true
    }

    private fun failed(context: Context, item: MediaItem, why: String, fallback: Boolean): Boolean {
        if (fallback) leave(item, why) else showMessage(context, why)
        return !fallback
    }

    private class Prepared(val intent: Intent?, val problem: String? = null, val noRoom: String? = null)

    private suspend fun prepare(context: Context, settings: SettingsStore, item: MediaItem, app: ExternalApp): Prepared {
        val positionMs = runCatchingCancellable { settings.resumeStartFor(item) }.getOrDefault(0L)
        val readiness = readiness(settings, item)
        val name = item.fileName.ifBlank { item.title }
        val mime = item.mimeType.ifBlank { "video/*" }
        val uri: Uri
        var streamOpened = false
        if (readiness.complete && readiness.local != null && app.acceptsFile) {
            // A finished video: the file handoff that already exists, aimed at the one app.
            val path = readiness.file?.absolutePath ?: readiness.local.uri().toString()
            uri = LocalVideo.handoutUri(context, path) ?: return Prepared(null, L.playerHandoffRefused)
        } else {
            // Not all here, or an app that takes an address only: served on 127.0.0.1.
            if (!app.acceptsStream) return Prepared(null, L.externalNotHanded(app = app.label))
            if (!readiness.complete) {
                val remaining = (item.sizeBytes - runCatchingCancellable { Td.localDownloadedBytes(item.fileId) }.getOrDefault(0L)).coerceAtLeast(0L)
                val need = ExternalPlay.streamNeeds(remaining)
                var free = freeBytes(context)
                if (!ExternalPlay.hasRoomToStream(remaining, free)) {
                    val _ = runCatching { makeRoom(context, item, need) }.onFailure { Log.w(TAG, "Could not make room", it) }
                    free = freeBytes(context)
                }
                Log.i(TAG, "room need=$need free=$free")
                if (!ExternalPlay.hasRoomToStream(remaining, free)) {
                    val formatter = Translator.messages.formatter
                    return Prepared(null, noRoom = L.externalNoRoom(need = formatter.size(need), free = formatter.size(free.coerceAtLeast(0L))))
                }
                if (item.fileId <= 0 || item.sizeBytes <= 0) return Prepared(null, L.playerHandoffNothing)
            }
            val address = try {
                openStream(context, item, mime, name, if (readiness.complete) readiness.file else null)
            } catch (e: IOException) {
                Log.w(TAG, "No stream", e)
                return Prepared(null, L.externalNotHanded(app = app.label))
            }
            streamOpened = true
            uri = Uri.parse(address)
        }
        // The loopback stream is open from here on: whatever fails below closes it again, so no
        // server, download window or notification is left up for an app that never got the address.
        try {
            // The subtitle the viewer loaded or had fetched for this video, or one beside the downloaded file
            // (a file that is gone is skipped, and so is one the app cannot hand out).
            val language = runCatchingCancellable { settings.trackPreferencesNow().subtitleKey }.getOrNull()
            val subtitle = runCatching {
                ExternalSubtitleFile.forVideo(context, SubtitleMemory.keyOf(item.chatId, item.messageId), readiness.file, language)
            }.getOrNull()
            return Prepared(ExternalPlayer.viewIntent(context, app, uri, mime, item.title, positionMs, subtitle))
        } catch (e: Throwable) {
            if (streamOpened) { val _ = runCatching { ExternalStreams.close(context) } }
            throw e
        }
    }

    // ---- coming back ----------------------------------------------------------------------------

    /** TMPlayer went out of sight: another app is in front. */
    fun onStopped() {
        sent?.stopped = true
    }

    /** The other app finished and answered (or not). Only an answer that makes sense changes anything. */
    fun onResult(context: Context, settings: SettingsStore, data: Intent?) {
        val record = sent ?: return
        val extras = runCatching {
            data?.extras?.let { bundle ->
                @Suppress("DEPRECATION")
                bundle.keySet().associateWith { bundle.get(it) }
            }
        }.getOrNull().orEmpty()
        val outcome = ExternalPlay.outcome(extras, record.durationMs)
        record.reportedMs = when (outcome) {
            is ExternalPlay.Outcome.Finished -> outcome.durationMs.coerceAtLeast(1L)
            is ExternalPlay.Outcome.Place -> outcome.positionMs
            ExternalPlay.Outcome.Nothing -> null
        }
        val item = record.item
        // When this viewing began, by the wall clock: a removal made while the other app played stands.
        val sessionAt = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - record.at)
        scope.launch(AccountOwner(record.owner)) {
            val _ = runCatchingCancellable {
                // Written with the place, so a video first played outside still shows in Continue watching.
                val description = ResumeRecord.encode(
                    fileId = item.fileId,
                    title = item.title,
                    chatTitle = record.chatTitle,
                    sizeBytes = item.sizeBytes,
                    durationSec = item.durationSec,
                    updatedAt = System.currentTimeMillis(),
                    fileName = item.fileName,
                    caption = item.caption,
                )
                when (outcome) {
                    is ExternalPlay.Outcome.Finished -> {
                        val watched = WatchedRecord.of(item, record.chatTitle, System.currentTimeMillis(), manual = false)
                        WatchedStore(context).markWatched(watched, copies = item.versions)
                        // At the end there is no place to keep: this forgets it, with its copies'.
                        if (outcome.durationMs > 0) {
                            settings.saveResumePosition(item.chatId, item.messageId, outcome.durationMs, outcome.durationMs, description, owner = record.owner, sessionAt = sessionAt)
                        } else {
                            // No length to save an end with (a video sent as a file): forgotten outright.
                            settings.clearResumePosition(item.chatId, item.messageId, item, owner = record.owner, copies = item.versions)
                        }
                    }
                    is ExternalPlay.Outcome.Place ->
                        settings.saveResumePosition(item.chatId, item.messageId, outcome.positionMs, outcome.durationMs, description, owner = record.owner, sessionAt = sessionAt)
                    ExternalPlay.Outcome.Nothing -> Unit
                }
            }.onFailure { Log.w(TAG, "Could not keep the answer", it) }
        }
    }

    /**
     * TMPlayer is in front again. An app that came back within [ExternalPlay.EARLY_CLOSE_MS] with
     * no position did not play: the offer to use TMPlayer's own player. A stream is let go once
     * nothing reads it ([ExternalStreams.closeIfDone], also run by its service).
     */
    fun onResumed(context: Context) {
        val record = sent ?: return
        if (!record.stopped) return
        sent = null
        ExternalStreams.markReturned()
        if (record.owner != Accounts.stamp) {
            ExternalStreams.close(context)
            return
        }
        val away = SystemClock.elapsedRealtime() - record.at
        if (ExternalPlay.closedTooFast(away, record.reportedMs)) {
            ExternalStreams.close(context)
            _closed.value = Closed(record.item, record.chatTitle, record.app.label)
        }
    }
}
