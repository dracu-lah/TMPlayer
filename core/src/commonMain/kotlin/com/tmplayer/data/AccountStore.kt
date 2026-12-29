package com.tmplayer.data

import com.tmplayer.platform.Logger
import com.tmplayer.platform.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

private const val TAG = "Accounts"

private const val READ_TRIES = 3
private const val READ_AGAIN_MS = 100L

/**
 * The profile list on the disk: `accounts.json`, written whole through a temporary file and a
 * rename, with the copy before kept as `accounts.json.bak`, so a write cut short by a full disk or
 * a power cut leaves the last good list. A read takes the file, then the copy, then nothing.
 */
class AccountStore(val file: File, private val readText: (File) -> String = { it.readText() }) {
    init {
        DamagedCopies.watch(file)
    }

    private val backup: File get() = File(file.path + ".bak")

    /**
     * A list is on the disk and reading it failed, or neither copy decodes and one held a PIN:
     * what is in memory is not it, and it is not written over.
     */
    internal var unread = false
        private set

    /** The last read met a file it could not read at all. */
    private var failed = false

    /** One byte beside the list: whether a profile had a PIN, for a run that cannot read the list. */
    private val pins: File get() = File(file.path + ".pins")

    /** The byte as it was before a PIN set while [unread] changed it; null when this run did not. */
    private var before: ByteBefore? = null

    /** [bytes] null for no file. */
    private class ByteBefore(val bytes: ByteArray?)

    /** Whether the last list read or written had a PIN; false with nothing kept. */
    fun mayHavePin(): Boolean = runCatching { pins.readBytes().singleOrNull() == HAS_PIN }.getOrDefault(false)

    /**
     * Ends a stand in for good. Damaged files move aside, so a new list can be written. Files that
     * could not be read may be intact: they stay, unwritten, and only the byte that locks goes.
     */
    fun setAside() {
        before = null
        if (failed) {
            val _ = pins.delete()
            return
        }
        val moved = listOf(file, backup).all { !it.isFile || it.renameTo(DamagedCopies.of(it).apply { delete() }) }
        if (moved) unread = false
    }

    private fun keepPins(list: AccountList) {
        val held = if (list.profiles.any { it.pin != null }) HAS_PIN else NO_PIN
        runCatching {
            if (!pins.isFile || pins.readBytes().singleOrNull() != held) {
                file.parentFile?.mkdirs()
                pins.writeBytes(byteArrayOf(held))
            }
        }.onFailure {
            // As LockMemory: only a byte still saying a PIN that is gone is taken away.
            if (held == NO_PIN) { val _ = pins.delete() }
            Logger.w(TAG, "whether a profile has a PIN could not be remembered", it)
        }
    }

    fun read(): AccountList? {
        failed = false
        val list = sequenceOf(file, backup).firstNotNullOfOrNull { candidate ->
            runCatching { decode(candidate) }.getOrElse { error ->
                if (error is IOException) failed = true
                null
            }
        }
        unread = list == null && (failed || (file.isFile || backup.isFile) && mayHavePin())
        // An older copy standing in for a list that failed to read says nothing about its PINs.
        if (list != null && !failed) {
            before = null
            keepPins(list)
        }
        return list
    }

    /** Null for a file that is missing or damaged; throws for one that could not be read. */
    private fun decode(candidate: File): AccountList? =
        candidate.takeIf { it.isFile && it.length() in 1..MAX_BYTES }?.let(readText)?.let(AccountCodec::decode)

    /**
     * False when the disk refused, or a list there could not be read and so is not written over (its
     * PINs would be lost); the list in memory is still the one in use. A PIN in that list is still
     * noted, so a later run that cannot read either locks, with the stand in's way back; removed
     * again, the byte goes back to what it was.
     */
    fun write(list: AccountList): Boolean = if (unread) {
        if (list.profiles.any { it.pin != null }) noteUnread(list) else takeBack()
        false
    } else runCatching {
        file.parentFile?.mkdirs()
        // A PIN is noted before the list holds it, its removal only after.
        val pinned = list.profiles.any { it.pin != null }
        if (pinned) keepPins(list)
        val temp = File(file.path + ".tmp")
        temp.writeText(AccountCodec.encode(list))
        // A main file that cannot be read never replaces the good copy before it: a kill before
        // the last rename would then leave neither, and no PIN.
        if (file.isFile && runCatching { decode(file) }.getOrNull() != null) {
            backup.delete()
            if (!file.renameTo(backup)) file.delete()
        }
        val moved = temp.renameTo(file) || run {
            file.delete()
            temp.renameTo(file)
        }
        if (moved && !pinned) keepPins(list)
        moved
    }.getOrElse { error ->
        Logger.w(TAG, "the account list could not be written", error)
        false
    }

    private fun noteUnread(list: AccountList) {
        if (before == null && !mayHavePin()) {
            // A byte there that cannot be read is left alone for good: what it was is not known.
            before = runCatching { ByteBefore(if (pins.isFile) pins.readBytes() else null) }.getOrNull()
        }
        keepPins(list)
    }

    private fun takeBack() {
        val was = before ?: return
        runCatching {
            if (was.bytes == null) check(pins.delete() || !pins.exists()) else pins.writeBytes(was.bytes)
        }.onSuccess { before = null }
            .onFailure { Logger.w(TAG, "a removed PIN's note could not be taken back", it) }
    }

    private companion object {
        /** Three profiles take well under a kilobyte; anything this big is not ours. */
        const val MAX_BYTES = 256L * 1024
        const val NO_PIN: Byte = 0
        const val HAS_PIN: Byte = 1
    }
}

/** Whether a profile's folders can be opened, for the picker: [Recoverable] offers Remove or Sign in again. */
sealed interface ProfileState {
    data object Ready : ProfileState

    data class Recoverable(val reason: Reason) : ProfileState

    enum class Reason {
        /** A profile that had signed in and whose database folder is gone. */
        FolderMissing,

        /** Something that is not a folder where the folder should be. */
        NotAFolder,

        /** The folder is there and cannot be written. */
        ReadOnly,
    }
}

/** Where a profile's folders are, and what shape they are in. */
object AccountDirs {
    /** `<dir>-<folder>`, beside [dir]: `filesDir/tdlib` becomes `filesDir/tdlib-p4k2q9`. */
    fun beside(dir: File, folder: String): File = File(dir.path.trimEnd('/', '\\') + "-" + folder)

    /** [base] as [profile] sees it: the platform's own folders for the adopted profile. */
    fun pathsFor(base: Paths, profile: Profile?): Paths {
        val folder = profile?.folder ?: return base
        val raw = (base as? ProfilePaths)?.base ?: base
        return ProfilePaths(raw, folder)
    }

    fun stateOf(paths: Paths, profile: Profile): ProfileState = runCatching {
        val db = paths.databaseDir
        when {
            db.exists() && !db.isDirectory -> ProfileState.Recoverable(ProfileState.Reason.NotAFolder)
            !db.exists() && profile.signedIn -> ProfileState.Recoverable(ProfileState.Reason.FolderMissing)
            db.exists() && !db.canWrite() -> ProfileState.Recoverable(ProfileState.Reason.ReadOnly)
            else -> ProfileState.Ready
        }
    }.getOrDefault(ProfileState.Recoverable(ProfileState.Reason.FolderMissing))

    /** Makes the database and files folders; false when the disk will not. Downloads wait for the first download. */
    fun make(paths: Paths): Boolean = runCatching {
        listOf(paths.databaseDir, paths.filesDir).all { dir ->
            if (dir.exists() && !dir.isDirectory) dir.delete()
            dir.isDirectory || dir.mkdirs()
        }.also { made ->
            // Marked as it is made: an empty folder is a new database, never one from before markers.
            if (made) DatabaseMarker.ensure(paths.databaseDir)
        }
    }.getOrDefault(false)

    /**
     * Deletes a removed profile's database and files folders, and its downloads folder only when
     * it is empty: downloads are the viewer's files, deleted only when Sign out was asked to. The
     * viewer's own API pair beside the database goes with it (HX112), adopted profile or not.
     */
    fun wipe(paths: Paths) {
        val _ = runCatching { deleteTree(paths.databaseDir) }
        ApiPairStore.forget(paths.databaseDir)
        val _ = runCatching { deleteTree(paths.filesDir) }
        val _ = runCatching { paths.downloadsDir.takeIf { it.isDirectory && it.list().isNullOrEmpty() }?.delete() }
    }

    /** True when [paths]' database and files folders hold nothing (or are gone): a wipe that took. */
    fun isEmpty(paths: Paths): Boolean = listOf(paths.databaseDir, paths.filesDir).all { dir ->
        runCatching { !dir.exists() || dir.list().isNullOrEmpty() }.getOrDefault(false)
    }

    /**
     * Empties a profile's TDLib database and files folders and makes them again, for a new database
     * in the same place (HX112's start over). Downloads stay. True when both folders are back.
     */
    fun clearTdlib(paths: Paths): Boolean {
        runCatching { deleteTree(paths.databaseDir) }
        runCatching { deleteTree(paths.filesDir) }
        return make(paths)
    }

    /** Bytes under [dir], counted without following anything outside it; 0 when unreadable. */
    fun bytesUnder(dir: File, limit: Int = 200_000): Long {
        var total = 0L
        var seen = 0
        val stack = ArrayDeque<File>().apply { add(dir) }
        while (stack.isNotEmpty() && seen < limit) {
            val next = stack.removeLast()
            val children = runCatching { next.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                seen++
                if (runCatching { child.isDirectory }.getOrDefault(false)) stack.add(child) else total += runCatching { child.length() }.getOrDefault(0L)
            }
        }
        return total
    }

    private fun deleteTree(root: File) {
        if (!root.exists()) return
        val order = ArrayList<File>()
        val stack = ArrayDeque<File>().apply { add(root) }
        while (stack.isNotEmpty()) {
            val next = stack.removeLast()
            order += next
            if (next.isDirectory) next.listFiles()?.let { stack.addAll(it) }
        }
        for (file in order.asReversed()) file.delete()
    }
}

/**
 * [base] for a profile with folders of its own: each of TDLib's two folders and the downloads one
 * gets its `-<folder>` sibling ([AccountDirs.beside]), on the same volume as the platform's.
 */
class ProfilePaths(val base: Paths, val folder: String) : Paths {
    override val databaseDir: File get() = AccountDirs.beside(base.databaseDir, folder)
    override val filesDir: File get() = AccountDirs.beside(base.filesDir, folder)
    override val downloadsDir: File get() = AccountDirs.beside(base.downloadsDir, folder)
    override fun disk(): DiskInfo = base.disk()
    override fun downloadsDisk(): DiskInfo = base.downloadsDisk()
}

/**
 * The profile list in use, over its [store]: every change is written before it is published, and
 * [onChange] hears each one (the process's [Accounts] points the stores' views at it).
 */
class AccountBook(
    private val store: AccountStore,
    now: Long = System.currentTimeMillis(),
    private val onChange: (AccountList) -> Unit = {},
    /** Removes a removed profile's keys from every store; "" is the adopted profile's plain keys. */
    private val purge: suspend (folder: String) -> Unit = {},
    pause: (Long) -> Unit = Thread::sleep,
) {
    private val lock = Any()
    private val _list: MutableStateFlow<AccountList>

    /** This run's list is a locked stand in ([standIn]) until [releaseStandIn]. */
    private var lockedStandIn = false

    init {
        var read = store.read()
        // A read that failed is often a passing fault: try again before standing in for the list.
        var tries = 1
        while (read == null && store.unread && tries < READ_TRIES) {
            pause(READ_AGAIN_MS)
            read = store.read()
            tries++
        }
        val start = read ?: standIn(now)
        val recovered = AccountRules.recovered(start)
        if (read == null) {
            if (store.file.exists()) Logger.w(TAG, "the account list could not be read; starting with the login on this device's own folders")
        }
        if (read == null || recovered != read) store.write(recovered)
        // A list with a PIN is written twice, so the copy before holds it too and a damaged file
        // never falls back to a list without it (the version before wrote it once).
        if (recovered.profiles.any { it.pin != null }) {
            store.write(recovered)
            store.write(recovered)
        }
        if (recovered != read && read != null) Logger.i(TAG, "a switch or an add was cut short; reopening ${recovered.activeId}")
        _list = MutableStateFlow(recovered)
        onChange(recovered)
    }

    val list: StateFlow<AccountList> = _list.asStateFlow()

    /** The list on the disk could not be read, so [list] says nothing about how many profiles there are. */
    val listUnread: Boolean get() = store.unread

    /**
     * The way back from a stand in's PIN, called at a sign in step: there is nothing behind it to
     * guard. With the session [ended] from Telegram, as for a forgotten PIN, the stand in also ends
     * for later runs ([AccountStore.setAside]).
     */
    fun releaseStandIn(ended: Boolean) {
        synchronized(lock) {
            // Not from Add account's sign in, which is another profile's.
            if (!lockedStandIn || _list.value.activeId != AccountRules.ADOPTED_ID) return
            if (ended) {
                store.setAside()
                lockedStandIn = false
            }
            update { l -> l.copy(profiles = l.profiles.map { if (it.pin == UNREAD_PIN) it.copy(pin = null) else it }) }
            if (ended) settle()
        }
    }

    /**
     * The list for a run with none read. When the list is there, cannot be read and held a PIN, the
     * one profile takes a PIN that nothing verifies against: cannot read is not "no PIN".
     */
    private fun standIn(now: Long): AccountList {
        val adopted = AccountRules.adopted(now)
        if (!store.unread || !store.mayHavePin()) return adopted
        lockedStandIn = true
        return adopted.copy(profiles = adopted.profiles.map { it.copy(pin = UNREAD_PIN) })
    }

    val active: Profile get() = list.value.active ?: Profile(AccountRules.ADOPTED_ID, null)

    /** Where the small photos are kept, beside the list. */
    val photoDir: File get() = File(store.file.parentFile ?: File("."), "photos")

    /** Changes the list, writes it and publishes it. Returns what is now in use. */
    fun update(transform: (AccountList) -> AccountList): AccountList = synchronized(lock) {
        val before = _list.value
        val after = transform(before)
        if (after == before) return before
        store.write(after)
        _list.value = after
        onChange(after)
        after
    }

    /**
     * Writes the list as it is once more, so the copy before it (`.bak`) is the same list: after a
     * PIN is set or removed, a damaged file never falls back to one from before.
     */
    fun settle() {
        synchronized(lock) { val _ = store.write(_list.value) }
    }

    /** Takes the keys of the profile on [folder] out of every store ("" for the adopted profile's plain keys). */
    suspend fun purgeKeys(folder: String) {
        try {
            purge(folder)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "a profile's keys could not be cleared", e)
        }
    }

    /**
     * Deletes the folders in the trash over [base]'s folders and the profile's keys in every store
     * ([purge]), then forgets them. Never a folder in use: the open profile's, or the one a switch
     * is opening.
     */
    suspend fun sweep(base: Paths) {
        val list = _list.value
        val inUse = setOfNotNull(list.active?.folder ?: "", list.switchingTo?.let { id -> list.byId(id)?.folder ?: "" })
        val done = list.trash.filter { it !in inUse }
        if (done.isEmpty()) return
        for (folder in done) {
            val profile = Profile(id = "trash", folder = folder.ifEmpty { null })
            AccountDirs.wipe(AccountDirs.pathsFor(base, profile))
            try {
                purge(folder)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(TAG, "a removed profile's keys could not be cleared", e)
            }
            val _ = runCatching { File(photoDir, "${folder.ifEmpty { AccountRules.ADOPTED_ID }}.jpg").delete() }
            Logger.i(TAG, "deleted the folders and keys of a removed profile")
        }
        update { it.copy(trash = it.trash - done.toSet()) }
    }
}

/**
 * The process's profiles (HX88). [open] is called once by each platform before the first store
 * or `Td.start`; until then, and in a build or test that never calls it, there is one profile on
 * the platform's own folders and every store reads as it always has.
 */
object Accounts {
    const val FILE_NAME = "accounts.json"

    private val folder = MutableStateFlow<String?>(null)

    /** The open profile's [Profile.folder], null for the platform's own folders. The stores' views follow it. */
    val activeFolder: StateFlow<String?> = folder.asStateFlow()

    private var current: AccountStamp
        get() = ProfileTurn.now
        set(value) {
            ProfileTurn.now = value
        }

    /**
     * The open profile and how many switches came before it. Whatever keeps one profile's data (a
     * snapshot, a listing, an answer on its way) is tagged with the stamp it was made under, dropped
     * once the stamp has changed, and written to the file of its own stamp ([scopedFile]), never to
     * the one open at the moment of writing.
     */
    val stamp: AccountStamp get() = current

    private val listeners = ArrayList<() -> Unit>()
    private val purgers = ArrayList<suspend (String) -> Unit>()

    @Volatile
    private var scope: CoroutineScope = newScope(current)

    /**
     * Where work of the open profile runs: cancelled on every switch, and carrying the profile's
     * [AccountOwner], so a store refuses whatever such work still tries to write once another
     * profile is open.
     */
    val profileScope: CoroutineScope get() = scope

    @Volatile
    var book: AccountBook? = null
        private set

    /** Opens the list in [dir] (once; later calls return the same book). */
    fun open(dir: File): AccountBook = book ?: synchronized(this) {
        book ?: AccountBook(AccountStore(File(dir, FILE_NAME)), onChange = ::publish, purge = ::purge).also { book = it }
    }

    /** The open profile, or the adopted one before [open]. */
    val active: Profile get() = book?.active ?: Profile(AccountRules.ADOPTED_ID, null)

    /** [file] as the profile of [stamp] keeps it: `home-cache.json` becomes `home-cache-<folder>.json`. */
    fun scopedFile(file: File, stamp: AccountStamp = current): File = scopedFile(file, stamp.folder)

    fun scopedFile(file: File, folder: String?): File {
        val name = folder ?: return file
        val stem = file.name.substringBeforeLast('.', file.name)
        val ext = file.name.substringAfterLast('.', "").let { if (it.isEmpty() || it == file.name) "" else ".$it" }
        return File(file.parentFile, "$stem-$name$ext")
    }

    /** Runs [block] after every change of the open profile, for what keeps one profile's data in memory. */
    fun onSwitch(block: () -> Unit) {
        synchronized(listeners) { listeners += block }
    }

    /** A store that keeps account keys ([AccountScopedDataStore.purge]): cleared of each removed profile's. */
    fun onPurge(block: suspend (folder: String) -> Unit) {
        synchronized(purgers) { purgers += block }
    }

    @Volatile
    private var registered = CompletableDeferred<Unit>()

    /**
     * Each platform calls this once what keeps account data outside the stores is in place
     * (`HomeCache.file`, `PageQueries.store`) and the preference stores are open, so their purgers
     * are registered ([onPurge]). The first sweep of a start waits for it ([sweepOnceRegistered]):
     * a sweep before it took a removed profile's folders and forgot it, leaving its cache files
     * and keys behind (HX88 review, LOW 1).
     */
    fun storesRegistered() {
        registered.complete(Unit)
    }

    /**
     * The first sweep of a start: once [storesRegistered] was called, or after [waitMs] for a
     * platform that never calls it (the sweep is then as late as it can safely be, never skipped).
     */
    suspend fun sweepOnceRegistered(book: AccountBook, paths: Paths, waitMs: Long = REGISTER_WAIT_MS) {
        withTimeoutOrNull(waitMs) { registered.await() }
        book.sweep(paths)
    }

    /** How long the first sweep waits for [storesRegistered]. */
    const val REGISTER_WAIT_MS = 10_000L

    /** Every purger ([onPurge]) for the profile on [folder]; the book's sweep calls it. */
    internal suspend fun purge(folder: String) {
        for (each in synchronized(purgers) { purgers.toList() }) each(folder)
    }

    private fun newScope(stamp: AccountStamp) = CoroutineScope(SupervisorJob() + Dispatchers.Default + AccountOwner(stamp))

    /** The stamp moves first, then the stores' folder, then the old profile's work is cancelled and the listeners hear it. */
    private fun publish(list: AccountList) {
        val next = list.active?.folder
        // The value of the lock's block, not a val set inside it: Kotlin/Native's lock has no
        // contract that says the block runs once (the iOS build, B2).
        val before: CoroutineScope = synchronized(this) {
            if (current.folder == next && folder.value == next) return
            val was = scope
            current = AccountStamp(current.generation + 1, next)
            scope = newScope(current)
            was
        }

        // Before the stores show the new profile's keys: its records never meet the last one's lists.
        ChatGate.close()
        AddedChats.close()
        folder.value = next
        ProfileTurn.open(current)
        before.cancel()
        val each = synchronized(listeners) { listeners.toList() }
        for (listener in each) { val _ = runCatching(listener) }
    }

    /** For tests: point the process at [book]'s open profile, as a switch would. */
    internal fun resetForTest(book: AccountBook? = null) {
        synchronized(this) {
            this.book = book
            registered = CompletableDeferred()
        }
        publish(book?.list?.value ?: AccountRules.adopted(0L))
    }
}

/** Whether [this] is still the open profile's turn. */
val AccountStamp.isCurrent: Boolean get() = Accounts.stamp == this

/**
 * The profile a coroutine works for ([Accounts.profileScope] carries it). A write to an account
 * store from a coroutine whose owner is no longer the open profile is dropped
 * ([AccountScopedDataStore]); one without an owner writes for the profile open when it asks.
 */
class AccountOwner(val stamp: AccountStamp) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<AccountOwner>

    override fun toString(): String = "AccountOwner(${stamp.generation})"
}
