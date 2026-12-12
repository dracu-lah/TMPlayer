package com.tmplayer.data

import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What a store's update says beyond the shared [UpdateState]: how the update is delivered and how
 * much it matters. Google Play's in-app updates are the one source ([PlayStoreUpdates], in the
 * Play build only).
 *
 * [versionCode] is the store's own number (Play reports no name; [ReleaseVersion.fromAndroidCode]
 * turns it into the version the viewer reads). [immediate] is Play's blocking flow, used only when
 * the update is high priority; otherwise the update is flexible: it downloads in the background
 * and asks before it restarts. [priority] is Play's 0 to 5, [staleDays] the days since the update
 * reached Play for this device (null when Play did not say).
 */
data class StoreOffer(
    val versionCode: Int,
    val immediate: Boolean,
    val priority: Int,
    val staleDays: Int?,
)

/**
 * Updates delivered by the store the app was installed from, driving the same "update waiting" dot,
 * pill and dialog as the GitHub updater does ([Updates] holds the state, [Updates.viaStore]).
 *
 * Only the Google Play build has a real one ([createStoreUpdates] in `src/play`); every other
 * build gets [NoStoreUpdates], which does nothing, so the open source builds carry no Google code
 * and keep their own behaviour (GitHub updates itself, F-Droid is updated by F-Droid).
 */
interface StoreUpdates {
    /** Whether this build takes its updates from a store through the app. */
    val active: Boolean

    /** The delivery of the update on offer, or null when none is. */
    val offer: StateFlow<StoreOffer?>

    /**
     * Asks the store what is new and moves [Updates.state]. [skipped] is the version the viewer
     * said to skip, passed over unless [userAsked] (the Settings button) or the update is high
     * priority. A store that cannot be reached stays silent unless [userAsked].
     */
    suspend fun check(skipped: String = "", userAsked: Boolean = false)

    /** Update now: starts the store's flow (it asks the viewer's consent first). */
    fun start()

    /** The downloaded update waits for a restart: "Restart to update". */
    fun restart()

    /** The app came back to the front: a downloaded or stalled update is looked for again. */
    fun onResume()

    /**
     * The activity's launcher for the store's consent screen, or null when the activity goes
     * away. Registered by MainActivity, so a result that arrives after the dialog closed is not lost.
     */
    fun attach(launcher: ActivityResultLauncher<IntentSenderRequest>?)

    /** What came back from the consent screen (an `Activity.RESULT_*`, or the store's failure code 1). */
    fun onFlowResult(resultCode: Int)

    /** Opens the app's own page in the store, the way out when the in-app flow cannot start. False when there is none. */
    fun openStorePage(context: Context): Boolean
}

/** The build without a store: nothing is asked, nothing is offered. */
object NoStoreUpdates : StoreUpdates {
    override val active: Boolean = false
    override val offer: StateFlow<StoreOffer?> = MutableStateFlow(null)
    override suspend fun check(skipped: String, userAsked: Boolean) = Unit
    override fun start() = Unit
    override fun restart() = Unit
    override fun onResume() = Unit
    override fun attach(launcher: ActivityResultLauncher<IntentSenderRequest>?) = Unit
    override fun onFlowResult(resultCode: Int) = Unit
    override fun openStorePage(context: Context): Boolean = false
}

/** The one [StoreUpdates], [StoreBilling] and [DemoEntry] of this process, set by `App.onCreate`. */
object Store {
    @Volatile
    var updates: StoreUpdates = NoStoreUpdates

    @Volatile
    var billing: StoreBilling = NoStoreBilling

    /** The reviewer demo, in the Google Play build only: null in every other ([createDemoEntry]). */
    @Volatile
    var demo: DemoEntry? = null
}

/**
 * When and how an update from a store is offered, in pure rules the tests hold.
 *
 * Flexible by default; immediate only for a high priority update (Play's guidance: 4 and above)
 * or when flexible is the one thing not allowed. The dot and pill show as soon as the store says
 * there is an update. The dialog opens by itself only once the update has waited a few days or
 * matters (priority 3 and above), so a release that just reached Play does not interrupt, and a
 * critical one does at once.
 */
object StoreUpdatePolicy {
    /** Play's "high priority": 4 and 5 of 0 to 5. */
    const val HIGH_PRIORITY = 4

    /** From this priority the dialog opens by itself at once. */
    const val POPUP_PRIORITY = 3

    /** Days an update waits on Play before the dialog opens by itself. */
    const val POPUP_AFTER_DAYS = 3

    /** True for immediate, false for flexible, null when the store allows neither (nothing to offer). */
    fun immediate(priority: Int, immediateAllowed: Boolean, flexibleAllowed: Boolean): Boolean? = when {
        immediateAllowed && (priority >= HIGH_PRIORITY || !flexibleAllowed) -> true
        flexibleAllowed -> false
        else -> null
    }

    /** Whether the dialog may open by itself for [offer] (the version's own once-only and snooze rules still apply). */
    fun popsUp(offer: StoreOffer): Boolean =
        offer.priority >= POPUP_PRIORITY || (offer.staleDays ?: 0) >= POPUP_AFTER_DAYS

    /** An immediate update cannot be skipped: it is high priority on purpose. */
    fun canSkip(offer: StoreOffer?): Boolean = offer?.immediate != true

    /** The release the shared state carries for [versionCode]: Play reports no notes, so only the name. */
    fun releaseFor(versionCode: Int): Release = Release(
        version = ReleaseVersion.fromAndroidCode(versionCode) ?: versionCode.toString(),
        pageUrl = PLAY_PAGE,
    )

    const val PLAY_PAGE = "https://play.google.com/store/apps/details?id=com.tmplayer"
}
