package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/** Where the update machinery is, for the side bar item, the popup and the Settings rows. */
sealed interface UpdateState {
    /** Nothing has been asked yet, or the last answer was that this is the newest build. */
    data object Idle : UpdateState
    data object Checking : UpdateState

    /**
     * A newer release is out. [skipped] is a version the viewer said to skip, re-offered because
     * they asked Settings to check: the side bar leaves it out, the popup and Settings say so.
     */
    data class Available(val release: Release, val skipped: Boolean = false) : UpdateState

    /** Downloading, 0f to 1f. Null while the server has not said how big the file is. */
    data class Downloading(val release: Release, val fraction: Float?) : UpdateState

    /** Downloaded and handed to the platform's installer, which is now in front of the app. */
    data class Ready(val release: Release, val file: File) : UpdateState

    /**
     * Downloaded, checked and being installed by Android's package installer in a session TMPlayer
     * holds (Android 12 and later, and Android 9): the app is about to close, or Android is asking first.
     */
    data class Installing(val release: Release) : UpdateState

    /**
     * A store (Google Play's in-app update) has downloaded the update in the background and waits
     * for the viewer to restart TMPlayer: nothing is downloading, and "Restart to update" finishes.
     */
    data class Downloaded(val release: Release) : UpdateState

    /** What went wrong, in words, and the release it went wrong for when there was one. */
    data class Failed(val message: String, val release: Release? = null) : UpdateState
}

/** The release a state is about, whatever stage it is at. */
val UpdateState.release: Release?
    get() = when (this) {
        is UpdateState.Available -> release
        is UpdateState.Downloading -> release
        is UpdateState.Ready -> release
        is UpdateState.Installing -> release
        is UpdateState.Downloaded -> release
        is UpdateState.Failed -> release
        else -> null
    }

/**
 * Checks for a newer TMPlayer and, on Android, fetches it.
 *
 * The app is sideloaded rather than on a store, so nothing else will ever tell the viewer that a
 * new version exists. [UpdateFeed] is the only source: one small file, no account, no analytics,
 * and only when this app asks. When it asks is [UpdateScheduler]'s business.
 *
 * Downloading is one thing and installing is another. This object does the first for the APK;
 * installing is the platform's. On Android 6 to 11 that means handing the file to the system, which
 * shows its own confirmation; on Android 12 and later TMPlayer commits a package installer session
 * that Android may let update the app without asking, only ever for TMPlayer's own APK signed with
 * the same key (`SelfInstaller` in :app, which on Android 9 uses a session too when the APK
 * carries a profile). The desktop reads the same state and installs through
 * its own `SelfUpdate`.
 *
 * Each app calls [configure] once at startup, before anything reads [installedVersion].
 */
object Updates {

    /** The releases page without the scheme, as the Android dialogs print it. */
    const val RELEASES_PAGE = "github.com/dracu-lah/TMPlayer/releases"

    /**
     * Whether this build looks for updates at all. Off in a build that a store installs and keeps
     * up to date itself, F-Droid's being the one today (BuildConfig.UPDATE_CHECK on Android):
     * there a check would ask GitHub about a file the store did not build, and an offer to install
     * it would go around the store. With it off nothing is fetched or downloaded, the state stays
     * [UpdateState.Idle], and every surface that reads the state stays empty.
     */
    @Volatile
    var enabled: Boolean = true

    /**
     * The store delivers this build's updates and tells the app about them (Google Play's in-app
     * updates, [StoreUpdates] in :app), so the update surfaces (the dot and pill, the dialog, the
     * version line, the Settings row) show even though [enabled] is off: nothing is fetched from
     * GitHub, [state] is moved by [storeState] alone.
     */
    @Volatile
    var viaStore: Boolean = false

    /** Whether the update surfaces are drawn: this build checks GitHub itself, or its store reports. */
    val visible: Boolean get() = enabled || viaStore

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _answeredAt = MutableStateFlow(0L)

    /**
     * When a check last got an answer, epoch milliseconds, 0 until one has: what lets the version
     * line say "Up to date" only after a real check (WP-104). Set by a check that answers and, at
     * launch, from the stored time of the last one ([UpdateScheduler.run]).
     */
    val answeredAt: StateFlow<Long> = _answeredAt.asStateFlow()

    /** A check answered at [at], now or in an earlier session. Never moves backwards to 0. */
    fun noteAnswered(at: Long) {
        if (at > _answeredAt.value) _answeredAt.value = at
    }

    /** This build's own version, as it is written on the releases page. */
    @Volatile
    var installedVersion: String = "0"
        private set

    /** The device's architectures, most preferred first, for picking a per-ABI APK. */
    @Volatile
    private var abis: List<String> = emptyList()

    @Volatile
    private var connectivity: Connectivity? = null

    @Volatile
    private var offers: (Release) -> Boolean = { true }

    @Volatile
    private var userAgent: String = "TMPlayer"

    /** "Get test versions", read at each check so a switch in Settings counts from the next one. */
    @Volatile
    private var testVersions: suspend () -> Boolean = { false }

    /** Keeps what the last answered check offered ([UpdatePrefs.foundVersion]), blank for nothing. */
    @Volatile
    private var rememberFound: suspend (String) -> Unit = {}

    /** Keeps [Release.playListed] as the site's feed last said it. */
    @Volatile
    private var rememberPlayListed: suspend (Boolean) -> Unit = {}

    /**
     * How the release is fetched, given whether test versions are wanted; a test swaps it for an
     * answer of its own.
     */
    @Volatile
    internal var fetch: (testVersions: Boolean) -> Release = { tests -> UpdateFeed.newest(userAgent, tests) }

    /**
     * What this build is and runs on.
     *
     * [abis] is Android's `Build.SUPPORTED_ABIS`; a platform without APKs passes an empty list.
     * [offers] says whether a release carries something this platform can install, so a release
     * made for one platform alone is no news on another. [connectivity] is null where the
     * platform cannot tell. [testVersions] is the "Get test versions" setting
     * ([UpdatePrefs.testVersions]); [rememberFound] is [UpdatePrefs.setFoundVersion];
     * [rememberPlayListed] is [SettingsStore.setPlayListed].
     */
    fun configure(
        installedVersion: String,
        abis: List<String> = emptyList(),
        connectivity: Connectivity? = null,
        userAgent: String = "TMPlayer/$installedVersion",
        testVersions: suspend () -> Boolean = { false },
        rememberFound: suspend (String) -> Unit = {},
        rememberPlayListed: suspend (Boolean) -> Unit = {},
        offers: (Release) -> Boolean = { true },
    ) {
        this.installedVersion = installedVersion
        this.abis = abis
        this.connectivity = connectivity
        this.userAgent = userAgent
        this.testVersions = testVersions
        this.rememberFound = rememberFound
        this.rememberPlayListed = rememberPlayListed
        this.offers = offers
    }

    /**
     * "Get test versions" was just switched, and saved. Off takes back a test version on offer
     * (one already installed stays until the next release passes it). Either way the feed is
     * asked again, quietly, so what is offered matches the switch now rather than hours later.
     */
    suspend fun testVersionsSwitched(on: Boolean, skipped: String) {
        if (!enabled) return
        val current = _state.value
        if (!on && current is UpdateState.Available && ReleaseVersion.isTest(current.release.version)) {
            _state.value = UpdateState.Idle
        }
        check(quiet = true, skipped = skipped)
    }

    private fun canTryInternet(): Boolean = connectivity?.canTryInternet() ?: true

    /** Whether the connection in use is one paid for by the byte, as far as the platform knows. */
    fun onMeteredNetwork(): Boolean = connectivity?.metered?.value ?: false

    /** The APK this device installs from [release], or null when the release has none for it. */
    fun apkFor(release: Release): ReleaseAsset? = UpdateFeed.androidAsset(release, abis)

    /**
     * Asks the feed what the newest release is. Returns whether an answer came back, which is
     * what decides whether the check counts towards the throttle.
     *
     * [quiet] is the scheduled check: it says nothing on failure, does not report being up to
     * date, and passes over [skipped], because none of that is news the viewer asked for. The
     * Settings button passes false, where silence would look like a button that does nothing and
     * a skipped release is offered again with a note.
     */
    suspend fun check(quiet: Boolean = false, skipped: String = ""): Boolean {
        if (!enabled) return false
        val before = _state.value
        // A download or a finished one is further along than anything a check could say.
        if (before.isInHand()) return false

        if (!canTryInternet()) {
            if (!quiet) _state.value = UpdateState.Failed(L.updateOffline)
            return false
        }

        if (!quiet) _state.value = UpdateState.Checking
        val tests = runCatchingCancellable { testVersions() }.getOrDefault(false)
        val attempt = withContext(Dispatchers.IO) { runCatching { fetch(tests) } }
        val release = attempt.getOrNull()
        // A rate-limited API, a release with nothing for this device and a stick with no route out
        // all reach the viewer as much the same sentence, so the cause is logged as well.
        attempt.exceptionOrNull()?.let { Logger.w(TAG, "Update check failed", it) }

        // Another check or a download may have moved on while this one waited on the network.
        val current = _state.value
        if (current.isInHand()) return release != null

        _state.value = when {
            release == null && quiet -> before.takeIf { it is UpdateState.Available } ?: UpdateState.Idle
            release == null -> UpdateState.Failed(
                (attempt.exceptionOrNull() as? UpdateFailure)?.text
                    ?: UpdateWords.UNREACHABLE,
                // What was already known survives a failed check, for [dismiss] to put back.
                before.release,
            )
            !UpdateFeed.isNewer(release.version, installedVersion) || !offers(release) -> UpdateState.Idle
            release.version == skipped && quiet -> UpdateState.Idle
            else -> UpdateState.Available(release, skipped = release.version == skipped)
        }
        if (release != null) {
            noteAnswered(System.currentTimeMillis())
            // Here, so the schedule, the notification, Settings and the test versions switch all record it.
            val _ = runCatchingCancellable { rememberFound(_state.value.release?.version.orEmpty()) }
            release.playListed?.let { listed -> val _ = runCatchingCancellable { rememberPlayListed(listed) } }
        }
        return release != null
    }

    /**
     * Fetches the APK into [dir] (the universal one when the server refuses the device's own
     * architecture's file), checks it against the hash the feed gave, and once it is whole
     * moves the state to [UpdateState.Ready] (or, with [installing], to [UpdateState.Installing],
     * for Android's installer session) and returns it for the platform to install. Null when it did
     * not arrive, with the state already saying why.
     *
     * Android passes its cache directory: once the system has installed the APK there is no reason
     * to keep a second copy of the app around on a stick with eight gigabytes on it.
     */
    suspend fun download(release: Release, dir: File, installing: Boolean = false): File? {
        if (!enabled) return null
        val asset = apkFor(release)
        if (asset == null) {
            _state.value = UpdateState.Failed(L.updateNoApk, release)
            return null
        }
        _state.value = UpdateState.Downloading(release, null)
        val universal = release.assets["android-universal"]?.takeIf { it != asset }
        val hashes = listOfNotNull(asset.sha256, universal?.sha256)
        // A download an install did not take is used again, if it is still the release's file.
        val kept = withContext(Dispatchers.IO) { runCatching { keptApk(dir, release, hashes) }.getOrNull() }
        if (kept != null) {
            _state.value = if (installing) UpdateState.Installing(release) else UpdateState.Ready(release, kept)
            return kept
        }
        if (!canTryInternet()) {
            _state.value = UpdateState.Failed(UpdateWords.UNREACHABLE, release)
            return null
        }

        val attempt = withContext(Dispatchers.IO) {
            runCatching {
                dir.mkdirs()
                // One file, overwritten: a half-finished download from last time is worthless.
                dir.listFiles()?.forEach { it.delete() }
                val target = File(dir, apkName(release))

                fun open(from: ReleaseAsset) = (URI(from.url).toURL().openConnection() as HttpURLConnection).apply {
                    connectTimeout = UpdateFeed.CONNECT_TIMEOUT_MS
                    readTimeout = UpdateFeed.READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", userAgent)
                }
                var picked = asset
                var connection = open(picked)
                // A per-architecture file the server refuses (a mirror that does not know its name,
                // a file that did not go up) must not stop the update: the universal APK is the
                // same release, with a hash of its own.
                if (universal != null && connection.responseCode >= 400) {
                    Logger.w(TAG, "${picked.name}: HTTP ${connection.responseCode}, taking the universal APK")
                    connection.disconnect()
                    picked = universal
                    connection = open(picked)
                }
                val digest = MessageDigest.getInstance("SHA-256")
                try {
                    connection.inputStream.use { input ->
                        // Read from the header rather than contentLengthLong, which Android has
                        // only from 7.0; the app installs on Android 6.
                        val total = connection.getHeaderField("Content-Length")?.toLongOrNull()?.takeIf { it > 0 } ?: picked.size
                        target.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            // The state is drawn by the shell, so it moves a whole percent at a time: a 64 KB chunk
                            // is a thousand changes to one APK, each a new value for every screen showing it.
                            var shownPercent = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                done += read
                                if (total > 0) {
                                    val percent = (done * 100 / total).toInt()
                                    if (percent != shownPercent) {
                                        shownPercent = percent
                                        _state.value = UpdateState.Downloading(release, done.toFloat() / total)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (picked.sha256 != null && !actual.equals(picked.sha256, ignoreCase = true)) {
                    target.delete()
                    throw UpdateFailure(UpdateWords.DAMAGED)
                }
                target
            }
        }
        attempt.exceptionOrNull()?.let { Logger.w(TAG, "Update download failed", it) }
        val file = attempt.getOrNull()
        if (file == null || file.length() == 0L) {
            _state.value = UpdateState.Failed(
                (attempt.exceptionOrNull() as? UpdateFailure)?.text
                    ?: UpdateWords.UNREACHABLE,
                release,
            )
            return null
        }

        _state.value = if (installing) UpdateState.Installing(release) else UpdateState.Ready(release, file)
        return file
    }

    /** What [download] calls [release]'s APK. */
    private fun apkName(release: Release): String = "TMPlayer-${release.version}.apk"

    /**
     * The free space an update to [release] still needs, asked before [download]. Other releases'
     * APKs in [dir] go first, or one kept from a blocked install could leave no room for the next
     * for good. Not while a download or an install is under way, which may be reading one. What
     * is there of this release's own APK needs no room again: it is used, or overwritten.
     */
    suspend fun roomNeeded(release: Release, dir: File): Long = withContext(Dispatchers.IO) {
        val name = apkName(release)
        val now = _state.value
        if (now !is UpdateState.Downloading && now !is UpdateState.Installing) {
            dir.listFiles()?.filter { it.name != name }?.forEach { it.delete() }
        }
        AutoInstall.spaceNeeded(apkFor(release)?.size ?: 0L) - File(dir, name).length()
    }

    /** [release]'s APK already whole in [dir], by one of [hashes]; anything else there is removed. */
    private fun keptApk(dir: File, release: Release, hashes: List<String>): File? {
        val target = File(dir, apkName(release))
        if (hashes.isEmpty() || !target.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256")
        target.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (hashes.none { it.equals(actual, ignoreCase = true) }) return null
        dir.listFiles()?.filter { it.name != target.name }?.forEach { it.delete() }
        return target
    }

    /**
     * The store's answer, in a build with [viaStore]: what it offers, how far its own download
     * is, that it waits for a restart, or why it failed. Ignored in any other build, so a stray
     * call cannot light the dot where no store reports. [answered] notes that the store replied
     * (so the version line can say "Up to date" after a check that found nothing).
     */
    fun storeState(next: UpdateState, answered: Boolean = true) {
        if (!viaStore) return
        _state.value = next
        if (answered) noteAnswered(System.currentTimeMillis())
    }

    /** For the platform's installer to report that it could not take the file. */
    fun installFailed(message: String) {
        _state.value = UpdateState.Failed(message, _state.value.release)
    }

    /** The downloaded [file] went to the system installer's own screen after all. */
    fun handedOver(release: Release, file: File) {
        _state.value = UpdateState.Ready(release, file)
    }

    /**
     * Back to offering what was being fetched or installed: the viewer said no to Android's
     * question, or an install that nobody started (the automatic one) stopped short. Nothing to
     * read, so no message.
     */
    fun backToOffer() {
        _state.value = _state.value.release?.let { UpdateState.Available(it) } ?: UpdateState.Idle
    }

    /** For a platform that refuses the download before it starts, Wi-Fi only being the one. */
    fun refuse(message: String) {
        _state.value = UpdateState.Failed(message, _state.value.release)
    }

    /**
     * Clears a finished outcome once the viewer has read it.
     *
     * A release deliberately survives being dismissed, failed or handed to an installer that was
     * then cancelled: the side bar goes on saying a newer version is out until it has actually
     * been installed or skipped.
     */
    fun dismiss() {
        when (val current = _state.value) {
            is UpdateState.Failed -> _state.value = current.release?.let { UpdateState.Available(it) } ?: UpdateState.Idle
            is UpdateState.Ready -> _state.value = UpdateState.Available(current.release)
            else -> Unit
        }
    }

    /** "Skip this version": the item and the popup go, for this version only. */
    fun skip() {
        val now = _state.value
        if (now !is UpdateState.Downloading && now !is UpdateState.Installing && now !is UpdateState.Downloaded) {
            _state.value = UpdateState.Idle
        }
    }

    /** A download, an APK handed over or an install under way: further along than a check. */
    private fun UpdateState.isInHand(): Boolean =
        this is UpdateState.Downloading || this is UpdateState.Ready || this is UpdateState.Installing ||
            this is UpdateState.Downloaded

    private const val TAG = "Updates"
}
