package com.tmplayer.data

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.tmplayer.BuildConfig
import com.tmplayer.platform.CacheDirRename
import com.tmplayer.platform.Credentials
import com.tmplayer.platform.DeviceInfo
import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Paths
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

// The Android answers to what `:core` asks of the platform it runs on. Each is the value the app
// used before the core was lifted out of it, so nothing a viewer has on disk moves, save the name
// of the cache directory, which [AndroidPaths] changes once.

/** Logcat, with the tags the shared code has always used. */
object AndroidLogSink : LogSink {
    override fun i(tag: String, message: String) {
        Log.i(tag, message)
    }

    override fun w(tag: String, message: String, error: Throwable?) {
        if (error == null) Log.w(tag, message) else Log.w(tag, message, error)
    }
}

/**
 * Everything under `filesDir`: TDLib's session in `tdlib`, its cache in `cache` and the viewer's
 * downloads in `downloads`. Internal storage is one volume, so moving a finished download out of
 * the cache is always a rename.
 *
 * The cache was called `tdlib-files` up to 1.19. The first [AndroidPaths] built in a process
 * renames it, once, before anything can hand it to TDLib (see [CacheDirRename] for why the old
 * name is left as a link); every other place that needs the cache's location asks this class.
 */
class AndroidPaths(context: Context) : Paths {
    private val app = context.applicationContext
    override val databaseDir: File = File(app.filesDir, "tdlib")
    override val filesDir: File = cacheDir(app)

    /**
     * Asked fresh each time: a download may be moving to, or already living on, the volume
     * chosen in Storage settings ([AndroidStorage], HX26) rather than the internal default.
     * TDLib's own folders above never do; only this one moves.
     */
    override val downloadsDir: File get() = AndroidStorage.downloadsDir(app)
    override fun disk(): DiskInfo = DiskSpace.read(app, filesDir)
    override fun downloadsDisk(): DiskInfo = DiskSpace.read(app, downloadsDir)

    companion object {
        const val DOWNLOADS = "downloads"

        @Volatile
        private var adopted: File? = null

        /** TDLib's files directory, renamed from its old name the first time this is asked. */
        fun cacheDir(context: Context): File = adopted ?: synchronized(this) {
            adopted ?: CacheDirRename.adopt(
                legacy = File(context.applicationContext.filesDir, CacheDirRename.LEGACY_NAME),
                current = File(context.applicationContext.filesDir, CacheDirRename.NAME),
            ).also { adopted = it }
        }
    }
}

fun androidDeviceInfo(): DeviceInfo = DeviceInfo(
    model = Build.MODEL ?: "Android TV",
    systemVersion = Build.VERSION.RELEASE ?: "",
    appVersion = BuildConfig.VERSION_NAME,
)

fun buildCredentials(): Credentials = Credentials(
    apiId = BuildConfig.TG_API_ID,
    apiHash = BuildConfig.TG_API_HASH,
)

/**
 * The profile list (HX88), `filesDir/accounts/accounts.json`, opened before the first store or
 * TDLib reads anything. Safe to call from every entry point; only the first call reads the disk.
 */
fun openAccounts(context: Context) = com.tmplayer.data.Accounts.open(File(context.applicationContext.filesDir, "accounts"))

/** [Td.start] with everything Android supplies. Safe to call from every entry point. */
fun Td.start(context: Context) {
    // Below Android 8 java.nio.file is the desugared copy, with no POSIX attributes: the own API
    // pair's file takes the plain file calls there (HX112).
    ApiPairStore.androidSdk = android.os.Build.VERSION.SDK_INT
    openAccounts(context)
    start(AndroidPaths(context), androidDeviceInfo(), buildCredentials())
}

/**
 * The one DataStore for the process, at the path the `preferencesDataStore("tmplayer")` delegate
 * used: `filesDir/datastore/tmplayer.preferences_pb`.
 */
private object SettingsFile {
    @Volatile
    private var store: DataStore<Preferences>? = null

    @Volatile
    private var openedAt: File? = null

    /**
     * The one store for this process. Opened again only if the app's files folder is another one,
     * which never happens in the app; Robolectric gives each test its own folder and deletes it
     * after, and the store of the first test in a run was left writing into a folder that no
     * longer existed.
     */
    fun get(context: Context): DataStore<Preferences> {
        val file = File(context.applicationContext.filesDir, "datastore/${SettingsStore.FILE_NAME}")
        openAccounts(context)
        store?.takeIf { openedAt == file }?.let { return it }
        return synchronized(this) {
            store?.takeIf { openedAt == file } ?: SettingsStore.openDataStore(file).also {
                store = it
                openedAt = file
            }
        }
    }
}

/**
 * Every screen builds its own [SettingsStore] from a context; they all share [SettingsFile], or
 * the demo's copy while [DataSandbox] is open.
 */
fun SettingsStore(context: Context): SettingsStore = SettingsStore(DataSandbox.route(SettingsFile.get(context)) { it.settings })

/**
 * The watched list's own DataStore, opened once per process for the reason [SettingsFile] is:
 * `filesDir/datastore/watched.preferences_pb`, beside the settings and never inside them.
 */
private object WatchedFile {
    @Volatile
    private var store: DataStore<Preferences>? = null

    fun get(context: Context): DataStore<Preferences> = store ?: synchronized(this) {
        openAccounts(context)
        store ?: WatchedStore.openDataStore(
            File(context.applicationContext.filesDir, "datastore/${WatchedStore.FILE_NAME}"),
        ).also { store = it }
    }
}

/** Every screen builds its own [WatchedStore] from a context; they all share [WatchedFile]. */
fun WatchedStore(context: Context): WatchedStore = WatchedStore(DataSandbox.route(WatchedFile.get(context)) { it.watched })

/** Watch later, which lives in [WatchedFile] beside the Watched list (see [WatchedStore.watchLater]). */
fun WatchLaterStore(context: Context): WatchLaterStore = WatchedStore(context).watchLater

/**
 * The bookmarks' own DataStore, opened once per process for the reason [WatchedFile] is:
 * `filesDir/datastore/bookmarks.preferences_pb`, beside the Watched list.
 */
private object BookmarkFile {
    @Volatile
    private var store: DataStore<Preferences>? = null

    fun get(context: Context): DataStore<Preferences> = store ?: synchronized(this) {
        openAccounts(context)
        store ?: BookmarkStore.openDataStore(
            File(context.applicationContext.filesDir, "datastore/${BookmarkStore.FILE_NAME}"),
        ).also { store = it }
    }
}

/** Every screen builds its own [BookmarkStore] from a context; they all share [BookmarkFile]. */
fun BookmarkStore(context: Context): BookmarkStore = BookmarkStore(DataSandbox.route(BookmarkFile.get(context)) { it.bookmarks })

/**
 * The reviewer demo's settings, watched list and bookmarks (CP35): in memory, so nothing the demo
 * changes ever reaches the files, and a crash or a killed process inside the demo leaves them as
 * they were. The settings start as a copy of this device's own (no account's keys), the watched
 * list and bookmarks empty.
 *
 * While it is open, a store built from a context reads and writes the copy. Such a store goes
 * back to the files once the sandbox is cleared, so a store that outlives the demo (a singleton
 * first built inside it) never keeps writing into a copy that is gone. A store built before the
 * demo opened stays on the files throughout: work the app does in the background is never lost.
 * Outside the demo the factories hand out exactly what they did before.
 */
object DataSandbox {
    /** The copies of one open demo. */
    class Stores(
        val settings: DataStore<Preferences>,
        val watched: DataStore<Preferences>,
        val bookmarks: DataStore<Preferences>,
    )

    private val open = MutableStateFlow<Stores?>(null)

    val active: Boolean get() = open.value != null

    /** Opens the sandbox with this device's settings copied in. Again while open, it starts over. */
    suspend fun fill(context: Context) {
        val real = SettingsFile.get(context).data.first()
        val device = real.toMutablePreferences().apply {
            real.asMap().keys
                .filter { it.name.startsWith(AccountKeys.MARK) || AccountKeys.isAccount(it.name) }
                .forEach { remove(it) }
        }.toPreferences()
        open.value = Stores(MemoryDataStore(device), MemoryDataStore(emptyPreferences()), MemoryDataStore(emptyPreferences()))
    }

    /** Drops the copies: every store built from a context is on the files again. */
    fun clear() {
        open.value = null
    }

    /** [real] as it is outside the demo; inside it, a store that follows the sandbox. */
    internal fun route(real: DataStore<Preferences>, pick: (Stores) -> DataStore<Preferences>): DataStore<Preferences> =
        if (open.value == null) real else Routed(real, pick)

    private class Routed(
        private val real: DataStore<Preferences>,
        private val pick: (Stores) -> DataStore<Preferences>,
    ) : DataStore<Preferences> {
        @OptIn(ExperimentalCoroutinesApi::class)
        override val data: Flow<Preferences> = open.flatMapLatest { (it?.let(pick) ?: real).data }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            (open.value?.let(pick) ?: real).updateData(transform)
    }

    /** A preferences store that is never written anywhere. */
    private class MemoryDataStore(initial: Preferences) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        private val lock = Mutex()

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = lock.withLock {
            transform(state.value).toPreferences().also { state.value = it }
        }
    }
}
