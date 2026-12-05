package com.tmplayer.data

import android.app.Activity
import android.os.Looper
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.google.android.play.core.install.InstallException
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallErrorCode
import com.tmplayer.i18n.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Google Play's in-app updates behind [StoreUpdates], against the library's own
 * `FakeAppUpdateManager`: what the dot and the dialog are told for each thing Play can say, and
 * what happens when Play is missing, the viewer says no, a download fails or the app comes back.
 * The Play library is a test dependency of every build and a shipped one of the Play build alone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayStoreUpdatesTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var fake: FakeAppUpdateManager
    private lateinit var store: PlayStoreUpdates
    private val launcher = StubLauncher()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** 1.29.0 and 1.29.1-beta.2 in the release numbering. */
    private val code129 = 1_290_099
    private val betaCode = 1_290_102

    private class StubLauncher : ActivityResultLauncher<IntentSenderRequest>() {
        override fun launch(input: IntentSenderRequest, options: ActivityOptionsCompat?) = Unit
        override fun unregister() = Unit
        override val contract: ActivityResultContract<IntentSenderRequest, *> = ActivityResultContracts.StartIntentSenderForResult()
    }

    @Before
    fun setUp() {
        Updates.enabled = false
        Updates.viaStore = true
        Updates.storeState(UpdateState.Idle, answered = false)
        fake = FakeAppUpdateManager(context)
        store = PlayStoreUpdates(fake, scope)
        store.attach(launcher)
    }

    @After
    fun tearDown() {
        store.close()
        Updates.storeState(UpdateState.Idle, answered = false)
        Updates.viaStore = false
        Updates.enabled = true
    }

    /** Runs [block] and lets Play's main thread callbacks (Tasks answer there) run until it ends. */
    private fun settle(block: suspend () -> Unit) {
        val job: Job = scope.launch { block() }
        repeat(200) {
            if (job.isCompleted) return
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue("the job did not finish", job.isCompleted)
    }

    private fun check(skipped: String = "", userAsked: Boolean = false) = settle { store.check(skipped, userAsked) }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private val state get() = Updates.state.value

    @Test
    fun `no update on Play leaves no dot`() {
        fake.setUpdateNotAvailable()
        check()
        assertEquals(UpdateState.Idle, state)
        assertNull(store.offer.value)
        assertTrue("a check that answered is noted", Updates.answeredAt.value > 0L)
    }

    @Test
    fun `an update on Play is offered under the name its version code stands for`() {
        fake.setUpdateAvailable(code129)
        check()
        val available = state as UpdateState.Available
        assertEquals("1.29.0", available.release.version)
        assertEquals(StoreOffer(code129, immediate = false, priority = 0, staleDays = null), store.offer.value)
    }

    @Test
    fun `a test version is named as one`() {
        fake.setUpdateAvailable(betaCode)
        check()
        assertEquals("1.29.1-beta.2", state.release?.version)
    }

    @Test
    fun `a code that is no version of ours still gets a dot, named by the number`() {
        fake.setUpdateAvailable(7)
        check()
        assertEquals("7", state.release?.version)
    }

    @Test
    fun `flexible by default, immediate only for a high priority update, staleness passed on`() {
        fake.setUpdateAvailable(code129)
        fake.setUpdatePriority(3)
        fake.setClientVersionStalenessDays(5)
        check()
        assertEquals(StoreOffer(code129, immediate = false, priority = 3, staleDays = 5), store.offer.value)

        fake.setUpdatePriority(4)
        check()
        assertEquals(true, store.offer.value?.immediate)
        assertFalse("an important update cannot be skipped", StoreUpdatePolicy.canSkip(store.offer.value))
    }

    @Test
    fun `when only the blocking flow is allowed that is the one offered`() {
        fake.setUpdateAvailable(code129, AppUpdateType.IMMEDIATE)
        check()
        assertEquals(true, store.offer.value?.immediate)
    }

    @Test
    fun `a skipped version stays quiet, comes back when the viewer asks, and never hides an important one`() {
        fake.setUpdateAvailable(code129)
        check(skipped = "1.29.0")
        assertEquals(UpdateState.Idle, state)
        assertNull(store.offer.value)

        check(skipped = "1.29.0", userAsked = true)
        assertTrue((state as UpdateState.Available).skipped)

        fake.setUpdatePriority(5)
        check(skipped = "1.29.0")
        assertTrue("an important update is not hidden by a skip: $state", state is UpdateState.Available)
        assertEquals(true, store.offer.value?.immediate)
    }

    @Test
    fun `a flexible update downloads in the background, then waits for Restart to update`() {
        fake.setUpdateAvailable(code129)
        check()
        settle { store.startFlow() }
        assertTrue("Play asks the viewer", fake.isConfirmationDialogVisible)

        fake.userAcceptsUpdate()
        store.onFlowResult(Activity.RESULT_OK)
        assertTrue(state is UpdateState.Downloading)

        // The fake takes the numbers only while it downloads, total first.
        fake.downloadStarts()
        fake.setTotalBytesToDownload(1_000)
        fake.setBytesDownloaded(250)
        idle()
        assertEquals(0.25f, (state as UpdateState.Downloading).fraction!!, 0.001f)

        fake.downloadCompletes()
        idle()
        assertEquals(UpdateState.Downloaded(StoreUpdatePolicy.releaseFor(code129)), state)

        store.restart()
        idle()
        assertTrue("Play was asked to restart", state is UpdateState.Installing)
        assertEquals(AppUpdateType.FLEXIBLE, fake.typeForUpdateInProgress)
    }

    @Test
    fun `the viewer saying no to Play's question puts the offer back, with no message`() {
        fake.setUpdateAvailable(code129)
        check()
        settle { store.startFlow() }
        fake.userRejectsUpdate()
        store.onFlowResult(Activity.RESULT_CANCELED)
        assertTrue(state is UpdateState.Available)
        assertFalse(fake.isConfirmationDialogVisible)
    }

    @Test
    fun `cancelling the download from Play's own screen puts the offer back`() {
        fake.setUpdateAvailable(code129)
        check()
        settle { store.startFlow() }
        fake.userAcceptsUpdate()
        fake.downloadStarts()
        idle()
        fake.userCancelsDownload()
        idle()
        assertTrue("was $state", state is UpdateState.Available)
    }

    @Test
    fun `a failed download says the error, keeps the release and offers a retry`() {
        fake.setUpdateAvailable(code129)
        check()
        settle { store.startFlow() }
        fake.userAcceptsUpdate()
        fake.downloadStarts()
        fake.setInstallErrorCode(InstallErrorCode.ERROR_DOWNLOAD_NOT_PRESENT)
        fake.downloadFails()
        idle()
        val failed = state as UpdateState.Failed
        assertEquals(L.updateStoreFailed(code = InstallErrorCode.ERROR_DOWNLOAD_NOT_PRESENT.toString()), failed.message)
        assertEquals("1.29.0", failed.release?.version)
    }

    @Test
    fun `Play's own failure result of the consent screen is a failure`() {
        fake.setUpdateAvailable(code129)
        check()
        settle { store.startFlow() }
        store.onFlowResult(1)
        assertEquals(L.updateStoreFailed(code = "1"), (state as UpdateState.Failed).message)
    }

    @Test
    fun `the app coming back finds a downloaded update and asks for the restart`() {
        fake.setUpdateAvailable(code129)
        check()
        settle { store.startFlow() }
        fake.userAcceptsUpdate()
        fake.downloadStarts()
        fake.downloadCompletes()
        idle()
        // A new process: nothing remembered but what Play says.
        store.close()
        Updates.storeState(UpdateState.Idle, answered = false)
        store = PlayStoreUpdates(fake, scope)
        store.attach(launcher)
        check()
        assertTrue("was $state", state is UpdateState.Downloaded)
    }

    @Test
    fun `an update already downloading is shown as downloading, not offered again`() {
        fake.setUpdateAvailable(code129)
        check()
        settle { store.startFlow() }
        fake.userAcceptsUpdate()
        fake.downloadStarts()
        fake.setTotalBytesToDownload(400)
        fake.setBytesDownloaded(100)
        idle()
        Updates.storeState(UpdateState.Idle, answered = false)
        check()
        assertEquals(0.25f, (state as UpdateState.Downloading).fraction!!, 0.001f)
    }

    @Test
    fun `an important update in progress is resumed when the app comes back`() {
        fake.setUpdateAvailable(code129, AppUpdateType.IMMEDIATE)
        fake.setUpdatePriority(5)
        check()
        settle { store.startFlow() }
        fake.userAcceptsUpdate()
        assertTrue(fake.isImmediateFlowVisible)
        // Play's screen was left (the app went away): the flow stalled, the result never came.
        store.onFlowResult(Activity.RESULT_CANCELED)
        check()
        assertTrue("was $state", state is UpdateState.Installing)
    }

    @Test
    fun `an update that vanished between the check and the press says what is true now`() {
        fake.setUpdateAvailable(code129)
        check()
        fake.setUpdateNotAvailable()
        settle { store.startFlow() }
        assertEquals(UpdateState.Idle, state)
        assertFalse(fake.isConfirmationDialogVisible)
    }

    @Test
    fun `no screen to start Play from is a failure, not a silent press`() {
        fake.setUpdateAvailable(code129)
        check()
        store.attach(null)
        settle { store.startFlow() }
        assertTrue(state is UpdateState.Failed)
    }

    /** A manager whose answer is a failure, counting how often it was asked. */
    private class FailingManager(context: android.content.Context, private val code: Int) : FakeAppUpdateManager(context) {
        var asked = 0
        override fun getAppUpdateInfo(): Task<AppUpdateInfo> {
            asked++
            return Tasks.forException(InstallException(code))
        }
    }

    @Test
    fun `no Play on the device is quiet at launch, asks no more, and is said plainly when the viewer asks`() {
        val missing = FailingManager(context, InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND)
        store.close()
        store = PlayStoreUpdates(missing, scope)
        check()
        assertEquals(UpdateState.Idle, state)
        assertEquals(1, missing.asked)
        check()
        assertEquals("a store that is not there is not asked again at every resume", 1, missing.asked)

        check(userAsked = true)
        assertEquals(L.updateStoreUnavailable, (state as UpdateState.Failed).message)
        assertEquals(2, missing.asked)
    }

    @Test
    fun `a copy Play did not install says so`() {
        val missing = FailingManager(context, InstallErrorCode.ERROR_APP_NOT_OWNED)
        store.close()
        store = PlayStoreUpdates(missing, scope)
        check(userAsked = true)
        assertEquals(L.updateStoreNotOwned, (state as UpdateState.Failed).message)
    }

    @Test
    fun `a plain failure while offline keeps what was known and says nothing`() {
        fake.setUpdateAvailable(code129)
        check()
        val failing = FailingManager(context, InstallErrorCode.ERROR_INTERNAL_ERROR)
        store.close()
        store = PlayStoreUpdates(failing, scope)
        check()
        assertTrue("the dot stays: $state", state is UpdateState.Available)
        check(userAsked = true)
        assertEquals(L.updateStoreFailed(code = InstallErrorCode.ERROR_INTERNAL_ERROR.toString()), (state as UpdateState.Failed).message)
        assertEquals("the release survives for a retry", "1.29.0", state.release?.version)
    }

    @Test
    fun `any exception, not only Play's, is a failure and never a crash`() {
        val broken = object : FakeAppUpdateManager(context) {
            override fun getAppUpdateInfo(): Task<AppUpdateInfo> = Tasks.forException(IllegalStateException("garbage"))
        }
        store.close()
        store = PlayStoreUpdates(broken, scope)
        check(userAsked = true)
        assertEquals(
            L.updateStoreFailed(code = InstallErrorCode.ERROR_UNKNOWN.toString()),
            (state as UpdateState.Failed).message,
        )
    }

    @Test
    fun `the Play page opens only where Play is, and says so where it is not`() {
        // No app takes the link: Android answers ActivityNotFoundException.
        shadowOf(context as android.app.Application).checkActivities(true)
        assertFalse(store.openStorePage(context))
    }

    @Test
    fun `a build with no store does nothing at all`() {
        assertFalse(NoStoreUpdates.active)
        assertNull(NoStoreUpdates.offer.value)
        NoStoreUpdates.start()
        NoStoreUpdates.restart()
        NoStoreUpdates.onResume()
        NoStoreUpdates.onFlowResult(Activity.RESULT_OK)
        assertFalse(NoStoreUpdates.openStorePage(context))
        assertEquals(UpdateState.Idle, state)
    }
}
