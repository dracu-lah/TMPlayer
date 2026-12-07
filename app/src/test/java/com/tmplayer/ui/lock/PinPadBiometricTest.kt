package com.tmplayer.ui.lock

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.PinClock
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.biometric.BiometricManager
import androidx.fragment.app.FragmentActivity
import org.robolectric.Robolectric
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

/**
 * WP-41, security: a fingerprint opens the app lock's pad and nothing else. It is offered only with a
 * ready sensor, never while the pad waits out wrong PINs, a cancel or an error leaves the pad locked,
 * and the pad of a profile's PIN (the checker overload) cannot be given one at all.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
class PinPadBiometricTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    /** A sensor that records what it was asked and answers as scripted. */
    private class FakeSensor(var ready: Boolean = true, var outcome: Outcome = Outcome.Success) : BiometricUnlock {
        enum class Outcome { Success, Cancel, Hold }

        var prompts = 0
        var cancels = 0
        var pendingSuccess: (() -> Unit)? = null

        override fun available(): Boolean = ready

        override fun prompt(onSuccess: () -> Unit, onEnd: () -> Unit) {
            prompts++
            when (outcome) {
                Outcome.Success -> onSuccess()
                Outcome.Cancel -> onEnd()
                Outcome.Hold -> pendingSuccess = onSuccess
            }
        }

        override fun cancel() {
            cancels++
        }
    }

    private val settings get() = SettingsStore(ApplicationProvider.getApplicationContext<android.content.Context>())
    private var done = 0
    private var unlockedByFinger = 0

    private fun show(sensor: BiometricUnlock?) {
        rule.setContent {
            TMPlayerTheme {
                PinPad(
                    settings = settings,
                    purpose = PinPurpose.Check,
                    title = "Enter the PIN",
                    onDone = { done++ },
                    onCancel = null,
                    biometric = sensor,
                    onBiometric = { unlockedByFinger++ },
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun aReadySensorIsAskedOnceWhenThePadOpensAndItsSuccessUnlocksWithoutAPin() {
        val sensor = FakeSensor()
        show(sensor)
        assertEquals("asked once, by itself", 1, sensor.prompts)
        assertEquals(1, unlockedByFinger)
        assertEquals("the PIN's own way out is not taken", 0, done)
    }

    @Test
    fun aCancelLeavesThePadLockedWithTheButtonToTryAgain() {
        val sensor = FakeSensor(outcome = FakeSensor.Outcome.Cancel)
        show(sensor)
        assertEquals(1, sensor.prompts)
        assertEquals(0, unlockedByFinger)
        assertEquals(0, done)
        rule.onNodeWithText(L.lockUseBiometric).performClick()
        rule.waitForIdle()
        assertEquals("the button asks again", 2, sensor.prompts)
        assertEquals(0, unlockedByFinger)
    }

    @Test
    fun noSensorIsNoButtonAndNoPrompt() {
        val sensor = FakeSensor(ready = false)
        show(sensor)
        assertEquals(0, sensor.prompts)
        assertTrue(rule.onAllNodesWithTextCount(L.lockUseBiometric) == 0)
    }

    @Test
    fun noBiometricGivenIsTheOldPad() {
        show(null)
        assertEquals(0, unlockedByFinger)
        assertTrue(rule.onAllNodesWithTextCount(L.lockUseBiometric) == 0)
    }

    @Test
    fun aPadInsideAWaitIsNeverAskedAndShowsNoButton() = runBlocking {
        // Three wrong PINs earn the first wait.
        settings.setPin("1234")
        repeat(3) { settings.checkPin("0000", now = PinClock.now()) }
        assertTrue("the wait is earned", settings.pinAttemptsNow().waitMs(PinClock.now()) > 0)
        val sensor = FakeSensor()
        show(sensor)
        assertEquals("a pad in its wait takes no prompt", 0, sensor.prompts)
        assertEquals(0, unlockedByFinger)
        assertTrue(rule.onAllNodesWithTextCount(L.lockUseBiometric) == 0)
    }

    @Test
    fun theCheckerOverloadOfProfilePinsCannotTakeABiometric() {
        // Compile time and run time: no parameter of the public checker overload is a BiometricUnlock.
        val pads = Class.forName("com.tmplayer.ui.lock.PinPadKt").declaredMethods.filter { it.name == "PinPad" }
        val checkerOverload = pads.filter { m -> m.parameterTypes.any { it.name == "com.tmplayer.ui.lock.PinChecker" } }
        assertTrue(checkerOverload.isNotEmpty())
        assertFalse(
            checkerOverload.any { m -> m.parameterTypes.any { it == BiometricUnlock::class.java } },
        )
        // The app lock's own overload does take one.
        val settingsOverload = pads.filter { m -> m.parameterTypes.any { it == SettingsStore::class.java } }
        assertTrue(settingsOverload.any { m -> m.parameterTypes.any { it == BiometricUnlock::class.java } })
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodesWithText(text).fetchSemanticsNodes().size

    // Moved from BiometricPrompterTest: same tests, same assertions.
    /**
     * WP-41: the Android prompter over the states a device can be in, and the paths that must never
     * open anything: no sensor, none enrolled, an activity that goes before the prompt can show.
     */

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** The framework's own manager, which androidx asks on Android 11: a sensor that works, or none at all. */
    private fun sensor(works: Boolean) {
        val manager = context.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
        Shadow.extract<ShadowBiometricManager>(manager).setCanAuthenticate(works)
    }

    @Test
    @Config(sdk = [30])
    fun aWorkingSensorIsReady() {
        sensor(true)
        assertEquals(BiometricState.Ready, BiometricPrompter.state(context))
    }

    @Test
    @Config(sdk = [30])
    fun noSensorIsUnavailable() {
        sensor(false)
        assertEquals(BiometricState.Unavailable, BiometricPrompter.state(context))
    }

    @Test
    @Config(sdk = [30])
    fun theStatesOfTheRow() {
        assertEquals(BiometricState.Ready, BiometricPrompter.stateOf(BiometricManager.BIOMETRIC_SUCCESS))
        assertEquals(BiometricState.NoneEnrolled, BiometricPrompter.stateOf(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED))
        val others = listOf(
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED,
            BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED,
            BiometricManager.BIOMETRIC_STATUS_UNKNOWN,
        )
        for (code in others) assertEquals(code.toString(), BiometricState.Unavailable, BiometricPrompter.stateOf(code))
    }

    @Test
    @Config(sdk = [30])
    fun aPromptWithoutASensorEndsAndNeverSucceeds() {
        sensor(false)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        var success = 0
        var ended = 0
        BiometricPrompter(activity).prompt(onSuccess = { success++ }, onEnd = { ended++ })
        assertEquals(0, success)
        assertEquals(1, ended)
    }

    @Test
    @Config(sdk = [30])
    fun anActivityDestroyedBeforeItResumedEndsThePromptWithoutSuccess() {
        sensor(true)
        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create()
        var success = 0
        var ended = 0
        BiometricPrompter(controller.get()).prompt(onSuccess = { success++ }, onEnd = { ended++ })
        // Not resumed yet: nothing shown, nothing told.
        assertEquals(0, success + ended)
        controller.destroy()
        assertEquals(0, success)
        assertEquals(1, ended)
    }

    @Test
    @Config(sdk = [30])
    fun cancelTakesAWaitingPromptDownWithoutAnAnswer() {
        sensor(true)
        val controller = Robolectric.buildActivity(FragmentActivity::class.java).create()
        var told = 0
        val prompter = BiometricPrompter(controller.get())
        prompter.prompt(onSuccess = { told++ }, onEnd = { told++ })
        prompter.cancel()
        controller.start().resume()
        assertEquals("a cancelled prompt never shows nor answers", 0, told)
    }

    /** The system's success (its constructor is the library's own). */
    private fun result(): androidx.biometric.BiometricPrompt.AuthenticationResult =
        androidx.biometric.BiometricPrompt.AuthenticationResult::class.java
            .getDeclaredConstructor(androidx.biometric.BiometricPrompt.CryptoObject::class.java, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .newInstance(null, androidx.biometric.BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC)

    @Test
    @Config(sdk = [30])
    fun onlyAStrongBiometricIsAskedFor_SEC2_07() {
        assertEquals(BiometricManager.Authenticators.BIOMETRIC_STRONG, BiometricPrompter.AUTHENTICATORS)
        var asked: androidx.biometric.BiometricPrompt.PromptInfo? = null
        sensor(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        BiometricPrompter(activity) { _, info ->
            asked = info
            val stop: () -> Unit = {}
            stop
        }.prompt(onSuccess = {}, onEnd = {})
        assertEquals(BiometricManager.Authenticators.BIOMETRIC_STRONG, asked?.allowedAuthenticators)
    }

    @Test
    @Config(sdk = [30])
    fun aLateCancelOfAnEarlierPromptLeavesTheNextOneInPlace_SEC2_06() {
        sensor(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val callbacks = mutableListOf<androidx.biometric.BiometricPrompt.AuthenticationCallback>()
        var stopped = 0
        val prompter = BiometricPrompter(activity) { callback, _ ->
            callbacks += callback
            val stop: () -> Unit = { stopped++ }
            stop
        }
        var firstTold = 0
        prompter.prompt(onSuccess = { firstTold++ }, onEnd = { firstTold++ })
        // A digit typed: the pad takes the prompt down; then "Use fingerprint" pressed at once.
        prompter.cancel()
        assertEquals(1, stopped)
        var secondSuccess = 0
        var secondEnded = 0
        prompter.prompt(onSuccess = { secondSuccess++ }, onEnd = { secondEnded++ })
        assertEquals(2, callbacks.size)
        // The system's late word to the first prompt: nothing answers, nothing is cleared.
        callbacks[0].onAuthenticationError(androidx.biometric.BiometricPrompt.ERROR_CANCELED, "cancelled")
        assertEquals(0, firstTold)
        assertEquals(0, secondSuccess + secondEnded)
        // The pad going away still takes the second prompt down.
        prompter.cancel()
        assertEquals(2, stopped)
        // And a success that comes to it after that opens nothing.
        callbacks[1].onAuthenticationSucceeded(result())
        assertEquals(0, secondSuccess)
    }

    @Test
    @Config(sdk = [30])
    fun theOpenPromptStillAnswers() {
        sensor(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val callbacks = mutableListOf<androidx.biometric.BiometricPrompt.AuthenticationCallback>()
        val prompter = BiometricPrompter(activity) { callback, _ ->
            callbacks += callback
            val stop: () -> Unit = {}
            stop
        }
        var success = 0
        prompter.prompt(onSuccess = { success++ }, onEnd = {})
        callbacks[0].onAuthenticationSucceeded(result())
        assertEquals(1, success)
        // Answered once only.
        callbacks[0].onAuthenticationSucceeded(result())
        assertEquals(1, success)
    }
}
