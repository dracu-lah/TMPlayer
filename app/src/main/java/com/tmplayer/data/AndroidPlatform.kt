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
import com.tmplayer.platform.Logger
import com.tmplayer.platform.Paths
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
    /**
     * The store of each files folder seen, kept for the process: DataStore refuses a second store
     * on a file while the first is alive, and nothing closes the first.
     */
    private val stores = HashMap<File, DataStore<Preferences>>()

    /**
     * The one store for this process. Another one only if the app's files folder is another one,
     * which never happens in the app; Robolectric gives each test its own folder and deletes it
     * after, and the store of the first test in a run was left writing into a folder that no
     * longer existed. A job the previous test's application left on the shared background scope
     * still asks for that test's folder, and gets its first store back, never a second one.
     */
    fun get(context: Context): DataStore<Preferences> {
        val file = File(context.applicationContext.filesDir, "datastore/${SettingsStore.FILE_NAME}")
        openAccounts(context)
        return synchronized(stores) { stores.getOrPut(file) { SettingsStore.openDataStore(file) } }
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
 * The seam is when a store is built, so the demo's screens and services build theirs only after
 * [fill] (the demo opens the sandbox before it starts its first screen). A store built while the
 * sandbox is open belongs to that one copy for its whole life: once the copy is cleared or
 * replaced by another [fill], it still reads it but drops every write, so a late write from a
 * demo screen that is still closing (a player saving its place in `onStop`) never reaches the
 * files. A store built before the demo opened stays on the files throughout, which is why nothing
 * the demo touches may hold one, and nothing that outlives the demo may be first built inside it.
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

    /** Drops the copies: stores built from a context from now on are on the files. */
    fun clear() {
        open.value = null
    }

    /** [real] as it is outside the demo; inside it, a store tied to the copy open now. */
    internal fun route(real: DataStore<Preferences>, pick: (Stores) -> DataStore<Preferences>): DataStore<Preferences> =
        open.value?.let { Routed(it, pick(it)) } ?: real

    /** One demo's copy, which takes writes only while that demo is the one open. */
    private class Routed(
        private val owner: Stores,
        private val copy: DataStore<Preferences>,
    ) : DataStore<Preferences> {
        override val data: Flow<Preferences> = copy.data

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (open.value === owner) return copy.updateData(transform)
            Logger.w(TAG, "a write after the demo closed was dropped")
            // Still run, for callers that read what their edit made (BookmarkStore.add).
            val current = copy.data.first()
            transform(current)
            return current
        }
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

    private const val TAG = "tm-demo"
}
