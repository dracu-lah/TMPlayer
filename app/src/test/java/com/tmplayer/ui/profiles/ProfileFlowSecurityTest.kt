package com.tmplayer.ui.profiles

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.tmplayer.data.AppLockSession
import com.tmplayer.data.AppLockSettings
import com.tmplayer.data.ProfileUnlock
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.data.SignOutResult
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.lock.ProfileFlow
import com.tmplayer.ui.lock.ProfilesGate
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.runtime.remember
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.Profile
import com.tmplayer.data.SwitchPause
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import android.view.WindowManager
import org.robolectric.Robolectric

/**
 * The security review of 2026-11-24 (SEC-01, SEC-02, SEC-04, SEC-07, SEC-11): a PIN given counts
 * for what it was given for, once; nothing of the profiles' notice is drawn over the app lock's pad;
 * a sign out acts only on the profile its question named.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
class ProfileFlowSecurityTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var kit: ProfileKit? = null

    @Before
    fun setUp() {
        ProfileUnlock.lock()
        AppLockSession.lock()
        SettingsUnlock.lock()
    }

    @After
    fun tearDown() {
        kit?.close()
        ProfileUnlock.lock()
        AppLockSession.lock()
        SettingsUnlock.lock()
    }

    private fun waitUntil(what: () -> Boolean) = rule.waitUntil(15_000, what)

    private fun ProfileKit.tile(flow: ProfileFlow, index: Int) =
        flow.model(book.list.value, false).tiles.first { it.id == ids[index] }

    /** Ben's PIN given at the picker, his switch failing: the notice with Try again is up. */
    private fun failedSwitchToBen(k: ProfileKit, flow: ProfileFlow) {
        k.pin(1, "4321")
        k.host.failReopen = true
        rule.runOnUiThread {
            flow.open(k.tile(flow, 1))
            assertTrue(flow.stage is ProfileFlow.Stage.Pin)
            flow.pinAccepted(k.ids[1], ProfileFlow.PinWhy.Open)
        }
        waitUntil { flow.notice?.retry != null && flow.status == null }
        k.host.failReopen = false
    }

    @Test
    fun `Try again on a failed switch asks the profile's PIN again, it never opens it unlocked`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        val flow = k.flow()
        failedSwitchToBen(k, flow)
        rule.runOnUiThread { flow.retryNotice() }
        rule.waitForIdle()
        assertEquals("Ben's PIN is asked again", ProfileFlow.Stage.Pin(k.ids[1], ProfileFlow.PinWhy.Open), flow.stage)
        assertEquals("nothing was switched", k.ids[0], k.book.list.value.activeId)
        assertFalse(ProfileUnlock.isUnlocked(k.ids[1]))
    }

    @Test
    fun `a PIN given before the app left the screen is spent, the switch it was for opens the profile locked`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        k.pin(1, "4321")
        k.platform.playing = true
        val flow = k.flow()
        rule.runOnUiThread {
            flow.pinAccepted(k.ids[1], ProfileFlow.PinWhy.Open)
            assertTrue("a video plays: asked first", flow.stage is ProfileFlow.Stage.ConfirmSwitch)
        }
        // Left on the table with "ask when the app opens" off: the question stays, the PIN does not.
        SettingsUnlock.appLeft()
        rule.runOnUiThread { flow.confirmSwitch() }
        waitUntil { k.book.list.value.activeId == k.ids[1] && flow.status == null }
        assertFalse("Ben opened behind his own PIN", ProfileUnlock.isUnlocked(k.ids[1]))
        assertTrue(flow.needsUnlock(k.book.list.value))
    }

    @Test
    fun `the app lock closing drops the notice and any panel past a PIN`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        val flow = k.flow()
        failedSwitchToBen(k, flow)
        AppLockSession.unlock()
        AppLockSession.lock()
        assertEquals(null, flow.notice)
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
    }

    @Test
    fun `no notice, Try again or Send logs is drawn over the app lock's pad, and it shows once unlocked`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        k.platform.lock.value = AppLockSettings(pinSet = true, onOpen = true)
        k.host.failReopen = true
        val flow = k.flow()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                ProfilesGate(flow, signInStep = false, sendLogs = { Text(LOGS) }) { Text(HOME) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(L.lockEnterForApp).assertExists()
        // A switch fails while the app is locked (asked before it locked, finishing after).
        rule.runOnUiThread { flow.open(k.tile(flow, 1)) }
        waitUntil { flow.notice?.retry != null && flow.status == null }
        rule.waitForIdle()
        rule.onNodeWithText(L.lockEnterForApp).assertExists()
        rule.onNodeWithText(L.commonTryAgain).assertDoesNotExist()
        rule.onNodeWithText(LOGS).assertDoesNotExist()
        rule.onNodeWithText(L.profilesSwitchFailed(name = "Ben")).assertDoesNotExist()
        // The one who knows the app's PIN sees it.
        rule.runOnUiThread { AppLockSession.unlock() }
        rule.waitForIdle()
        rule.onNodeWithText(L.commonTryAgain).assertExists()
        rule.onNodeWithText(LOGS).assertExists()
    }

    @Test
    fun `a sign out answered for one profile signs nobody out once another is open, and says so`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        val flow = k.flow()
        var result: SignOutResult? = null
        // Asha's question was answered; Ben opened while the backup was sent.
        kotlinx.coroutines.runBlocking { k.switcher.switchTo(k.ids[1]) }
        rule.runOnUiThread { flow.signOutOpen(deleteDownloads = false, expected = k.ids[0]) { result = it } }
        waitUntil { result != null }
        assertEquals(SignOutResult.Unknown, result)
        assertTrue("nobody was wiped", k.platform.wiped.isEmpty())
        assertEquals(2, k.book.list.value.profiles.size)
        assertNotNull("the refusal is said", flow.notice)
        assertEquals(L.profilesSignOutFailed(name = "Asha"), flow.notice?.body)
    }

    @Test
    fun `a sign out for the profile still open goes ahead`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        val flow = k.flow()
        var result: SignOutResult? = null
        rule.runOnUiThread { flow.signOutOpen(deleteDownloads = false, expected = k.ids[0]) { result = it } }
        waitUntil { result != null }
        assertTrue(result is SignOutResult.SignedOut)
        assertEquals(listOf(k.ids[0]), k.platform.wiped.toList())
    }

    @Test
    fun `a profile action that fails says a sentence, never the raw text with its folders (SEC-11)`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        val flow = k.flow()
        val raw = "/data/user/0/com.tmplayer/files/profiles/${k.ids[1]}/td.binlog: EACCES"
        k.platform.sayFails = IllegalStateException(raw)
        rule.runOnUiThread { flow.pinChosen(k.ids[1], "1111") }
        waitUntil { flow.notice != null }
        val body = flow.notice?.body.orEmpty()
        assertFalse(body, body.contains("/data/") || body.contains(k.ids[1]) || body.contains("EACCES"))
        assertEquals(com.tmplayer.data.Failures.humanise(raw), body)
    }

    private companion object {
        const val HOME = "The shell of the open profile"
        const val LOGS = "Send logs probe"
    }

    // Moved from ProfileFlowMadeInCompositionTest: same tests, same assertions.
    /**
     * Add account on the Mi TV and the phone (user, 2026-11-25): the press closed the account sheet and
     * drew nothing. The process's [ProfileFlow] is first asked for inside the first composition (a
     * `remember` in MainActivity), so its state was made in that composition's snapshot. The app lock
     * is read on the app's scope a few milliseconds later, before that composition is applied, and the
     * answer was lost when it was: the flow never knew the lock, so Add account waited on an unread
     * lock, fail closed and drawn nothing, for the life of the process.
     */

    @Before
    fun profileFlowMadeInCompositionSetUp() {
        ProfileUnlock.lock()
    }

    @After
    fun profileFlowMadeInCompositionTearDown() {
        kit?.close()
        ProfileUnlock.lock()
    }

    /** The shell as MainActivity makes it, the lock's answer in before the first composition is applied; then Add account. */
    private fun pressAddOnAFlowMadeInComposition(): Pair<ProfileKit, ProfileFlow> {
        val k = ProfileKit("Asha Rao").also { kit = it }
        val read = CountDownLatch(1)
        // As on Android: nothing known at once, the store's first answer a moment later.
        k.platform.readable = false
        k.platform.lockFlow = flow {
            emit(AppLockSettings())
            read.countDown()
            awaitCancellation()
        }
        var made: ProfileFlow? = null
        rule.setContent {
            val flow = remember {
                k.flow().also { assertTrue("the store answered", read.await(5, TimeUnit.SECONDS)) }
            }
            made = flow
            ProfilesGate(flow, signInStep = false) { Text("Home") }
        }
        rule.waitForIdle()
        val flow = made!!
        assertTrue("the app lock is known", flow.appLockKnown)
        assertFalse("no PIN set, so Add asks none", flow.appLockPin)
        rule.runOnIdle { flow.addConfirmed() }
        return k to flow
    }

    private fun waitForTheNewProfile(k: ProfileKit, flow: ProfileFlow) {
        rule.waitUntil(15_000) { k.book.list.value.profiles.size == 2 && !flow.adding }
        assertEquals("never left waiting on a lock it read", ProfileFlow.Stage.Picker, flow.stage)
        assertEquals("the new profile is the open one", k.book.list.value.profiles.last().id, k.book.list.value.activeId)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `TV, the app lock read while the composition that made the flow runs is known, and Add account opens the new profile`() {
        val (k, flow) = pressAddOnAFlowMadeInComposition()
        waitForTheNewProfile(k, flow)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `phone, the app lock read while the composition that made the flow runs is known, and Add account opens the new profile`() {
        val (k, flow) = pressAddOnAFlowMadeInComposition()
        waitForTheNewProfile(k, flow)
    }

    // Moved from PausedForSwitchTest: same tests, same assertions.
    /**
     * The downloads a switch paused (HX88), in memory only: a Cancel of that switch puts them back
     * while the same profile and rows are open; nothing resumes by itself after a switch, a sign out
     * or a restart, and what earlier builds kept on the device to resume is cleared, never read. The
     * rules themselves are tested in core (SwitchPause, DownloadQueueModelTest).
     */

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val four = SwitchPause.Paused(4, -100L, 40L)

    @Test
    fun `the copy earlier builds kept is cleared and never resumed`() {
        val old = context.getSharedPreferences("profile_switch_paused", Context.MODE_PRIVATE)
        old.edit().putString("paused_", "4,-100,40").commit()
        PausedForSwitch.clearOldCopy(context)
        assertTrue(old.all.isEmpty())
    }

    @Test
    fun `wiping another profile keeps the open one's paused downloads`() = runBlocking {
        val platform = AndroidProfilePlatform(context)
        platform.held = SwitchPause.Held(AccountStamp(1L, null), OfflineDownloads.rowsGeneration, listOf(four))
        platform.wipe(Profile("pbbbbb", "pbbbbb"), last = false, deleteDownloads = false)
        assertNotNull("not the profile being wiped", platform.held)
        platform.wipe(Profile("main", null), last = true, deleteDownloads = false)
        assertNull("a sign out discards what its wait paused", platform.held)
    }

    @Test
    fun `the cache folder of each profile comes from its own folder name`() {
        val base = object : com.tmplayer.platform.Paths {
            override val databaseDir = java.io.File("/data/app/tdlib")
            override val filesDir = java.io.File("/data/app/tdlib-files")
            override val downloadsDir = java.io.File("/data/app/downloads")
            override fun disk() = com.tmplayer.data.DiskInfo.EMPTY
        }
        assertEquals(java.io.File("/data/app/tdlib-files"), com.tmplayer.data.WatchCache.rootOf(base, AccountStamp(1L, null)))
        assertEquals(java.io.File("/data/app/tdlib-files-pbbbbb"), com.tmplayer.data.WatchCache.rootOf(base, AccountStamp(2L, "pbbbbb")))
    }

    // Moved from SecureWindowTest: same tests, same assertions.
    /**
     * A PIN profile stays out of the recents screen (HX88): below Android 13 through FLAG_SECURE, on and
     * off with the profile's PIN; and the app lock is never read on the main thread at the first frame.
     */

    @Test
    @Config(sdk = [28])
    fun `below Android 13 the window is secure only while the open profile has a PIN`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        fun secure() = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE
        assertEquals(0, secure())
        SecureWindow.apply(activity, secure = true, sdk = 28)
        assertEquals(WindowManager.LayoutParams.FLAG_SECURE, secure())
        SecureWindow.apply(activity, secure = false, sdk = 28)
        assertEquals("off again, so screenshots and casting work for a profile with no PIN", 0, secure())
    }

    @Test
    @Config(sdk = [28])
    fun `the app lock is not read on the main thread when the flow is made`() {
        // Fail closed instead: unknown until the store's flow answers on its own thread.
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertNull(AndroidProfilePlatform(context).appLockNow())
    }
}
