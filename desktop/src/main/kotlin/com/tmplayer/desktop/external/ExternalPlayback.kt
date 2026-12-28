package com.tmplayer.desktop.external

import com.tmplayer.cast.LoopbackStream
import com.tmplayer.data.BeforeSwitch
import com.tmplayer.data.Archives
import com.tmplayer.data.ChatGate
import com.tmplayer.data.GoneReason
import com.tmplayer.data.GoneVideos
import com.tmplayer.data.KidsLock
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.desktop.cast.StreamBytesCastSource
import com.tmplayer.desktop.player.PlayerMedia
import com.tmplayer.desktop.player.TdMediaData
import com.tmplayer.i18n.L
import com.tmplayer.platform.JobFailures
import com.tmplayer.platform.Logger
import com.tmplayer.player.ExternalApp
import com.tmplayer.player.ExternalPlay
import com.tmplayer.player.PlayerChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openani.mediamp.source.MediaData
import org.openani.mediamp.source.UriMediaData
import java.io.File

/** One press to open a video: what was pressed, and from where. */
data class ExternalPress(
    val item: MediaItem,
    val chatTitle: String,
    /** The viewer's own "Open in another app": always asks, and a refusal stays where it is. */
    val forced: Boolean,
    val fromStart: Boolean = false,
    /** Where the built-in player was, when pressed inside it; else the saved place. */
    val atMs: Long? = null,
    /** The profile it was pressed under: a switch in between drops it. */
    val owner: Any? = null,
)

/** The "Play with" window: [press] waiting on a player; [gone] names a picked program that is missing. */
data class ExternalAsk(val press: ExternalPress, val players: List<DesktopPlayer>, val gone: String? = null)

/** A started player, as much of [Process] as is watched; a test stands in for it. */
interface Started {
    /** The exit code once it has ended, null while it runs. */
    fun exitCode(): Int?
}

/** What [ExternalPlayback] needs from the app; a test stands in for each. */
class ExternalDeps(
    val os: String,
    /** This copy runs in a Flatpak or Snap box and cannot start programs of the computer. */
    val sandboxed: Boolean,
    val choice: () -> DesktopChoice,
    val setChoice: (DesktopChoice) -> Unit,
    val detect: () -> List<DesktopPlayer>,
    val isProgram: (String) -> Boolean,
    val lookup: suspend (Long, Long) -> MessageLookup,
    /** What Telegram last said this session about saving this message's video; null when it never said. */
    val lastKnown: (Long, Long) -> Boolean?,
    /** Whether the video is a finished download on this computer. */
    val downloaded: suspend (MediaItem) -> Boolean,
    val casting: () -> Boolean,
    val playAll: (MediaItem) -> Boolean,
    val media: (MediaItem, String) -> PlayerMedia,
    val resumeAt: suspend (MediaItem) -> Long,
    val spawn: (List<String>) -> Started,
    /** The computer's own "open with", for a sandboxed copy. */
    val openFile: (File) -> Unit,
    val notice: (String) -> Unit,
    /** Closes the built-in player, saving its place. */
    val closePlayer: () -> Unit,
    val playHere: (ExternalPress) -> Unit,
    val stamp: () -> Any,
    val io: CoroutineDispatcher = Dispatchers.IO,
)

/**
 * "Open in another player" and the Default player setting on a computer (the phone's
 * `ExternalPlayRouter`, with the same rules and words: [ExternalPlay.plan]).
 *
 * The video is opened as TMPlayer's own player opens it ([PlayerMedia.open]), so split pieces,
 * zips and Low storage mode work the same. A whole file is handed over by its path; anything else
 * through a [LoopbackStream] on 127.0.0.1 with a token of its own, closed when the player ends.
 * One video at a time.
 */
class ExternalPlayback(private val deps: ExternalDeps, private val scope: CoroutineScope) {

    private val _asking = MutableStateFlow<ExternalAsk?>(null)
    val asking: StateFlow<ExternalAsk?> = _asking

    private class Session(val item: MediaItem, val media: PlayerMedia, val data: MediaData, val stream: LoopbackStream?) {
        var watcher: Job? = null
        var hook: (suspend () -> Unit)? = null
    }

    private val lock = Any()

    @Volatile
    private var session: Session? = null
    private var opening: Job? = null

    /** The video [opening] is for, so "Play in TMPlayer" can call it off. */
    private var openingItem: MediaItem? = null

    val sandboxed: Boolean get() = deps.sandboxed
    val choice: DesktopChoice get() = deps.choice()
    val external: Boolean get() = !deps.sandboxed && deps.choice() != DesktopChoice.TmPlayer

    /** The address being served now, or null. */
    val servingUrl: String? get() = session?.stream?.takeIf { it.running }?.url

    fun setChoice(choice: DesktopChoice) = deps.setChoice(choice)

    fun detected(): List<DesktopPlayer> = if (deps.sandboxed) emptyList() else deps.detect()

    /** Every player to offer: the detected ones, then the viewer's own program while it is there. */
    fun players(): List<DesktopPlayer> {
        val own = (deps.choice() as? DesktopChoice.Program)?.path?.takeIf(deps.isProgram)
        return detected() + listOfNotNull(own?.let(PlayerDetector::program))
    }

    /** A press on Play: true when the default player takes it over. */
    fun takes(item: MediaItem, chatTitle: String, fromStart: Boolean): Boolean {
        if (!external) return false
        start(ExternalPress(item, chatTitle, forced = false, fromStart = fromStart, owner = deps.stamp()))
        return true
    }

    /** The menus' "Open in another app". */
    fun openWith(item: MediaItem, chatTitle: String, atMs: Long? = null) =
        start(ExternalPress(item, chatTitle, forced = true, atMs = atMs, owner = deps.stamp()))

    private fun start(press: ExternalPress) {
        opening?.cancel()
        openingItem = press.item
        opening = scope.launch(JobFailures.handler(TAG)) { route(press) }
    }

    fun dismiss() {
        _asking.value = null
    }

    /** A player picked in the "Play with" window, [always] making it the default. */
    fun pick(ask: ExternalAsk, player: DesktopPlayer, always: Boolean) {
        _asking.value = null
        if (ask.press.owner != deps.stamp()) return
        if (always) deps.setChoice(if (player.id == PlayerDetector.PROGRAM_ID) DesktopChoice.Program(player.path) else DesktopChoice.Known(player.id))
        opening?.cancel()
        openingItem = ask.press.item
        opening = scope.launch(JobFailures.handler(TAG)) {
            // Asked again: the chat or the kids lock may have changed while the window was up.
            val why = refusal(ask.press)
            if (why == null) launch(ask.press, player) else refused(ask.press, why)
        }
    }

    private suspend fun route(press: ExternalPress) {
        val choice = if (deps.sandboxed) DesktopChoice.TmPlayer else deps.choice()
        if (!press.forced && deps.playAll(press.item)) {
            deps.notice(L.externalPlayAll)
            deps.playHere(press)
            return
        }
        refusal(press)?.let { return refused(press, it) }
        if (deps.sandboxed) return openSandboxed(press)
        val players = withContext(deps.io) { players() }
        val wanted = when (choice) {
            is DesktopChoice.Known -> players.firstOrNull { it.id == choice.id }
            is DesktopChoice.Program -> players.firstOrNull { it.path == choice.path }
            else -> null
        }
        val missing = when {
            wanted != null -> null
            choice is DesktopChoice.Known -> choice.id
            choice is DesktopChoice.Program -> PlayerDetector.program(choice.path).name
            else -> null
        }
        when {
            press.forced || choice == DesktopChoice.Ask -> _asking.value = ExternalAsk(press, players, missing)
            wanted != null -> launch(press, wanted)
            else -> {
                deps.notice(L.externalNotHanded(app = missing.orEmpty()))
                deps.playHere(press)
            }
        }
    }

    private class Refusal(val why: ExternalPlay.BuiltInWhy, val gone: GoneReason? = null)

    /** The phone's rules ([ExternalPlay.plan]): protected chats, the kids lock and a running cast keep a video here. */
    private suspend fun refusal(press: ExternalPress): Refusal? {
        val item = press.item
        var gone: GoneReason? = null
        val savable = if (item.chatId == 0L || item.messageId == 0L) {
            true
        } else {
            var answer = deps.lookup(item.chatId, item.messageId)
            if (answer == MessageLookup.Unreachable) answer = deps.lookup(item.chatId, item.messageId)
            when (answer) {
                is MessageLookup.Found -> answer.item.canBeSaved
                is MessageLookup.Gone -> null.also { gone = answer.reason }
                // A finished download goes by what was last heard; never heard stays unknown.
                MessageLookup.Unreachable -> deps.lastKnown(item.chatId, item.messageId)?.takeIf { !it || deps.downloaded(item) }
            }
        }
        ChatGate.awaitReady()
        val plan = ExternalPlay.plan(
            choice = PlayerChoice.Ask,
            installed = listOf(ANY),
            kidsLocked = ChatGate.allowed.value != null,
            casting = deps.casting(),
            forceAsk = press.forced,
            protectedVideo = savable == false || !item.canBeSaved,
            unchecked = savable == null,
        )
        return (plan as? ExternalPlay.Plan.BuiltIn)?.let { Refusal(it.why, gone.takeIf { _ -> it.why == ExternalPlay.BuiltInWhy.NotChecked }) }
    }

    private fun refused(press: ExternalPress, refusal: Refusal) {
        val gone = refusal.gone
        if (gone != null) {
            // As the phone: the menu says it is gone; a press on Play just plays what is here.
            if (press.forced) deps.notice(GoneVideos.openMessage(gone)) else deps.playHere(press)
            return
        }
        deps.notice(
            when (refusal.why) {
                ExternalPlay.BuiltInWhy.KidsLock -> L.externalKidsLock
                ExternalPlay.BuiltInWhy.Casting -> L.externalCasting
                ExternalPlay.BuiltInWhy.Protected -> L.externalProtected
                else -> L.externalNotChecked
            },
        )
        if (!press.forced) deps.playHere(press)
    }

    /** Back to TMPlayer after a failure: a Play press, or a pick that had already closed the player. */
    private fun fallBack(press: ExternalPress) {
        if (!press.forced || press.atMs != null) deps.playHere(press)
    }

    private suspend fun launch(press: ExternalPress, player: DesktopPlayer) {
        if (!deps.isProgram(player.path)) {
            deps.notice(L.externalNotHanded(app = player.name))
            // The built-in player, if the press came from it, has not been closed yet.
            if (press.atMs == null) deps.playHere(press)
            return
        }
        close()
        deps.closePlayer()
        deps.notice(L.playerOpeningElsewhere)
        val opened = open(press) ?: return
        val (media, data) = opened
        var stream: LoopbackStream? = null
        var handed = false
        try {
            val file = (data as? UriMediaData)?.let { File(it.uri) }?.takeIf { it.isFile }
            val target = file?.absolutePath ?: run {
                val source = StreamBytesCastSource.of(data) ?: throw java.io.IOException(L.playerOpenFailed)
                val name = StreamBytesCastSource.nameOf(data)
                LoopbackStream.start(streaming = source, downloaded = null, mime = mimeOf(name), name = name).also { stream = it }.url
            }
            media.notice?.let(deps.notice)
            val startMs = press.atMs ?: if (press.fromStart) 0L else runCatchingCancellable { deps.resumeAt(press.item) }.getOrDefault(0L)
            // Opening can take seconds (a zip): the profile or the kids lock may have changed since.
            if (press.owner != deps.stamp()) return
            val allowed = ChatGate.allowed.value
            if (allowed != null) {
                deps.notice(L.externalKidsLock)
                if (KidsLock.allows(allowed, press.item.chatId)) fallBack(press)
                return
            }
            val process = try {
                withContext(deps.io) { deps.spawn(PlayerCommand.of(player, target, press.item.title, startMs, deps.os)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(TAG, "Could not start the player: ${e.javaClass.simpleName}")
                return failed(press, player)
            }
            // Ends at once with an error: it did not play. At once with no error: it passed the
            // video to a copy already running (VLC's single instance), so the address stays.
            var waited = 0L
            while (process.exitCode() == null && waited < ExternalPlay.EARLY_CLOSE_MS) {
                delay(POLL_MS)
                waited += POLL_MS
            }
            val code = process.exitCode()
            if (code != null && code != 0) return failed(press, player)
            keep(Session(press.item, media, data, stream), process, handedOn = code == 0)
            handed = true
        } catch (e: java.io.IOException) {
            deps.notice(e.message ?: L.playerOpenFailed)
            fallBack(press)
        } finally {
            if (!handed) release(media, data, stream)
        }
    }

    private fun failed(press: ExternalPress, player: DesktopPlayer) {
        deps.notice(L.externalNotHanded(app = player.name))
        deps.playHere(press)
    }

    /** The video opened as the built-in player opens it; null when it cannot be, with the reason said. */
    private suspend fun open(press: ExternalPress): Pair<PlayerMedia, MediaData>? {
        val media = deps.media(press.item, press.chatTitle)
        // Kept from inside the block: a press that cancels as it returns drops the result, not the video.
        var data: MediaData? = null
        var handed = false
        return try {
            withContext(deps.io) { data = media.open() }
            handed = true
            data?.let { media to it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A compressed or locked archive, a missing part, no room: the sentence says which.
            deps.notice(e.message ?: L.playerOpenFailed)
            fallBack(press)
            null
        } finally {
            if (!handed) {
                (data as? TdMediaData)?.close()
                media.release()
            }
        }
    }

    /** A boxed copy cannot start programs: a whole file goes to the computer's own "open with". */
    private suspend fun openSandboxed(press: ExternalPress) {
        // Never one piece, or the archive, in place of the video.
        val item = press.item
        if (item.isJoined || SplitPieces.pieceOf(item.fileName) != null) return deps.notice(L.externalCannotHand)
        if (Archives.kindOf(item.fileName, item.mimeType) != null) return deps.notice(L.externalArchive)
        val media = deps.media(press.item, press.chatTitle)
        try {
            val file = withContext(deps.io) { media.localFile() }
            if (file == null) {
                deps.notice(L.playerOpenElsewherePartial)
            } else {
                deps.openFile(file)
                deps.notice(L.playerOpeningElsewhere)
            }
        } finally {
            media.release()
        }
    }

    private fun keep(next: Session, process: Started, handedOn: Boolean) {
        synchronized(lock) { session = next }
        // A switch or a sign out ends it first (HX88): the profile's video does not stay served.
        val hook: suspend () -> Unit = { close(next) }
        next.hook = hook
        BeforeSwitch.addPlayer(hook) { L.profilesWaitingPlayer }
        next.watcher = scope.launch(JobFailures.handler(TAG)) {
            while (true) {
                delay(WATCH_MS)
                val ended = !handedOn && process.exitCode() != null
                val idle = next.stream?.running == false
                if (ended || idle || ChatGate.allowed.value != null) break
            }
            close(next)
        }
    }

    /** The built-in player is opening [item]: two readers would fight over one download. */
    fun playingHere(item: MediaItem) {
        openingItem?.takeIf { it.chatId == item.chatId && it.messageId == item.messageId }?.let {
            opening?.cancel()
            _asking.value = null
        }
        val now = session ?: return
        if (now.item.chatId == item.chatId && now.item.messageId == item.messageId) close(now)
    }

    /** Ends what is being served, if anything. */
    fun close() {
        session?.let(::close)
    }

    private fun close(which: Session) {
        synchronized(lock) {
            if (session !== which) return
            session = null
        }
        which.hook?.let(BeforeSwitch::removePlayer)
        release(which.media, which.data, which.stream)
        which.watcher?.cancel()
    }

    private fun release(media: PlayerMedia, data: MediaData, stream: LoopbackStream?) {
        stream?.close()
        (data as? TdMediaData)?.close()
        media.release()
    }

    companion object {
        private const val TAG = "ExternalPlayback"
        private const val POLL_MS = 100L
        const val WATCH_MS = 2_000L

        /** Stands for "some player is installed" where only the refusals are asked of [ExternalPlay.plan]. */
        private val ANY = ExternalApp("any", "any", "any")

        fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "mkv" -> "video/x-matroska"
            "mp4", "m4v" -> "video/mp4"
            "ts" -> "video/mp2t"
            "avi" -> "video/x-msvideo"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            else -> "video/*"
        }
    }
}
