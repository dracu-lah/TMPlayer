package com.tmplayer.data

import com.tmplayer.platform.Background
import com.tmplayer.platform.Logger
import com.tmplayer.platform.PlainLock
import kotlin.concurrent.Volatile
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A chat the viewer added to TMPlayer, with the name it had then. The name is kept so a chat that
 * has since been left, deleted or banned still has a row to show with a way to remove it, which a
 * bare id could not draw.
 */
data class AddedChat(val id: Long, val title: String)

/**
 * How much of the account TMPlayer draws from (HX27).
 *
 * [Unanswered] is every install that existed before the picker: nobody's library shrinks on an
 * update, so until the viewer answers they see what they see today. [All] is the same view, chosen
 * on purpose ("Keep all my chats"), which is what tells the one-time prompt (HX28) not to ask
 * again. [Picked] honours the stored set, and an empty [Picked] is a real answer: a viewer who
 * added nothing gets an empty Home with a card that opens the picker, not every chat back.
 */
enum class AddedMode { Unanswered, All, Picked }

/** The whole stored answer: the mode and, under [AddedMode.Picked], the chats. */
data class AddedChoice(
    val mode: AddedMode = AddedMode.Unanswered,
    val chats: List<AddedChat> = emptyList(),
    /** The folders added whole ([AddedFolder]). */
    val folders: List<AddedFolder> = emptyList(),
) {
    /**
     * The ticked ids, or null for "every chat". Null under [AddedMode.Unanswered] and
     * [AddedMode.All]. The gate is wider than this: [AddedChats.ids] adds the followed folders.
     */
    val ids: Set<Long>? get() = if (mode == AddedMode.Picked) chats.mapTo(LinkedHashSet()) { it.id } else null

    /** Whether the viewer has answered the picker at all, for the one-time prompt (HX28). */
    val answered: Boolean get() = mode != AddedMode.Unanswered
}

/** Where the added chats are kept: `SettingsStore` in the apps, `SettingsBook` in the browser. */
interface AddedChatsSource {
    val addedChats: Flow<AddedChoice>

    /**
     * Folds the retired hidden chats (the `hidden_chats` setting, before 2026-11-01) into the
     * choice, given the whole chat list, and deletes that setting ([AddedChats.withoutHidden]).
     * Nothing to do for a store that never had it.
     */
    suspend fun migrateHiddenChats(everything: List<AddedChat>) {}

    /** Emits when what [followUpgrades] carries into may have changed. */
    val upgradeTriggers: Flow<Any?> get() = addedChats

    /** Carries the choices of upgraded groups to their supergroups ([ChatUpgrades]). */
    suspend fun followUpgrades(links: Map<Long, Long>) {}

    /** The open profile's folders and their members, for the folders added whole. */
    val folderBook: Flow<FolderBook> get() = flowOf(FolderBook())
}

/**
 * The chats the viewer added (HX27): Chats, Home and its rows, the carousel, Recently added,
 * search, the copies of a video, the TV launcher's rows and the background checks for new videos
 * and episodes all read these alone.
 *
 * What it does NOT reach, on purpose: Continue watching, Watched, Watch later, History and
 * Downloads, which are the viewer's own record and keep a video they started in a chat they later
 * removed, shown without a chat link; and one chat the viewer asked for by name, a t.me link they
 * opened or a notification they tapped. Nothing here touches Telegram: a chat left out is still
 * there, read state and all.
 *
 * Stored as one text setting ([KEY]), a line per chat, with the mode beside it ([MODE_KEY]), so
 * the choice travels in a backup like any other. Process wide, as [ChatGate] is, so every list
 * reads the same answer without a store of its own.
 *
 * This is the only "which chats" list (2026-11-01). The chat menu's "Remove from TMPlayer" unticks
 * a chat here ([removing]), and the older hidden chats, a block list of their own, were folded in
 * once ([withoutHidden]) and are gone.
 */
object AddedChats {
    const val KEY = "added_chats"
    const val MODE_KEY = "added_chats_mode"

    private val state = MutableStateFlow(AddedChoice())
    private val idState = MutableStateFlow<Set<Long>?>(null)
    private val ready = MutableStateFlow(false)
    private val turn = MutableStateFlow(ProfileTurn.now)

    /** The profile [choice] was last read for: after a switch it lags until the new one's is read. */
    internal val readFor: StateFlow<AccountStamp> = turn.asStateFlow()

    @Volatile
    private var following = false

    private var job: Job? = null

    private var book = FolderBook()

    /**
     * What each followed rule folder ("Unread") has added since the profile opened. It only grows
     * while the folder stays followed, so a chat that leaves it by its rules takes nothing away
     * during use. A hand made folder is held by nothing: a chat taken out of it leaves at once.
     */
    private val held = HashMap<Int, MutableSet<Long>>()
    private var heldFor: AccountStamp? = null

    /** [take] and [close] one at a time, as [ChatGate] does. */
    private val lock = PlainLock()

    @Volatile
    private var source: AddedChatsSource? = null

    @Volatile
    private var hiddenFolded = false

    /** The stored answer, [AddedMode.Unanswered] until a store is read. */
    val choice: StateFlow<AddedChoice> = state.asStateFlow()

    /**
     * The added ids, the followed folders' members included, or null while every chat is shown.
     * Intersect with the kids lock, never alone.
     */
    val ids: StateFlow<Set<Long>?> = idState.asStateFlow()

    /**
     * Whether [choice] holds the stored answer yet rather than the [AddedMode.Unanswered] it starts
     * on, so the mandatory chat choice ([ChatsGate]) never takes an answer that is still being read
     * for no answer at all.
     */
    val loaded: StateFlow<Boolean> = ready.asStateFlow()

    /** Keeps [choice] in step with [store] for the life of the process. */
    fun follow(store: AddedChatsSource) {
        if (following) return
        following = true
        source = store
        job = Background.scope.launch {
            ProfileTurn.opened.collectLatest { stamp ->
                // Upgrades Telegram names go into the open profile's choices.
                launch {
                    // Again on each change of the choices: an old id restored or synced later, or a write that
                    // failed. A pass with nothing to carry writes nothing, so it cannot feed itself.
                    combine(ChatUpgrades.seen, store.upgradeTriggers) { links, _ -> links }.collect { links ->
                        if (links.isEmpty()) return@collect
                        // A write that fails must not end this job, or the gate stops updating.
                        runCatchingCancellable { store.followUpgrades(links) }.onFailure {
                            Logger.w("AddedChats", "a group upgrade was not carried: ${it::class.simpleName}")
                        }
                    }
                }
                // Both, before the first answer: the gate is never open on the ticks alone while
                // the members are still coming off the disk.
                combine(store.addedChats, store.folderBook) { answer, folders -> answer to folders }
                    .collect { (answer, folders) -> take(answer, stamp, folders) }
            }
        }
    }

    /**
     * Asks the followed store to fold the retired hidden chats into the choice
     * ([AddedChatsSource.migrateHiddenChats]), from the chat list after each sync. Under "every
     * chat" the fold needs every chat to keep, so [everything] is handed over only when [whole];
     * a pick folds without it. Once a whole list has been handed over this does nothing more in
     * the process. A store with nothing left to fold does nothing, and a failure is logged by the
     * background scope and tried again on the next sync.
     */
    fun foldHiddenChats(everything: List<AddedChat>, whole: Boolean) {
        val store = source ?: return
        if (hiddenFolded) return
        if (whole && everything.isNotEmpty()) hiddenFolded = true
        val list = if (whole) everything else emptyList()
        Background.scope.launch { store.migrateHiddenChats(list) }
    }

    /** Sets the answer directly. For tests, and for a process with no store to follow. */
    fun set(answer: AddedChoice, folders: FolderBook = FolderBook()) = take(answer, ProfileTurn.now, folders)

    private fun take(answer: AddedChoice, stamp: AccountStamp, folders: FolderBook) = lock.locked {
        // A late answer of the last profile's subscription.
        if (stamp != ProfileTurn.now) return@locked
        if (heldFor != stamp) held.clear()
        heldFor = stamp
        book = folders
        state.value = answer
        idState.value = shown(answer)
        turn.value = stamp
        ready.value = true
    }

    /** The ticks, and what the followed folders add to them. */
    private fun shown(answer: AddedChoice): Set<Long>? {
        val ticked = answer.ids
        held.keys.retainAll(answer.folders.mapTo(HashSet()) { it.id })
        if (ticked == null || answer.folders.isEmpty()) return ticked
        val all = LinkedHashSet(ticked)
        for (folder in answer.folders) {
            // Another account's: nothing of it stays, held or not.
            if (AddedFolders.foreign(folder, book)) held.remove(folder.id)
            val entry = book.folder(folder.id)
            if (entry?.rules == true) held.getOrPut(folder.id) { LinkedHashSet() } else if (entry?.members != null) held.remove(folder.id)
            val now = AddedFolders.members(folder, book)
            val seen = held[folder.id]?.also { it += now }
            (seen ?: now).forEach { if (it !in folder.leftOut) all += it }
        }
        return all
    }

    /**
     * [answer]'s own picks and, with a folder added whole, what the gate shows beside them (those
     * with no name). For a list of the chats chosen; the gate itself is [ids].
     */
    fun withFolders(answer: AddedChoice): List<AddedChat> {
        val shown = idState.value
        if (answer.folders.isEmpty() || answer.mode != AddedMode.Picked || shown == null) return answer.chats
        val own = answer.chats.mapTo(HashSet()) { it.id }
        return answer.chats + shown.filter { it !in own }.map { AddedChat(it, "") }
    }

    /** Whether [choice] is the open profile's stored answer. Always true where no store is followed. */
    fun readNow(): Boolean = !following || (ready.value && turn.value == ProfileTurn.now)

    /**
     * The open profile's added ids, after waiting briefly for them to be read. Not read in time,
     * it fails closed: no chats. Mirrors [ChatGate.awaitReady].
     */
    suspend fun awaitReady(): Set<Long>? {
        if (!readNow()) {
            withTimeoutOrNull(READY_WAIT_MS) { combine(ready, turn, ProfileTurn.opened) { _, _, _ -> }.first { readNow() } }
        }
        return if (readNow()) idState.value else emptySet()
    }

    /**
     * Another profile is opening: a pick of the last one's lets nothing through until the new
     * one's answer is read ([ChatGate.close]).
     */
    internal fun close() = lock.locked {
        held.clear()
        if (idState.value != null) idState.value = emptySet()
    }

    /** Back to "not read yet", as at a cold start before the store answers. For tests. */
    internal fun unreadForTest() {
        state.value = AddedChoice()
        held.clear()
        book = FolderBook()
        idState.value = null
        ready.value = false
    }

    /** Stops following the store, for a test that followed a fake one. */
    internal fun unfollowForTest() {
        job?.cancel()
        job = null
        following = false
        source = null
    }

    /**
     * The one gate every list asks: the chats both the kids lock and the viewer's choice let
     * through, or null when neither narrows anything. A null from either side means "all of them",
     * so the answer is the other one, and two sets meet in the middle.
     */
    fun gate(kids: Set<Long>?, added: Set<Long>?): Set<Long>? = when {
        kids == null -> added
        added == null -> kids
        // The smaller side drives the walk, so 20 added chats are not matched against 3,000 allowed ones.
        kids.size <= added.size -> kids.filterTo(LinkedHashSet()) { it in added }
        else -> added.filterTo(LinkedHashSet()) { it in kids }
    }

    /** Whether [chatId] is one of the added chats ([added] null: every chat is). */
    fun shows(added: Set<Long>?, chatId: Long): Boolean = added == null || chatId in added

    /** The stored text back to its chats, in the order they were added; lines that do not parse are skipped. */
    fun decode(raw: String?): List<AddedChat> =
        raw.orEmpty().lineSequence().mapNotNull { line ->
            val tab = line.indexOf('\t')
            val id = (if (tab < 0) line else line.substring(0, tab)).trim().toLongOrNull() ?: return@mapNotNull null
            AddedChat(id, if (tab < 0) "" else line.substring(tab + 1))
        }.distinctBy { it.id }.toList()

    fun encode(chats: List<AddedChat>): String =
        chats.distinctBy { it.id }.joinToString("\n") { "${it.id}\t${it.title.replace(LINE_BREAKS, " ").trim()}" }

    /** The stored mode, by its text. Anything unknown, and nothing stored, reads as unanswered. */
    fun modeOf(raw: String?): AddedMode = when (raw) {
        MODE_ALL -> AddedMode.All
        MODE_PICKED -> AddedMode.Picked
        else -> AddedMode.Unanswered
    }

    /** The text a mode is stored as, or null for unanswered, which is the key being absent. */
    fun textOf(mode: AddedMode): String? = when (mode) {
        AddedMode.Unanswered -> null
        AddedMode.All -> MODE_ALL
        AddedMode.Picked -> MODE_PICKED
    }

    /** [chats] with [chat] added at the end, or its name brought up to date if it is there already. */
    fun with(chats: List<AddedChat>, chat: AddedChat): List<AddedChat> =
        if (chats.any { it.id == chat.id }) chats.map { if (it.id == chat.id) chat else it } else chats + chat

    /** [chats] without [chatId]. */
    fun without(chats: List<AddedChat>, chatId: Long): List<AddedChat> = chats.filter { it.id != chatId }

    /**
     * The answer once the viewer removes [chatId] from a chat's menu ("Remove from TMPlayer"): the
     * same list the picker ticks, so the chat is unticked there too.
     *
     * Under [AddedMode.Picked] the chat simply leaves the set. Under [AddedMode.Unanswered] and
     * [AddedMode.All] ("every chat") the answer becomes [AddedMode.Picked] with every chat of
     * [everything] but this one, so the others stay exactly where they were rather than the app
     * still claiming to show every chat. With [everything] empty (no chat list to keep) the answer
     * is left alone: an empty pick would empty the whole library over one chat.
     *
     * Under [AddedMode.All] (the "All chats" switch, HX86) nothing changes: the viewer chose strictly
     * every chat or their own picks, so a chat is never carved out of "all". The menu offers
     * [turningOffAll] instead ([removable] says which of the two the menu shows).
     */
    fun removing(choice: AddedChoice, chatId: Long, everything: List<AddedChat>): AddedChoice = when {
        choice.mode == AddedMode.All -> choice
        // Left out of the followed folders too, or one of them would bring it straight back.
        choice.mode == AddedMode.Picked ->
            choice.copy(chats = without(choice.chats, chatId), folders = AddedFolders.leavingOut(choice.folders, setOf(chatId)))
        everything.none { it.id != chatId } -> choice
        else -> AddedChoice(
            AddedMode.Picked,
            everything.filter { it.id != chatId }.distinctBy { it.id },
            AddedFolders.leavingOut(choice.folders, setOf(chatId)),
        )
    }

    /**
     * Whether a chat's menu offers "Remove from TMPlayer" under [choice]. While "All chats" is on it
     * does not: every chat is shown by choice, so the menu offers "Turn off All chats" in its place
     * and Remove comes back once the viewer's own picks are.
     */
    fun removable(choice: AddedChoice): Boolean = choice.mode != AddedMode.All

    /**
     * The answer once the viewer turns "All chats" off from a chat's menu: the picks kept beside the
     * switch come back, as when the picker's switch goes off ([ChatPicking.afterAllOff]): a chat the
     * viewer has since left is dropped once [listComplete], and with nothing kept the answer is Saved
     * Messages, never an empty set; beside a followed folder that is not needed and nothing is
     * added. [choice] unchanged when the switch is not on.
     */
    fun turningOffAll(choice: AddedChoice, everything: List<ChatSummary>, listComplete: Boolean): AddedChoice {
        if (choice.mode != AddedMode.All) return choice
        val titles = choice.chats.associate { it.id to it.title }
        val byId = everything.associateBy { it.id }
        val back = ChatPicking.afterAllOff(choice.chats.mapTo(LinkedHashSet()) { it.id }, everything, listComplete, choice.folders.isNotEmpty())
        return choice.copy(mode = AddedMode.Picked, chats = back.map { id -> AddedChat(id, byId[id]?.title ?: titles[id].orEmpty()) })
    }

    /**
     * The one-time fold of the retired hidden chats ([hiddenIds] of [HIDDEN_KEY]) into [choice].
     *
     * Under [AddedMode.Picked] the hidden chats leave the set (they are almost always missing from
     * it already). Under [AddedMode.Unanswered] and [AddedMode.All] the answer becomes
     * [AddedMode.Picked] with every chat of [everything] that was not hidden, which is what the
     * viewer saw. Null while that needs the chat list and [everything] is empty: the fold waits.
     * Nothing hidden leaves [choice] as it is.
     */
    fun withoutHidden(choice: AddedChoice, hidden: Set<Long>, everything: List<AddedChat>): AddedChoice? = when {
        hidden.isEmpty() -> choice
        choice.mode == AddedMode.Picked ->
            choice.copy(chats = choice.chats.filter { it.id !in hidden }, folders = AddedFolders.leavingOut(choice.folders, hidden))
        everything.isEmpty() -> null
        else -> AddedChoice(AddedMode.Picked, everything.filter { it.id !in hidden }.distinctBy { it.id }, AddedFolders.leavingOut(choice.folders, hidden))
    }

    /** The retired hidden chats' stored text (a line per chat, its id then a tab and its name) back to their ids. */
    fun hiddenIds(raw: String?): Set<Long> = decode(raw).mapTo(LinkedHashSet()) { it.id }

    /** [items] from the added chats only, in their order ([added] null: all of them). */
    fun <T> filter(items: List<T>, added: Set<Long>? = ids.value, chatOf: (T) -> Long): List<T> =
        if (added == null) items else items.filter { chatOf(it) in added }

    /**
     * The retired hidden chats' setting, read once by the fold ([withoutHidden]) and then deleted.
     * Still in a backup's settings, so an older backup restored here is folded in the same way.
     */
    const val HIDDEN_KEY = "hidden_chats"

    /** Every chat, chosen on purpose. */
    const val MODE_ALL = "all"

    /** The stored set is the answer, empty or not. */
    const val MODE_PICKED = "picked"

    private const val READY_WAIT_MS = 2_000L
    private val LINE_BREAKS = Regex("[\\t\\r\\n]+")
}
