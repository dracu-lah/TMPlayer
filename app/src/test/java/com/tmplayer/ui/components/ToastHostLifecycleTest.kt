package com.tmplayer.ui.components

import androidx.compose.ui.test.performClick
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.profiles.AndroidProfilePlatform
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * A host in a stopped activity (the shell behind the player) must not swallow a message: it goes to
 * the system toast, which the viewer can see. A host that is started shows the card as before.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ToastHostLifecycleTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private class Owner(state: Lifecycle.State) : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).also { it.currentState = state }
        override val lifecycle: Lifecycle get() = registry
    }

    private fun host(owner: Owner) {
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    Box(Modifier.fillMaxSize()) { TopMessageHost() }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `what the profiles say is seen while the picker hides the card`() {
        ShadowToast.reset()
        rule.setContent {
            TMPlayerTheme { Box(Modifier.fillMaxSize()) { TopMessageHost(suppressed = true) } }
        }
        rule.waitForIdle()
        AndroidProfilePlatform(RuntimeEnvironment.getApplication()).say("Signed out")
        rule.waitForIdle()
        assertEquals("Signed out", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a stopped host leaves the message to the system toast`() {
        ShadowToast.reset()
        host(Owner(Lifecycle.State.CREATED))
        showMessage(RuntimeEnvironment.getApplication(), "From the player")
        rule.waitForIdle()
        assertEquals("From the player", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a host that goes to the background hands over to the system toast`() {
        ShadowToast.reset()
        val owner = Owner(Lifecycle.State.RESUMED)
        host(owner)
        owner.registry.currentState = Lifecycle.State.CREATED
        rule.waitForIdle()
        showMessage(RuntimeEnvironment.getApplication(), "After stop")
        rule.waitForIdle()
        assertEquals("After stop", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a started host shows the card and no system toast`() {
        ShadowToast.reset()
        host(Owner(Lifecycle.State.RESUMED))
        showMessage(RuntimeEnvironment.getApplication(), "In the card")
        rule.waitForIdle()
        rule.onNodeWithText("In the card").assertExists()
        assertEquals(0, ShadowToast.shownToastCount())
    }

    private fun said(text: String, kind: ToastKind = ToastKind.Info) {
        rule.runOnUiThread { showMessage(RuntimeEnvironment.getApplication(), text, kind) }
        rule.waitForIdle()
    }

    private lateinit var withButton: ActionToaster
    private var suppressed by mutableStateOf(false)

    private fun hostWithUndo(first: String) {
        rule.setContent {
            TMPlayerTheme {
                withButton = rememberActionToast()
                Box(Modifier.fillMaxSize()) { TopMessageHost(suppressed = suppressed) }
            }
        }
        rule.waitForIdle()
        undo(first)
    }

    private fun undo(text: String) {
        rule.runOnUiThread { withButton(text, "Undo") {} }
        rule.waitForIdle()
    }

    private fun press() {
        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()
    }

    @Test
    fun `a plain line waits behind Undo, the newest only, and shows once Undo is pressed`() {
        hostWithUndo("Removed one")
        said("Downloaded")
        said("Folder synced")
        rule.onNodeWithText("Removed one").assertExists()
        rule.onNodeWithText("Undo").assertExists()
        press()
        rule.onNodeWithText("Folder synced").assertExists()
        rule.onNodeWithText("Downloaded").assertDoesNotExist()
    }

    @Test
    fun `an error and a second Undo still replace the card at once`() {
        hostWithUndo("Removed one")
        undo("Removed two")
        rule.onNodeWithText("Removed two").assertExists()
        rule.onNodeWithText("Removed one").assertDoesNotExist()
        said("No space left", ToastKind.Error)
        rule.onNodeWithText("No space left").assertExists()
        rule.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test
    fun `the lock drops what waits behind Undo`() {
        hostWithUndo("Removed one")
        said("Downloaded")
        suppressed = true
        rule.waitForIdle()
        suppressed = false
        rule.mainClock.advanceTimeBy(20_000)
        rule.waitForIdle()
        rule.onNodeWithText("Downloaded").assertDoesNotExist()
    }
}

