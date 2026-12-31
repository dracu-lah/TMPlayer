package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Credentials
import com.tmplayer.platform.DeviceInfo
import com.tmplayer.platform.KeptLog
import com.tmplayer.platform.Logger
import com.tmplayer.platform.Paths
import com.tmplayer.player.FreshDelete
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AuthorizationState
import dev.g000sha256.tdl.dto.AuthorizationStateClosed
import dev.g000sha256.tdl.dto.AuthorizationStateClosing
import dev.g000sha256.tdl.dto.AuthorizationStateLoggingOut
import dev.g000sha256.tdl.dto.AuthorizationStateWaitCode
import dev.g000sha256.tdl.dto.LogStreamFile
import dev.g000sha256.tdl.dto.AuthorizationStateReady
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPhoneNumber
import dev.g000sha256.tdl.dto.CountryInfo
import dev.g000sha256.tdl.dto.EmailAddressAuthenticationCode
import dev.g000sha256.tdl.dto.FileType
import dev.g000sha256.tdl.dto.FileTypeAnimation
import dev.g000sha256.tdl.dto.FileTypeAudio
import dev.g000sha256.tdl.dto.FileTypeDocument
import dev.g000sha256.tdl.dto.FileTypePhoto
import dev.g000sha256.tdl.dto.FileTypePhotoStory
import dev.g000sha256.tdl.dto.FileTypeProfilePhoto
import dev.g000sha256.tdl.dto.FileTypeSticker
import dev.g000sha256.tdl.dto.FileTypeThumbnail
import dev.g000sha256.tdl.dto.FileTypeVideo
import dev.g000sha256.tdl.dto.FileTypeVideoNote
import dev.g000sha256.tdl.dto.FileTypeVideoStory
import dev.g000sha256.tdl.dto.NetworkType
import dev.g000sha256.tdl.dto.NetworkTypeMobile
import dev.g000sha256.tdl.dto.NetworkTypeMobileRoaming
import dev.g000sha256.tdl.dto.NetworkTypeOther
import dev.g000sha256.tdl.dto.NetworkTypeWiFi
import dev.g000sha256.tdl.dto.OptionValueBoolean
import dev.g000sha256.tdl.dto.OptionValueInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "Td"

/**
 * The single TDLib connection for the whole process.
 *
 * TDLib owns the session on disk, so there is exactly one client and it lives as long as the app
 * does. Logging out closes the client for good, so [clientLoop] builds a replacement: that is the
 * only supported way to log back in.
 */
object Td {

    @Volatile
    private var current: TdlClient? = null

    private val generation = AtomicLong(0)
    private val _session = MutableStateFlow<TdSession?>(null)

    /** Throws if TDLib has not finished starting; every caller here runs after [AuthState.Ready]. */
    val client: TdlClient
        get() = current ?: error("TDLib client is not running")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.tmplayer.platform.JobFailures.handler("Td"))
    private val gate = Mutex()
    private var lastHandled: AuthorizationState? = null

    /** Whether the wait for a line has gone on too long, which turns TDLib's warnings on. */
    @Volatile
    private var lineStuck = false

    /** When the line was last lost, or first found down; 0 while it is up. */
    @Volatile
    private var lineDownSinceMs = 0L

    private fun tdlibLevel(): Int = if (lineStuck) maxOf(TdlibWarnings.WARNING, KeptLog.tdlibVerbosity) else KeptLog.tdlibVerbosity

    /**
     * The way the user chose to sign in, and the deferred that ends the current client's life.
     *
     * Both belong to the login flow rather than to a single update: the choice has to survive
     * being asked the same TDLib question twice, and [replay] has no `closed` of its own.
     */
    private var method = SignInMethod.Undecided

    /** The method a fresh client starts with: what [restartSignIn] was asked to go straight to. */
    private var methodAfterRestart = SignInMethod.Undecided

    @Volatile
    private var closedSignal: CompletableDeferred<Unit>? = null

    private val _auth = MutableStateFlow<AuthState>(AuthState.Connecting)
    val auth: StateFlow<AuthState> = _auth.asStateFlow()

    /**
     * True once the sign in has sat on [AuthState.Connecting] for [CONNECT_TIMEOUT_MS]: Telegram
     * is most likely out of reach, and the screen says so with a Retry ([retryConnecting]).
     * Kept apart from [auth] so the spinner stays what it is and every screen that matches on the
     * state keeps working; a screen that has no use for the hint simply does not read it.
     */
    private val _signInStalled = MutableStateFlow(false)
    val signInStalled: StateFlow<Boolean> = _signInStalled.asStateFlow()

    /**
     * TDLib is logging out (Telegram ended the session, or the viewer signed out) and has not yet
     * closed. Nothing is wrong with the network then, so the sign in's slow help stays away, and
     * [watchLogOut] moves a logout that hangs on by itself.
     */
    private val _endingSession = MutableStateFlow(false)
    val endingSession: StateFlow<Boolean> = _endingSession.asStateFlow()

    /**
     * Telegram ended this session without the viewer signing out (HX23): ended from Telegram's
     * Devices list or by Telegram itself, noticed while the app ran ([apply]) or, for a session
     * that ended while it was closed, by the sign in screen ([markSessionEnded]). The sign in
     * screens say so, and a player open on the old session closes. Cleared by the next sign in.
     */
    private val _sessionEnded = MutableStateFlow(false)
    val sessionEnded: StateFlow<Boolean> = _sessionEnded.asStateFlow()

    /**
     * Whether TDLib's database was on the disk when this run handed TDLib its folder, null before.
     * An app that finds itself signed out logs it ([handleSessionEnd]), so the log tells a session
     * Telegram ended (the database there, its key refused) from one whose files were gone (none),
     * which the sign in screen cannot (an iPad, 2026-11-15).
     */
    @Volatile
    var databaseAtStart: Boolean? = null
        private set

    /**
     * Set by [logOut] and [restartSignIn], so the logout that follows is the viewer's own and not
     * Telegram's. Kept until the next sign in question, past any client a hung logout replaces.
     */
    @Volatile
    private var logOutAsked = false

    /** When a refused request last had the session checked ([noteRequestFailure]). */
    private val lastAuthCheckAt = AtomicLong(0)

    /** When a refused request last had a new client started over a session TDLib still called signed in. */
    @Volatile
    private var lastAuthFreshClientAt = 0L

    /**
     * What was found out about a line that will not come up ([onLineStuck]): the only grounds for
     * saying Telegram is blocked ([ConnectAdvice.hint]). Emptied when the line comes up or the
     * network changes.
     */
    private val _lineEvidence = MutableStateFlow(LineEvidence())
    val lineEvidence: StateFlow<LineEvidence> = _lineEvidence.asStateFlow()

    /**
     * True once a signed in session has had no line to Telegram for [UNREACHABLE_MS] while the
     * network itself is up: Telegram is blocked or out of reach, and a banner offers Retry and a
     * proxy. Cleared once the line has held for UNREACHABLE_CLEAR_MS (a blink does not clear it), or by a Retry ([retryConnecting]).
     */
    private val _unreachable = MutableStateFlow(false)
    val unreachable: StateFlow<Boolean> = _unreachable.asStateFlow()

    /** Bumped by [retryConnecting], so the stall count starts again while the state stays put. */
    private val connectAttempt = MutableStateFlow(0)

    /**
     * Whether any of the app's screens is on view ([onForegroundChanged]). Time spent in the
     * background never counts towards [unreachable]: Android holds a backgrounded app's sockets
     * and TDLib backs off, so the line is down for reasons that say nothing about the network.
     */
    private val foreground = MutableStateFlow(true)

    /** Whether the app is on screen, for a log line. */
    val inView: Boolean get() = foreground.value

    /** Bumped each time the app comes back into view, so the [unreachable] count starts afresh. */
    private val foregroundEpoch = MutableStateFlow(0)

    /** The client [retryConnecting] is closing, whose aborted requests are not a sign in failure. */
    @Volatile
    private var retiring: TdlClient? = null

    /** Completed to try again after a client could not be started at all. See [keepClientRunning]. */
    @Volatile
    private var clientRetry: CompletableDeferred<Unit>? = null

    /** Why the first client could not start, kept for the retries that can only say less. */
    private var startFailure: String? = null

    /**
     * Whether TDLib currently has a line to Telegram.
     *
     * Signing in is not the same thing as being connected: the session is read off disk and the
     * account is ready long before the socket is, and a search sent in that gap comes back empty
     * rather than failing. Wait on this before treating an empty answer as the truth.
     */
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /**
     * The same line in full: waiting for a network, going through a proxy, connecting, catching up
     * or ready. The connecting screen says which, so a wait is never a silent one.
     */
    private val _link = MutableStateFlow(TelegramLink.Starting)
    val link: StateFlow<TelegramLink> = _link.asStateFlow()

    /** Whether the line has been up in this run, so coming up again is a reconnect and not the first connect. */
    @Volatile
    private var linkWasUp = false

    /** What the platform last said about its network ([onNetworkChanged]); unknown on a desktop. */
    private val _network = MutableStateFlow(NetworkFacts())
    val network: StateFlow<NetworkFacts> = _network.asStateFlow()

    /** Whether the signed in account has Telegram Premium (the `is_premium` option). */
    private val _premium = MutableStateFlow(false)
    val premium: StateFlow<Boolean> = _premium.asStateFlow()

    /**
     * The account's own 18+ choice, read from TDLib's options and never set by this app (LG6):
     * `ignore_sensitive_content_restrictions` and `can_ignore_sensitive_content_restrictions`.
     * Both read off until Telegram says otherwise, so a blur is the default.
     */
    private val _sensitiveOption = MutableStateFlow(AccountSensitive.BLURRED)
    val accountSensitive: StateFlow<AccountSensitive> = _sensitiveOption.asStateFlow()

    /**
     * When Telegram last said it is capping this account's download speed
     * (`updateSpeedLimitNotification`), or 0. See [speedLimitedNow].
     */
    @Volatile
    private var speedLimitedAt = 0L

    /** Whether a slow download now is Telegram's cap for an account without Premium ([SpeedLimit]). */
    fun speedLimitedNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        SpeedLimit.limited(_premium.value, speedLimitedAt, nowMs)

    /** Whether TDLib is set to go through one of its stored proxies. See [proxies]. */
    private val _proxyOn = MutableStateFlow(false)
    val proxyOn: StateFlow<Boolean> = _proxyOn.asStateFlow()

    /**
     * The viewer's Telegram folders, in the order they were set up in.
     *
     * Collected here rather than where they are drawn because there is no request that asks for
     * them: TDLib announces the whole set once, shortly after the client starts, and again only
     * when it changes, so a screen that subscribes when it opens would miss the announcement.
     * Started with the client and emptied with it, so the folders go with whoever is signed in.
     */
    private val _folders = MutableStateFlow<List<ChatFolderSummary>>(emptyList())
    val folders: StateFlow<List<ChatFolderSummary>> = _folders.asStateFlow()

    /** Ids of folders that left a received list and whose icon choice is still to be forgotten. */
    val foldersGone = MutableStateFlow<Set<Int>>(emptySet())
    private val _foldersRead = MutableStateFlow(false)

    /** True once Telegram has said which folders there are: until then [folders] is empty, not an answer. */
    val foldersRead: StateFlow<Boolean> = _foldersRead.asStateFlow()

    /**
     * Where Telegram puts "All chats" among [folders]: 0 is first, which is where it is unless
     * the viewer moved it (a Premium account can). The Chats page's chips follow it.
     */
    private val _mainListPosition = MutableStateFlow(0)
    val mainListPosition: StateFlow<Int> = _mainListPosition.asStateFlow()

    /**
     * Videos posted, edited into a message or deleted while the app is open, as TDLib reports
     * them, for every chat. Nothing is fetched to produce these: a post arrives with its message,
     * an edit is reported only when the new content is a video, and a deletion is passed on as the
     * ids, for each listing to check against its own. A listing batches them ([batched]) so a burst
     * of posts is one redraw.
     *
     * TDLib only follows a channel or supergroup closely while it is open; see [watchChat].
     */
    private val _videoChanges = MutableSharedFlow<VideoChange>(
        extraBufferCapacity = VIDEO_CHANGE_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val videoChanges: SharedFlow<VideoChange> = _videoChanges.asSharedFlow()

    /**
     * Tells TDLib the viewer is looking at [chatId] until the returned handle is closed, which is
     * what makes it deliver a channel's or a supergroup's new posts as they happen rather than on
     * the next fetch. Counted, so two screens on the same chat do not close it under each other.
     * Never marks anything read: that is a separate request this app does not make here.
     */
    suspend fun watchChat(chatId: Long): AutoCloseable {
        val first = synchronized(watched) {
            val count = watched.getOrDefault(chatId, 0)
            watched[chatId] = count + 1
            count == 0
        }
        if (first) { val _ = current?.let { runCatching { it.openChat(chatId) } } }
        return AutoCloseable {
            val last = synchronized(watched) {
                val count = watched.getOrDefault(chatId, 0) - 1
                if (count <= 0) watched.remove(chatId) else watched[chatId] = count
                count <= 0
            }
            if (last) current?.let { client -> scope.launch { val _ = runCatching { client.closeChat(chatId) } } }
        }
    }

    private val watched = HashMap<Long, Int>()

    /**
     * Where TDLib keeps its database and files, read by every new client in [sendParameters].
     *
     * Volatile and replaceable rather than set once, because [restart] points the next client at a
     * new files directory. Null until [start].
     */
    @Volatile
    private var currentPaths: Paths? = null

    /**
     * The platform's own folders, as [start] or [restart] had them. [currentPaths] is the open
     * profile's view of them ([AccountDirs.pathsFor], HX88), which is these same folders for the
     * profile adopted in place.
     */
    @Volatile
    private var basePaths: Paths? = null

    /**
     * The other profiles' TDLib caches, measured at the last switch: what the open profile's cache
     * must leave room for, since every profile shares one budget ([cacheCeilingBytes]).
     */
    @Volatile
    var sleepingCacheBytes: Long = 0L
        internal set
    private lateinit var device: DeviceInfo
    private lateinit var credentials: Credentials

    /**
     * The API id this app signs in with, or 0 before [start]: how TMPlayer's own sessions are told
     * apart. The viewer's own id (HX112) once a client runs with it.
     */
    val apiId: Int get() = ownPairInUse?.id ?: if (::credentials.isInitialized) credentials.apiId else 0

    /** The viewer's own pair the live client was given (HX112), or null for the built in one. */
    @Volatile
    private var ownPairInUse: ApiPair? = null

    private val _apiPair = MutableStateFlow(ApiPairStatus())

    /** The open profile's API pair (HX112): the one its database uses and the one asked for. */
    val apiPair: StateFlow<ApiPairStatus> = _apiPair.asStateFlow()

    /** The open profile's pair file, beside its database, or null before [start]. */
    private fun apiPairFile(): File? = currentPaths?.let { ApiPairStore.file(it.databaseDir) }

    /**
     * The pair file whose damage stopped the sign in ([ApiPairTrouble.Damaged]): TDLib was given no
     * parameters, so the client waits for the pair to be entered again ([chooseApiPair]) or for
     * [startOverApiPair]. Null otherwise; a new client clears it ([sendParameters]).
     */
    @Volatile
    private var pairHeldFor: File? = null

    /** Reads the open profile's pair file into [apiPair]: when the screen opens, and after a switch. */
    suspend fun refreshApiPair() {
        val file = apiPairFile() ?: return
        val record = withContext(Dispatchers.IO) { ApiPairStore.read(file) }
        _apiPair.value = record?.let { ApiPairStatus(inUse = it.bound, wanted = it.wanted) } ?: ApiPairStatus(damaged = true)
    }

    /**
     * Asks for [pair] (null: the built in one) on the open profile (HX112). TDLib ties a database to
     * the api_id it was made with, so the pair is saved as wanted and taken up by the next new
     * database: at once when nobody is signed in (the sign in starts over, its database destroyed,
     * which holds no account), after a sign out when somebody is ([ApiPairOutcome.NeedsSignOut]; the
     * screen offers the app's own sign out). Never logs the hash.
     *
     * Over a damaged file the database's pair is not known. While the sign in is held for it, the
     * pair entered is the viewer's word for the one this account signed in with: it is recorded as
     * the database's, and the held client starts with it. With a client running, the pair it was
     * given is the database's.
     */
    suspend fun chooseApiPair(pair: ApiPair?): ApiPairOutcome {
        val file = apiPairFile() ?: return ApiPairOutcome.Failed
        val held = pairHeldFor == file
        val databaseDir = currentPaths?.databaseDir
        val running = ownPairInUse
        val next = withContext(Dispatchers.IO) {
            val onDisk = databaseDir != null && runCatching { File(databaseDir, "td.binlog").isFile }.getOrDefault(false)
            ApiPairStore.change(file) { record ->
                when {
                    record != null -> record.copy(wanted = pair)
                    held -> ApiPairRecord(wanted = pair, bound = if (onDisk) pair else null)
                    else -> ApiPairRecord(wanted = pair, bound = running)
                }
            }
        } ?: return ApiPairOutcome.Failed
        _apiPair.value = ApiPairStatus(inUse = next.bound, wanted = next.wanted)
        if (held) {
            Logger.i(TAG, "API pair entered again over a damaged file: ${if (pair == null) "built in" else "own"}; starting")
            pairHeldFor = null
            restartSignIn()
            return ApiPairOutcome.Restarting
        }
        val state = gate.withLock { lastHandled }?.let(AuthReducer::neutral)
        val outcome = ApiPairChoice.outcome(state, next.pending)
        Logger.i(TAG, "API pair chosen: ${if (pair == null) "built in" else "own"}, $outcome")
        if (outcome == ApiPairOutcome.Restarting) startWithNewDatabase()
        return outcome
    }

    /**
     * The way out of a damaged pair file when the pair is not known any more (HX112): this profile's
     * TDLib database and files are deleted, with its pair file, and the sign in starts afresh with
     * the built in pair. Only while the sign in is held for that file, so TDLib never had the
     * database open; the downloads, the other profiles and the settings stay. The screen confirms first.
     */
    suspend fun startOverApiPair() {
        val paths = currentPaths ?: return
        val file = ApiPairStore.file(paths.databaseDir)
        if (pairHeldFor != file) return
        Logger.i(TAG, "starting over: the API pair file could not be read")
        withContext(NonCancellable + Dispatchers.IO) {
            AccountDirs.clearTdlib(paths)
            ApiPairStore.forget(paths.databaseDir)
            runCatching { renewDatabaseMarker() }
        }
        pairHeldFor = null
        refreshApiPair()
        restartSignIn()
    }

    /**
     * The open profile is signing out (Forget account, HX112): its own pair goes with it, unless
     * [keepPending] and the sign out is how a newly chosen pair is taken up, which then waits for the
     * new database. A profile that is being removed passes false: nothing of it should stay.
     */
    suspend fun forgetApiPair(keepPending: Boolean = true) {
        val paths = currentPaths ?: return
        val file = ApiPairStore.file(paths.databaseDir)
        withContext(Dispatchers.IO) {
            if (keepPending) ApiPairStore.afterSignOut(file) else ApiPairStore.forget(paths.databaseDir)
        }
        refreshApiPair()
    }

    /**
     * A new client over a new database, from a sign in step (nobody signed in): TDLib's destroy,
     * which needs no line to Telegram, unlike a log out. The sign in method chosen is kept.
     */
    private suspend fun startWithNewDatabase() {
        methodAfterRestart = method
        logOutAsked = true
        _auth.value = AuthState.Connecting
        clientRetry?.let {
            it.complete(Unit)
            return
        }
        withContext(NonCancellable) {
            runCatching { current?.destroy() }
            runCatching { renewDatabaseMarker() }
        }
    }

    /** The directories the running client was given (the open profile's), or null before [start]. */
    val paths: Paths? get() = currentPaths

    /**
     * The marker ([DatabaseMarker]) of the database of the profile on [folder] (null: the adopted
     * one), from that profile's own folder, never from the folder a switch points at first; null
     * before [start].
     */
    fun databaseMarkerFor(folder: String?): String? = databaseDirOf(folder)?.let(DatabaseMarker::ensure)

    /** Whether the database of the profile on [folder] is one from before markers, marked [marker] ([DatabaseMarker.fromBeforeMarkers]). */
    fun databaseFromBeforeMarkers(folder: String?, marker: String): Boolean =
        databaseDirOf(folder)?.let { DatabaseMarker.fromBeforeMarkers(it, marker) } == true

    /**
     * The open profile's database is a new one now (a sign out, an ended session): the download
     * rows of the old one dropped, and a new marker.
     *
     * In that order (review LOW): a persist that took its rows before the drop and reads the marker
     * after the renew would tag the old database's rows with the new database's marker. With the
     * drop first, that persist finds the rows gone when it re-checks them ([SettingsStore.saveDownloadQueue]),
     * and one that read the marker before the renew writes the old marker, which is the truth. The
     * rows are dropped again after the renew, so a restore that began between the two (and read the
     * old marker) finds its rows gone and is dropped, not merged.
     */
    fun renewDatabaseMarker(): String? {
        OfflineDownloads.newDatabase()
        betweenDropAndRenew?.invoke()
        val marker = databaseDirOf(Accounts.active.folder)?.let(DatabaseMarker::renew)
        OfflineDownloads.dropRowsQuietly()
        return marker
    }

    /** For tests: runs in [renewDatabaseMarker] between the drop of the rows and the renewal of the marker, where a restore can land. */
    internal var betweenDropAndRenew: (() -> Unit)? = null

    private fun databaseDirOf(folder: String?): java.io.File? =
        basePaths?.let { AccountDirs.pathsFor(it, Profile(id = "db", folder = folder)).databaseDir }

    /** The platform's own folders, which every profile's are found beside, or null before [start]. */
    val platformPaths: Paths? get() = basePaths

    /** For tests: the platform's folders without a client, so the database markers can be read. */
    internal fun platformPathsForTest(paths: Paths?) {
        basePaths = paths
    }

    /**
     * Starts the client once per process; later calls are ignored. Each app supplies where TDLib
     * keeps its files, what the device calls itself, and the API credentials it was built with.
     */
    fun start(paths: Paths, device: DeviceInfo, credentials: Credentials) {
        synchronized(this) {
            if (currentPaths != null) return
            this.device = device
            this.credentials = credentials
            this.basePaths = paths
            this.currentPaths = AccountDirs.pathsFor(paths, Accounts.active)
        }
        // Folders of profiles removed or half made before the last stop: never the open one's.
        // Once the platform's stores and caches are registered, so their copies go too (LOW 1).
        Accounts.book?.let { book -> scope.launch { Accounts.sweepOnceRegistered(book, paths) } }
        // Who each profile signed in as, for the picker and the same account refused twice.
        AccountSwitcher.current()?.attach(scope)
        scope.launch { keepClientRunning() }
        scope.launch {
            // Held up on Telegram (ConnectAdvice.waiting), counted afresh by a retry but not by a
            // move between two states that are both still waiting, such as Connecting to the
            // phone pane with no line yet.
            val waiting = combine(_auth, _link, connectAttempt, _endingSession) { auth, link, attempt, ending ->
                (ConnectAdvice.waiting(auth, link) && !ending) to attempt
            }.distinctUntilChanged().map { it.first }
            AuthStall.watchWaiting(waiting, _signInStalled, SIGN_IN_STALL_MS)
        }
        scope.launch {
            // Signed in, the network up as far as the platform knows, and still no line: the
            // blocked network that otherwise reads as a slow one. A network that is really gone
            // has the offline notice already, so it is left to that.
            // Only while the app is on view, and counted from its return: a phone that was in a
            // pocket comes back with its line down, and that is a reconnect, not a blocked network.
            val held = combine(_auth, _link, _network, connectAttempt, combine(foreground, foregroundEpoch, ::Pair)) { auth, link, network, attempt, (shown, epoch) ->
                ConnectAdvice.unreachable(auth, link, network, shown) to (attempt to epoch)
            }.distinctUntilChanged().map { it.first }
            // On a flapping line the banner stays once shown, until the line has held for UNREACHABLE_CLEAR_MS.
            AuthStall.watchWaiting(held, _unreachable, UNREACHABLE_MS, UNREACHABLE_CLEAR_MS)
        }
        val stuck = combine(_unreachable, _signInStalled) { unreachable, stalled -> unreachable || stalled }
            .distinctUntilChanged()
        scope.launch {
            // While the line is stuck TDLib also says why, for Send logs.
            stuck.collect { held ->
                lineStuck = held
                current?.let { val _ = runCatching { it.setLogVerbosityLevel(tdlibLevel()) } }
            }
        }
        scope.launch {
            // A wait that went on too long is looked into rather than guessed at (HX23), and again
            // for as long as it lasts (GitHub #71). One loop for the open profile, cancelled with it.
            _session.mapNotNull { it?.owner }.distinctUntilChanged().collectLatest {
                _lineEvidence.value = LineEvidence()
                AuthStall.repeatWhile(
                    stuck,
                    LINE_ROUND_MS,
                    onError = { Logger.w(TAG, "checking a line that will not come up failed", it) },
                ) { onLineStuck() }
            }
        }
    }

    /**
     * Runs [clientLoop], and turns anything that escapes it into a sign in failure the user can read.
     *
     * TDLib's native library is loaded by the first client, so a build missing the library for this
     * machine (or one the system refuses to load) throws here, outside any request. Left alone it
     * would end this coroutine, reach only the log, and leave the screen on Connecting for good.
     * The failure screen's Try again ([restartSignIn]) completes [clientRetry] to start over.
     */
    private suspend fun keepClientRunning() {
        while (true) {
            try {
                clientLoop()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Logger.w(TAG, "TDLib client could not run", e)
                current = null
                _session.value = null
                _connected.value = false
                // A class whose static set up failed once answers every later use with a bare
                // NoClassDefFoundError; the first failure is the one that says what went wrong.
                // The sentence is chosen in one place, StartFailures: Windows blocking the DLL, a
                // Linux older than the library, or the raw reason for anything not known yet.
                val reason = startFailure.takeIf { e is NoClassDefFoundError } ?: StartFailures.describe(e)
                if (startFailure == null) startFailure = reason
                val retry = CompletableDeferred<Unit>()
                clientRetry = retry
                _auth.value = AuthState.Failed(reason)
                retry.await()
                clientRetry = null
                _auth.value = AuthState.Connecting
            }
        }
    }

    /**
     * Closes the client and starts a new one over [newPaths], keeping the viewer signed in.
     *
     * TDLib takes its directories once, at start, so moving its files directory means a new
     * client. The database directory should be the same as before, since that is where the
     * session is; only the files directory is expected to change. Returns once the replacement
     * client exists, or after [timeoutMs] if TDLib never reports the old one closed, in which case
     * the old one is abandoned and the new one started anyway.
     *
     * Callers stop everything that reads TDLib's files first (players, the download queue, the
     * watch cache sweep): their file ids and paths belong to the old client. The download queue
     * is not restored again; it is resumed by whoever paused it.
     */
    suspend fun restart(newPaths: Paths, timeoutMs: Long = RESTART_TIMEOUT_MS) {
        check(currentPaths != null) { "Td.start has not been called" }
        basePaths = newPaths
        currentPaths = AccountDirs.pathsFor(newPaths, Accounts.active)
        val before = _session.value?.generation
        val signal = closedSignal
        val td = current
        if (td != null) {
            gate.withLock { perform(td, AuthReducer.close()) }
        }
        val replaced = withTimeoutOrNull(timeoutMs) {
            _session.first { it != null && it.generation != before }
        }
        if (replaced == null) {
            Logger.w(TAG, "TDLib did not report the old client closed; starting a new one anyway")
            signal?.complete(Unit)
            _session.first { it != null && it.generation != before }
        }
    }

    /** The live client's generation, or null between two clients. For [AccountSwitcher]'s host. */
    internal val sessionGeneration: Long? get() = _session.value?.generation

    /** The live client's generation and profile, for a player deciding whether to re-source. */
    val liveGeneration: Long? get() = _session.value?.generation
    val liveOwner: AccountStamp? get() = _session.value?.owner

    /** How many clients have been made so far: the next one's generation is one more. */
    internal val generationsMade: Long get() = generation.get()

    /** The live client, or null between two. */
    internal val sessions: StateFlow<TdSession?> get() = _session

    /** Waits for a client of a generation other than [before]. */
    internal suspend fun awaitSessionAfter(before: Long?) {
        _session.first { it != null && it.generation != before }
    }

    /**
     * Points the next client at [paths] and closes the live one (HX88's switch). Unlike
     * [restart] it never gives up on a client that is slow to close: the client loop opens the
     * next one only once the old one has said Closed, so two clients never hold one folder and a
     * weak TV never has two live. A client that could not start at all is tried again over [paths].
     *
     * [onClosed] runs once the old client has let go and before the next one exists: the moment
     * the stores may become the next profile's, with nothing of the old one still running.
     */
    internal suspend fun reopenFor(paths: Paths, onClosed: () -> Unit) {
        val before = currentPaths ?: return
        val td = synchronized(nextClientLock) {
            currentPaths = paths
            beforeNextClient = onClosed
            current
        }
        try {
            _sessionEnded.value = false
            logOutAsked = false
            databaseAtStart = null
            methodAfterRestart = SignInMethod.Undecided
            clientRetry?.let {
                it.complete(Unit)
                return
            }
            val close = closeRequest()
            if (td != null) gate.withLock { perform(td, close) }
        } catch (e: Throwable) {
            // The live client was never asked to close (HX88 review, LOW 4): the next client it
            // makes one day, after a restart or a lost connection, must open the profile still
            // open, and must not run the switch's hook, which would move the stores to the target.
            undoReopen(before, onClosed)
            throw e
        }
    }

    /** What [reopenFor] sends to close the live client; a test makes it fail. */
    @Volatile
    internal var closeRequest: () -> AuthStep = { AuthReducer.close() }

    /** Points the next client back at [before] and drops [hook], when the hook is still the one asked for. */
    internal fun undoReopen(before: Paths, hook: () -> Unit) {
        synchronized(nextClientLock) {
            if (beforeNextClient === hook) {
                beforeNextClient = null
                currentPaths = before
            }
        }
    }

    /** For tests: the hook a switch left for the next client, or null. */
    internal val pendingSwitchHook: (() -> Unit)? get() = synchronized(nextClientLock) { beforeNextClient }

    private val nextClientLock = Any()

    /** What [reopenFor] asked to run between the old client's close and the next client. */
    private var beforeNextClient: (() -> Unit)? = null

    private suspend fun clientLoop() = coroutineScope {
        while (isActive) {
            val closed = CompletableDeferred<Unit>()
            // Run with the client made, under one lock, so a switch asked for meanwhile is either
            // run here, before the next client exists, or finds this client to close.
            val td = synchronized(nextClientLock) {
                beforeNextClient?.let { hook ->
                    beforeNextClient = null
                    runCatching(hook).onFailure { e -> Logger.w(TAG, "switching the stores to the next profile failed", e) }
                }
                TdlClient.create().also { current = it }
            }
            retiring = null
            _session.value = TdSession(td, generation.incrementAndGet().also(FileIdScope::started))
            lastHandled = null
            method = methodAfterRestart
            methodAfterRestart = SignInMethod.Undecided
            closedSignal = closed

            // Through AuthUpdates: the library can end this flow on the client's Closed without
            // handing it on, and a Closed never heard left the next client never started.
            val updates = launch {
                AuthUpdates.follow(td.authorizationStateUpdates.map { it.authorizationState }) { apply(td, it) }
            }
            val folders = launch {
                td.chatFoldersUpdates.collect { update ->
                    _mainListPosition.value = update.mainChatListPosition
                    val kept = update.chatFolders.mapTo(HashSet()) { it.id }
                    val gone = _folders.value.map { it.id }.filterNot { it in kept }
                    if (gone.isNotEmpty()) foldersGone.value += gone
                    _folders.value = update.chatFolders.map { folder ->
                        // The name is formatted text because Telegram lets a folder carry custom
                        // emoji. Only the plain characters are kept: the rail draws its own icon,
                        // and a custom emoji this client cannot render would print as its
                        // placeholder character.
                        ChatFolderSummary(
                            id = folder.id,
                            title = folder.name.text.text.trim().ifBlank { L.chatsUntitledFolder(folder.id.toString()) },
                            icon = folder.icon.name,
                            color = folder.colorId,
                        )
                    }
                    _foldersRead.value = true
                }
            }
            // A group upgraded to a supergroup: TDLib's own link between the two, cached offline too.
            val upgrades = launch {
                td.basicGroupUpdates.collect { update ->
                    ChatUpgrades.learn(update.basicGroup.id, update.basicGroup.upgradedToSupergroupId)
                }
            }
            val posted = launch {
                td.newMessageUpdates.collect { update ->
                    // Only what a chat's grid lists: a round video or a link preview's video is
                    // found through its own entry (CP81), never added to the grid live.
                    if (!MediaMapper.isVideoContent(update.message.content)) return@collect
                    MediaMapper.fromMessage(update.message, chatProtected = false, chatSensitive = ChatSensitivity.of(td, update.message.chatId))?.let { item ->
                        _videoChanges.tryEmit(VideoChange.Added(update.message.chatId, item))
                    }
                }
            }
            val edited = launch {
                td.messageContentUpdates.collect { update ->
                    if (MediaMapper.isVideoContent(update.newContent)) {
                        _videoChanges.tryEmit(VideoChange.Edited(update.chatId, update.messageId))
                    } else {
                        // Edited into a photo or a text: its tile has to go, or it plays a file
                        // the post no longer has. A message that never was a video is not listed,
                        // so removing it changes nothing.
                        _videoChanges.tryEmit(VideoChange.Removed(update.chatId, setOf(update.messageId), byEdit = true))
                    }
                }
            }
            val deleted = launch {
                td.deleteMessagesUpdates.collect { update ->
                    // fromCache is TDLib tidying its own storage, not anything the chat did.
                    if (update.isPermanent && !update.fromCache && update.messageIds.isNotEmpty()) {
                        _videoChanges.tryEmit(VideoChange.Removed(update.chatId, update.messageIds.toSet()))
                        // The seek bar's own frames of a deleted video go with it (TP1).
                        val _ = runCatching { PreviewStore.forgetMessages(update.chatId, update.messageIds.toList()) }
                    }
                }
            }
            val options = launch {
                td.optionUpdates.collect { update ->
                    if (update.name == "is_premium") _premium.value = (update.value as? OptionValueBoolean)?.value == true
                    val flag = (update.value as? OptionValueBoolean)?.value == true
                    when (update.name) {
                        AccountSensitive.IGNORE_OPTION -> _sensitiveOption.value = _sensitiveOption.value.copy(ignores = flag)
                        AccountSensitive.CAN_IGNORE_OPTION -> _sensitiveOption.value = _sensitiveOption.value.copy(canIgnore = flag)
                    }
                }
            }
            val speedLimit = launch {
                td.speedLimitNotificationUpdates.collect { update ->
                    if (!update.isUpload) {
                        speedLimitedAt = System.currentTimeMillis()
                        Logger.i(TAG, "download speed limited by Telegram")
                    }
                }
            }
            val fetching = launch {
                td.fileUpdates.collect { update ->
                    val file = update.file
                    synchronized(fetches) {
                        fetches.note(
                            file.id, file.local.isDownloadingActive, file.local.downloadedSize,
                            maxOf(file.size, file.expectedSize), System.currentTimeMillis(),
                        )
                    }
                }
            }
            val connection = launch {
                td.connectionStateUpdates.collect { update ->
                    // "Updating" means the socket is up and TDLib is pulling in what it missed.
                    // Requests are answered from that point on, so it counts as connected; waiting
                    // for it to finish would hold the chat list back on a large account.
                    val now = TelegramLink.of(update.state)
                    if (now != _link.value) Logger.i(TAG, "connection: $now")
                    // Back after being down: where nothing else watches the network (the desktop,
                    // iOS), the posters that could not be fetched are asked for again (2026-12-07).
                    if (now.isUp && !_link.value.isUp && linkWasUp) com.tmplayer.online.OnlineMetadata.current?.telegramReconnected()
                    if (now.isUp) linkWasUp = true
                    if (now.isUp && !_link.value.isUp) {
                        com.tmplayer.player.LineWatch.lineBack()
                        PieceHeads.lineBack()
                    }
                    com.tmplayer.player.LineWatch.set(now.isUp)
                    lineDownSinceMs = when {
                        now.isUp -> 0L
                        lineDownSinceMs != 0L -> lineDownSinceMs
                        else -> System.currentTimeMillis()
                    }
                    _link.value = now
                    _connected.value = now.isUp
                    // A line is the end of any wait: what was found out about it is history.
                    if (now.isUp && _lineEvidence.value != LineEvidence()) _lineEvidence.value = LineEvidence()
                }
            }
            // The first update may already have been emitted before we subscribed, so ask
            // once directly. Both paths go through the same mutex-guarded handler.
            val primer = launch {
                // TDLib's own log: logcat on Android, where it writes by itself; a file the app
                // keeps on iOS ([KeptLog]), which has no log an app may read back.
                val _ = KeptLog.tdlibLogPath?.let { path ->
                    runCatching { td.setLogStream(LogStreamFile(path, KeptLog.tdlibMaxBytes, false)) }
                }
                val _ = runCatching { td.setLogVerbosityLevel(tdlibLevel()) }
                // The test build also times each part and names the connection it went to.
                KeptLog.tdlibTags.forEach { tag ->
                    val _ = runCatching { td.setLogTagVerbosityLevel(tag, TdlibWarnings.WARNING) }
                }
                when (val now = td.getAuthorizationState()) {
                    is TdlResult.Success -> apply(td, now.result)
                    // Not fatal: the update flow still delivers the state. Logged because it is
                    // the first thing to look at when a sign in never leaves Connecting.
                    is TdlResult.Failure -> Logger.w(TAG, "getAuthorizationState failed: ${now.message}")
                }
            }

            closed.await()
            updates.cancel()
            posted.cancel()
            edited.cancel()
            upgrades.cancel()
            deleted.cancel()
            synchronized(watched) { watched.clear() }
            connection.cancel()
            fetching.cancel()
            // The next client numbers its files afresh.
            synchronized(fetches) { fetches.clear() }
            options.cancel()
            speedLimit.cancel()
            _premium.value = false
            _sensitiveOption.value = AccountSensitive.BLURRED
            speedLimitedAt = 0L
            folders.cancel()
            // First: an empty list that still reads as an answer would forget the folder rows on Home.
            _foldersRead.value = false
            _folders.value = emptyList()
            foldersGone.value = emptySet()
            _mainListPosition.value = 0
            cachedMyId = 0L
            // Cancelled with the rest of the generation: a client closed while the primer is
            // still waiting on TDLib would otherwise leak a coroutine holding a dead client.
            primer.cancel()
            _connected.value = false
            _link.value = TelegramLink.Starting
            current = null
            _session.value = null
        }
    }

    private suspend fun apply(td: TdlClient, state: AuthorizationState) = gate.withLock {
        // The update flow and the one-off getAuthorizationState() often deliver the same state
        // back to back at startup. Acting twice would send TDLib its parameters twice and surface
        // the second attempt's error as a login failure. Comparing against only the immediately
        // previous state still lets a genuine repeat through: a QR link that expires and sends us
        // back to WaitPhoneNumber has a different state in between.
        if (state == lastHandled) return@withLock
        lastHandled = state

        // A code still awaited when the app starts is the phone route's (AuthFlow.reduce): it is
        // kept, so a wrong number or a cancel goes back to the number, not to the choice.
        if (state is AuthorizationStateWaitCode && method == SignInMethod.Undecided) {
            method = SignInMethod.Phone
            Logger.i(TAG, "a code was still awaited when the app started: back on the code step")
        }
        val step = AuthReducer.reduce(state, method)
        Logger.i(TAG, "auth: ${state::class.simpleName} -> ${step.state::class.simpleName}")
        // Where Telegram says it sent a code, and to which number, masked to its country code and
        // last digits: a code that never comes is either Telegram's or a wrong number, and the log
        // could tell neither (an iPad, 2026-11-16).
        (step.state as? AuthState.Code)?.let { code ->
            Logger.i(
                TAG,
                "code: ${code.delivery}, ${code.length} digits, next ${code.next ?: "none"}, " +
                    "wait ${code.timeout} s, to ${PhoneMask.mask(code.phoneNumber)}",
            )
        }
        val ending = state is AuthorizationStateLoggingOut || state is AuthorizationStateClosing || state is AuthorizationStateClosed
        if (state is AuthorizationStateLoggingOut && !_endingSession.value) {
            KeptLog.signedOut()
            scope.launch { watchLogOut(td) }
        }
        _endingSession.value = ending
        // A logout nobody here asked for is Telegram ending the session (HX23), whether it happened
        // while the app ran or before it opened (TDLib then resumes the logout at start).
        if (SessionCheck.endedByTelegram(AuthReducer.neutral(state), logOutAsked) && !_sessionEnded.value) {
            Logger.i(TAG, "Telegram ended this session")
            _sessionEnded.value = true
        }
        when (state) {
            is AuthorizationStateReady -> {
                _sessionEnded.value = false
                logOutAsked = false
            }
            // The logout is over, whoever asked for it: the next one is news again.
            is AuthorizationStateWaitPhoneNumber -> logOutAsked = false
            else -> Unit
        }
        perform(td, step)
    }

    /**
     * The sign in screen came after an account this device had signed in, with no Sign out in
     * between ([SessionCheck.endedElsewhere]): the session ended while the app was closed. The
     * sign in screens say so until the next sign in.
     */
    fun markSessionEnded() {
        if (_auth.value !is AuthState.Ready) _sessionEnded.value = true
    }

    /**
     * A request came back refused as signed out ([SessionCheck.isAuthError]) while the app shows a
     * signed in session (HX23): a file the player asked for on the TV failed this way for minutes
     * while Home sat on its cached rows. TDLib is asked its state at once; if it still says signed
     * in, a new client is started, which hears from Telegram straight away. At most once per
     * [AUTH_CHECK_GAP_MS], however many requests fail.
     */
    fun noteRequestFailure(code: Int, message: String?) {
        if (!SessionCheck.isAuthError(code, message)) return
        if (_auth.value !is AuthState.Ready) return
        val now = System.currentTimeMillis()
        val last = lastAuthCheckAt.get()
        if (now - last < AUTH_CHECK_GAP_MS || !lastAuthCheckAt.compareAndSet(last, now)) return
        Logger.i(TAG, "a request was refused as signed out ($code); checking the session")
        scope.launch {
            val td = current ?: return@launch
            if (!confirmSignedIn(td)) return@launch
            if (td !== current || now - lastAuthFreshClientAt < AUTH_FRESH_CLIENT_GAP_MS) return@launch
            lastAuthFreshClientAt = now
            Logger.i(TAG, "TDLib calls the session signed in and Telegram refused it; starting a new client")
            replaceClient(td)
        }
    }

    /**
     * Asks TDLib for its state directly, for an update the app may have missed. True when it is
     * still signed in (or did not answer); false when it is not, after handing the state to [apply].
     */
    private suspend fun confirmSignedIn(td: TdlClient): Boolean {
        val result = withTimeoutOrNull(AUTH_CHECK_MS) { td.getAuthorizationState() } ?: return true
        val state = result.valueOrNull ?: return true
        if (state is AuthorizationStateReady) return true
        Logger.i(TAG, "TDLib is ${state::class.simpleName} while the app shows Ready; catching up")
        apply(td, state)
        return false
    }

    /**
     * A sign in or a signed in session that has waited too long for a line ([unreachable],
     * [signInStalled]), looked at every [LINE_ROUND_MS] while it lasts ([LineRound]). TDLib is
     * asked whether the session is still signed in, then the line is checked ([LineProbe]) and
     * what it shows kept as [lineEvidence]. When Telegram's data centres answer and a signed in
     * session still has no line, a new client is started once per wait: on the Mi TV a session
     * Telegram had ended sat on Connecting for many minutes, and only a restart of the app brought
     * the sign in up (HX23). After that its connections are reopened each round.
     */
    private suspend fun onLineStuck() {
        val td = current ?: return
        val line = object : LineClient {
            override var evidence by _lineEvidence::value

            override fun facts() = LineFacts(_auth.value, _link.value, _network.value, foreground.value, _proxyOn.value)

            override fun isCurrent() = td === current

            override suspend fun stillSignedIn() = confirmSignedIn(td)

            override fun checked(found: LineEvidence, facts: LineFacts) {
                if (found.bytesFlowing) Logger.i(TAG, "no line, but a stream is still receiving bytes; keeping the client")
                val down = lineDownSinceMs.takeIf { it != 0L }?.let { (System.currentTimeMillis() - it) / 1000 }
                Logger.i(
                    TAG,
                    "no line for ${down ?: "?"} s on ${facts.network.kind}, foreground ${facts.foreground}: " +
                        "other sites answer ${found.internet}, Telegram answers ${found.telegram}",
                )
            }

            override suspend fun reopen() {
                Logger.i(TAG, "still no line; reopening connections")
                tellNetworkType(td, force = true, announce = false)
            }

            override fun startFresh() {
                Logger.i(TAG, "Telegram answers and this session has no line; starting a new client")
                // Apart from this wait, which the new client's Connecting may end and cancel.
                scope.launch { replaceClient(td) }
            }
        }
        LineRound.run(
            line,
            probe = { LineProbe.run() },
            flowing = { StreamPulse.flowing(System.currentTimeMillis(), Accounts.stamp) },
        )
    }

    /**
     * A logout that hangs on: after a session Telegram ended, TDLib kept trying to tell Telegram
     * over a line that would not come up, and the window waited on "Reaching Telegram" until a
     * Retry (desktop, 2026-10-28). First the connections are reopened, which lets the logout
     * through; if it still has not closed, the client is replaced as Retry does.
     */
    private suspend fun watchLogOut(td: TdlClient) {
        delay(LOG_OUT_NUDGE_MS)
        if (td !== current || !_endingSession.value) return
        Logger.i(TAG, "logging out is slow; reopening connections")
        val _ = runCatchingCancellable { tellNetworkType(td, force = true) }.logFailure("Td", "tellNetworkType")
        delay(LOG_OUT_GIVE_UP_MS)
        if (td !== current || !_endingSession.value) return
        Logger.i(TAG, "logging out did not finish; starting a new client")
        replaceClient(td)
    }

    /** Shows [step]'s state and carries out its action. Called with [gate] held. */
    private suspend fun perform(td: TdlClient, step: AuthStep) {
        // Never let a stale "connecting" overwrite a terminal failure the user still needs to read.
        if (_auth.value !is AuthState.Failed || step.state !is AuthState.Connecting) {
            _auth.value = step.state
        }

        when (step.action) {
            AuthAction.SendParameters -> sendParameters(td)
            // Not awaited under the gate: with no route to Telegram the request waits for one, and
            // holding the gate that long would leave the client's Closing and Closed unhandled, so
            // neither a retry nor a restart could replace it. The link itself arrives as an update.
            AuthAction.RequestQrCode -> {
                scope.launch {
                    val retry = TransientRetry()
                    while (true) {
                        val result = td.requestQrCodeAuthentication(longArrayOf())
                        // A client being replaced answers its open requests with an error; that is the
                        // retry working, not the sign in failing.
                        if (result !is TdlResult.Failure || td !== current || td === retiring) break
                        // A temporary failure ("Request aborted", a timeout, a short flood wait) is
                        // tried again quietly: the screen keeps its connecting state, never an error.
                        val error = RuntimeException(result.message)
                        val flood = Failures.floodWaitSeconds(result.message) ?: 0
                        // Past the tries it keeps waiting at the cap while the failure stays temporary.
                        val wait = retry.nextWaitMs(error)
                            ?: TransientRetry.CAP_MS.takeIf { TransientRetry.isTransient(error) && flood <= TransientRetry.MAX_FLOOD_WAIT_S }
                        if (wait != null) {
                            delay(wait)
                            if (td !== current || td === retiring) break
                            continue
                        }
                        // A flood wait carries its length, which the screen counts down before it
                        // offers the code again, rather than a Try again that fails the same way.
                        _auth.value = AuthState.Failed(
                            Failures.humanise(result.message),
                            Failures.floodWaitSeconds(result.message) ?: 0,
                        )
                        break
                    }
                }
            }
            AuthAction.OnReady -> onReady(td)
            AuthAction.RecreateClient -> closedSignal?.complete(Unit)
            // TDLib answers with Closing and then Closed, and Closed is reduced to RecreateClient
            // above: the replacement is started there, once the old client has let go of the
            // database, rather than here, where it would find the database still locked.
            AuthAction.Close -> { val _ = runCatching { td.close() } }
            AuthAction.None -> Unit
        }
    }

    /**
     * Runs the last TDLib state through the reducer again after [method] has moved.
     *
     * TDLib is not told anything here and sends nothing new: the state it is sitting in has simply
     * come to mean something different now the user has said which way they are signing in.
     * Clearing [lastHandled] is what lets the same state through the duplicate guard once more.
     */
    private suspend fun replay() {
        val td = current ?: return
        val state = gate.withLock { lastHandled.also { lastHandled = null } } ?: return
        apply(td, state)
    }

    /** The user picked a route on the first login screen. */
    suspend fun chooseSignInMethod(chosen: SignInMethod) {
        // Once a QR code is up TDLib is waiting for the other device, and it takes a phone number
        // only from its first question. Starting the sign in over gets back to that question, with
        // the method kept, so it is answered with the number entry this time.
        if (chosen == SignInMethod.Phone && _auth.value is AuthState.Qr) {
            restartSignIn(SignInMethod.Phone)
            return
        }
        method = chosen
        replay()
    }

    /**
     * Runs a sign-in request and waits for TDLib's answer, however long it takes (no timeout, no
     * error): with no line the request stays queued in TDLib and the screen stays in its sending
     * state until TDLib moves on, either answering this request or moving the sign-in to its
     * next step. Null when the step moved on before an answer; the caller then has nothing to say.
     */
    private suspend fun <T> submitting(block: suspend () -> TdlResult<T>): TdlResult<T>? = coroutineScope {
        val from = _auth.value::class
        val call = async { block() }
        val moved = async { _auth.first { it::class != from } }
        val answer = select<TdlResult<T>?> {
            call.onAwait { it }
            moved.onAwait { null }
        }
        call.cancel()
        moved.cancel()
        answer
    }

    /**
     * Sends the phone number Telegram should text. Returns null on success, an error otherwise.
     *
     * The settings argument is left at TDLib's own default: flash calls and the SMS retriever both
     * want permissions this app does not hold, and neither exists on a TV at all.
     */
    suspend fun submitPhoneNumber(phoneNumber: String): String? {
        val td = current ?: return L.errorsNotConnected
        // With no line to Telegram the request waits for one, and the button waited with it. The
        // request stays with TDLib, so if the line comes back the code is still sent and the code
        // screen follows; the viewer is told now, rather than never.
        val result = submitting { td.setAuthenticationPhoneNumber(phoneNumber) }
            ?: return null
        return when (result) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> {
                _auth.value = AuthState.Phone(wrong = true)
                if (result.message.contains("PHONE_NUMBER_INVALID")) {
                    L.errorsPhoneCheck("\u2066$phoneNumber\u2069")
                } else {
                    Failures.humanise(result.message)
                }
            }
        }
    }

    /** Submits the login code Telegram sent. Returns null on success, an error otherwise. */
    suspend fun submitCode(code: String): String? {
        val td = current ?: return L.errorsNotConnected
        // Copied rather than rebuilt: the screen's delivery route, digit count and resend timer all
        // live in this state, and a fresh Code() would blank them the moment a digit is mistyped.
        val current = _auth.value as? AuthState.Code ?: AuthState.Code("")
        return when (val result = td.checkAuthenticationCode(code)) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> {
                _auth.value = current.copy(wrong = true)
                when {
                    result.message.contains("PHONE_CODE_INVALID") -> L.errorsCodeCheck
                    result.message.contains("PHONE_CODE_EXPIRED") ->
                        L.errorsCodeExpired
                    else -> Failures.humanise(result.message)
                }
            }
        }
    }

    /**
     * Gives Telegram the email address it asked for ([AuthState.EmailAddress]); it mails a code
     * there next. Null on success, an error otherwise.
     */
    suspend fun submitEmailAddress(address: String): String? {
        val td = current ?: return L.errorsNotConnected
        val result = submitting { td.setAuthenticationEmailAddress(address.trim()) }
            ?: return null
        return when (result) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> {
                _auth.value = AuthState.EmailAddress(wrong = true)
                if (result.message.contains("EMAIL_INVALID")) L.errorsEmailInvalid else Failures.humanise(result.message)
            }
        }
    }

    /** Submits the code Telegram mailed ([AuthState.EmailCode]). Null on success, an error otherwise. */
    suspend fun submitEmailCode(code: String): String? {
        val td = current ?: return L.errorsNotConnected
        val asked = _auth.value as? AuthState.EmailCode ?: AuthState.EmailCode("")
        val result = submitting {
            td.checkAuthenticationEmailCode(EmailAddressAuthenticationCode(code.trim()))
        } ?: return null
        return when (result) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> {
                _auth.value = asked.copy(wrong = true)
                when {
                    result.message.contains("CODE_INVALID") -> L.errorsCodeCheck
                    result.message.contains("CODE_EXPIRED") -> L.errorsCodeExpired
                    else -> Failures.humanise(result.message)
                }
            }
        }
    }

    /**
     * Every country Telegram knows, with its dial codes, in Telegram's own spelling.
     *
     * Hidden entries are dropped here rather than in the picker: they are countries Telegram will
     * not accept a number from, so nothing above this layer has any use for them.
     */
    suspend fun countries(): List<CountryInfo> {
        val td = current ?: return emptyList()
        return td.getCountries().valueOrNull?.countries.orEmpty().filterNot { it.isHidden }.toList()
    }

    /** The ISO code Telegram guesses from the IP address, blank if it will not guess. */
    suspend fun guessedCountryCode(): String {
        val td = current ?: return ""
        return td.getCountryCode().valueOrNull?.text.orEmpty()
    }

    /**
     * Asks Telegram to send the code again, by whatever route it has decided is next.
     *
     * The reason is left to TDLib's default: the app has not been told the code failed to arrive,
     * only that the user pressed the button, and guessing at a reason would be inventing one.
     */
    suspend fun resendCode(): String? {
        val td = current ?: return L.errorsNotConnected
        return when (val result = td.resendAuthenticationCode()) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> Failures.humanise(result.message)
        }
    }

    private suspend fun sendParameters(td: TdlClient) {
        val paths = currentPaths ?: return
        val binlog = File(paths.databaseDir, "td.binlog")
        val onDisk = runCatching { binlog.isFile }.getOrDefault(false)
        // The viewer's own API pair (HX112): the one this database was made with, or for a new
        // database the one asked for, which the database is bound to from then on.
        // Read and recorded in one step under the store's lock ([ApiPairStore.forClient]). Nothing
        // starts over a file that could not be read or a new database whose pair could not be
        // recorded: either way the next client could open the database with the wrong api_id.
        val pairFile = ApiPairStore.file(paths.databaseDir)
        val pick = when (val start = withContext(Dispatchers.IO) { ApiPairStore.forClient(pairFile, credentials, onDisk) }) {
            is ApiPairStart.Start -> start.pick
            ApiPairStart.Damaged -> {
                Logger.w(TAG, "the API pair file could not be read; the sign in waits for it (database on the disk: $onDisk)")
                ownPairInUse = null
                pairHeldFor = pairFile
                _apiPair.value = ApiPairStatus(damaged = true)
                _auth.value = AuthState.Failed(L.apiidDamaged, apiPair = ApiPairTrouble.Damaged)
                return
            }
            ApiPairStart.Unsaved -> {
                Logger.w(TAG, "the API pair for the new database could not be saved; not starting")
                ownPairInUse = null
                pairHeldFor = null
                _auth.value = AuthState.Failed(L.apiidUnsaved, apiPair = ApiPairTrouble.Unsaved)
                return
            }
        }
        pairHeldFor = null
        ownPairInUse = pick.own
        _apiPair.value = ApiPairStatus(inUse = pick.record.bound, wanted = pick.record.wanted)
        val chosen = pick.credentials
        if (!chosen.present) {
            _auth.value = AuthState.Failed(
                L.errorsNoCredentials,
            )
            return
        }
        databaseAtStart = onDisk
        Logger.i(TAG, if (onDisk) "TDLib's database is on the disk (${binlog.length() / 1024} KB)" else "TDLib's database is not on the disk")
        if (pick.own != null) Logger.i(TAG, "signing in with the viewer's own API ID")
        val result = td.setTdlibParameters(
            useTestDc = false,
            databaseDirectory = paths.databaseDir.absolutePath,
            filesDirectory = paths.filesDir.absolutePath,
            databaseEncryptionKey = ByteArray(0),
            useFileDatabase = true,
            useChatInfoDatabase = true,
            useMessageDatabase = true,
            useSecretChats = false,
            apiId = chosen.apiId,
            apiHash = chosen.apiHash,
            systemLanguageCode = "en",
            deviceModel = device.model,
            systemVersion = device.systemVersion,
            applicationVersion = device.appVersion,
        )
        if (result is TdlResult.Failure) {
            Logger.w(TAG, "TDLib refused its parameters: ${result.message}")
            _auth.value = AuthState.Failed(StartFailures.describeRejected(result.message))
            return
        }
        // Both are answered from TDLib's own database, so they work with no line to Telegram:
        // the network this device is on, and whether a stored proxy is switched on.
        scope.launch { tellNetworkType(td) }
        scope.launch { refreshProxyOn(td) }
    }

    private suspend fun onReady(td: TdlClient) {
        // TdStartOptions says why each is set; every one stays on this device.
        val _ = runCatching {
            for ((name, value) in TdStartOptions.ON_READY) {
                val option = when (value) {
                    is Boolean -> OptionValueBoolean(value)
                    is Int -> OptionValueInteger(value.toLong())
                    else -> continue
                }
                val result = td.setOption(name, option)
                if (result is TdlResult.Failure) Logger.w(TAG, "setOption $name failed: ${result.message}")
            }
        }
    }

    /** Submits the two-step verification password. Returns null on success, an error otherwise. */
    suspend fun submitPassword(password: String): String? {
        val td = current ?: return L.errorsNotConnected
        val asked = _auth.value as? AuthState.Password ?: AuthState.Password("")
        val result = submitting { td.checkAuthenticationPassword(password) }
            ?: return null
        return when (result) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> {
                _auth.value = asked.copy(wrong = true)
                if (result.message == "PASSWORD_HASH_INVALID") L.errorsWrongPassword else Failures.humanise(result.message)
            }
        }
    }

    /**
     * "Forgot password" on the two-step verification step: Telegram mails a recovery code to the
     * account's recovery address ([AuthState.Password.recoveryEmail]). Null on success, with the
     * screen moved to [AuthState.PasswordRecovery]; an error otherwise.
     */
    suspend fun forgotPassword(): String? {
        val td = current ?: return L.errorsNotConnected
        val asked = _auth.value as? AuthState.Password ?: return null
        val pattern = asked.recoveryEmail ?: return L.loginRecoveryNoEmail
        val result = submitting { td.requestAuthenticationPasswordRecovery() }
            ?: return null
        return when (result) {
            is TdlResult.Success -> {
                _auth.value = AuthState.PasswordRecovery(pattern)
                null
            }
            is TdlResult.Failure -> Failures.humanise(result.message)
        }
    }

    /** Checks the mailed recovery code; on success the screen asks for a new password, or none. */
    suspend fun submitRecoveryCode(code: String): String? {
        val td = current ?: return L.errorsNotConnected
        val asked = _auth.value as? AuthState.PasswordRecovery ?: return null
        val clean = code.trim()
        val result = submitting { td.checkAuthenticationPasswordRecoveryCode(clean) }
            ?: return null
        return when (result) {
            is TdlResult.Success -> {
                _auth.value = asked.copy(code = clean, wrong = false)
                null
            }
            is TdlResult.Failure -> {
                _auth.value = asked.copy(wrong = true)
                if (result.message.contains("CODE_INVALID")) L.errorsCodeCheck else Failures.humanise(result.message)
            }
        }
    }

    /**
     * Finishes the recovery with [newPassword] and its [hint]. A blank password turns two-step
     * verification off, which the screen says in so many words before this is called.
     */
    suspend fun finishPasswordRecovery(newPassword: String, hint: String): String? {
        val td = current ?: return L.errorsNotConnected
        val asked = _auth.value as? AuthState.PasswordRecovery ?: return null
        val code = asked.code ?: return null
        val result = submitting {
            td.recoverAuthenticationPassword(code, newPassword, if (newPassword.isEmpty()) "" else hint.trim())
        } ?: return null
        return when (result) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> Failures.humanise(result.message)
        }
    }

    /** Back from the recovery to the password question, which TDLib never left. */
    suspend fun backToPassword() {
        if (_auth.value !is AuthState.PasswordRecovery) return
        replay()
    }

    /**
     * Asks Telegram to reset the login email of an account it signs in by email
     * ([EmailReset.Available]). TDLib answers with a new email code state that carries the wait.
     */
    suspend fun resetEmailAddress(): String? {
        val td = current ?: return L.errorsNotConnected
        val result = submitting { td.resetAuthenticationEmailAddress() }
            ?: return null
        return when (result) {
            is TdlResult.Success -> null
            is TdlResult.Failure -> Failures.humanise(result.message)
        }
    }

    /**
     * TDLib's layout for a national number being typed after [dial]: separators where its country
     * puts them and a "-" for each digit to come ([PhoneFormat]). Null when it has none. Answered
     * from TDLib's own tables, before sign in and with no line to Telegram.
     */
    suspend fun formatPhone(dial: String, national: String): String? {
        val td = current ?: return null
        if (dial.isEmpty()) return null
        return td.getPhoneNumberInfo("+$dial$national").valueOrNull
            ?.takeIf { it.countryCallingCode == dial }
            ?.formattedPhoneNumber
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * The country TDLib places a number in, by its area code where a calling code is shared
     * ("+1 204..." is Canada, "+44 1534..." Jersey). Blank when it cannot tell. From TDLib's own
     * tables, before sign in and with no line to Telegram.
     */
    suspend fun phoneCountry(digits: String): String {
        val td = current ?: return ""
        if (digits.isEmpty()) return ""
        return td.getPhoneNumberInfo("+$digits").valueOrNull?.country?.countryCode.orEmpty()
    }

    /**
     * Logs the live client out of Telegram, and always comes back (GitHub #25): the answer is waited
     * for [timeoutMs] at most, or until [skipLogOut]. Anything but [LogOutEnd.Done] means Telegram
     * did not confirm: the account may still be signed in on its side (Devices ends it), and the
     * caller goes on signing out on this device only. With no connection to Telegram as it is sent,
     * the wait is the short offline one (D23), so a sign out with no network never hangs.
     */
    suspend fun logOut(timeoutMs: Long = LogOutWait.answerMs(offline = !_connected.value)): LogOutEnd {
        logOutAsked = true
        _auth.value = AuthState.Connecting
        val skip = CompletableDeferred<Unit>()
        logOutSkip = skip
        _logOutWaiting.value = true
        // Sent whatever happens to the caller: a cancelled caller (a closing dialog's scope) left
        // the window on Connecting with TDLib still signed in, the request never sent.
        return try {
            withContext(NonCancellable) {
                LogOutWait.run(timeoutMs, skip) { current?.logOut()?.let { it is TdlResult.Success } ?: true }
            }.also { end ->
                // No account, number or name in it: only how the wait ended.
                if (end != LogOutEnd.Done) Logger.w(TAG, "log out did not finish ($end); signing out on this device only")
            }
        } finally {
            if (logOutSkip === skip) logOutSkip = null
            _logOutWaiting.value = false
        }
    }

    /** "Sign out here anyway": ends the wait of a [logOut] under way. Nothing under way, nothing happens. */
    fun skipLogOut() {
        logOutSkip?.complete(Unit)
    }

    @Volatile
    private var logOutSkip: CompletableDeferred<Unit>? = null

    private val _logOutWaiting = MutableStateFlow(false)

    /** A [logOut] is waiting for Telegram: the screens offer [skipLogOut] once it has gone on a while. */
    val logOutWaiting: StateFlow<Boolean> = _logOutWaiting.asStateFlow()

    /**
     * Abandons a half-finished sign-in and goes back to the choice of method, or straight to [next].
     *
     * The password and code steps are dead ends otherwise: somebody who scanned with the wrong
     * account or cannot remember the password has nothing to press. Logging out here throws away
     * an attempt rather than an account, since nobody is signed in yet.
     */
    /**
     * A new QR code on request ("Get a new code"), or the QR route from the code step ("Scan a QR
     * code instead"). TDLib takes requestQrCodeAuthentication at its first question and, with no
     * request pending, while it waits for a sign in code, but not while a QR code is up: there the
     * sign in starts over with the QR method kept, which asks for a fresh code at once. From the
     * code step the request goes straight in, since starting over is a logout, and with Telegram
     * slow to answer that held a spinner for half a minute (an iPad, 2026-11-16).
     */
    suspend fun refreshQrCode() {
        val td = current
        if (td != null && _auth.value is AuthState.Code) {
            method = SignInMethod.Qr
            methodAfterRestart = SignInMethod.Qr
            _auth.value = AuthState.Connecting
            when (val result = td.requestQrCodeAuthentication(longArrayOf())) {
                is TdlResult.Success -> return
                is TdlResult.Failure -> Logger.w(TAG, "a QR code from the code step was refused (${result.message}); starting over")
            }
        }
        restartSignIn(SignInMethod.Qr)
    }

    suspend fun restartSignIn(next: SignInMethod = SignInMethod.Undecided) {
        method = next
        methodAfterRestart = next
        logOutAsked = true
        _auth.value = AuthState.Connecting
        // No client to log out of: the last one could not start, and this is the Try again.
        clientRetry?.let {
            it.complete(Unit)
            return
        }
        // TDLib never took its parameters (a refusal, or the own API pair held the start, HX112):
        // there is no session to log out of, so the parameters are sent again instead.
        if (gate.withLock { lastHandled }?.let(AuthReducer::neutral) == TdAuthorization.WaitParameters) {
            replay()
            return
        }
        val _ = runCatchingCancellable { current?.logOut() }.logFailure("Td", "logOut")
    }

    /**
     * Starts a new client when the sign in has been stuck on Connecting ([signInStalled]).
     *
     * A request TDLib cannot send stays queued, and asking again only queues a second one, so the
     * client is closed and a fresh one opened over the same database, keeping the chosen method.
     * Nobody is signed in at this point, so nothing is lost. If TDLib never reports the old client
     * closed, the new one is started anyway after [RESTART_TIMEOUT_MS], as [restart] does.
     *
     * Anywhere else (a sign in screen, or a signed in session that has lost its line) the client
     * is kept and only its connections are reopened, by telling it the network type again.
     */
    suspend fun retryConnecting() {
        _signInStalled.value = false
        _unreachable.value = false
        connectAttempt.value++
        clientRetry?.let {
            it.complete(Unit)
            return
        }
        val td = current ?: return
        if (_auth.value !is AuthState.Connecting) {
            // On a sign in screen with no line: the client is fine, its sockets are not. Telling
            // it the network again reopens every connection at once instead of after its backoff.
            // A stalled video's nudge comes here too, often on a line that is up: the log says which.
            Logger.i(TAG, OpeningStall.reopenLine(_link.value))
            tellNetworkType(td, force = true)
            return
        }
        Logger.i(TAG, "sign in stalled on Connecting; starting a new client")
        replaceClient(td)
    }

    /**
     * A video's bytes stopped coming ([OpeningStall.nudgeDue]): the connections reopened once, as
     * the stall sheet's Try again does, before the sheet is shown at all, unless bytes still arrive
     * somewhere ([OpeningStall.nudge]). TDLib's download carries on over the new connections by itself.
     *
     * Nothing the player is reading is cancelled here: no read, and no download that is still
     * bringing bytes. With [fileId], TDLib's count of the file's bytes is watched for
     * [OpeningStall.ARRIVING_SAMPLE_MS] first and written to the log (what a report from a slow
     * line needs to tell a cap from a block), and the download is dropped ([dropStalledDownload])
     * only when [dropDownload] and nothing arrived ([OpeningStall.stillArriving]). The desktop's
     * reads re-aim the download themselves ([com.tmplayer.player.TdByteWindow.awaitBytesAt]), so it
     * passes false and gets the log line alone.
     */
    fun nudgeForStream(fileId: Int = 0, dropDownload: Boolean = true) {
        Logger.i(TAG, "a video's bytes stopped${if (fileId > 0) " (file $fileId)" else ""}")
        scope.launch {
            // What TDLib says of the file first, so the log tells a dead download from a slow line.
            if (fileId > 0) {
                runCatchingCancellable { current?.getFile(fileId) }.getOrNull()?.valueOrNull?.let { f ->
                    Logger.i(
                        TAG,
                        OpeningStall.downloadStateLine(
                            fileId = fileId,
                            active = f.local.isDownloadingActive,
                            completed = f.local.isDownloadingCompleted,
                            offset = f.local.downloadOffset,
                            prefix = f.local.downloadedPrefixSize,
                            downloaded = f.local.downloadedSize,
                            size = if (f.size > 0) f.size else f.expectedSize,
                        ),
                    )
                }
            }
            // Then whether its bytes still come, however slowly: such a download is kept (HX111).
            val arriving = if (fileId > 0) runCatchingCancellable { sampleArriving(fileId) }.getOrDefault(false) else false
            if (fileId <= 0) delay(OpeningStall.ARRIVING_SAMPLE_MS)
            OpeningStall.nudge(
                fileArriving = arriving,
                othersArriving = { streamsArriving().also { if (it) Logger.i(TAG, "bytes still arrive; the connections are kept") } },
                reopen = { val _ = runCatchingCancellable { retryConnecting() }.logFailure("Td", "retryConnecting") },
                drop = { if (dropDownload) { val _ = runCatchingCancellable { dropStalledDownload(fileId) }.logFailure("Td", "dropStalledDownload") } },
            )
        }
    }

    /** Whether the playing video or its header reads got bytes during the last sample. */
    private fun streamsArriving(): Boolean =
        StreamPulse.playedFlowing(System.currentTimeMillis(), Accounts.stamp, OpeningStall.ARRIVING_SAMPLE_MS)

    /**
     * Whether [fileId]'s download brings bytes over [OpeningStall.ARRIVING_SAMPLE_MS], logged with
     * TDLib's own figures. False when there is no client or TDLib cannot say.
     */
    private suspend fun sampleArriving(fileId: Int): Boolean {
        val td = current ?: return false
        val before = td.getFile(fileId).valueOrNull ?: return false
        delay(OpeningStall.ARRIVING_SAMPLE_MS)
        val after = td.getFile(fileId).valueOrNull ?: return false
        val arriving = OpeningStall.stillArriving(
            active = after.local.isDownloadingActive,
            before = before.local.downloadedSize,
            after = after.local.downloadedSize,
        )
        val size = if (after.size > 0) after.size else after.expectedSize
        val moved = (after.local.downloadedSize - before.local.downloadedSize).coerceAtLeast(0)
        Logger.i(
            TAG,
            "file $fileId: ${after.local.downloadedSize / 1024} of ${size / 1024} KB on the disk, " +
                "${moved / 1024} KB in ${OpeningStall.ARRIVING_SAMPLE_MS} ms, " +
                "downloading ${after.local.isDownloadingActive}, line ${_link.value}, " +
                "speed limited ${speedLimitedNow()}" + if (arriving) "; still arriving, so the download is kept" else "",
        )
        return arriving
    }

    /**
     * Drops TDLib's download of [fileId], so that the next open asks for the bytes afresh. A
     * download TDLib still calls active but that sends nothing (a video left part way, opened
     * again later: "This video hasn't started", and Try again, which only reopened the connections,
     * did the same until another video was watched) is taken by the stream's open as running, and
     * never asked for again. A file the viewer is downloading is not ours to cancel.
     */
    suspend fun dropStalledDownload(fileId: Int) {
        if (fileId <= 0 || OfflineDownloads.isDownloading(fileId)) return
        val td = current ?: return
        Logger.i(TAG, "dropping the stalled download of file $fileId")
        td.cancelDownloadFile(fileId, onlyIfPending = false)
    }

    /**
     * Closes [td] and opens a fresh client over the same database, keeping the chosen method; if
     * TDLib never reports [td] closed, the new one is started anyway after [RESTART_TIMEOUT_MS].
     */
    private suspend fun replaceClient(td: TdlClient) {
        methodAfterRestart = method
        retiring = td
        val before = _session.value?.generation
        val signal = closedSignal
        val _ = runCatching { td.close() }
        val replaced = withTimeoutOrNull(RESTART_TIMEOUT_MS) {
            _session.first { it != null && it.generation != before }
        }
        if (replaced == null) {
            Logger.w(TAG, "TDLib did not report the stalled client closed; starting a new one anyway")
            signal?.complete(Unit)
        }
    }

    /**
     * Steps back from the number entry to the choice of method.
     *
     * Nothing has been sent to Telegram yet at that point, so unlike [restartSignIn] this is a
     * local change of mind and TDLib stays exactly where it is.
     */
    suspend fun cancelPhoneEntry() {
        method = SignInMethod.Undecided
        replay()
    }

    /**
     * What the platform says about its network, each time it changes. TDLib cannot see the network
     * for itself on Android: told nothing, a switch from Wi-Fi to mobile data leaves it waiting on
     * dead sockets until its own backoff runs out. Told, it reopens them at once. Only a real
     * switch is passed on ([NetworkFacts.isSwitchFrom]), since every call drops every connection,
     * and losing the network is not, since TDLib told it has none would stop trying altogether.
     */
    fun onNetworkChanged(facts: NetworkFacts) {
        val before = _network.value
        _network.value = facts
        if (!facts.isSwitchFrom(before)) return
        // Another network: what the last one showed says nothing about this one.
        _lineEvidence.value = LineEvidence()
        val td = current ?: return
        scope.launch { tellNetworkType(td) }
    }

    /** The system lets the app use its network again: with no line, the connections are reopened at once. */
    fun onNetworkUnblocked() {
        if (_link.value.isUp) return
        reopenConnections("the network is let through again")
    }

    /**
     * The app came into view ([visible]) or left it. Coming back with no line, TDLib is told the
     * network again, which reopens its connections at once rather than after the backoff it built
     * up while the app was in the background: what Telegram's own apps do on resume. A line that
     * is already up is left alone, since the call drops every connection.
     */
    fun onForegroundChanged(visible: Boolean) {
        if (foreground.value == visible) return
        foreground.value = visible
        if (!visible) {
            leftAtMs = System.currentTimeMillis()
            return
        }
        if (leftAtMs != 0L && _link.value.isUp) onWake(System.currentTimeMillis() - leftAtMs)
        foregroundEpoch.value++
        val td = current ?: return
        if (_auth.value !is AuthState.Ready || _link.value.isUp) return
        Logger.i(TAG, "back in view with no line; reopening connections")
        scope.launch { tellNetworkType(td, force = true) }
    }

    /**
     * The screen came back after [awayMs] (sleep, standby, Doze). Away more than 30 s, TDLib
     * is told the network again even when the link reads up: its sockets may be dead and a read would
     * wait out its 60 s ([com.tmplayer.player.DownloadWindow.wakeNeedsReconnect]).
     */
    fun onWake(awayMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val flowing = StreamPulse.flowing(nowMs, Accounts.stamp)
        if (!com.tmplayer.player.DownloadWindow.wakeNeedsReconnect(awayMs, nowMs - lastWakeAtMs, flowing)) return
        val td = current ?: return
        if (_auth.value !is AuthState.Ready) return
        lastWakeAtMs = nowMs
        Logger.i(TAG, "woke after ${awayMs / 1000} s; asking TDLib to reconnect")
        scope.launch { tellNetworkType(td, force = true) }
    }

    /**
     * Every connection dropped and opened again, for a download whose bytes stopped (BG-1b). The
     * network type told again and nothing else: [retryConnecting] also clears the banners.
     */
    fun reopenConnections(reason: String) {
        val td = current ?: return
        if (_auth.value !is AuthState.Ready) return
        val ran = OpeningStall.reopenUnlessPlaying(System.currentTimeMillis(), Accounts.stamp) {
            Logger.i(TAG, "reopening connections: $reason")
            val _ = scope.launch { tellNetworkType(td, force = true) }
        }
        if (!ran) Logger.i(TAG, "not reopening connections ($reason): a video's bytes still arrive")
    }

    /**
     * Every connection dropped and opened again for one part of a playing video that does not come
     * while others do ([com.tmplayer.player.TdByteWindow.reopenOnStall], test build only). Unlike
     * [reopenConnections], arriving bytes do not veto it, and no waiting reader is told the line is
     * back. False with no client or not signed in.
     */
    suspend fun reopenForMissingPart(): Boolean {
        val td = current ?: return false
        if (_auth.value !is AuthState.Ready) return false
        Logger.i(TAG, "reopening connections: a video's next part is missing")
        tellNetworkType(td, force = true, announce = false)
        return true
    }

    private var lastWakeAtMs = 0L
    private var leftAtMs = 0L

    // [announce] false for a nudge on a line that is still down: waiting readers are not told it is back.
    private suspend fun tellNetworkType(td: TdlClient, force: Boolean = false, announce: Boolean = true) {
        val facts = _network.value
        // The desktop knows nothing about its network, and TDLib's default is already "other";
        // a Retry ([force]) still says it, for the reopened connections.
        if (!facts.known && !force) return
        val type: NetworkType = when (facts.kind) {
            NetworkKind.WiFi -> NetworkTypeWiFi()
            NetworkKind.Mobile -> NetworkTypeMobile()
            NetworkKind.Roaming -> NetworkTypeMobileRoaming()
            NetworkKind.Ethernet, NetworkKind.Other -> NetworkTypeOther()
        }
        val result = runCatching { td.setNetworkType(type) }.getOrNull()
        if (result is TdlResult.Failure) Logger.w(TAG, "setNetworkType failed: ${result.message}")
        else if (announce) com.tmplayer.player.LineWatch.lineBack()
    }

    /**
     * The proxies TDLib has stored, which it keeps in its own database and so across restarts and
     * sign outs. Usable before sign in, which is the point: where Telegram is blocked the sign in
     * cannot happen without one. Empty with no client.
     */
    suspend fun proxies(): List<ProxyEntry> {
        val td = current ?: return emptyList()
        val list = td.getProxies().valueOrNull?.proxies.orEmpty().map(ProxyEntry::of)
        _proxyOn.value = list.any { it.enabled }
        return list
    }

    /** Stores [spec] and, with [enable], switches TDLib over to it. Null on success, an error otherwise. */
    suspend fun addProxy(spec: ProxySpec, enable: Boolean = true): String? {
        val td = current ?: return L.errorsNotConnected
        if (!spec.isComplete) return L.proxyFormInvalid
        val result = td.addProxy(spec.toTdlib(), enable, "")
        if (result is TdlResult.Failure) return Failures.humanise(result.message)
        afterProxyChange(td)
        return null
    }

    suspend fun enableProxy(id: Int): String? {
        val td = current ?: return L.errorsNotConnected
        val result = td.enableProxy(id)
        if (result is TdlResult.Failure) return Failures.humanise(result.message)
        afterProxyChange(td)
        return null
    }

    /** Back to a direct connection; the proxies stay stored. */
    suspend fun disableProxy(): String? {
        val td = current ?: return L.errorsNotConnected
        val result = td.disableProxy()
        if (result is TdlResult.Failure) return Failures.humanise(result.message)
        afterProxyChange(td)
        return null
    }

    suspend fun removeProxy(id: Int): String? {
        val td = current ?: return L.errorsNotConnected
        val result = td.removeProxy(id)
        if (result is TdlResult.Failure) return Failures.humanise(result.message)
        afterProxyChange(td)
        return null
    }

    /**
     * How long Telegram takes to answer through [spec], in milliseconds, or null with the reason
     * when it does not. TDLib gives up on its own; the ceiling is for a request it never answers.
     */
    suspend fun pingProxy(spec: ProxySpec): Pair<Long?, String?> {
        val td = current ?: return null to L.errorsNotConnected
        val result = withTimeoutOrNull(PING_TIMEOUT_MS) { td.pingProxy(spec.toTdlib()) }
            ?: return null to L.proxyPingFailed
        return when (result) {
            is TdlResult.Success -> (result.result.seconds * 1000).toLong() to null
            is TdlResult.Failure -> {
                Logger.i(TAG, "proxy ping failed: ${result.message}")
                null to L.proxyPingFailed
            }
        }
    }

    /** A proxy switched on or off is a new way to Telegram, so the sign in's wait counts again. */
    private suspend fun afterProxyChange(td: TdlClient) {
        refreshProxyOn(td)
        _signInStalled.value = false
        connectAttempt.value++
    }

    private suspend fun refreshProxyOn(td: TdlClient) {
        val list = td.getProxies().valueOrNull?.proxies ?: return
        _proxyOn.value = list.any { it.isEnabled }
    }

    /**
     * The running client, signed in or not. The iOS player plays a downloaded video from its file
     * without waiting for the sign in (iosPlayer in gradle/ios-apple-variant.gradle.kts).
     */
    suspend fun awaitAnySession(): TdSession = _session.filterNotNull().first()

    /** Waits for an authorized client and returns the generation it belongs to. */
    suspend fun awaitAuthorizedSession(): TdSession =
        combine(_auth, _session) { auth, session ->
            session?.takeIf { auth is AuthState.Ready }
        }.filterNotNull().first()

    /** Remote-only work waits without a timeout until this exact session has a connection. */
    suspend fun awaitConnectedSession(): TdSession {
        while (true) {
            val session = awaitAuthorizedSession()
            _connected.first { it }
            if (session.isCurrent()) return session
        }
    }

    /**
     * The same wait, given up on after [timeoutMs].
     *
     * The unbounded version is right for background work and wrong for anything a viewer is
     * watching a spinner for: on a device that never gets a socket it waits forever. Null means
     * the time ran out, which callers turn into an offline state with a Retry rather than a hang.
     */
    suspend fun awaitConnectedSessionOrNull(timeoutMs: Long = CONNECT_TIMEOUT_MS): TdSession? =
        withTimeoutOrNull(timeoutMs) { awaitConnectedSession() }

    /**
     * The live client of [owner]'s account (HX88), connected, or null: null while a switch is
     * under way, once another profile is open, and when the client that came up meanwhile is the
     * next profile's. Every job that writes to Telegram takes its session here, never through
     * [awaitConnectedSessionOrNull], so a run of one profile never sends into another's account.
     */
    suspend fun sessionFor(owner: AccountStamp, timeoutMs: Long = CONNECT_TIMEOUT_MS): TdSession? =
        OwnedSessions.await(owner, mayAct = { OwnedSessions.mayAct(owner) }, ownerOf = { it.owner }, timeoutMs = timeoutMs) {
            awaitConnectedSession()
        }

    /** [owner]'s account id, asked on its own session ([sessionFor]); 0 while that profile cannot answer. */
    suspend fun ownerId(owner: AccountStamp): Long = sessionFor(owner)?.client?.getMe()?.valueOrNull?.id ?: 0L

    /**
     * When Telegram's flood wait expires, as a wall-clock stamp, or zero when nothing is waiting.
     *
     * Recorded rather than only humanised, so a manual Refresh can decline to make things worse.
     * Pressing it during a flood wait cannot succeed, and every press extends the wait.
     */
    @Volatile
    private var floodWaitUntilMs = 0L

    private val _floodWaitUntil = MutableStateFlow(0L)

    /**
     * The same stamp as a flow, for the status corner that counts down to it (WP-100): zero for
     * none. It is not cleared when the wait ends; the reader subtracts the clock.
     */
    val floodWaitUntil: StateFlow<Long> = _floodWaitUntil.asStateFlow()

    /** Records a flood wait if [message] carries one. Returns the seconds Telegram named. */
    fun noteFailure(message: String?): Int? {
        val seconds = Failures.floodWaitSeconds(message) ?: return null
        floodWaitUntilMs = System.currentTimeMillis() + seconds * 1000L
        _floodWaitUntil.value = floodWaitUntilMs
        return seconds
    }

    /** How long a caller should hold off, in seconds; zero when there is nothing to wait for. */
    fun floodWaitRemainingSeconds(): Int {
        val left = floodWaitUntilMs - System.currentTimeMillis()
        return if (left <= 0) 0 else ((left + 999) / 1000).toInt()
    }

    suspend fun storageUsedBytes(): Long =
        current?.getStorageStatisticsFast()?.valueOrNull?.filesSize ?: 0L

    /**
     * The video a stored row points at, asked for again from Telegram.
     *
     * Continue watching keeps a TDLib file id, and a file id is only good for the instance that
     * issued it: after a restart, a re-login or a database rebuild it resolves to nothing or to a
     * different file. TDLib also refuses to download a file it cannot trace back to a message it
     * has seen this session.
     *
     * Fetching the message fixes both: the id comes back current, and TDLib has the message as the
     * file's source, so the download goes through. Null when the message is gone or unreachable,
     * which leaves the caller with the stored row: that copy still plays if it is already on disk.
     */
    suspend fun refreshMedia(chatId: Long, messageId: Long): MediaItem? {
        val td = current ?: return null
        return (ChatRepository(td).lookupMedia(chatId, messageId).also { noteAnswer(td, chatId, messageId, it) }
            as? MessageLookup.Found)?.item
    }

    /**
     * [refreshMedia] with the reason when there is no video: gone for good (reported to
     * [GoneVideos]) or not answered within [timeoutMs], which a caller treats as "keep what is
     * stored and carry on" (HX21). For a kept video being opened, where a wait without end would be
     * a spinner without end.
     */
    suspend fun lookupMedia(chatId: Long, messageId: Long, timeoutMs: Long = LOOKUP_TIMEOUT_MS): MessageLookup {
        val td = current ?: return MessageLookup.Unreachable
        return try {
            val answer = withTimeoutOrNull(timeoutMs) { ChatRepository(td).lookupMedia(chatId, messageId) }
                ?: MessageLookup.Unreachable
            noteAnswer(td, chatId, messageId, answer)
            answer
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Logger.w(TAG, "Looking up $chatId/$messageId failed", failure)
            MessageLookup.Unreachable
        }
    }

    /**
     * Whether Telegram lets this video leave TMPlayer's own player: kept as a copy, exported,
     * shared, cast or opened in another app. True only when Telegram says its chat lets it be
     * saved; fails closed, so a message that cannot be looked up, a session that is not up, a
     * timeout and an error all answer false. A video with no message (a file on the device) is
     * not Telegram's to restrict, so it answers true. In-app downloads use [mayKeepDownload].
     */
    suspend fun maySave(chatId: Long, messageId: Long): Boolean {
        if (chatId == 0L || messageId == 0L) return true
        return (lookupMedia(chatId, messageId) as? MessageLookup.Found)?.item?.canBeSaved ?: false
    }

    /**
     * True only when Telegram answers that the video's chat now restricts saving. Unlike [maySave]
     * an unanswered question is false here, so a flaky link never ends a cast that was allowed.
     */
    suspend fun restrictsSaving(chatId: Long, messageId: Long): Boolean {
        if (chatId == 0L || messageId == 0L) return false
        return (lookupMedia(chatId, messageId) as? MessageLookup.Found)?.item?.canBeSaved == false
    }

    /**
     * Whether a finished in-app download may be moved into Downloads, asked at the last moment: a
     * channel can turn "restrict saving content" on after a download was queued. True when Telegram
     * cannot be reached, because the download was allowed when it was asked for and must not be
     * lost to a dropped connection. Not for sharing or handing out: that is [maySave].
     */
    suspend fun mayKeepDownload(chatId: Long, messageId: Long): Boolean {
        if (chatId == 0L || messageId == 0L) return true
        return runCatchingCancellable { refreshMedia(chatId, messageId) }.getOrNull()?.canBeSaved ?: true
    }

    /** Verifies both TDLib's flag and the actual file before promising offline playback. */
    suspend fun localFileAvailability(fileId: Int): LocalFileAvailability {
        val td = current ?: return LocalFileAvailability.Missing
        val file = td.getFile(fileId).valueOrNull ?: return LocalFileAvailability.Missing
        val local = file.local
        val diskFile = local.path.takeIf { it.isNotBlank() }?.let(::File)
        return LocalFilePolicy.evaluate(
            downloadCompleted = local.isDownloadingCompleted,
            pathPresent = diskFile != null,
            regularFile = diskFile?.isFile == true,
            length = diskFile?.length() ?: 0,
            size = file.size,
            expectedSize = file.expectedSize,
        )
    }

    /**
     * The file id a stored row points at, as this session knows it.
     *
     * A TDLib file id belongs to the instance that issued it. After a restart, a re-login or a
     * database rebuild the id in a saved row resolves to nothing, and everything measured from it
     * reads as zero: rows vanish from Downloads, and the bytes still on the disk are attributed to
     * whatever bucket owns the leftovers. The message is the stable identity, so a stale id is
     * re-resolved from it.
     *
     * The stored id is tried first, because it is right for the whole of the session that wrote it
     * and costs one call to find out. Falls back to the stored id when the message cannot be
     * reached, which leaves the caller no worse off than before.
     */
    suspend fun currentFileId(chatId: Long, messageId: Long, storedFileId: Int, quality: Int = 0): Int {
        if (localDownloadedBytes(storedFileId) > 0) return storedFileId
        // A Telegram copy (CP80) asked for by its height: that copy's file in the message as it is now.
        return refreshMedia(chatId, messageId)?.let { TelegramQualities.fileFor(it, quality) } ?: storedFileId
    }

    /**
     * Whether [fileId] is still the file of a video [sizeBytes] long in this session. An id from a
     * stored row (Continue watching, Watch later) belongs to the TDLib instance that wrote it; after
     * a restart the same number can name a different file, a thumbnail or another video, and a
     * resume point past that file's end then reads as the end of the video. True when the size is
     * not known on either side, so the caller is no worse off than before.
     */
    suspend fun fileIdFits(fileId: Int, sizeBytes: Long): Boolean {
        if (sizeBytes <= 0L) return true
        val td = current ?: return true
        val file = td.getFile(fileId).valueOrNull ?: return false
        val size = if (file.size > 0) file.size else file.expectedSize
        return size == sizeBytes
    }

    /**
     * What each message held when Telegram last answered, for one client alone: the file ids it
     * named are that run's and that account's, so they need no second question.
     */
    private val answers = MutableStateFlow<Pair<TdlClient, Map<Pair<Long, Long>, MediaItem>>?>(null)

    private fun noteAnswer(td: TdlClient, chatId: Long, messageId: Long, answer: MessageLookup) {
        if (answer == MessageLookup.Unreachable) return
        val item = (answer as? MessageLookup.Found)?.item
        answers.update { held ->
            val before = held?.takeIf { it.first === td }?.second.orEmpty()
            td to if (item != null) before + ((chatId to messageId) to item) else before - (chatId to messageId)
        }
    }

    private fun answered(chatId: Long, messageId: Long): MediaItem? =
        answers.value?.takeIf { it.first === current }?.second?.get(chatId to messageId)

    /** Whether the last answer about this message this session let it be saved; null when there was none. */
    fun lastKnownSavable(chatId: Long, messageId: Long): Boolean? = answered(chatId, messageId)?.canBeSaved

    /**
     * The file of a stored row in this session, or null while that cannot be shown. A delete, a
     * move or "this file is accounted for" decided from a stored id needs this, since the same
     * number can name a thumbnail or another video after a restart. A size is no proof: the pieces
     * of a cut video are all one size. So the message says which file it holds, asked once in a
     * run of TDLib. Null when the message is gone or does not answer in time, and when the size is
     * unknown and the message holds several copies, or a copy of unknown size leaves it open
     * ([TelegramQualities.storedFileOf]).
     */
    suspend fun provenFileId(chatId: Long, messageId: Long, storedFileId: Int, sizeBytes: Long): Int? {
        val fresh = answered(chatId, messageId)
            ?: (lookupMedia(chatId, messageId) as? MessageLookup.Found)?.item
            ?: return null
        if (sizeBytes <= 0L && fresh.qualities.isNotEmpty()) return null
        // A copy the message gave no size for, whose size TDLib has learned since and which is
        // the recorded one. Never the upload's size: a record from before carries that for a copy.
        val copies = fresh.qualities.map { copy ->
            val learned = copy.sizeBytes <= 0 && sizeBytes > 0 && sizeBytes != fresh.sizeBytes &&
                knownSize(copy.fileId) == sizeBytes
            if (learned) copy.copy(sizeBytes = sizeBytes) else copy
        }
        return TelegramQualities.storedFileOf(fresh.copy(qualities = copies), storedFileId, sizeBytes)
    }

    /**
     * Whether [item] is whole on the disk, for a badge or a card drawn from a list kept from an
     * earlier run: a stored file id can name a thumbnail or another video now, and a finished one
     * of those is not this video. The size rules out most without asking; a match is still proven
     * by the message ([mayFetchAs]), since the pieces of a cut video are all one size. A cut video
     * needs every piece. An unknown size proves nothing.
     */
    suspend fun wholeOnDevice(item: MediaItem): Boolean = item.pieces.ifEmpty { listOf(item) }.all { piece ->
        piece.sizeBytes > 0 &&
            fileIdFits(piece.fileId, piece.sizeBytes) &&
            localFileAvailability(piece.fileId) == LocalFileAvailability.Complete &&
            mayFetchAs(piece.chatId, piece.messageId, piece.fileId, piece.sizeBytes)
    }

    /** The size TDLib has for a file, 0 while it does not know. */
    suspend fun knownSize(fileId: Int): Long {
        val file = current?.getFile(fileId)?.valueOrNull ?: return 0L
        return MediaMapper.fileSize(file.size, file.expectedSize)
    }

    /** Whether a queued row's file may be fetched and moved into Downloads under its stored id. */
    suspend fun mayFetchAs(chatId: Long, messageId: Long, fileId: Int, sizeBytes: Long): Boolean =
        provenFileId(chatId, messageId, fileId, sizeBytes) == fileId

    /** Whether this client has already shown [request]'s number to be its video's. Asks nothing. */
    fun knownToName(request: DownloadRequest): Boolean = answered(request.chatId, request.messageId)
        ?.let { TelegramQualities.storedFileOf(it, request.fileId, request.sizeBytes) } == request.fileId

    /**
     * Whether [request]'s number is still its own video's: proven in this client already
     * ([provenIn] is its generation), or shown by the message now. Asked before anything under
     * the number is moved or deleted, since a new client numbers its files afresh.
     */
    suspend fun stillNames(request: DownloadRequest, provenIn: Long?): Boolean =
        provenIn == FileIdScope.generation ||
            mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)

    /** How much of a file is already on disk, whether or not the download ever finished. */
    suspend fun localDownloadedBytes(fileId: Int): Long {
        val td = current ?: return 0L
        return td.getFile(fileId).valueOrNull?.local?.downloadedSize ?: 0L
    }

    /**
     * The Telegram datacenter [fileId] is kept in (1 to 5), for the playback details (EG-F61), or
     * null when TDLib has no remote id for it or the id does not say. TDLib exposes no datacenter
     * field; it is read from the remote id ([com.tmplayer.player.FileDatacenter]). A local call,
     * no network.
     */
    suspend fun remoteDatacenter(fileId: Int): Int? {
        val td = current ?: return null
        return com.tmplayer.player.FileDatacenter.of(td.getFile(fileId).valueOrNull?.remote?.id)
    }

    /**
     * Deletes one downloaded file and leaves the rest of the cache alone.
     *
     * This is what the Downloads screen removes a row with. `deleteFile` only touches the copy on
     * disk: the message it came from is untouched, so the video can be downloaded again by playing
     * it.
     *
     * @param why the reason, for the log, where a video that vanished is looked up first. Null when
     *   the caller writes its own line.
     */
    suspend fun deleteFile(fileId: Int, why: String?) {
        val td = current ?: return
        val held = if (why != null) localDownloadedBytes(fileId) else 0L
        // TDLib's delete leaves a running download alive, filling a file nobody can see.
        FreshDelete.run(
            cancel = { cancelDownload(fileId) },
            delete = { val _ = runCatchingCancellable { td.deleteFile(fileId) }.logFailure("Td", "deleteFile") },
        )
        if (held > 0) Logger.i(TAG, "Deleted file $fileId, ${held / 1_000_000} MB: $why")
    }

    /**
     * Where a finished file actually is, for the apps this one hands a video to.
     *
     * Null unless the whole thing is on disk: a partial path is a path to a video that stops in
     * the middle, and the Share sheet has no way to say so.
     */
    suspend fun localFilePath(fileId: Int): String? {
        if (localFileAvailability(fileId) != LocalFileAvailability.Complete) return null
        val td = current ?: return null
        return td.getFile(fileId).valueOrNull?.local?.path?.takeIf { it.isNotBlank() }
    }

    /**
     * Where a file is on disk, finished or not.
     *
     * [localFilePath] deliberately refuses a partial file. This one answers anyway, for the
     * Downloads screen, which walks the disk looking for videos nothing in the app can name: a
     * half-loaded download whose path was unknown would be counted there as an orphan.
     */
    suspend fun localPathAnyway(fileId: Int): String? {
        val td = current ?: return null
        return td.getFile(fileId).valueOrNull?.local?.path?.takeIf { it.isNotBlank() }
    }

    suspend fun isFileCached(fileId: Int): Boolean =
        localFileAvailability(fileId) == LocalFileAvailability.Complete

    /**
     * Drops every cached video, document and animation.
     *
     * A `size` of zero means "keep nothing", and `immunityDelay` of zero waives TDLib's usual
     * grace period for recently touched files. Without that, the video the viewer just finished
     * would survive and the space would not actually come back.
     *
     * Photos and thumbnails are untouched: they are tiny and re-fetching them would make the
     * whole browse grid grey for no gain.
     */
    suspend fun clearMediaCache(td: TdlClient = client) {
        td.optimizeStorage(
            size = 0,
            ttl = Int.MAX_VALUE,
            count = Int.MAX_VALUE,
            immunityDelay = 0,
            fileTypes = arrayOf(FileTypeVideo(), FileTypeDocument(), FileTypeAnimation()),
            chatIds = longArrayOf(),
            excludeChatIds = longArrayOf(),
            returnDeletedFileStatistics = false,
            chatLimit = 0,
        )
    }

    /**
     * Pictures, thumbnails and the rest of what is not a video, gone.
     *
     * Nothing here may touch a video: the type filter is the same one the automatic trim uses, and
     * videos are governed by ownership in [WatchCache], not by any button on the Settings screen.
     */
    suspend fun clearPicturesAndPreviews() {
        val td = current ?: return
        val _ = runCatchingCancellable {
            td.optimizeStorage(
                size = 0,
                ttl = Int.MAX_VALUE,
                count = Int.MAX_VALUE,
                immunityDelay = 0,
                fileTypes = NON_VIDEO_TYPES,
                chatIds = longArrayOf(),
                excludeChatIds = longArrayOf(),
                returnDeletedFileStatistics = false,
                chatLimit = 0,
            )
        }.logFailure("Td", "optimizeStorage")
    }

    /**
     * Everything TMPlayer is holding, of every kind, gone.
     *
     * [clearMediaCache] spares photos and thumbnails, which is right for the button that means
     * "delete the videos" and wrong for the one that means "I need this space back". So: no
     * immunity, no type filter, no ceiling. The browse grid goes grey for a moment and refetches.
     */
    suspend fun clearEverythingCached(): Boolean =
        optimizeStorage(sizeBytes = 0, ttlSeconds = Int.MAX_VALUE, immunityDelaySeconds = 0, fileTypes = emptyArray())

    /**
     * TDLib's own garbage collector, run once with the limits given.
     *
     * Files go oldest first until the cache is under [sizeBytes] (or at once, at zero), and any
     * not touched for [ttlSeconds] go regardless; nothing touched in the last
     * [immunityDelaySeconds] is taken, and only files of [fileTypes] are considered (all of them
     * when empty). TDLib never asks whether a file is a download, which is why a download must
     * not be in its files directory by the time this runs.
     *
     * @return whether TDLib carried it out; false with no client, or when it refused.
     */
    suspend fun optimizeStorage(
        sizeBytes: Long,
        ttlSeconds: Int,
        immunityDelaySeconds: Int,
        fileTypes: Array<FileType>,
    ): Boolean {
        val td = current ?: return false
        return runCatchingCancellable {
            td.optimizeStorage(
                size = sizeBytes,
                ttl = ttlSeconds,
                count = Int.MAX_VALUE,
                immunityDelay = immunityDelaySeconds,
                fileTypes = fileTypes,
                chatIds = longArrayOf(),
                excludeChatIds = longArrayOf(),
                returnDeletedFileStatistics = false,
                chatLimit = 0,
            ) is TdlResult.Success
        }.getOrDefault(false)
    }

    /**
     * Keeps the cache under a ceiling, quietly, instead of waiting to be emptied by hand.
     *
     * Runs on launch, takes the oldest first and stops at the ceiling. Anything touched in the
     * last few minutes is left alone, so this cannot delete the video the player is streaming.
     *
     * It must not touch videos. TDLib evicts oldest first and has never heard of a download: asked
     * to get under a ceiling it would take a video the viewer ticked as readily as last night's
     * cache, leaving the Downloads row pointing at a file of zero bytes. So the ceiling here is
     * enforced only over files that have no owner: pictures, thumbnails, stickers, stories. Videos
     * are governed by ownership instead, in [WatchCache], which knows which the viewer asked for.
     */
    suspend fun trimStorage(maxBytes: Long = cacheCeilingBytes()) {
        val td = current ?: return
        val _ = runCatchingCancellable {
            td.optimizeStorage(
                size = maxBytes,
                ttl = CACHE_TTL_SECONDS,
                count = Int.MAX_VALUE,
                immunityDelay = CACHE_IMMUNITY_SECONDS,
                fileTypes = NON_VIDEO_TYPES,
                chatIds = longArrayOf(),
                excludeChatIds = longArrayOf(),
                returnDeletedFileStatistics = false,
                chatLimit = 0,
            )
        }.logFailure("Td", "optimizeStorage")
    }

    /**
     * Stops an in-flight download and keeps whatever already landed.
     *
     * `onlyIfPending = false` because the download being cancelled is nearly always the active
     * one: a request that has not started yet costs nothing to leave alone.
     */
    suspend fun cancelDownload(fileId: Int) {
        val td = current ?: return
        val _ = runCatchingCancellable { td.cancelDownloadFile(fileId, onlyIfPending = false) }.logFailure("Td", "cancelDownloadFile")
    }

    /** What TDLib is fetching now ([stopStrangerFetches]); guarded by itself. */
    private val fetches = ActiveFetches()

    /**
     * Cancels every big fetch still growing that nobody [wanted]; the bytes stay on disk. True
     * when there was one, and the line needs no other help.
     */
    suspend fun stopStrangerFetches(wanted: (Int) -> Boolean): Boolean {
        val found = synchronized(fetches) { fetches.strangers(System.currentTimeMillis()) { wanted(it) || com.tmplayer.player.StreamWarmup.aheadOnly(it) } }
        found.forEach { (fileId, grown) ->
            cancelDownload(fileId)
            Logger.i(TAG, "fetching file $fileId for nobody: ${grown / 1_000_000} MB in 10 s; stopped")
        }
        return found.isNotEmpty()
    }

    /**
     * The same cancellation, for callers that are themselves being cancelled.
     *
     * A thumbnail scrolled off the screen is exactly that case: the coroutine waiting on it is
     * gone, so there is nothing left to suspend in, and TDLib would otherwise keep fetching a
     * picture for a row nobody is looking at.
     */
    fun cancelDownloadInBackground(fileId: Int) {
        scope.launch { cancelDownload(fileId) }
    }

    /**
     * The signed-in account's own id, which is also the id of its Saved Messages chat.
     *
     * Cached, because it is asked for on the chat-list path and that path runs several times on a
     * cold start. It cannot change without the client being torn down and rebuilt, which is what
     * clears it, so a cached answer is not a stale one.
     */
    @Volatile
    private var cachedMyId = 0L

    suspend fun myId(): Long {
        cachedMyId.takeIf { it != 0L }?.let { return it }
        val session = _session.value ?: return 0L
        val id = session.client.getMe().valueOrNull?.id ?: return 0L
        // Kept only while that client is still the live one (HX88): an answer of the client that
        // was closing for a switch never becomes the next profile's id.
        if (!session.isCurrent()) return 0L
        cachedMyId = id
        return id
    }

    /** The signed-in account, for the avatar and name in the navigation rail. */
    suspend fun me(session: TdSession): Account? {
        val user = session.client.getMe().valueOrNull ?: return null
        if (!session.isCurrent()) return null
        return Account.of(
            firstName = user.firstName,
            lastName = user.lastName,
            username = user.usernames?.activeUsernames?.firstOrNull().orEmpty(),
            phoneNumber = user.phoneNumber,
            photo = user.profilePhoto,
        )
    }

    /** Room for a burst of posts between two windows of a listing; the oldest give way after that. */
    private const val VIDEO_CHANGE_BUFFER = 256

    /** Long enough for a slow stick on a cold morning, short enough not to read as a hang. */
    private const val CONNECT_TIMEOUT_MS = 30_000L

    /** How long [lookupMedia] waits for Telegram before the caller carries on with what it stored. */
    const val LOOKUP_TIMEOUT_MS = 6_000L

    /**
     * How long the sign in waits on Telegram before it says so and offers help. A first launch
     * on a working line is through in a few seconds; past this the viewer is wondering already.
     */
    const val SIGN_IN_STALL_MS = 12_000L

    /** How long a logout runs before its connections are reopened ([watchLogOut]). */
    private const val LOG_OUT_NUDGE_MS = 4_000L

    /** How much longer it runs after that before the client is replaced. */
    private const val LOG_OUT_GIVE_UP_MS = 6_000L

    /** How long TDLib is given to say its authorization state when asked directly ([confirmSignedIn]). */
    private const val AUTH_CHECK_MS = 5_000L

    /** How often a refused request may have the session checked ([noteRequestFailure]). */
    private const val AUTH_CHECK_GAP_MS = 30_000L

    /** How often a refused request may have a new client started over a session TDLib calls signed in. */
    private const val AUTH_FRESH_CLIENT_GAP_MS = 10 * 60_000L

    /** How long a signed in session goes without a line before [unreachable] says so. */
    private const val UNREACHABLE_MS = 20_000L

    /** How long the line must stay up before the "can't reach Telegram" banner goes: a blink does not clear it. */
    private const val UNREACHABLE_CLEAR_MS = 3_000L

    /** How often a line that stays down is looked at again, and never sooner: a slow line needs it for its handshake. */
    private const val LINE_ROUND_MS = 20_000L


    /** Past this a proxy is not answering, whatever TDLib is still doing about it. */
    private const val PING_TIMEOUT_MS = 15_000L

    /** How long [restart] waits for TDLib to say the old client is closed before moving on. */
    private const val RESTART_TIMEOUT_MS = 20_000L

    /**
     * What TMPlayer is allowed to keep on disk before the oldest of it starts going, measured
     * against the disk it is actually installed on. See [CacheShelf.ceiling]. Every profile shares
     * it: the open one gets what the sleeping ones' caches leave ([AccountRules.sharedCeiling]).
     */
    fun cacheCeilingBytes(): Long = AccountRules.sharedCeiling(
        currentPaths?.let { CacheShelf.ceiling(it.disk().totalBytes) } ?: CacheShelf.MAX_CEILING_BYTES,
        sleepingCacheBytes,
    )

    /** A month. Anything untouched for longer is not a cache, it is a leak. */
    private const val CACHE_TTL_SECONDS = 30 * 24 * 60 * 60

    /** Recently touched files are left alone, so this cannot delete what is playing. */
    private const val CACHE_IMMUNITY_SECONDS = 10 * 60

    /**
     * Everything the automatic trim is allowed to take: the files nobody ticked and nobody misses.
     *
     * The three that are missing are the three a video can be filed under, [FileTypeVideo],
     * [FileTypeDocument] and [FileTypeAnimation]. A video is either the cache's or the viewer's,
     * and [WatchCache] is the only thing in this app that knows which. See [trimStorage].
     */
    private val NON_VIDEO_TYPES: Array<FileType> = arrayOf(
        FileTypePhoto(),
        FileTypeThumbnail(),
        FileTypeProfilePhoto(),
        FileTypeSticker(),
        FileTypeAudio(),
        FileTypePhotoStory(),
        FileTypeVideoStory(),
        FileTypeVideoNote(),
    )

    internal fun isCurrent(session: TdSession): Boolean =
        current === session.client && generation.get() == session.generation && _auth.value is AuthState.Ready
}

/** A client plus its identity, so late work from a logged-out client cannot update the UI. */
class TdSession internal constructor(
    val client: TdlClient,
    val generation: Long,
    /** The profile open when this client was made (HX88): the one whose account it is. */
    val owner: AccountStamp = Accounts.stamp,
) {
    fun isCurrent(): Boolean = Td.isCurrent(this)
}

/** Who is signed in. Shown in the rail so it is obvious whose library this is. */
data class Account(
    val name: String,
    val username: String,
    val miniThumbnail: ByteArray?,
    val photoFileId: Int,
    /** TDLib's big profile photo (640 px), 0 with none: the Settings header draws this one, never [photoFileId] scaled up. */
    val bigPhotoFileId: Int = 0,
    /** The number as TDLib gives it (digits, no plus), empty when Telegram hides it. */
    val phoneNumber: String = "",
) {
    override fun equals(other: Any?) = other is Account && other.name == name &&
        other.username == username && other.photoFileId == photoFileId &&
        other.bigPhotoFileId == bigPhotoFileId && other.phoneNumber == phoneNumber

    override fun hashCode() = (name.hashCode() * 31 + photoFileId) * 31 + bigPhotoFileId

    companion object {
        /** The account of a TDLib user's fields; the file ids are 0 when the user has no profile photo. */
        fun of(
            firstName: String,
            lastName: String,
            username: String,
            phoneNumber: String,
            photo: dev.g000sha256.tdl.dto.ProfilePhoto?,
        ): Account = Account(
            name = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Telegram" },
            username = username,
            miniThumbnail = photo?.minithumbnail?.data,
            photoFileId = photo?.small?.id ?: 0,
            bigPhotoFileId = photo?.big?.id ?: 0,
            phoneNumber = phoneNumber,
        )
    }
}
