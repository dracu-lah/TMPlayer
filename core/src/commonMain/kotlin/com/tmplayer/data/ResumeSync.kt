package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Background
import com.tmplayer.platform.Logger
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.ChatListArchive
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.InputMessageText
import dev.g000sha256.tdl.dto.LinkPreviewOptions
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageContent
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageSendOptions
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.random.Random

/**
 * Resume on other devices (U7), opt in (Settings, [SettingsStore.resumeSync]): every device signed
 * in to the same account with the switch on keeps one small file ([SyncDocument]) in the account's
 * own Saved Messages, so the TV picks up where the phone stopped and a video watched on one is
 * ticked on the other. No server: the file is the viewer's own, in their own Telegram.
 *
 * A sync finds the file by its caption ([FILE_TAG]), reads it, merges it with this device's lists
 * ([SyncDocuments.merge]), takes in what is newer ([SyncDocuments.apply]) and puts the merge back
 * in the same message (editMessageMedia), so messages never pile up; a second file left by two
 * devices starting at once is merged in and deleted. A file that cannot be read, or that a newer
 * TMPlayer wrote, is left alone and this device's lists are kept.
 *
 * It runs at start ([syncSoon]), when a video opens ([pullFor], briefly, never holding playback)
 * and soon after anything the file holds changed ([SyncWatch], [pushSoon]; how far apart is
 * [SyncScheduler]'s), also when the app is back in front or Telegram says another device wrote the file
 * ([SyncEars]), and with Save mobile data on not over a metered line unless the viewer asks ("Sync
 * now"). Every call that meets a FLOOD_WAIT waits it out itself, up to [MAX_FLOOD_WAIT_S], a few
 * times, then gives up for this run. A run that did not go through is tried again by itself
 * ([SyncRetry], T11): after a growing wait with jitter, never before a flood wait ends, and at once
 * (after the start delay) when the app starts or Telegram connects again. Nothing local is lost on
 * the way: this device's lists are only ever merged into, and a removal is told until a write goes
 * through. Each run that fails logs its step and Telegram's code, scrubbed ([SyncStatus.cause]).
 *
 * Older TMPlayers kept the places in one text message ([ResumeSyncDoc]). While that message is
 * there it is read and kept current with the places, so a device not updated yet still resumes;
 * it is never sent anew, and deleting the sync file deletes it too.
 */
object ResumeSync {

    private val lock = Mutex()

    /** Runs [block] while no sync does, so what it reads of the last one is settled ([HistoryEdits.undo]). */
    internal suspend fun <T> betweenRuns(block: suspend () -> T): T = lock.withLock { block() }
    /** When each profile's sync last ran in this process (HX88): one profile's run never makes another wait. */
    private val lastAutoAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun lastAutoAtNow(): Long = lastAutoAt[Accounts.stamp.folder.orEmpty()] ?: 0L
    @Volatile private var lastPullAt = 0L
    @Volatile private var lastSendAt = 0L
    @Volatile private var lastSendChat = 0L

    /** Marks this process asked Telegram about without finding the message, not asked again. */
    private val healTried: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    @Volatile private var watchedStore: WatchedStore? = null
    @Volatile private var bookmarkStore: BookmarkStore? = null
    @Volatile private var connectivity: Connectivity? = null
    @Volatile private var television = false
    @Volatile private var appVersion = ""
    @Volatile private var deviceName = ""

    private val _running = MutableStateFlow(false)

    /** True while a sync runs, for the Settings row's "Syncing" line. */
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _tried = MutableStateFlow(false)

    /**
     * True once a run of the open profile ended in this app's life (HX96): until then the stored
     * status is the last life's, and the status corner says nothing about it ([SyncBanner]).
     */
    val tried: StateFlow<Boolean> = _tried.asStateFlow()

    /** Profiles whose viewer put the question off ([deferConflict]): asked again when the app starts next. */
    private val conflictDeferred: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Called once at start by each app: the watched store this process shares, the line's metered
     * state where the platform has one, and whether this is a television (where Save mobile data
     * holds nothing back, [MeteredPolicy.saveMobileDataInForce]).
     */
    fun install(
        watched: WatchedStore,
        connectivity: Connectivity?,
        television: Boolean,
        appVersion: String,
        bookmarks: BookmarkStore? = null,
        /** A device short of memory: nothing runs by itself while the app is in the background. */
        lowEnd: Boolean = false,
        /** This device's name as the file carries it, for the question another device may ask ([SyncConflicts]). */
        deviceName: String = "",
    ) {
        this.deviceName = deviceName.replace('\n', ' ').trim().take(SyncConflicts.NAME_MAX)
        watchedStore = watched
        bookmarkStore = bookmarks
        this.lowEnd = lowEnd
        this.connectivity = connectivity
        this.television = television
        this.appVersion = appVersion
    }

    /** What a sync did, for the Settings row. */
    sealed interface Outcome {
        data object Off : Outcome
        data object NoConnection : Outcome
        data object WaitingForUnmetered : Outcome
        data object WaitingForFile : Outcome
        data object OtherAccount : Outcome
        data class TooNew(val version: Int) : Outcome
        data object Unreadable : Outcome
        data class Done(val received: Int, val wrote: Boolean, val dropped: Int) : Outcome

        /**
         * [reason] in the viewer's words; [where] the step that failed and [code] Telegram's or the
         * error's own words, for the log only ([SyncRetry.scrub]); [floodWaitS] a flood wait the
         * step met, which the next try waits out. [transient]: the line to Telegram went or was never
         * there, or Telegram asked to wait (HX96). Filed as [SyncStatus.Kind.NoConnection], so it
         * never adds to the count of failures ([SyncStreak]).
         */
        data class Failed(
            val reason: String,
            val where: String = "",
            val code: String = "",
            val floodWaitS: Int = 0,
            val transient: Boolean = false,
        ) : Outcome

        /** This device and the file disagree on the main things: nothing was taken in or written; the viewer is asked. */
        data object Choose : Outcome
    }

    /**
     * [outcome] as it is to be filed (HX96): a failure while the line to Telegram was down at some
     * point of the run ([lineDown]) is no failure of the sync, only of the line, and the next
     * connection tries again. Pure, for the tests.
     */
    fun settle(outcome: Outcome, lineDown: Boolean): Outcome =
        if (outcome is Outcome.Failed && !outcome.transient && lineDown) outcome.copy(transient = true) else outcome

    /** Whether Telegram's own error text [raw] is the line or a wait rather than a refusal. */
    internal fun transientError(raw: String?): Boolean = Failures.isNetwork(raw) || Failures.floodWaitSeconds(raw) != null

    /**
     * A sync in the background, soon: after sign in, at start, and when a list changed. [afterMs]
     * 0 is the viewer's own "turn on": at once. The rest is [SyncScheduler]'s: the gap between
     * writes, and nothing in the background on a low end device.
     */
    fun syncSoon(settings: SettingsStore, afterMs: Long = START_DELAY_MS) =
        scheduler(settings).ask(if (afterMs <= 0) SyncScheduler.Why.TurnedOn else SyncScheduler.Why.Start)

    /** After the player saved a place or a list changed: written once the saves have settled. */
    fun pushSoon(settings: SettingsStore) = scheduler(settings).ask(SyncScheduler.Why.Settled)

    /** The player is closing: this place goes out soon, at most twice a minute. */
    fun leavingPlayer(settings: SettingsStore) = scheduler(settings).ask(SyncScheduler.Why.LeftPlayer)

    /** The app is in front ([visible]) or not; a sync held in the background on a low end device goes on when it is. */
    fun setForeground(visible: Boolean) {
        foreground = visible
        if (visible) scheduler?.foregrounded()
    }

    /** A player opened: nothing heard or asked on return is read while one is up. */
    fun playerOpened() {
        players.incrementAndGet()
    }

    /** A player closed. */
    fun playerClosed() {
        if (players.updateAndGet { (it - 1).coerceAtLeast(0) } == 0) scheduler?.playbackEnded()
    }

    private val players = java.util.concurrent.atomic.AtomicInteger()

    @Volatile private var ears: SyncEars? = null

    /** The file as last read or written, and the profile it was: what [SyncWatch] compares with. */
    @Volatile private var lastFile: Pair<String, SyncDocument>? = null

    /** Until when a change noticed is taken for one that another device's file brought. */
    @Volatile private var echoUntil = 0L

    /**
     * While sync is on, the open session's edits and new posts go to [SyncEars], which picks out the
     * sync chat's. Nothing is read or asked of Telegram here; updates arrive by themselves.
     */
    private fun listen(settings: SettingsStore, scheduler: SyncScheduler) {
        val heard = SyncEars(
            clock = System::currentTimeMillis,
            syncChat = { settings.syncFileChatNow().takeIf { it != 0L } ?: Td.myId() },
            fileMessage = { settings.resumeSyncFileNow() },
            afterRun = { lock.withLock { } },
            ask = scheduler::hear,
        )
        ears = heard
        Background.scope.launch {
            combine(Td.sessions, settings.resumeSync) { session, on -> session.takeIf { on } }
                .distinctUntilChanged()
                .collectLatest { session ->
                    val td = session?.client ?: return@collectLatest
                    // A scope of its own, so both collectors end with the session or the switch.
                    coroutineScope {
                        launch { watch(settings, scheduler) }
                        // Each on its own: one waiting for a run under way holds no other update up.
                        fun note(chatId: Long, messageId: Long, content: MessageContent) {
                            launch { val _ = runCatching { heard.heard(chatId, messageId, content) } }
                        }
                        launch { td.messageContentUpdates.collect { note(it.chatId, it.messageId, it.newContent) } }
                        launch {
                            td.newMessageUpdates.collect {
                                val message = it.message
                                // This device's own send is still pending; a forwarded copy is not the file.
                                if (message.sendingState == null && message.forwardInfo == null && SyncEars.isSyncFile(message.content)) {
                                    note(message.chatId, message.id, message.content)
                                }
                            }
                        }
                    }
                }
        }
    }

    private suspend fun watch(settings: SettingsStore, scheduler: SyncScheduler) {
        val watched = watchedStore ?: return
        val bookmarks = bookmarkStore

        // As a run collects it; [file] dates what the file already has.
        suspend fun collect(base: SyncBase, file: SyncDocument?, now: Long) = SyncDocuments.collect(
            settings = settings.rawEntries(),
            watched = watched.rawEntries(),
            base = base,
            remoteFavourites = file?.favourites.orEmpty(),
            account = file?.account ?: 0L,
            now = now,
            appVersion = appVersion,
            bookmarks = bookmarks?.rawEntries().orEmpty(),
            remoteResume = file?.resume.orEmpty(),
            deviceName = deviceName,
        )
        SyncWatch(
            playing = { players.get() > 0 },
            local = { collect(SyncBase(), null, FIXED_NOW) },
            covered = {
                lock.withLock { }
                val file = lastFile?.takeIf { it.first == Accounts.stamp.folder.orEmpty() }?.second
                val now = System.currentTimeMillis()
                file != null && sameLists(file, SyncDocuments.merge(file, collect(settings.resumeSyncBaseNow(), file, now), now))
            },
            ask = {
                scheduler.ask(if (System.currentTimeMillis() < echoUntil) SyncScheduler.Why.Followed else SyncScheduler.Why.Settled)
            },
        ).watch(merge(settings.changes, watched.changes, bookmarks?.changes ?: emptyFlow()))
    }

    /** How long a sync waits for Telegram's line before it says "waiting for a connection"; a test shortens it. */
    @Volatile var connectWaitMs: Long = 30_000L

    @Volatile private var scheduler: SyncScheduler? = null
    @Volatile private var foreground = true
    @Volatile private var lowEnd = false

    private fun scheduler(settings: SettingsStore): SyncScheduler = scheduler ?: synchronized(this) {
        scheduler ?: SyncScheduler(
            scope = Background.scope,
            clock = System::currentTimeMillis,
            foreground = { foreground },
            lowEnd = lowEnd,
            lastRunAt = { lastAutoAtNow() },
            // After a failure (T11): the back off, and a flood wait Telegram asked for, before any run nobody pressed for.
            holdUntil = { why -> SyncRetry.holdUntil(storedStatus(settings), forStart = why == SyncScheduler.Why.Start) },
            playing = { players.get() > 0 },
            // As the profile open when the run starts (HX88): when it ran is that profile's, kept
            // here and in its store, or nowhere once another profile is open.
            job = { why ->
                val owner = Accounts.stamp
                withContext(AccountOwner(owner)) {
                    val echo = why == SyncScheduler.Why.Heard
                    // Both answer another device's write, so both keep to the echo's budget.
                    val answering = echo || why == SyncScheduler.Why.Followed
                    val push = !answering || ears?.mayWrite() != false
                    val outcome = sync(settings, push = push, manual = why == SyncScheduler.Why.Manual)
                    if (answering) echoUntil = System.currentTimeMillis() + ECHO_NOTICE_MS
                    if (answering && (outcome as? Outcome.Done)?.wrote == true) ears?.echoWrote()
                    if (stretchesGap(outcome)) scheduler?.wrote()
                    // The viewer's own change may be what was noticed: held back here, it still goes out at the next gap.
                    if (why == SyncScheduler.Why.Followed && !push && outcome is Outcome.Done && ears?.owePush() == true) {
                        scheduler?.ask(SyncScheduler.Why.Settled)
                    }
                    val ran = outcome != Outcome.Off
                    // A heard read leaves the write schedule where it was (EG2-1).
                    if (ran && !echo) {
                        val now = System.currentTimeMillis()
                        lastAutoAt[owner.folder.orEmpty()] = now
                        val _ = runCatchingCancellable { settings.setResumeSyncWroteAt(now) }.logFailure("ResumeSync", "setResumeSyncWroteAt")
                    }
                    ran
                }
            },
        ).also {
            scheduler = it
            // Where each profile's last run stood before this process: a restart, or a switch to
            // it, does not start its pause over.
            fun load() {
                val owner = Accounts.stamp
                Background.scope.launch(AccountOwner(owner)) {
                    val stored = runCatchingCancellable { settings.resumeSyncWroteAtNow() }.getOrDefault(0L)
                    val key = owner.folder.orEmpty()
                    lastAutoAt[key] = maxOf(lastAutoAt[key] ?: 0L, stored)
                    // How the last run ended, in the log of this run too: a report sent days later still says why.
                    storedStatus(settings)?.takeIf { it.kind != SyncStatus.Kind.Done }?.let { logStatus("stored", it) }
                }
            }
            load()
            Accounts.onSwitch { load() }
            listen(settings, it)
        }
    }

    /**
     * Before a video opens: the other devices' places taken in, so a video half watched on the
     * phone opens at that point on the TV. Waits at most [PULL_TIMEOUT_MS], at most once a minute;
     * never blocks playback.
     */
    suspend fun pullFor(settings: SettingsStore) {
        if (!runCatchingCancellable { settings.resumeSyncNow() }.getOrDefault(false)) return
        val now = System.currentTimeMillis()
        // Waiting out a failure or a flood wait: the player does not knock on Telegram meanwhile.
        if (SyncRetry.holdUntil(storedStatus(settings), forStart = false) > now) return
        if (now - lastPullAt < MIN_PULL_INTERVAL_MS) return
        lastPullAt = now
        // runCatching goes outside the timeout: inside it would swallow the timeout's own cancellation.
        val _ = runCatchingCancellable { withTimeoutOrNull(PULL_TIMEOUT_MS) { sync(settings, push = false) } }.logFailure("ResumeSync", "withTimeoutOrNull")
    }

    /**
     * Read, merge, take in, write back. [manual] is "Sync now": it runs over a metered line too.
     * [replace] writes this device's lists over a file that could not be read, which only the
     * viewer asks for.
     */
    suspend fun sync(
        settings: SettingsStore,
        push: Boolean = true,
        manual: Boolean = false,
        replace: Boolean = false,
        /** The viewer's answer to the question about which lists to keep (HX96); null asks it when it applies. */
        choice: SyncChoice? = null,
        /** The copy taken before a destructive answer, to put back ([restoreBefore]). */
        restore: SyncDocument? = null,
    ): Outcome {
        // The profile this run is for (HX88): taken when it is asked, before it waits for the lock.
        // Every store write of the run is that profile's, and dropped once another is open, so a
        // switch part way never puts one account's lists into another's stores or file.
        val owner = currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        return lock.withLock {
            // Not for a profile no longer open, nor while a switch is under way.
            if (!OwnedSessions.mayAct(owner)) return@withLock Outcome.Off
            withContext(Dispatchers.IO + AccountOwner(owner)) {
                _running.value = true
                current = currentCoroutineContext()[Job]
                floodSeen = 0
                try {
                    // The line watched for the whole run (HX96): a drop at any point makes a failure
                    // the line's, not the sync's. The state before the run is not news, only a change.
                    val lineDown = java.util.concurrent.atomic.AtomicBoolean(false)
                    val watch = launch { Td.connected.drop(1).collect { if (!it) lineDown.set(true) } }
                    val ran = try {
                        run(settings, push, manual, replace, choice, restore)
                    } finally {
                        watch.cancel()
                    }
                    // A flood wait met on the way is the step's, even when another answer ended the run.
                    val raw = if (ran is Outcome.Failed && ran.floodWaitS <= 0 && floodSeen > 0) ran.copy(floodWaitS = floodSeen) else ran
                    val outcome = settle(raw, lineDown.get() || !Td.connected.value)
                    if (outcome != Outcome.Off) {
                        val _ = runCatchingCancellable {
                            val before = storedStatus(settings)
                            val status = SyncRetry.after(before, statusOf(outcome), floodWaitS = (outcome as? Outcome.Failed)?.floodWaitS ?: 0, random = Random.nextDouble())
                            // Only while sync is on (HX96), but "another account" is that run's own word that it turned sync off.
                            settings.setResumeSyncStatusIfOn(status, always = outcome == Outcome.OtherAccount)
                            if (status.kind != SyncStatus.Kind.Done || before?.kind != SyncStatus.Kind.Done) logStatus(if (manual) "manual" else "run", status)
                            // Sync now or Try again that failed is tried again by itself too (the scheduler's own runs already are).
                            if (status.retryAt > 0L) scheduler(settings).retryLater()
                        }.logFailure("ResumeSync", "setResumeSyncStatusIfOn")
                        if (OwnedSessions.mayAct(owner)) _tried.value = true
                    }
                    outcome
                } finally {
                    current = null
                    _running.value = false
                }
            }
        }
    }

    /** The status the last run stored, null before any or when it cannot be read. */
    private suspend fun storedStatus(settings: SettingsStore): SyncStatus? =
        runCatchingCancellable { settings.resumeSyncStatus.first() }.getOrNull()

    /**
     * One line per run that did not go through (and the first that did after one), so a report
     * shows the cause: the kind, the step and code ([SyncStatus.cause], scrubbed), the count in a
     * row and how long until the next try by itself. No names, titles or ids.
     */
    private fun logStatus(source: String, status: SyncStatus) {
        val now = System.currentTimeMillis()
        val next = maxOf(status.retryAt, status.floodUntil)
        val retry = if (next > now) "retry in ${(next - now + 999) / 1000} s" else "no timed retry"
        val flood = if (status.floodUntil > now) " flood ${(status.floodUntil - now + 999) / 1000} s" else ""
        val cause = status.cause.ifEmpty { "-" }
        Logger.i(TAG, "sync $source: ${status.kind.code} x${status.failures} cause=$cause$flood, $retry")
    }

    /** The last flood wait (seconds) a call of the run under way was handed back; runs take turns under [lock]. */
    @Volatile private var floodSeen = 0

    /** The run under way, for a switch to stop and wait for. */
    @Volatile private var current: Job? = null

    /**
     * Before a switch (HX88): the run under way is cancelled where it can be and waited for, up to
     * [SWITCH_WAIT_MS]; past that the switch goes on, and the run's later writes are dropped (they
     * carry their owner), so a late finish is harmless.
     */
    private val stopBeforeSwitch: suspend () -> Unit = {
        current?.let { job ->
            job.cancel()
            withTimeoutOrNull(SWITCH_WAIT_MS) { job.join() }
        }
    }

    /** How long a switch waits for a sync to stop. */
    const val SWITCH_WAIT_MS = 20_000L

    /** Resets per-profile in-memory state when another profile opens (HX88, HX96). */
    internal fun resetForSwitch() {
        _tried.value = false
        lastPullAt = 0L
        lastSendAt = 0L
        lastSendChat = 0L
        healTried.clear()
        ears?.reset()
        scheduler?.reset()
    }

    init {
        BeforeSwitch.add(stopBeforeSwitch) { if (current != null) com.tmplayer.i18n.L.profilesWaitingSync else null }
        // Another profile open: what this life's runs, pull throttle and pending schedule held was the last profile's (HX88, HX96).
        Accounts.onSwitch { resetForSwitch() }
    }

    /**
     * Moves where the sync file is kept (HX87): a private channel the viewer owns, or Saved
     * Messages for null. It waits for a sync that is running (the file it is writing is finished,
     * never half), then drops what was remembered about the old place; the old copy is left where
     * it is and its place is returned for the viewer to be told. The next sync fills the new
     * place: it reads what is there first, then merges, so a channel already holding a file from
     * another device loses nothing.
     */
    suspend fun changeDestination(settings: SettingsStore, choice: SyncChannelChoice?): String? {
        val owner = currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        return lock.withLock { withContext(AccountOwner(owner)) { SyncDestinations.applyChoice(settings, choice) } }
    }

    /**
     * The viewer's answer to the question about which lists to keep (HX96): the question goes, and
     * a sync runs at once with [choice] (in the app's own scope, so leaving the screen does not stop
     * it half way).
     */
    fun answerConflict(settings: SettingsStore, choice: SyncChoice) {
        val owner = Accounts.stamp
        Background.scope.launch(AccountOwner(owner)) {
            // Kept until a sync applies it (HX96 review): this one failing does not lose it, and the
            // question is not asked again while the file is the one it answered.
            val asked = runCatchingCancellable { settings.syncConflictNow() }.getOrNull()
            runCatchingCancellable { settings.setSyncConflictAnswer(SyncAnswer(choice, asked?.at ?: 0L, System.currentTimeMillis())) }
            conflictDeferred.remove(owner.folder.orEmpty())
            runCatching { sync(settings, manual = true, choice = choice) }
        }
    }

    /**
     * "Restore my lists from before" (HX96 review): the copy taken before the viewer answered "Use
     * this device" or "Use <device>" ([SyncAnswerBackup]) goes into a sync as if every entry of it
     * were made just now, so it comes back here and on the other devices. The copy is forgotten once
     * that sync goes through; a sync that does not keeps it for another try.
     */
    suspend fun restoreBefore(settings: SettingsStore): Outcome {
        val owner = currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        val copy = withContext(Dispatchers.IO) { SyncAnswerBackup.load(stamp = owner) } ?: return Outcome.Off
        val outcome = withContext(AccountOwner(owner)) { sync(settings, manual = true, restore = copy) }
        if (outcome is Outcome.Done) SyncAnswerBackup.clear(owner)
        return outcome
    }

    /**
     * The question put off (Back on the television, a tap outside the dialog): this device's lists
     * stay as they are, nothing is taken in or written, and it is asked again at the next start of
     * the app, or when the viewer presses Sync now.
     */
    fun deferConflict(settings: SettingsStore) {
        // While it waits, a sync still takes in what loses nothing (HX96 review); Settings' sync row
        // reads "Choose which lists to keep" and asks again at once ([SyncWords.action]).
        val owner = Accounts.stamp
        conflictDeferred += owner.folder.orEmpty()
        Background.scope.launch(AccountOwner(owner)) { runCatchingCancellable { settings.setSyncConflict(null) } }
    }

    /**
     * Turns the sync off here and deletes the file (and an older TMPlayer's message) from Saved
     * Messages, and from the chosen channel too when there is one. This device's lists stay. True
     * when there was nothing left to delete afterwards.
     */
    suspend fun turnOffAndDelete(settings: SettingsStore): Boolean {
        val owner = currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        return turnOffAndDelete(settings, owner)
    }

    private suspend fun turnOffAndDelete(settings: SettingsStore, owner: AccountStamp): Boolean = lock.withLock {
        withContext(Dispatchers.IO + AccountOwner(owner)) {
          current = currentCoroutineContext()[Job]
          try {
            val known = runCatchingCancellable { settings.resumeSyncFileNow() }.getOrDefault(0L)
            val knownFileChat = runCatchingCancellable { settings.syncFileChatNow() }.getOrDefault(0L)
            val knownLegacy = runCatchingCancellable { settings.resumeSyncMessageNow() }.getOrDefault(0L)
            val choice = runCatchingCancellable { settings.syncChannelNow() }.getOrNull()
            settings.setResumeSync(false)
            settings.setSyncOldCopy("")
            val session = Td.sessionFor(owner) ?: return@withContext false
            try {
                val td = session.client
                val myId = Td.myId().takeIf { it != 0L } ?: return@withContext false
                val saved = td.createPrivateChat(myId, false).valueOrNull?.id ?: myId
                var clean = true
                // Saved Messages first, then the chosen channel: a copy may be in either, or both.
                val chats = listOfNotNull(saved, choice?.takeIf { it.account == myId }?.chatId)
                for (chat in chats) {
                    val hint = if (knownFileChat == chat || (knownFileChat == 0L && chat == saved)) known else 0L
                    val ids = findFiles(td, chat, hint).map { it.id }.toMutableSet()
                    if (chat == saved) findLegacy(td, chat, knownLegacy)?.let { ids += it.id }
                    if (ids.isEmpty()) continue
                    if (waited { td.deleteMessages(chat, ids.toLongArray(), true) } !is TdlResult.Success) clean = false
                }
                return@withContext clean
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(TAG, "Deleting the sync file failed", e)
                false
            }
          } finally {
            current = null
          }
        }
    }

    private suspend fun run(
        settings: SettingsStore,
        push: Boolean,
        manual: Boolean,
        replace: Boolean,
        choice: SyncChoice?,
        restore: SyncDocument? = null,
    ): Outcome {
        if (!settings.resumeSyncNow()) return Outcome.Off
        val watched = watchedStore ?: return Outcome.Failed(Failures.DEFAULT, where = "start", code = "not installed")
        val bookmarks = bookmarkStore
        if (!manual && holdForLine(settings)) return Outcome.WaitingForUnmetered
        // The owner's own client, never the next profile's that came up while this waited.
        val runOwner = currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        val session = Td.sessionFor(runOwner, connectWaitMs) ?: return Outcome.NoConnection
        val td = session.client
        return try {
            syncRun(settings, watched, bookmarks, runOwner, td, push, manual, replace, choice, restore)
        } catch (e: CancellationException) {
            throw e
        } catch (e: OwnedSessions.ProfileGone) {
            // Another profile opened part way (HX88): not this profile's failure, and nothing more of it is written.
            Outcome.Off
        } catch (e: Exception) {
            Logger.w(TAG, "Resume sync failed", e)
            Outcome.Failed(
                Failures.humanise(e),
                where = "run",
                code = "${e::class.simpleName}: ${e.message.orEmpty()}",
                transient = e is java.io.IOException || transientError(e.message),
            )
        }
    }

    /** One sync over the owner's client: the account, the file's place and both sides' lists, then [SyncPass]. */
    private suspend fun syncRun(
        settings: SettingsStore,
        watched: WatchedStore,
        bookmarks: BookmarkStore?,
        runOwner: AccountStamp,
        td: TdlClient,
        push: Boolean,
        manual: Boolean,
        replace: Boolean,
        choice: SyncChoice?,
        restore: SyncDocument?,
    ): Outcome {
        val myId = Td.myId().takeIf { it != 0L } ?: return Outcome.NoConnection
        val owner = settings.resumeSyncAccountNow()
        if (owner != 0L && owner != myId) {
            // Never one account's lists into another's file: off until turned on again here.
            settings.setResumeSync(false)
            return Outcome.OtherAccount
        }
        val saved = td.createPrivateChat(myId, false).valueOrNull?.id ?: myId
        // Where the file lives: the viewer's private channel only while it is provably theirs alone,
        // else Saved Messages (HX87). A channel that could not be checked: nothing is done this time.
        val place = SyncDestinations.resolve(settings, myId, saved, TdChannelProbe(td))
        if (place is SyncPlace.Unreachable) return Outcome.Failed(place.reason, where = "channel check", code = place.reason)
        val chat = place.chatId
        val inChannel = place is SyncPlace.Channel
        val now = System.currentTimeMillis()
        val pass = SyncPass(settings, watched, bookmarks, runOwner, td, myId, chat, inChannel, now)

        // The older TMPlayer's message first, so its places are here before this device's
        // lists are read.
        val legacy = if (inChannel) null else findLegacy(td, chat, settings.resumeSyncMessageNow())
        pass.received = legacy?.let { takeInLegacy(it, settings, pass.repository, pass.budget, pass::chatTitle) } ?: 0

        val found = pass.readFiles(knownFileFor(settings, chat, saved))
        found.failed?.let { return it }
        var remote = found.remote
        val unreadable = found.unreadable
        val newest = found.newest
        val files = found.files
        if (newest > 0) return Outcome.TooNew(newest)
        if (unreadable && !replace) return Outcome.Unreadable
        lastFile = runOwner.folder.orEmpty() to remote
        // The file as read, for telling whether the write below changes it.
        val read = remote
        // "Restore my lists from before" (HX96 review): the copy taken before a destructive answer
        // joins the file as if every entry of it were made now, so the merge brings back what the
        // answer took away, here and on the other devices.
        val putBack = restore?.takeIf { it.account == 0L || it.account == myId }
        if (putBack != null) remote = SyncDocuments.merge(remote, SyncConflicts.restored(putBack, now), now)

        val base = settings.resumeSyncBaseNow()
        val local = SyncDocuments.collect(
            settings = settings.rawEntries(),
            watched = watched.rawEntries(),
            base = base,
            remoteFavourites = remote.favourites,
            account = myId,
            now = now,
            appVersion = appVersion,
            bookmarks = bookmarks?.rawEntries().orEmpty(),
            remoteResume = remote.resume,
            deviceName = deviceName,
        )

        val taken = pass.takeSides(local, remote, read, base, putBack != null, push, manual, choice)
        val merge = taken.merge ?: return taken.stop!!
        if (!push) return Outcome.Done(pass.received, wrote = false, dropped = 0)
        return pass.push(merge, local, read, base, files, unreadable, legacy)
    }

    /** What [SyncPass.readFiles] found; [failed] is the sync's outcome when a copy could not be read. */
    private class SyncFiles(
        val remote: SyncDocument,
        val unreadable: Boolean,
        val newest: Int,
        val files: List<Message>,
        val failed: Outcome? = null,
    )

    private class SyncMerge(
        val merged: SyncDocument,
        val cappedOut: SyncDropped,
        val apply: SyncApply,
        val imported: Set<String>,
        val answerKept: Boolean,
    )

    private class SidesTaken(val stop: Outcome? = null, val merge: SyncMerge? = null)

    /** One sync's work once its account and place are known. */
    private class SyncPass(
        private val settings: SettingsStore,
        private val watched: WatchedStore,
        private val bookmarks: BookmarkStore?,
        private val runOwner: AccountStamp,
        private val td: TdlClient,
        private val myId: Long,
        private val chat: Long,
        private val inChannel: Boolean,
        private val now: Long,
    ) {
        val budget = Budget(LOOKUP_BUDGET)
        val repository = ChatRepository(td)
        private val titles = HashMap<Long, String>()
        var received = 0

        suspend fun chatTitle(chatId: Long): String =
            titles.getOrPut(chatId) { td.getChat(chatId).valueOrNull?.title.orEmpty() }

        /** Every copy of the file in the chat, read and merged, or why one could not be read. */
        suspend fun readFiles(known: Long): SyncFiles {
            // The file: every copy found, read and merged; nothing is written over one not read.
            val found = findFiles(td, chat, known)
            var remote = SyncDocument(account = myId)
            var unreadable = false
            var newest = 0
            // The copies that are this account's own file: only those are edited, merged into one or
            // deleted. Another account's file (HX96: one the viewer saved here by hand) is left alone,
            // neither read nor written over, and does not stop the sync.
            val files = ArrayList<Message>()
            for (message in found) {
                when (val read = download(td, message)) {
                    is Download.Failed -> return SyncFiles(remote, unreadable, newest, files, Outcome.Failed(read.reason, where = read.where, code = read.code, transient = read.transient))
                    is Download.Bytes -> when (val doc = SyncDocuments.decode(read.bytes, myId)) {
                        is SyncRead.Ok -> {
                            remote = SyncDocuments.merge(remote, doc.doc, now)
                            files += message
                        }
                        is SyncRead.TooNew -> newest = maxOf(newest, doc.version)
                        is SyncRead.OtherAccount -> Logger.w(TAG, "A sync file of another account is in this chat: left alone")
                        SyncRead.NotASyncFile -> {
                            unreadable = true
                            files += message
                        }
                    }
                    Download.TooLarge -> {
                        unreadable = true
                        files += message
                    }
                }
            }
            return SyncFiles(remote, unreadable, newest, files)
        }

        // In: the places through Telegram, so each has this device's own file id; the newest
        // first, as many as the budget allows, the rest at the next sync.
        private suspend fun takeIn(merged: SyncDocument, apply: SyncApply, withLists: Boolean): Set<String> {
            val imported = HashSet<String>()
            for (record in apply.resumeIn.sortedByDescending { it.updatedAt }) {
                if (!budget.take()) break
                val found = repository.lookupMedia(record.chatId, record.messageId) as? MessageLookup.Found ?: continue
                val took = settings.importSyncedResume(
                    record, found.item.fileId, found.item.title, chatTitle(record.chatId),
                    fileName = found.item.fileName,
                    caption = found.item.caption.lineSequence().firstOrNull().orEmpty(),
                )
                if (took) {
                    imported += ProgressKeys.of(record.chatId, record.messageId)
                }
            }
            for ((key, at) in apply.resumeOut) settings.dropSyncedResume(key, at)
            val listChanges = watched.applySync(apply) + (if (withLists) watched.lists.mergeIn(merged.lists) else 0) +
                (bookmarks?.applySync(apply.bookmarksIn, apply.bookmarksOut) ?: 0) +
                settings.applySyncedCorrections(apply.correctionsIn, apply.correctionsOut)
            settings.applySyncedFavourites(apply.favouritesIn, apply.favouritesOut)
            received += imported.size + listChanges + apply.favouritesIn.size + apply.favouritesOut.size
            heal(watched, repository, budget, ::chatTitle)
            return imported
        }

        // While a question waits (HX96 review), what loses nothing still comes in: the newest of
        // each entry both sides hold, and the marks, bookmarks and corrections. No removal is taken
        // in, nothing is written, and the base stays, so the answer finds both sides as they were.
        private suspend fun pullWhileAsked(local: SyncDocument, remote: SyncDocument) {
            val (localSide, remoteSide) = SyncConflicts.pullOnly(local, remote)
            val merged = SyncDocuments.merge(remoteSide, localSide, now)
            takeIn(merged, SyncDocuments.apply(SyncDocuments.clamped(local, now), merged), withLists = false)
        }

        /**
         * What the two sides disagree on is answered or asked about, then what the file holds is taken
         * in here. [SidesTaken.stop] ends the sync; [SidesTaken.merge] is what [push] writes.
         */
        suspend fun takeSides(
            local: SyncDocument,
            remote: SyncDocument,
            read: SyncDocument,
            base: SyncBase,
            puttingBack: Boolean,
            push: Boolean,
            manual: Boolean,
            choice: SyncChoice?,
        ): SidesTaken {
            // This device and the file disagree on the main things (HX96): nothing is taken in or
            // written until the viewer says which to keep. A question put off is asked again at the
            // next start, or at once when the viewer presses Sync now.
            val ownerKey = runOwner.folder.orEmpty()

            // An answer kept from a try that did not go through stands while the file is the one it
            // answered (HX96 review); once another device has written the file since, it is asked again.
            val kept = settings.syncConflictAnswerNow()
            val keptFits = kept?.takeIf { it.fileAt == read.updatedAt.coerceAtLeast(0L) }
            if (kept != null && keptFits == null && choice == null) settings.setSyncConflictAnswer(null)
            val answer = choice ?: keptFits?.choice
            // This device and the file disagree on the main things (HX96): nothing is taken away or
            // written until the viewer says which to keep. A question put off is asked again at the
            // next start, or at once when the viewer presses Sync now.
            if (answer == null && !puttingBack) {
                val conflict = SyncConflicts.check(local, remote, base)
                if (conflict != null) {
                    if (manual) conflictDeferred.remove(ownerKey)
                    if (ownerKey !in conflictDeferred) settings.setSyncConflictIfOn(conflict)
                    pullWhileAsked(local, remote)
                    return SidesTaken(stop = Outcome.Choose)
                }
            } else {
                conflictDeferred.remove(ownerKey)
            }
            val destructive = answer == SyncChoice.KeepHere || answer == SyncChoice.TakeThere
            // A pull before a video opens never applies an answer that takes entries away: the next
            // full sync does, with its backup first.
            if (destructive && !push) {
                pullWhileAsked(local, remote)
                return SidesTaken(stop = Outcome.Done(received, wrote = false, dropped = 0))
            }
            if (settings.syncConflictNow() != null) settings.setSyncConflict(null)
            if (destructive) {
                // Both sides' main lists, kept before anything is taken away (HX96 review), by the first
                // try of this answer only: a retry after a failed write keeps the copy from before.
                val answeredAt = keptFits?.answeredAt ?: now
                val before = withContext(Dispatchers.IO) { SyncAnswerBackup.load(now, runOwner) }
                if (before == null || before.updatedAt < answeredAt) {
                    withContext(Dispatchers.IO) { SyncAnswerBackup.save(SyncConflicts.snapshot(local, remote, now), runOwner) }
                }
            }
            val (localSide, remoteSide) = SyncConflicts.resolve(answer ?: SyncChoice.Merge, local, remote, now)
            // Taking the file's lists takes its places too, the ones removed here included.
            if (answer == SyncChoice.TakeThere) settings.forgetResumeRemovals(remote.resume.map { ProgressKeys.of(it.chatId, it.messageId) })
            val (merged, cappedOut) = SyncDocuments.mergeCounting(remoteSide, localSide, now)
            // The local times compared are the clamped ones, as in the merge.
            val apply = SyncDocuments.apply(SyncDocuments.clamped(local, now), merged)
            val imported = takeIn(merged, apply, withLists = true)

            // What changed here because of the file, and nothing else, until the push below goes
            // through: a removal made here since the last push still has to be pushed.
            settings.setResumeSyncBase(
                base.copy(
                    resumeKeys = base.resumeKeys - apply.resumeOut.keys + imported,
                    favourites = base.favourites - apply.favouritesOut + apply.favouritesIn,
                ),
            )
            return SidesTaken(merge = SyncMerge(merged, cappedOut, apply, imported, kept != null))
        }

        /** The merged lists written to the file where they change it, and remembered as this device's base. */
        suspend fun push(
            merge: SyncMerge,
            local: SyncDocument,
            read: SyncDocument,
            base: SyncBase,
            files: List<Message>,
            unreadable: Boolean,
            legacy: Message?,
        ): Outcome {
            val merged = merge.merged
            val apply = merge.apply
            val imported = merge.imported
            val encoded = SyncDocuments.encode(merged.copy(account = myId, updatedAt = now, appVersion = appVersion, device = deviceName))
            val changed = files.isEmpty() || unreadable || files.size > 1 || !sameLists(read, encoded.doc)
            var wrote = false
            if (changed) {
                // The channel is checked again right before the write: the reads and the merge took time,
                // and nobody may have joined since. Not safe or not known: nothing is written.
                if (inChannel) SyncDestinations.verifyBeforeWrite(settings, TdChannelProbe(td), chat)?.let { return Outcome.Failed(it, where = "channel recheck", code = it) }
                when (val write = write(td, chat, files.firstOrNull(), encoded.bytes, settings, pin = !inChannel)) {
                    WriteResult.Written -> wrote = true
                    WriteResult.WaitingForFile -> return Outcome.WaitingForFile
                    is WriteResult.Failed -> {
                        // Telegram refused the account a post in the channel: Saved Messages for the next hour.
                        if (inChannel && write.refused) SyncDestinations.notePostingRefused(settings)
                        return Outcome.Failed(
                            if (inChannel && write.refused) SyncChannelBlock.PostingBlocked().words() else write.reason,
                            where = write.where,
                            code = write.code,
                            transient = !write.refused && transientError(write.code),
                        )
                    }
                }
                lastFile = runOwner.folder.orEmpty() to encoded.doc
                // Every other copy is in the file now: gone, so one message stays.
                val extra = files.drop(1).map { it.id }
                if (extra.isNotEmpty()) waited { td.deleteMessages(chat, extra.toLongArray(), true) }
            }
            legacy?.let { keepLegacyCurrent(td, chat, it, settings, base, now) }
            // What this device held as the file was read, as changed by the file: a removal made
            // here while the sync ran is still told at the next one.
            settings.setResumeSyncBase(
                SyncBase(
                    resumeKeys = local.resume.mapTo(HashSet()) { ProgressKeys.of(it.chatId, it.messageId) } - apply.resumeOut.keys + imported,
                    favourites = local.favourites.keys - apply.favouritesOut + apply.favouritesIn,
                    at = now,
                ),
            )
            settings.setResumeSyncAccount(myId)
            // Applied and written: the answer kept for a retry has done its work.
            if (merge.answerKept) settings.setSyncConflictAnswer(null)
            return Outcome.Done(received, wrote, dropped = merge.cappedOut.total + encoded.dropped.total)
        }
    }

    /** What one look found: whether there is a file to sync with, and the chats another device chose in it. */
    class SyncPeek(val found: Boolean, val chats: SyncChats?) {
        /** The answer as kept beside the card: the file's own format holding the chats alone; null with no file. */
        @OptIn(ExperimentalEncodingApi::class)
        fun encoded(): String? =
            if (!found) null else Base64.encode(SyncDocuments.encode(SyncDocument(account = KEPT_ACCOUNT, chats = chats)).bytes)

        companion object {
            private const val KEPT_ACCOUNT = 1L

            @OptIn(ExperimentalEncodingApi::class)
            fun chatsOf(encoded: String): SyncChats? {
                val bytes = runCatching { Base64.decode(encoded) }.getOrNull() ?: return null
                return (SyncDocuments.decode(bytes, KEPT_ACCOUNT) as? SyncRead.Ok)?.doc?.chats?.takeIf { it.offers }
            }
        }
    }

    /** The choice of chats another device put in the file, for the offer at the chat question of a new one. */
    suspend fun offeredChats(): SyncChats? = peek()?.chats

    /** What [takeChats] did with the offer: took it whole, kept the present choice for want of some chats, or wrote nothing. */
    enum class Took { All, SomeMissing, Nothing }

    /**
     * Takes another device's choice of chats, from Home's card: "All chats" as it is there, else its
     * chats and folders beside whatever was picked here. A part of the offer is never taken in
     * silence: when a chat cannot be loaded, even after the chat lists were, the present choice
     * stays. Nothing is written while the kids lock holds.
     */
    suspend fun takeChats(settings: SettingsStore, offer: SyncChats): Took {
        val owner = Accounts.stamp
        return withContext(Dispatchers.IO + AccountOwner(owner)) {
            if (settings.kidsLockedNow()) return@withContext Took.Nothing
            val current = settings.addedChats.first()
            val next = if (offer.all) {
                current.copy(mode = AddedMode.All)
            } else {
                val td = Td.sessionFor(owner, connectWaitMs)?.client ?: return@withContext Took.SomeMissing
                val theirs = resolveAll(
                    offer.ids,
                    chat = { id -> td.getChat(id).valueOrNull?.let { AddedChat(id, it.title) } },
                    // True while this list has more to give: TDLib says "Not Found" at its end.
                    loadMore = { archive -> td.loadChats(if (archive) ChatListArchive() else ChatListMain(), ChatListLoad.PAGE) is TdlResult.Success },
                ) ?: return@withContext Took.SomeMissing
                val follows = followAll(offer.folders, FolderBooks.book.value) ?: return@withContext Took.SomeMissing
                if (theirs.isEmpty() && follows.isEmpty()) return@withContext Took.Nothing
                val picked = current.mode == AddedMode.Picked
                val ids = follows.mapTo(HashSet()) { it.id }
                AddedChoice(
                    mode = AddedMode.Picked,
                    chats = ((if (picked) current.chats else emptyList()) + theirs).distinctBy { it.id },
                    folders = current.folders.filter { it.id !in ids } + follows,
                )
            }
            if (Accounts.stamp != owner) return@withContext Took.Nothing
            settings.setAddedChoice(next)
            Took.All
        }
    }

    /** Every offered folder as this account can follow it; null when one cannot be (not read yet, renamed). */
    internal fun followAll(offered: List<SyncFolder>, book: FolderBook): List<AddedFolder>? =
        SyncDocuments.followable(offered, book).takeIf { follows -> offered.all { wanted -> follows.any { it.id == wanted.id } } }

    /**
     * Whether a run stretches the gap before the next, as a write does: the outcomes that stay until
     * the viewer acts would else search and download again at every change.
     */
    internal fun stretchesGap(outcome: Outcome): Boolean = when (outcome) {
        is Outcome.Done -> outcome.wrote
        is Outcome.TooNew, Outcome.Choose, Outcome.Unreadable, Outcome.OtherAccount -> true
        else -> false
    }

    /** The pages of one chat list asked for at most: past every account Telegram allows. */
    private const val MAX_LOAD_PAGES = 100

    /**
     * Every one of [ids], loading the main list and then the archive while one is missing; null when
     * some still cannot be read.
     */
    internal suspend fun resolveAll(ids: List<Long>, chat: suspend (Long) -> AddedChat?, loadMore: suspend (archive: Boolean) -> Boolean): List<AddedChat>? {
        val got = HashMap<Long, AddedChat>()
        suspend fun read() = ids.forEach { id -> if (id !in got) chat(id)?.let { got[id] = it } }
        read()
        for (archive in listOf(false, true)) {
            var pages = 0
            while (got.size < ids.distinct().size && pages++ < MAX_LOAD_PAGES) {
                val more = loadMore(archive)
                read()
                if (!more) break
            }
        }
        return ids.distinct().map { got[it] ?: return null }
    }

    /** True while the line is one the viewer pays for. */
    fun onMeteredLine(): Boolean = connectivity?.metered?.value == true

    /**
     * Looks for the account's sync file, for the offers a new device makes before sync is on. Reads only: nothing is written, sync is not turned on, and the run lock is not held.
     * Saved Messages only, since a new device does not know of a chosen channel. Null on anything
     * that goes wrong before an answer; a newer or another account's file reads as no file. Nothing
     * of it is logged.
     */
    suspend fun peek(): SyncPeek? {
        val owner = Accounts.stamp
        return withContext(Dispatchers.IO + AccountOwner(owner)) {
            try {
                val td = Td.sessionFor(owner, connectWaitMs)?.client ?: return@withContext null
                val myId = td.getMe().valueOrNull?.id ?: return@withContext null
                val saved = td.createPrivateChat(myId, false).valueOrNull?.id ?: myId
                val now = System.currentTimeMillis()
                var searchFailed = false
                val files = findFiles(td, saved, 0L, onFailure = { searchFailed = true })
                val answer = readPeek(myId, now, files.takeUnless { searchFailed }) { message ->
                    when (val read = download(td, message)) {
                        is Download.Bytes -> read.bytes
                        // Past the limit is read, and is no file of ours.
                        Download.TooLarge -> ByteArray(0)
                        is Download.Failed -> null
                    }
                }
                // An empty answer over a dropped line is no answer: it is asked again later.
                if (Accounts.stamp != owner || answer == null || (!answer.found && !Td.connected.value)) null else answer
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(TAG, "Looking for the chats of another device failed: ${e::class.simpleName}")
                null
            }
        }
    }

    /**
     * The look's answer from the files found ([files] null: the search failed) and their bytes
     * ([download] null: failed). Null when any read failed, so that "no file" is never kept for it.
     */
    internal suspend fun <M> readPeek(myId: Long, now: Long, files: List<M>?, download: suspend (M) -> ByteArray?): SyncPeek? {
        var remote = SyncDocument(account = myId)
        var found = false
        for (file in files ?: return null) {
            val ok = SyncDocuments.decode(download(file) ?: return null, myId)
            // A newer format: nothing of this account's files is offered.
            if (ok is SyncRead.TooNew) return SyncPeek(found = false, chats = null)
            if (ok is SyncRead.Ok) {
                found = true
                remote = SyncDocuments.merge(remote, ok.doc, now)
            }
        }
        return SyncPeek(found, remote.chats?.takeIf { it.offers })
    }

    /** Save mobile data on (where it applies) and the line metered: automatic syncs wait. */
    private suspend fun holdForLine(settings: SettingsStore): Boolean {
        val metered = connectivity?.metered?.value ?: return false
        return metered && MeteredPolicy.saveMobileDataInForce(settings.saveMobileDataNow(), television)
    }

    /** The lists of two files alike, whoever wrote them and when. */
    private fun sameLists(a: SyncDocument, b: SyncDocument): Boolean =
        a.copy(account = 0, updatedAt = 0, appVersion = "", device = "") == b.copy(account = 0, updatedAt = 0, appVersion = "", device = "")

    fun statusOf(outcome: Outcome, now: Long = System.currentTimeMillis()): SyncStatus = when (outcome) {
        is Outcome.Done -> SyncStatus(SyncStatus.Kind.Done, now, outcome.received, outcome.dropped)
        Outcome.NoConnection, Outcome.Off -> SyncStatus(SyncStatus.Kind.NoConnection, now)
        Outcome.WaitingForUnmetered -> SyncStatus(SyncStatus.Kind.WaitingForUnmetered, now)
        Outcome.WaitingForFile -> SyncStatus(SyncStatus.Kind.WaitingForFile, now)
        Outcome.OtherAccount -> SyncStatus(SyncStatus.Kind.OtherAccount, now)
        is Outcome.TooNew -> SyncStatus(SyncStatus.Kind.TooNew, now)
        Outcome.Unreadable -> SyncStatus(SyncStatus.Kind.Unreadable, now)
        // A failure of the line is filed as waiting for it, with its words kept for the logs (HX96).
        is Outcome.Failed -> SyncStatus(
            if (outcome.transient) SyncStatus.Kind.NoConnection else SyncStatus.Kind.Failed,
            now,
            detail = outcome.reason,
            cause = SyncRetry.scrub(listOf(outcome.where, outcome.code).filter { it.isNotBlank() }.joinToString(": ")),
        )
        Outcome.Choose -> SyncStatus(SyncStatus.Kind.Choose, now)
    }

    // ---- the file ------------------------------------------------------------------------------

    /**
     * The remembered file message, when it is in [chat]: a sync file id belongs to one chat, so
     * after the destination moved (or fell back to Saved Messages for a while) it is not used
     * there. A device from before HX87 remembers no chat, and its file is in Saved Messages.
     */
    private suspend fun knownFileFor(settings: SettingsStore, chat: Long, saved: Long): Long {
        val at = settings.syncFileChatNow()
        return if (at == chat || (at == 0L && chat == saved)) settings.resumeSyncFileNow() else 0L
    }

    /** Every sync file in Saved Messages: the one remembered, by its caption, pinned, or recent. Newest first. */
    private suspend fun findFiles(td: TdlClient, chatId: Long, known: Long, onFailure: () -> Unit = {}): List<Message> {
        val found = LinkedHashMap<Long, Message>()
        fun keep(message: Message?) {
            // A forwarded copy is the viewer's own message (HX96): never merged into one and deleted.
            if (message != null && isFile(message) && message.sendingState == null && message.forwardInfo == null) found[message.id] = message
        }
        if (known != 0L) keep(waited { td.getMessage(chatId, known) }.valueOrNull)
        val hits = waited { td.searchChatMessages(chatId, null, FILE_TAG, null, 0, 0, SEARCH_LIMIT, SearchMessagesFilterDocument()) }
        if (hits !is TdlResult.Success) onFailure()
        hits.valueOrNull?.messages?.forEach { keep(it) }
        keep(td.getChatPinnedMessage(chatId).valueOrNull)
        if (found.isEmpty()) {
            // Not indexed yet, or search not answering: the newest messages, from TDLib's own copy.
            val history = td.getChatHistory(chatId, 0, 0, HISTORY_LIMIT, false)
            if (history !is TdlResult.Success) onFailure()
            history.valueOrNull?.messages?.forEach { keep(it) }
        }
        return found.values.sortedWith(compareByDescending<Message> { it.date }.thenByDescending { it.id })
    }

    private fun isFile(message: Message): Boolean = SyncEars.isSyncFile(message.content)

    private sealed interface Download {
        class Bytes(val bytes: ByteArray) : Download
        data object TooLarge : Download
        /** [where] and [code]: the step and Telegram's own words, for the log; [transient]: the line, not the file. */
        class Failed(val reason: String, val where: String, val code: String, val transient: Boolean = false) : Download
    }

    /**
     * The file's bytes. A file TDLib already holds is read in place and never fetched again; a
     * copy TDLib says it holds but that is gone (a cache sweep took it) is fetched once more
     * instead of failing every run after (T11).
     */
    private suspend fun download(td: TdlClient, message: Message): Download {
        val file = (message.content as? MessageDocument)?.document?.document ?: return Download.TooLarge
        if (file.size > SyncDocuments.MAX_READ_BYTES || file.expectedSize > SyncDocuments.MAX_READ_BYTES) return Download.TooLarge
        if (file.local?.isDownloadingCompleted == true) {
            val kept = waited { td.readFilePart(file.id, 0, 0) }
            kept.valueOrNull?.data?.let { return Download.Bytes(it) }
            // The copy this device sent itself stays in the upload folder, outside the cache TDLib reads
            // from: read it where it is, since fetching it again would hand back the same path.
            if (Failures.isOutsideCache(kept.errorMessage)) {
                OutsideCacheRead.fromDisk(td, file.id, SyncDocuments.MAX_READ_BYTES.toLong())?.let { return Download.Bytes(it) }
            }
            Logger.i(TAG, "sync file: the kept copy could not be read (${SyncRetry.scrub(kept.errorMessage)}), fetched again")
        }
        // The time limit is each try's own, inside the flood wait: a wait Telegram asked for is waited
        // out, not cut short and called a lost connection. Above the background warm ups' priority, so
        // a Home full of videos warming never starves a file of a few KB.
        val result = waitedOrNull { withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) { td.downloadFile(file.id, DOWNLOAD_PRIORITY, 0, 0, true) } }
            // No answer within the limit: Telegram's own "didn't answer", which the next try by itself follows.
            ?: return Download.Failed(Failures.DEFAULT, "download", "no answer in ${DOWNLOAD_TIMEOUT_MS / 1000} s")
        if (result !is TdlResult.Success) {
            val raw = result.errorMessage
            return Download.Failed(Failures.humanise(raw ?: "download"), "download", raw ?: "no answer", transientError(raw))
        }
        val data = waited { td.readFilePart(file.id, 0, 0) }
        val bytes = data.valueOrNull?.data
            ?: (if (Failures.isOutsideCache(data.errorMessage)) OutsideCacheRead.fromDisk(td, file.id, SyncDocuments.MAX_READ_BYTES.toLong()) else null)
            ?: return Download.Failed(Failures.humanise(data.errorMessage ?: "read"), "read", data.errorMessage ?: "no answer", transientError(data.errorMessage))
        return Download.Bytes(bytes)
    }

    private sealed interface WriteResult {
        data object Written : WriteResult
        data object WaitingForFile : WriteResult

        /** [refused]: Telegram's own word that this account may not post in that chat; [where] and [code] for the log. */
        class Failed(val reason: String, val refused: Boolean = false, val where: String = "write", val code: String = "") : WriteResult
    }

    /**
     * The file put in place: [target] edited when there is one, else sent once and pinned. A
     * file sent within [RESEND_GUARD_MS] and not confirmed yet is waited for, never sent twice.
     */
    private suspend fun write(
        td: TdlClient,
        chatId: Long,
        target: Message?,
        bytes: ByteArray,
        settings: SettingsStore,
        pin: Boolean = true,
    ): WriteResult {
        val dir = uploadDir() ?: return WriteResult.Failed(Failures.DEFAULT, where = "write", code = "no upload folder")
        sweep(dir)
        // Nothing half written: the copy for the upload needs room first, and a full disk is said so.
        if (!hasRoomFor(dir, bytes.size.toLong())) return WriteResult.Failed(L.syncchannelNoSpace, where = "write", code = "no space")
        val now = System.currentTimeMillis()
        val folder = File(dir, now.toString()).apply { mkdirs() }
        val local = File(folder, "$FILE_STEM.json.gz")
        local.writeBytes(bytes)
        val caption = FormattedText("$FILE_TAG\n${L.settingsResumeSyncCaption}", emptyArray())
        val content = InputMessageDocument(InputDocument(InputFileLocal(local.absolutePath), null, true), caption)
        if (target != null) {
            val edited = waited { td.editMessageMedia(chatId, target.id, null, content) }
            if (edited is TdlResult.Success) {
                ears?.wrote(SyncEars.stampOf(edited.result.content))
                settings.setResumeSyncFile(edited.result.id)
                settings.setSyncFileChat(chatId)
                return WriteResult.Written
            }
            // Telegram has this very file already: nothing to write, and not a failure (the web does the same).
            if (edited.errorMessage?.contains("MESSAGE_NOT_MODIFIED") == true) {
                settings.setResumeSyncFile(target.id)
                settings.setSyncFileChat(chatId)
                return WriteResult.Written
            }
            // Gone since it was read (deleted by the viewer): sent anew below. Anything else is tried next time.
            // Only Telegram's own "no such message" counts as gone: an outage or a flood wait on this
            // lookup too would otherwise send a second sync file.
            val gone = when (val answer = td.getMessage(chatId, target.id)) {
                is TdlResult.Success -> false
                is TdlResult.Failure -> StaleEntries.classify(answer.code, answer.message) is MessageLookup.Gone
            }
            if (!gone) {
                return WriteResult.Failed(
                    Failures.humanise(edited.errorMessage ?: "edit"),
                    SyncChannelCheck.refusedPosting(edited.errorMessage),
                    where = "edit",
                    code = edited.errorMessage ?: "no answer",
                )
            }
        }
        // The pause after a new file was sent holds for the chat it was sent to (a file sent to
        // Saved Messages says nothing about the channel); a chat not recorded is taken as this one.
        val storedAt = settings.resumeSyncSentAtNow()
        val sentAt = maxOf(lastSendAt, storedAt)
        val sentChat = if (lastSendAt >= storedAt && lastSendAt > 0) lastSendChat else settings.syncSentChatNow()
        if ((sentChat == 0L || sentChat == chatId) && now - sentAt in 0 until RESEND_GUARD_MS) return WriteResult.WaitingForFile
        lastSendAt = now
        lastSendChat = chatId
        settings.setResumeSyncSentAt(now)
        settings.setSyncSentChat(chatId)
        settings.setResumeSyncFile(0L)
        settings.setSyncFileChat(chatId)
        val options = MessageSendOptions(null, true, false, false, false, 0L, false, null, 0L, 0, false)
        val sent = waited { td.sendMessage(chatId, null, null, options, null, content) }
        if (sent !is TdlResult.Success) {
            return WriteResult.Failed(
                Failures.humanise(sent.errorMessage ?: "send"),
                SyncChannelCheck.refusedPosting(sent.errorMessage),
                where = "send",
                code = sent.errorMessage ?: "no answer",
            )
        }
        // The id given is a stand in until Telegram confirms it: the confirmed one is looked for
        // briefly, then pinned so the viewer sees what it is. Not found yet: found by caption later.
        repeat(CONFIRM_TRIES) {
            delay(CONFIRM_STEP_MS)
            val confirmed = td.getChatHistory(chatId, 0, 0, 10, false).valueOrNull?.messages?.firstOrNull { m ->
                m != null && isFile(m) && m.sendingState == null && m.date * 1000L >= now - 120_000L
            }
            if (confirmed != null) {
                ears?.wrote(SyncEars.stampOf(confirmed.content))
                settings.setResumeSyncFile(confirmed.id)
                // A pin in a channel adds a line to it; the file is found by its caption there.
                if (pin) {
                    val _ = runCatching {
                        OwnedSessions.ensure()
                        td.pinChatMessage(chatId, confirmed.id, true, false)
                    }
                }
                return WriteResult.Written
            }
        }
        return WriteResult.Written
    }

    /** Where the file is written before Telegram uploads it: beside TDLib's own folders. */
    internal fun uploadDir(): File? {
        val paths = Td.paths ?: return null
        val parent = paths.databaseDir.parentFile ?: paths.databaseDir
        return File(parent, "tmplayer-sync").takeIf { it.isDirectory || it.mkdirs() }
    }

    /** Room for the file's copy (and what TDLib makes of it) on the disk [dir] is on; unknown room counts as enough. */
    internal fun hasRoomFor(dir: File, bytes: Long): Boolean {
        val free = DiskInfo.of(dir).freeBytes
        return free <= 0L || free >= bytes * 3 + MIN_FREE_BYTES
    }

    /** Uploads of an hour ago and more: Telegram has them by now. */
    internal fun sweep(dir: File) {
        val old = System.currentTimeMillis() - 60 * 60 * 1000L
        dir.listFiles()?.forEach { if (it.lastModified() < old) it.deleteRecursively() }
    }

    // ---- what came without this device's file id ------------------------------------------------

    /** Marks and Watch later lines from another device, given this device's file id from the message. */
    private suspend fun heal(
        watched: WatchedStore,
        repository: ChatRepository,
        budget: Budget,
        chatTitle: suspend (Long) -> String,
    ) {
        val found = HashMap<String, Pair<MediaItem, String>>()
        for ((chatId, messageId) in watched.withoutFile(HEAL_LIMIT)) {
            val key = ProgressKeys.of(chatId, messageId)
            if (key in healTried) continue
            if (!budget.take()) break
            when (val lookup = repository.lookupMedia(chatId, messageId)) {
                is MessageLookup.Found -> found[key] = lookup.item to chatTitle(chatId)
                else -> healTried += key
            }
        }
        watched.healFiles(found)
    }

    private class Budget(private var left: Int) {
        fun take(): Boolean = left-- > 0
    }

    // ---- an older TMPlayer's message ------------------------------------------------------------

    private suspend fun findLegacy(td: TdlClient, chatId: Long, known: Long): Message? {
        if (known > 0L) {
            val message = waited { td.getMessage(chatId, known) }.valueOrNull
            if (message != null && isLegacy(message)) return message
        }
        return waited { td.searchChatMessages(chatId, null, ResumeSyncDoc.TAG, null, 0, 0, SEARCH_LIMIT, null) }
            .valueOrNull?.messages?.firstOrNull { isLegacy(it) }
    }

    private fun isLegacy(message: Message): Boolean =
        (message.content as? MessageText)?.text?.text?.trimStart()?.startsWith(ResumeSyncDoc.TAG) == true &&
            message.sendingState == null

    /** The older message's places that are newer than this device's, and its removals. */
    private suspend fun takeInLegacy(
        message: Message,
        settings: SettingsStore,
        repository: ChatRepository,
        budget: Budget,
        chatTitle: suspend (Long) -> String,
    ): Int {
        settings.setResumeSyncMessage(message.id)
        val remote = ResumeSyncDoc.decode((message.content as? MessageText)?.text?.text) ?: return 0
        val mine = Backups.resumeOf(settings.rawEntries()).associateBy { ProgressKeys.of(it.chatId, it.messageId) }
        var received = 0
        for (entry in remote.entries.sortedByDescending { it.updatedAt }) {
            val here = mine[entry.key]
            if (here != null && here.updatedAt >= entry.updatedAt) continue
            if (!budget.take()) break
            val found = repository.lookupMedia(entry.chatId, entry.messageId) as? MessageLookup.Found ?: continue
            if (settings.importResume(entry.copy(chatTitle = entry.chatTitle.ifBlank { chatTitle(entry.chatId) }), found.item.fileId)) {
                received++
            }
        }
        for (tomb in remote.tombs) settings.dropSyncedResume(tomb)
        return received
    }

    /** The older message edited to this device's places, when what it says would change. Never sent anew. */
    private suspend fun keepLegacyCurrent(td: TdlClient, chatId: Long, message: Message, settings: SettingsStore, base: SyncBase, now: Long) {
        val text = (message.content as? MessageText)?.text?.text
        val remote = ResumeSyncDoc.decode(text) ?: return
        val records = Backups.resumeOf(settings.rawEntries())
        val local = records.map(ResumeSyncDoc::entryOf)
        val localKeys = local.mapTo(HashSet()) { it.key }
        val tombs = base.resumeKeys.filter { it !in localKeys }.mapNotNull { key ->
            val ids = key.split('_').takeIf { it.size == 2 } ?: return@mapNotNull null
            ResumeSyncDoc.Tomb(ids[0].toLongOrNull() ?: return@mapNotNull null, ids[1].toLongOrNull() ?: return@mapNotNull null, now)
        }
        val merged = ResumeSyncDoc.merge(remote, ResumeSyncDoc.Doc(local, tombs), now)
        val next = ResumeSyncDoc.encode(merged, L.settingsResumeSyncMessage)
        if (next == text) return
        val content = InputMessageText(FormattedText(next, emptyArray()), LinkPreviewOptions(true, "", false, false, false), false)
        waited { td.editMessageText(chatId, message.id, null, content) }
    }

    // ---- flood waits ---------------------------------------------------------------------------

    /**
     * [call], with a FLOOD_WAIT waited out by this call alone, up to [MAX_FLOOD_WAIT_S] and
     * [TRIES] times; any other answer, or a longer wait, is handed back as it came.
     */
    private suspend fun <T> waited(call: suspend () -> TdlResult<T>): TdlResult<T> = waitedOrNull(call)!!

    /** [waited] for a call that may give no answer at all (null: its own time limit ran out), handed back as null. */
    private suspend fun <T> waitedOrNull(call: suspend () -> TdlResult<T>?): TdlResult<T>? {
        // Each call of a run: only while its profile is open (HX88), checked before every try.
        OwnedSessions.ensure()
        val result = waitingOutFlood(TRIES, MAX_FLOOD_WAIT_S, { result -> (result as? TdlResult.Failure)?.let { Failures.floodWaitSeconds(it.message) } }) {
            OwnedSessions.ensure()
            call()
        }
        // A wait still asked for after the tries (or longer than this call waits): the next run waits it out (T11).
        (result as? TdlResult.Failure)?.let { Failures.floodWaitSeconds(it.message) }?.let { floodSeen = maxOf(floodSeen, it) }
        return result
    }

    /** The caption the file is found by; a hashtag, so Telegram's search finds it at once. */
    const val FILE_TAG = "#TMPlayerSyncFile"
    internal const val FILE_STEM = "tmplayer-sync"
    private const val TAG = "ResumeSync"
    private const val START_DELAY_MS = SyncScheduler.START_DELAY_MS
    private const val PULL_TIMEOUT_MS = 2_500L
    private const val MIN_PULL_INTERVAL_MS = 60_000L

    /** Far ahead and fixed: the same stores collect to the same document. */
    private const val FIXED_NOW = Long.MAX_VALUE / 4

    /** A change noticed this soon after a run that answered another device is that run's. */
    private const val ECHO_NOTICE_MS = 2 * SyncWatch.NOTICE_MS + 1_000L
    /** Each try of the file's download; a few KB, so this is Telegram not answering, not a slow line. */
    private const val DOWNLOAD_TIMEOUT_MS = 45_000L

    /** Above the warm ups' 24 ([com.tmplayer.player.StreamWarmup]), below playback's 32. */
    private const val DOWNLOAD_PRIORITY = 28
    private const val SEARCH_LIMIT = 10
    private const val HISTORY_LIMIT = 30
    private const val RESEND_GUARD_MS = 15 * 60 * 1000L
    private const val CONFIRM_TRIES = 10
    private const val CONFIRM_STEP_MS = 2_000L

    /** Messages looked up per sync, for places, the older message's places and file ids together. */
    private const val LOOKUP_BUDGET = 80
    private const val HEAL_LIMIT = 200
    private const val MIN_FREE_BYTES = 1_048_576L
    private const val TRIES = 3
    private const val MAX_FLOOD_WAIT_S = 60
}
