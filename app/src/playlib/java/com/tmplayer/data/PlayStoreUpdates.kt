package com.tmplayer.data

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallException
import com.google.android.play.core.install.InstallState
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallErrorCode
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.requestAppUpdateInfo
import com.google.android.play.core.ktx.requestCompleteUpdate
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Google Play's in-app updates behind [StoreUpdates]: the one place Play's library is called, in
 * the Play build only (`src/playlib`, see app/build.gradle.kts). It reports into [Updates] with
 * [Updates.storeState], so the dot, the pill, the dialog and the version line are the ones the
 * GitHub updater already drives.
 *
 * - Flexible by default: Play asks for consent, downloads in the background ([UpdateState.Downloading]),
 *   then [UpdateState.Downloaded] waits for "Restart to update" ([restart]).
 * - Immediate only for a high priority update ([StoreUpdatePolicy.immediate]): Play's own blocking
 *   screen, resumed when the app comes back with one in progress ([onResume]).
 * - No Play on the device, a copy Play did not install, or a failure: a quiet check says nothing and
 *   stops asking for the rest of the run, the Settings button says why ([messageFor]).
 *
 * [manager] is Play's, or a `FakeAppUpdateManager` in the tests. [scope] should run on the main
 * thread, which the consent screen's launcher needs. [skippedVersion] reads "Skip this version".
 */
class PlayStoreUpdates(
    private val manager: AppUpdateManager,
    private val scope: CoroutineScope,
    private val skippedVersion: suspend () -> String = { "" },
) : StoreUpdates {

    override val active: Boolean = true

    private val _offer = MutableStateFlow<StoreOffer?>(null)
    override val offer: StateFlow<StoreOffer?> = _offer.asStateFlow()

    private val checking = Mutex()

    @Volatile
    private var launcher: ActivityResultLauncher<IntentSenderRequest>? = null

    /** The version code the update being worked on has, for the words and the release the state carries. */
    @Volatile
    private var code = 0

    /** Play's consent or blocking screen is up: a resume must not open a second one. */
    @Volatile
    private var flowOpen = false

    /** Play is missing or did not install this copy: asking again this run would only fail again. */
    @Volatile
    private var unavailable = false

    private val listener = InstallStateUpdatedListener { state -> onInstallState(state) }

    init {
        manager.registerListener(listener)
    }

    /** Stops listening; the process-wide instance never needs it, a test does. */
    fun close() {
        manager.unregisterListener(listener)
    }

    override fun attach(launcher: ActivityResultLauncher<IntentSenderRequest>?) {
        this.launcher = launcher
        if (launcher == null) flowOpen = false
    }

    override suspend fun check(skipped: String, userAsked: Boolean) {
        if (unavailable && !userAsked) return
        if (!checking.tryLock()) return
        try {
            // The viewer pressed Check: the dialog says it is asking, unless a download is further along.
            // What was known goes with a failure, so Try again still has its update.
            val now = Updates.state.value
            val known = now.release
            if (userAsked && now !is UpdateState.Downloading && now !is UpdateState.Downloaded && now !is UpdateState.Installing) {
                Updates.storeState(UpdateState.Checking, answered = false)
            }
            val info = try {
                manager.requestAppUpdateInfo()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failedToAsk(e, userAsked, known)
                return
            }
            unavailable = false
            apply(info, skipped, userAsked)
        } finally {
            checking.unlock()
        }
    }

    override fun onResume() {
        scope.launch {
            val skipped = runCatching { skippedVersion() }.getOrDefault("")
            check(skipped = skipped, userAsked = false)
        }
    }

    /** What an [AppUpdateInfo] says, put into the shared state. */
    private suspend fun apply(info: AppUpdateInfo, skipped: String, userAsked: Boolean) {
        val versionCode = info.availableVersionCode()
        if (versionCode > 0) code = versionCode
        val release = StoreUpdatePolicy.releaseFor(code)
        val immediate = StoreUpdatePolicy.immediate(
            info.updatePriority(),
            info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE),
            info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE),
        )
        val inProgress = info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
        // Play does not say which flow is running, so it is the one this update gets by priority (or
        // the one this process started): a high priority update in progress is the blocking one.
        val blocking = inProgress && (info.updatePriority() >= StoreUpdatePolicy.HIGH_PRIORITY || _offer.value?.immediate == true)
        when {
            // A flexible update already downloaded: the one thing to do is restart, whatever else is true.
            info.installStatus() == InstallStatus.DOWNLOADED && !blocking -> {
                keepOffer(info, immediate = false)
                Updates.storeState(UpdateState.Downloaded(release))
            }
            // An important update Play is installing, or one that stalled: resume it, as Play asks.
            blocking -> {
                keepOffer(info, immediate = true)
                Updates.storeState(UpdateState.Installing(release))
                resumeImmediate(info)
            }
            info.installStatus() == InstallStatus.PENDING || info.installStatus() == InstallStatus.DOWNLOADING -> {
                keepOffer(info, immediate = false)
                Updates.storeState(UpdateState.Downloading(release, fraction(info.bytesDownloaded(), info.totalBytesToDownload())))
            }
            info.installStatus() == InstallStatus.INSTALLING -> {
                keepOffer(info, immediate = false)
                Updates.storeState(UpdateState.Installing(release))
            }
            info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && immediate != null -> {
                val offer = StoreOffer(code, immediate, info.updatePriority(), info.clientVersionStalenessDays())
                val wasSkipped = release.version == skipped
                if (wasSkipped && !userAsked && StoreUpdatePolicy.canSkip(offer)) {
                    _offer.value = null
                    Updates.storeState(UpdateState.Idle)
                } else {
                    _offer.value = offer
                    Updates.storeState(UpdateState.Available(release, skipped = wasSkipped))
                }
            }
            else -> {
                // Not available, unknown, or an update neither type of which Play allows now.
                if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) {
                    Logger.i(TAG, "Play offers ${info.availableVersionCode()} but allows neither flow")
                }
                _offer.value = null
                Updates.storeState(UpdateState.Idle)
            }
        }
    }

    /** What Play said about an update already under way, for the dialog's words and the Skip rule. */
    private fun keepOffer(info: AppUpdateInfo, immediate: Boolean) {
        _offer.value = StoreOffer(code, immediate, info.updatePriority(), info.clientVersionStalenessDays())
    }

    private suspend fun resumeImmediate(info: AppUpdateInfo) {
        val l = launcher ?: return
        if (flowOpen) return
        flowOpen = true
        val started = runCatching {
            withContext(Dispatchers.Main.immediate) {
                manager.startUpdateFlowForResult(info, l, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build())
            }
        }.getOrDefault(false)
        if (!started) flowOpen = false
    }

    override fun start() {
        scope.launch { startFlow() }
    }

    /** [start] as a suspend function, for the tests. */
    suspend fun startFlow() {
        // A fresh answer each time: an AppUpdateInfo starts a flow once, and the update may be gone.
        val info = try {
            manager.requestAppUpdateInfo()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failedToAsk(e, userAsked = true)
            return
        }
        val immediate = StoreUpdatePolicy.immediate(
            info.updatePriority(),
            info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE),
            info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE),
        )
        if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE || immediate == null) {
            // Gone, or already started elsewhere: say what is now true instead of opening a dead screen.
            apply(info, skipped = "", userAsked = true)
            return
        }
        val l = launcher
        if (l == null) {
            Updates.storeState(UpdateState.Failed(L.updateStoreFailed(code = NO_LAUNCHER.toString()), StoreUpdatePolicy.releaseFor(code)))
            return
        }
        code = info.availableVersionCode()
        flowOpen = true
        val type = if (immediate) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
        val started = runCatching {
            withContext(Dispatchers.Main.immediate) {
                manager.startUpdateFlowForResult(info, l, AppUpdateOptions.newBuilder(type).build())
            }
        }.onFailure { Logger.w(TAG, "Play update flow did not start", it) }.getOrDefault(false)
        if (!started) {
            flowOpen = false
            Updates.storeState(UpdateState.Failed(L.updateStoreFailed(code = NO_LAUNCHER.toString()), StoreUpdatePolicy.releaseFor(code)))
        }
    }

    override fun onFlowResult(resultCode: Int) {
        flowOpen = false
        val release = StoreUpdatePolicy.releaseFor(code)
        when (resultCode) {
            Activity.RESULT_OK -> {
                // Consent given: a flexible update is now downloading. The listener has the numbers;
                // this only moves the dialog off "Update now" if no progress arrived yet.
                if (Updates.state.value is UpdateState.Available && _offer.value?.immediate == false) {
                    Updates.storeState(UpdateState.Downloading(release, null), answered = false)
                }
            }
            // The viewer said no (or cancelled Play's own screen): back to the offer, no message.
            Activity.RESULT_CANCELED -> {
                if (Updates.state.value.let { it is UpdateState.Available || it is UpdateState.Installing }) {
                    Updates.storeState(UpdateState.Available(release), answered = false)
                }
            }
            else -> {
                Logger.w(TAG, "Play update flow failed, result $resultCode")
                Updates.storeState(UpdateState.Failed(L.updateStoreFailed(code = resultCode.toString()), release), answered = false)
            }
        }
    }

    override fun restart() {
        scope.launch {
            val release = StoreUpdatePolicy.releaseFor(code)
            try {
                Updates.storeState(UpdateState.Installing(release), answered = false)
                manager.requestCompleteUpdate()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Logger.w(TAG, "Play could not complete the update", e)
                Updates.storeState(UpdateState.Failed(messageFor(e), release), answered = false)
            }
        }
    }

    private fun onInstallState(state: InstallState) {
        val release = StoreUpdatePolicy.releaseFor(code)
        when (state.installStatus()) {
            InstallStatus.PENDING, InstallStatus.DOWNLOADING ->
                Updates.storeState(UpdateState.Downloading(release, fraction(state.bytesDownloaded(), state.totalBytesToDownload())), answered = false)
            InstallStatus.DOWNLOADED -> Updates.storeState(UpdateState.Downloaded(release), answered = false)
            InstallStatus.INSTALLING -> Updates.storeState(UpdateState.Installing(release), answered = false)
            InstallStatus.INSTALLED -> {
                _offer.value = null
                Updates.storeState(UpdateState.Idle)
            }
            InstallStatus.FAILED -> {
                Logger.w(TAG, "Play install failed, code ${state.installErrorCode()}")
                Updates.storeState(UpdateState.Failed(L.updateStoreFailed(code = state.installErrorCode().toString()), release), answered = false)
            }
            // Cancelled from Play's own notification or screen: the offer stands.
            InstallStatus.CANCELED -> Updates.storeState(UpdateState.Available(release), answered = false)
        }
    }

    /** The check could not be made: Play missing, not the installer of this copy, or a plain failure. */
    private fun failedToAsk(e: Throwable, userAsked: Boolean, release: Release? = Updates.state.value.release) {
        Logger.w(TAG, "Play update check failed", e)
        val errorCode = (e as? InstallException)?.errorCode
        if (errorCode in UNAVAILABLE) unavailable = true
        if (userAsked) {
            Updates.storeState(UpdateState.Failed(messageFor(e), release), answered = false)
        } else if (errorCode in UNAVAILABLE) {
            // No Play here: no dot, no message, nothing more asked this run.
            _offer.value = null
            Updates.storeState(UpdateState.Idle, answered = false)
        }
        // A quiet check that merely failed (offline) leaves what was known as it was.
    }

    override fun openStorePage(context: Context): Boolean {
        val pkg = context.packageName
        // Play's own app first, so a phone with another store set up never lands in it.
        for (uri in listOf("market://details?id=$pkg", "https://play.google.com/store/apps/details?id=$pkg")) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                .setPackage(PLAY_STORE_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val started = try {
                context.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (e: RuntimeException) {
                Logger.w(TAG, "Play's page did not open", e)
                false
            }
            if (started) return true
        }
        return false
    }

    companion object {
        private const val TAG = "PlayUpdates"
        private const val PLAY_STORE_PACKAGE = "com.android.vending"

        /** Not an install error: the activity had no launcher for Play's screen, or Play would not start it. */
        const val NO_LAUNCHER = -1000

        private val UNAVAILABLE = setOf(
            InstallErrorCode.ERROR_API_NOT_AVAILABLE,
            InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND,
            InstallErrorCode.ERROR_APP_NOT_OWNED,
        )

        /** The viewer's words for a failure. */
        fun messageFor(e: Throwable): String = when (val code = (e as? InstallException)?.errorCode) {
            InstallErrorCode.ERROR_API_NOT_AVAILABLE, InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND -> L.updateStoreUnavailable
            InstallErrorCode.ERROR_APP_NOT_OWNED -> L.updateStoreNotOwned
            else -> L.updateStoreFailed(code = (code ?: InstallErrorCode.ERROR_UNKNOWN).toString())
        }

        private fun fraction(done: Long, total: Long): Float? =
            if (total > 0L) (done.toFloat() / total).coerceIn(0f, 1f) else null
    }
}
