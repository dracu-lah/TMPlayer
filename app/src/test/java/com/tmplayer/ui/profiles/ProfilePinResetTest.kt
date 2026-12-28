package com.tmplayer.ui.profiles

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.AppLockSession
import com.tmplayer.data.PinCheck
import com.tmplayer.data.ProfileUnlock
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.data.SignOutResult
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.lock.PIN_FORGOT_TAG
import com.tmplayer.ui.lock.ProfileFlow
import com.tmplayer.ui.lock.ProfilesGate
import com.tmplayer.ui.lock.RESET_FIELD_TAG
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A forgotten profile PIN, a lock against children: nothing but the right two-step password opens it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
class ProfilePinResetTest {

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
        com.tmplayer.data.FormFactor.override(false)
        ProfileUnlock.lock()
        AppLockSession.lock()
        SettingsUnlock.lock()
    }

    private fun waitUntil(what: () -> Boolean) = rule.waitUntil(15_000, what)

    private fun kit(vararg names: String = arrayOf("Asha"), noted: Boolean? = true): ProfileKit =
        ProfileKit(*names).also { k ->
            kit = k
            k.pin(0, "1234")
            if (noted != null) runBlocking { k.switcher.noteTwoStep(k.ids[0], noted, 100L) }
        }

    private fun ProfileKit.profile() = book.list.value.byId(ids[0])!!

    private fun pinIs(pin: String) = runBlocking { kit!!.switcher.checkPin(kit!!.ids[0], pin) } == PinCheck.Right

    private fun reset(flow: ProfileFlow, state: (ProfileFlow.ResetState) -> Boolean) {
        rule.runOnUiThread { flow.forgotPin(kit!!.ids[0]) }
        waitUntil { flow.stage is ProfileFlow.Stage.Reset && state(flow.reset) }
    }

    private fun asks(flow: ProfileFlow) = reset(flow) { it is ProfileFlow.ResetState.Ask }

    @Test
    fun `a note of off never shows the field, whatever Telegram says now`() {
        val k = kit(noted = false)
        val flow = k.flow()
        reset(flow) { it == ProfileFlow.ResetState.Off }
        rule.runOnUiThread { flow.submitPassword("correct horse") }
        assertNull(flow.resetPass)
        assertTrue(k.platform.telegram.tried.isEmpty())
    }

    @Test
    fun `a PIN with no note is not opened by Forgot, however on two-step is now, also after a restart`() {
        val k = kit(noted = null)
        repeat(2) {
            // A process started afresh, and the session live: Telegram says who it is.
            ProfileUnlock.lock()
            val flow = k.flow()
            k.host.generation++
            runBlocking { k.switcher.noteSignedIn(com.tmplayer.data.SignedInAs(k.ids[0], k.host.generation, 100L, "Asha", null)) }
            Thread.sleep(300)
            reset(flow) { state -> state == ProfileFlow.ResetState.Off }
            rule.runOnUiThread { flow.submitPassword("correct horse") }
            assertNull(flow.resetPass)
            assertNull(k.profile().pinReset)
        }
        assertTrue(k.platform.telegram.tried.isEmpty())
        assertTrue(pinIs("1234"))
    }

    @Test
    fun `Forgot on a sleeping profile with no note says so without making it live`() {
        val k = kit("Asha", "Ben", noted = null)
        runBlocking { k.switcher.switchTo(k.ids[1]) }
        val flow = k.flow()
        reset(flow) { it == ProfileFlow.ResetState.Off }
        rule.waitForIdle()
        assertNull(flow.status)
        assertEquals(k.ids[1], k.book.list.value.activeId)
    }

    @Test
    fun `a reset left without success gives the live account back`() {
        val k = kit("Asha", "Ben")
        runBlocking { k.switcher.switchTo(k.ids[1]) }
        val flow = k.flow()
        asks(flow)
        assertEquals(k.ids[0], k.book.list.value.activeId)
        rule.runOnUiThread { flow.back(k.ids[0]) }
        waitUntil { k.book.list.value.activeId == k.ids[1] && flow.status == null }
        assertTrue(pinIs("1234"))
    }

    @Test
    fun `the pass ends with a lock, two minutes without input, and a PIN change left by the app`() {
        val k = kit()
        var now = 1_000L
        val flow = ProfileFlow(k.switcher, k.platform, k.scope, clock = { now })
        val id = k.ids[0]
        fun passed() {
            asks(flow)
            rule.runOnUiThread { flow.submitPassword("correct horse") }
            waitUntil { flow.resetPass == id }
        }
        passed()
        rule.runOnUiThread { ProfileUnlock.lock() }
        assertNull(flow.resetPass)
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
        passed()
        now += 120_001L
        rule.runOnUiThread { flow.pinChosen(id, "0000") }
        assertNull(flow.resetPass)
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
        rule.runOnUiThread { flow.pinAccepted(id, ProfileFlow.PinWhy.ChangePin) }
        rule.runOnUiThread { SettingsUnlock.appLeft() }
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
        assertTrue(pinIs("1234"))
    }

    @Test
    fun `leaving at the question drops it, and a later Confirm switches to nothing`() {
        val k = kit("Asha", "Ben")
        runBlocking { k.switcher.switchTo(k.ids[1]) }
        val flow = k.flow()
        k.platform.playing = true
        rule.runOnUiThread { flow.forgotPin(k.ids[0]) }
        assertTrue(flow.stage is ProfileFlow.Stage.ConfirmSwitch)
        rule.runOnUiThread { SettingsUnlock.appLeft() }
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
        rule.runOnUiThread { flow.confirmSwitch() }
        rule.waitForIdle()
        Thread.sleep(300)
        assertEquals(k.ids[1], k.book.list.value.activeId)
        assertNull(flow.status)
    }

    @Test
    fun `leaving during the switch starts no reset and gives the live account back`() {
        val k = kit("Asha", "Ben")
        runBlocking { k.switcher.switchTo(k.ids[1]) }
        val flow = k.flow()
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        k.platform.hold = hold
        rule.runOnUiThread { flow.forgotPin(k.ids[0]) }
        waitUntil { "wait" in k.platform.order }
        rule.runOnUiThread { SettingsUnlock.appLeft() }
        hold.complete(Unit)
        waitUntil { k.platform.stopped == 2 && flow.status == null && k.book.list.value.activeId == k.ids[1] }
        rule.waitForIdle()
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
    }

    @Test
    fun `input after two idle minutes ends the reset instead of renewing it`() {
        val k = kit()
        var now = 1_000L
        val flow = ProfileFlow(k.switcher, k.platform, k.scope, clock = { now })
        asks(flow)
        rule.runOnUiThread { flow.submitPassword("correct horse") }
        waitUntil { flow.stage == ProfileFlow.Stage.ChoosePin(k.ids[0]) }
        now += 120_001L
        rule.runOnUiThread { flow.touched() }
        assertNull(flow.resetPass)
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
        rule.runOnUiThread { flow.pinChosen(k.ids[0], "0000") }
        rule.waitForIdle()
        Thread.sleep(300)
        assertTrue(pinIs("1234"))
    }

    @Test
    fun `key presses do not keep an accepted password past five minutes`() {
        val k = kit()
        var now = 1_000L
        val flow = ProfileFlow(k.switcher, k.platform, k.scope, clock = { now })
        asks(flow)
        rule.runOnUiThread { flow.submitPassword("correct horse") }
        waitUntil { flow.stage == ProfileFlow.Stage.ChoosePin(k.ids[0]) }
        repeat(3) {
            now += 100_000L
            rule.runOnUiThread { flow.touched() }
        }
        assertEquals(k.ids[0], flow.resetPass)
        now += 1L
        rule.runOnUiThread { flow.touched() }
        assertNull(flow.resetPass)
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
    }

    @Test
    fun `two-step seen off is saved, so a password switched on later does not reset the PIN`() {
        val k = kit()
        val flow = k.flow()
        k.platform.telegram.offline = true
        reset(flow) { it == ProfileFlow.ResetState.Offline }
        Thread.sleep(300)
        assertEquals(100L, k.profile().pinReset)
        k.platform.telegram.offline = false
        k.platform.telegram.on = false
        reset(flow) { it == ProfileFlow.ResetState.Off }
        waitUntil { k.profile().pinReset == 0L }
        k.platform.telegram.on = true
        reset(flow) { it == ProfileFlow.ResetState.Off }
        rule.runOnUiThread { flow.submitPassword("correct horse") }
        assertNull(flow.resetPass)
        assertTrue(k.platform.telegram.tried.isEmpty())
    }

    @Test
    fun `two-step switched off before the password is checked is saved too`() {
        val k = kit()
        val flow = k.flow()
        asks(flow)
        k.platform.telegram.on = false
        rule.runOnUiThread { flow.submitPassword("correct horse") }
        waitUntil { k.profile().pinReset == 0L }
        assertNull(flow.resetPass)
    }

    @Test
    fun `two-step off, offline and another account all leave the profile locked`() {
        val k = kit()
        val flow = k.flow()
        k.platform.telegram.on = false
        reset(flow) { it == ProfileFlow.ResetState.Off }
        waitUntil { k.profile().pinReset == 0L }
        // As a right PIN would note it again.
        runBlocking { k.switcher.noteTwoStep(k.ids[0], true, 100L) }
        k.platform.telegram.on = true
        k.platform.telegram.offline = true
        reset(flow) { it == ProfileFlow.ResetState.Offline }
        k.platform.telegram.offline = false
        k.platform.telegram.id = 999L
        reset(flow) { it == ProfileFlow.ResetState.Off }
        assertTrue(pinIs("1234"))
    }

    @Test
    fun `the right password allows a new PIN and only that PIN replaces the old one`() {
        val k = kit()
        val flow = k.flow()
        asks(flow)
        rule.runOnUiThread { flow.submitPassword("wrong") }
        waitUntil { (flow.reset as? ProfileFlow.ResetState.Ask)?.error != null }
        rule.runOnUiThread { flow.submitPassword("correct horse") }
        waitUntil { flow.stage == ProfileFlow.Stage.ChoosePin(k.ids[0]) }
        assertTrue("not before a new one is chosen", pinIs("1234"))
        assertTrue(ProfileUnlock.needsUnlock(k.book.list.value))
        rule.runOnUiThread { flow.pinChosen(k.ids[0], "9876") }
        waitUntil { !ProfileUnlock.needsUnlock(k.book.list.value) }
        assertTrue(pinIs("9876"))
        Thread.sleep(300)
        assertNull("the old PIN was not given: noted at the next right PIN", k.profile().pinReset)
    }

    @Test
    fun `the pass is gone after Cancel, the app lock, the app leaving and a switch`() {
        val k = kit("Asha", "Ben")
        val flow = k.flow()
        val id = k.ids[0]
        val ends = listOf<Pair<String, () -> Unit>>(
            "Cancel" to { flow.back(id) },
            "app lock" to { AppLockSession.lock() },
            "app left" to { SettingsUnlock.appLeft() },
            "switch" to { flow.open(flow.model(k.book.list.value, false).tiles.first { it.id == k.ids[1] }) },
        )
        for ((what, end) in ends) {
            rule.runOnUiThread { flow.ask() }
            asks(flow)
            rule.runOnUiThread { flow.submitPassword("correct horse") }
            waitUntil { flow.resetPass == id }
            AppLockSession.unlock()
            rule.runOnUiThread { end() }
            waitUntil { flow.resetPass == null && flow.status == null }
            rule.runOnUiThread { flow.pinChosen(id, "0000") }
            rule.waitForIdle()
            assertEquals(what, null, flow.resetPass)
            assertTrue(what, pinIs("1234"))
        }
    }

    @Test
    fun `a new PIN for a locked profile without the old one or a password changes nothing`() {
        val k = kit()
        val flow = k.flow()
        rule.runOnUiThread { flow.pinChosen(k.ids[0], "0000") }
        rule.waitForIdle()
        Thread.sleep(300)
        assertTrue(pinIs("1234"))
    }

    @Test
    fun `Forgot during Remove all wipes nothing and nothing of it runs later`() {
        val k = kit("Asha", "Ben")
        val flow = k.flow()
        var result: SignOutResult? = null
        rule.runOnUiThread { flow.removeAll(deleteDownloads = true) { result = it } }
        rule.runOnUiThread { flow.forgotPin(k.ids[0]) }
        // A password sent before Telegram has answered is dropped, as it is on the screen.
        waitUntil { flow.stage == ProfileFlow.Stage.Reset(k.ids[0]) && flow.reset is ProfileFlow.ResetState.Ask && flow.status == null }
        rule.runOnUiThread { flow.submitPassword("correct horse") }
        rule.waitForIdle()
        waitUntil { flow.resetPass != null }
        rule.runOnUiThread { flow.pinChosen(k.ids[0], "9876") }
        waitUntil { pinIs("9876") }
        assertTrue(k.platform.wiped.isEmpty())
        assertNull(result)
        assertEquals(2, k.book.list.value.profiles.size)
    }

    @Test
    fun `Forgot on a sleeping profile opens it locked and shows nothing of it`() {
        val k = kit("Asha", "Ben")
        runBlocking { k.switcher.switchTo(k.ids[1]) }
        val flow = k.flow()
        var shell = false
        rule.setContent {
            TmMaterialTheme(dark = true) {
                ProfilesGate(flow, signInStep = false) {
                    if (k.book.list.value.activeId == k.ids[0]) shell = true
                    Text("shell")
                }
            }
        }
        rule.runOnUiThread { flow.forgotPin(k.ids[0]) }
        waitUntil { flow.stage == ProfileFlow.Stage.Reset(k.ids[0]) && flow.status == null }
        rule.onNodeWithTag(RESET_FIELD_TAG).assertExists()
        rule.onNodeWithText("shell").assertDoesNotExist()
        assertTrue(!shell)
        assertEquals(k.ids[0], k.book.list.value.activeId)
    }

    @Test
    fun `after the new PIN the profile is open, not the picker, from either pad`() {
        val k = kit("Asha", "Ben")
        val flow = k.flow()
        rule.setContent { TmMaterialTheme(dark = true) { ProfilesGate(flow, signInStep = false) { Text("shell of " + k.book.list.value.activeId) } } }
        // The open profile first, then one that is asleep: both from the picker.
        for (open in listOf(k.ids[0], k.ids[1])) {
            runBlocking { k.switcher.switchTo(open) }
            ProfileUnlock.lock()
            rule.runOnUiThread { flow.ask() }
            rule.runOnUiThread { flow.forgotPin(k.ids[0]) }
            waitUntil { flow.reset is ProfileFlow.ResetState.Ask && flow.status == null }
            rule.runOnUiThread { flow.submitPassword("correct horse") }
            waitUntil { flow.resetPass == k.ids[0] }
            rule.runOnUiThread { flow.pinChosen(k.ids[0], "1234") }
            waitUntil { !ProfileUnlock.needsUnlock(k.book.list.value) }
            rule.waitForIdle()
            rule.onNodeWithText("shell of " + k.ids[0]).assertExists()
            rule.onNodeWithText(L.profilesWhoIsWatching).assertDoesNotExist()
            // The next round needs a note again, as a right PIN would make it.
            runBlocking { k.switcher.noteTwoStep(k.ids[0], true, 100L) }
        }
    }

    @Test
    fun `only a right PIN notes the state, and no answer keeps the note`() {
        val k = kit(noted = null)
        val flow = k.flow()
        rule.runOnUiThread { flow.unlockOpen(k.ids[0]) }
        waitUntil { k.profile().pinReset == 100L }
        k.platform.telegram.offline = true
        rule.runOnUiThread { flow.unlockOpen(k.ids[0]) }
        Thread.sleep(300)
        assertEquals(100L, k.profile().pinReset)
        k.platform.telegram.offline = false
        k.platform.telegram.on = false
        rule.runOnUiThread { flow.unlockOpen(k.ids[0]) }
        waitUntil { k.profile().pinReset == 0L }
        // Changed by someone inside, who gave the old one: noted again.
        k.platform.telegram.on = true
        rule.runOnUiThread { flow.pinChosen(k.ids[0], "5555") }
        waitUntil { k.profile().pinReset == 100L }
    }

    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi-notouch-dpad")
    @Test
    fun `a remote walks from the pad to Forgot, Back leaves without opening anything`() {
        val k = kit()
        val flow = k.flow()
        com.tmplayer.data.FormFactor.override(true)
        // A remote, not a finger: out of touch mode, with the window focused, before the pad asks for focus.
        val viewRoot = rule.activity.window.decorView.parent
        for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, method,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
            )
        }
        rule.setContent { TmMaterialTheme(dark = true) { ProfilesGate(flow, signInStep = false) { Text("shell") } } }
        rule.waitForIdle()
        rule.onNodeWithText("1").assertIsFocused()
        repeat(4) { rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        rule.onNodeWithTag(PIN_FORGOT_TAG).assertIsFocused()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        waitUntil { flow.reset is ProfileFlow.ResetState.Ask && flow.stage is ProfileFlow.Stage.Reset }
        rule.waitForIdle()
        rule.onNodeWithTag(RESET_FIELD_TAG).assertIsFocused()
        repeat(2) { rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        rule.onNodeWithText(L.profilesResetCheck).assertIsFocused()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(ProfileFlow.Stage.Picker, flow.stage)
        rule.onNodeWithText("shell").assertDoesNotExist()
        rule.onNodeWithText("1").assertIsFocused()
        assertTrue(pinIs("1234"))
    }
}
