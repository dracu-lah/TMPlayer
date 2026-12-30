package com.tmplayer.data

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import com.tmplayer.platform.Background
import com.tmplayer.platform.PlainLock

/**
 * The kids lock (CP57): while it is on, browsing lists only the chats the viewer allowed.
 *
 * [allowed] is null when the lock is off, so every caller can ask one question, [allows], and the
 * answer for an unlocked app is always yes. An empty set is a lock with nothing chosen yet, which
 * shows no chats at all rather than all of them: a lock that fails open is not a lock.
 */
object KidsLock {

    /** Whether a chat may be shown under [allowed] (null: the lock is off). */
    fun allows(allowed: Set<Long>?, chatId: Long): Boolean = allowed == null || chatId in allowed

    /** [items] without those from chats the lock leaves out, in their order. */
    fun <T> filter(items: List<T>, allowed: Set<Long>?, chatId: (T) -> Long): List<T> =
        if (allowed == null) items else items.filter { chatId(it) in allowed }

    /**
     * The folders whose chats the kids picker can allow at one press: those read, with a chat not
     * yet allowed, each holding only the chats in [listed], the rows of that picker, so a parent
     * never allows a chat they were not shown. It allows the chats of now; the lock never follows
     * a folder.
     */
    fun folderOffers(book: FolderBook, allowed: Set<Long>, listed: Set<Long>): List<BookFolder> = book.folders.mapNotNull { folder ->
        val members = folder.members?.filter { it in listed }.orEmpty()
        folder.copy(members = members).takeIf { members.any { it !in allowed } }
    }

    /** The chat list itself. */
    fun chats(chats: List<ChatSummary>, allowed: Set<Long>?): List<ChatSummary> = filter(chats, allowed) { it.id }

    /** Videos, wherever they came from: Home's rows, search across chats. */
    fun media(items: List<MediaItem>, allowed: Set<Long>?): List<MediaItem> = filter(items, allowed) { it.chatId }

    /**
     * The starred chats the lock lets through: what the Favourites tab lists, so its badge, its
     * counts and Clear all say the same number. A chat starred before the lock went on stays
     * starred, unseen, for when it comes off.
     */
    fun favourites(favourites: Set<Long>, allowed: Set<Long>?): Set<Long> =
        if (allowed == null) favourites else favourites.filterTo(LinkedHashSet()) { it in allowed }

    /** Continue watching, downloads and the other records of a video. */
    fun records(records: List<ResumeRecord>, allowed: Set<Long>?): List<ResumeRecord> = filter(records, allowed) { it.chatId }

    /**
     * Whether the lock is in force, from what is stored: switched on, and with a PIN to guard it.
     * A lock without a PIN could be switched off by anyone, so it is not honoured; Settings never
     * lets the two come apart, and this is the second line behind that.
     */
    fun inForce(on: Boolean, pinSet: Boolean): Boolean = on && pinSet
}

/**
 * The kids lock as the running process sees it, for the code that lists chats without a settings
 * store to hand: the repository's search and recent videos, and the shared chat list.
 *
 * Filled from the store by [follow], once per process (the Android `App`, the desktop `main`).
 * Until the open profile's value arrives, at a cold start or after a switch, [allowed] is closed
 * while the lock is or may be on and [awaitReady] holds a caller for a moment; in a process that
 * never follows a store (the tests, the promo fixture) nothing waits.
 */
object ChatGate {
    private val state = MutableStateFlow<Set<Long>?>(null)
    private val ready = MutableStateFlow(false)
    private val turn = MutableStateFlow(ProfileTurn.now)

    /** The profile [allowed] was last read for: after a switch it lags until the new one's lock is read. */
    internal val readFor: StateFlow<AccountStamp> = turn.asStateFlow()

    @Volatile
    var following = false
        private set

    private var job: Job? = null

    /** [take] and [close] one at a time: a late answer must not land just after the close. */
    private val lock = PlainLock()

    /** A test's "not read yet" in a process that follows no store ([unreadForTest]). */
    @Volatile
    private var held = false

    /**
     * The chats the kids lock allows, or null while it is off. This is the lock ALONE: a list that
     * is the viewer's own record (Continue watching, Watched, Watch later, History, Downloads) and
     * one chat they asked for by name reads this, so removing a chat from TMPlayer never loses the
     * progress or the files they already have. Everything that browses reads [browsing] instead.
     */
    val allowed: StateFlow<Set<Long>?> = state.asStateFlow()

    /**
     * What every list that browses reads (HX27): the kids lock and the chats the viewer added,
     * met in the middle, or null when neither narrows anything. Chats, Home and its rows, the
     * carousel, Recently added, search, a video's copies, the TV launcher's rows and the
     * background checks all ask this one question.
     */
    val browsing: StateFlow<Set<Long>?> by lazy {
        combine(state, AddedChats.ids) { kids, added -> AddedChats.gate(kids, added) }
            .stateIn(Background.scope, SharingStarted.Eagerly, AddedChats.gate(state.value, AddedChats.ids.value))
    }

    /**
     * [browsing] worked out now, from what [allowed] and the added chats hold this instant:
     * [browsing] itself is a dispatch behind them.
     */
    fun browsingNow(): Set<Long>? = AddedChats.gate(state.value, AddedChats.ids.value)

    /** Emits whenever either gate is read or changes, an equal value read for a new profile included. */
    val readings: Flow<Unit>
        get() = combine(state, turn, ready, AddedChats.ids, AddedChats.readFor, AddedChats.loaded) { }

    /**
     * Whether [allowed] is the open profile's stored lock. Always true in a process that follows no
     * store (the tests, the promo fixture).
     */
    fun readNow(): Boolean = if (!following && !held) true else ready.value && turn.value == ProfileTurn.now

    /** Waits, however long it takes, until both gates hold the open profile's values. */
    suspend fun untilRead() {
        val _ = combine(readings, ProfileTurn.opened) { _, _ -> }.first { readNow() && AddedChats.readNow() }
    }

    /** [browsing] once both gates hold the open profile's values, however long that takes. */
    suspend fun browsingWhenRead(): Set<Long>? {
        untilRead()
        return browsingNow()
    }

    /**
     * [awaitBrowsing] for a pass that forgets what it cannot see (the alerts' seen marks): null when
     * either gate is still unread, and the pass is skipped.
     */
    suspend fun readBrowsing(): BrowseReading? {
        val chats = awaitBrowsing()
        return if (readNow() && AddedChats.readNow()) BrowseReading(chats) else null
    }

    /**
     * [source] as the kids lock lets it through, for a viewer's own records. Nothing is passed on
     * until the open profile's lock is read, so a new profile's records never meet the last one's
     * list, nor the "off" that stands before the first read.
     */
    fun <T, R> gated(source: Flow<T>, screen: (T, Set<Long>?) -> R): Flow<R> =
        combine(source, readings) { value, _ -> value }
            .filter { readNow() }
            .map { screen(it, state.value) }
            .distinctUntilChanged()

    /** [browsing], after waiting briefly for both the lock and the choice to be read. */
    suspend fun awaitBrowsing(): Set<Long>? = AddedChats.gate(awaitReady(), AddedChats.awaitReady())

    /** Keeps [allowed] in step with [store] for the life of the process. */
    fun follow(store: AllowedChatsSource) {
        if (following) return
        following = true
        // Closed until read: the lock may be on, and a lock that fails open is not a lock.
        if (!ready.value) state.value = emptySet()
        job = Background.scope.launch {
            // Subscribed anew for each profile: nothing of the last one's can arrive afterwards.
            ProfileTurn.opened.collectLatest { stamp ->
                store.kidsAllowedChats.collect { chats -> take(chats, stamp) }
            }
        }
    }

    /**
     * True once the stored lock has been read (or set) in this process, so nothing is drawn from a
     * cache before it ([EarlyHome]). A switch does not clear it: see [readNow].
     */
    val loaded: StateFlow<Boolean> = ready.asStateFlow()

    /** Sets the gate directly. For tests, and for a process with no store to follow. */
    fun set(chats: Set<Long>?) = take(chats, ProfileTurn.now)

    private fun take(chats: Set<Long>?, stamp: AccountStamp) = lock.locked {
        // A late answer of the last profile's subscription.
        if (stamp != ProfileTurn.now) return@locked
        held = false
        state.value = chats
        turn.value = stamp
        ready.value = true
    }

    /** Back to "not read yet", as at a cold start before the store answers. For tests. */
    fun unreadForTest(closed: Boolean = false) {
        held = true
        state.value = if (closed) emptySet() else null
        ready.value = false
    }

    /**
     * Another profile is opening (`Accounts`, before the stores show its keys): while the lock is
     * on nothing is let through until the new profile's list is read. The lock is the device's, so
     * one that is off stays off.
     */
    internal fun close() = lock.locked {
        if (state.value != null) state.value = emptySet()
    }

    /** Stops following the store, for a test that followed a fake one. */
    internal fun unfollowForTest() {
        job?.cancel()
        job = null
        following = false
    }

    /**
     * The open profile's list, after waiting briefly for it to be read. Not read in time, it fails
     * closed: no chats while the lock is, or may be, on.
     */
    suspend fun awaitReady(): Set<Long>? {
        if (!readNow()) {
            withTimeoutOrNull(READY_WAIT_MS) { combine(ready, turn, ProfileTurn.opened) { _, _, _ -> }.first { readNow() } }
        }
        val chats = state.value
        return if (readNow() || chats == null) chats else emptySet()
    }

    private const val READY_WAIT_MS = 2_000L
}

/** [ChatGate.browsing] as read for the open profile: [chats] is null when nothing narrows it. */
class BrowseReading(val chats: Set<Long>?)

/** Where the kids lock's allowed chats are stored: [SettingsStore] in the apps. */
interface AllowedChatsSource {
    /** The chats the lock lets through, or null while it is off. */
    val kidsAllowedChats: kotlinx.coroutines.flow.Flow<Set<Long>?>
}

/** The app lock as Settings shows it. [kids] is only true with a PIN set ([KidsLock.inForce]). */
data class AppLockSettings(
    val pinSet: Boolean = false,
    val onOpen: Boolean = false,
    val kids: Boolean = false,
    val kidsChats: Set<Long> = emptySet(),
    /** The PIN stands in for a settings file that could not be read: no PIN opens it. */
    val standIn: Boolean = false,
    /** The Chats tab as it works now ([ChatsTab.effective]). */
    val chatsTab: ChatsTab = ChatsTab.Shown,
)
