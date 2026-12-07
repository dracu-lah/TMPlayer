package com.tmplayer.ui.update

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Release
import com.tmplayer.data.Store
import com.tmplayer.data.StoreOffer
import com.tmplayer.data.StoreUpdates
import com.tmplayer.data.UpdateState
import com.tmplayer.data.Updates
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UpdateCardProgress
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

/**
 * The Google Play build's update dialog ([StoreUpdateDialog]): the words and the buttons for each
 * thing Play can say (a pure model), the remote's path through them on the television (the first
 * button has focus, Right steps along, Restart is reachable), and the press on a phone and a
 * tablet.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
class StoreUpdateDialogTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val release = Release(version = "1.29.0", pageUrl = "https://example.invalid/r")
    private val flexible = StoreOffer(1_290_099, immediate = false, priority = 0, staleDays = 1)
    private val important = StoreOffer(1_290_099, immediate = true, priority = 5, staleDays = 0)

    private class Recorder(offer: StoreOffer?) : StoreUpdates {
        override val active = true
        override val offer: StateFlow<StoreOffer?> = MutableStateFlow(offer)
        val calls = mutableListOf<String>()
        override suspend fun check(skipped: String, userAsked: Boolean) { calls += "check:$userAsked" }
        override fun start() { calls += "start" }
        override fun restart() { calls += "restart" }
        override fun onResume() = Unit
        override fun attach(launcher: ActivityResultLauncher<IntentSenderRequest>?) = Unit
        override fun onFlowResult(resultCode: Int) = Unit
        override fun openStorePage(context: Context): Boolean { calls += "open"; return false }
    }

    private lateinit var recorder: Recorder

    @Before
    fun setUp() {
        Updates.viaStore = true
        Updates.enabled = false
        Motion.reduced = true
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        Store.updates = com.tmplayer.data.NoStoreUpdates
        Updates.storeState(UpdateState.Idle, answered = false)
        Updates.viaStore = false
        Updates.enabled = true
    }

    private fun open(state: UpdateState, offer: StoreOffer?, tv: Boolean = false, dismissed: () -> Unit = {}) {
        recorder = Recorder(offer)
        Store.updates = recorder
        Updates.storeState(state, answered = false)
        if (tv) FormFactor.override(true)
        rule.setContent {
            if (tv) LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            TMPlayerTheme { StoreUpdateDialog(onDismiss = dismissed) }
        }
        rule.waitForIdle()
        if (tv) settleWindows()
    }

    /**
     * The dialog is a window of its own: under a remote it is out of touch mode like every other
     * window, and its first button has the remote. (A test window opens in touch mode, where
     * nothing takes focus; on a device it opens so.) The focus is then asked for again, as the
     * dialog does whenever its buttons change.
     */
    private fun settleWindows() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
        rule.waitForIdle()
    }

    /** What the dialog does on each change of its buttons, for a window that only now has the remote. */
    private fun focusFirst(text: String) {
        rule.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        rule.waitForIdle()
    }

    private fun focusKey(text: String, key: Key) {
        rule.onNodeWithText(text).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    // ---- the words and the buttons, as plain data ---------------------------------------------

    @Test
    fun `an offer says how Play delivers it, flexible or immediate, and an important one cannot be skipped`() {
        val flex = storeDialogModel(UpdateState.Available(release), flexible, "1.28.0")
        assertEquals(L.updateStoreAvailableFlexible, flex.status)
        assertEquals(StoreAction.UpdateNow, flex.primary)
        assertEquals(listOf(StoreAction.Later, StoreAction.Skip), flex.others)

        val now = storeDialogModel(UpdateState.Available(release), important, "1.28.0")
        assertEquals(L.updateStoreAvailableImmediate, now.status)
        assertEquals(listOf(StoreAction.Later), now.others)
    }

    @Test
    fun `downloading shows the progress and offers only to hide it, downloaded offers the restart`() {
        val down = storeDialogModel(UpdateState.Downloading(release, 0.5f), flexible, "1.28.0")
        assertEquals(UpdateCardProgress.Part(0.5f), down.progress)
        assertNull(down.primary)
        assertEquals(listOf(StoreAction.Close), down.others)
        assertEquals(UpdateCardProgress.Unknown, storeDialogModel(UpdateState.Downloading(release, null), flexible, "1.28.0").progress)

        val done = storeDialogModel(UpdateState.Downloaded(release), flexible, "1.28.0")
        assertEquals(L.updateStoreDownloaded, done.status)
        assertEquals(StoreAction.Restart, done.primary)
    }

    @Test
    fun `a failure is read as one, retries when an update is known and asks again when not`() {
        val known = storeDialogModel(UpdateState.Failed("Play said no", release), flexible, "1.28.0")
        assertTrue(known.statusIsError)
        assertEquals("Play said no", known.status)
        assertEquals(StoreAction.Retry, known.primary)
        assertTrue(StoreAction.OpenStore in known.others)

        val unknown = storeDialogModel(UpdateState.Failed(L.updateStoreUnavailable, null), null, "1.28.0")
        assertEquals(StoreAction.CheckAgain, unknown.primary)
    }

    @Test
    fun `up to date and checking say what Play said, and never mention GitHub`() {
        val upToDate = storeDialogModel(UpdateState.Idle, null, "1.28.0")
        assertEquals(L.updateStoreNewest(version = "1.28.0"), upToDate.status)
        val checking = storeDialogModel(UpdateState.Checking, null, "1.28.0")
        assertEquals(L.updateStoreAsking, checking.status)
        assertTrue(checking.checking)
        for (text in listOf(upToDate.status, checking.status, L.updateStoreAvailableFlexible, L.updateStoreDownloaded)) {
            assertTrue(text, !text.contains("GitHub"))
        }
    }

    // ---- the television: the remote reaches every button --------------------------------------

    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    @Test
    fun `tv, an offer starts on Update now and the remote steps to Remind me later and Skip`() {
        open(UpdateState.Available(release), flexible, tv = true)
        rule.onNodeWithText(L.updateUpdateNow).assertIsFocused()
        focusKey(L.updateUpdateNow, Key.DirectionRight)
        rule.onNodeWithText(L.updateLater).assertIsFocused()
        focusKey(L.updateLater, Key.DirectionRight)
        rule.onNodeWithText(L.updateSkip).assertIsFocused()
        focusKey(L.updateSkip, Key.DirectionLeft)
        focusKey(L.updateLater, Key.DirectionLeft)
        rule.onNodeWithText(L.updateUpdateNow).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf("start"), recorder.calls)
    }

    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    @Test
    fun `tv, a downloaded update has Restart to update under the remote, and the focus follows the state`() {
        open(UpdateState.Downloading(release, 0.3f), flexible, tv = true)
        // Only Close while Play downloads: the remote is on it, so a stray press cannot start twice.
        rule.onNodeWithText(L.commonClose).assertIsFocused()
        rule.runOnIdle { Updates.storeState(UpdateState.Downloaded(release), answered = false) }
        rule.waitForIdle()
        rule.onNodeWithText(L.updateRestartToUpdate).assertIsFocused()
        rule.onNodeWithText(L.updateRestartToUpdate).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf("restart"), recorder.calls)
    }

    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    @Test
    fun `tv, an important update has no Skip`() {
        open(UpdateState.Available(release), important, tv = true)
        rule.onNodeWithText(L.updateUpdateNow).assertIsFocused()
        assertTrue(rule.onAllNodesWithText(L.updateSkip).fetchSemanticsNodes().isEmpty())
    }

    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    @Test
    fun `tv, a failure puts the remote on Try again, and Open in Google Play says when there is no Play`() {
        open(UpdateState.Failed(L.updateStoreFailed(code = "-100"), release), flexible, tv = true)
        rule.onNodeWithText(com.tmplayer.data.UpdateWords.TRY_AGAIN).assertIsFocused()
        focusKey(com.tmplayer.data.UpdateWords.TRY_AGAIN, Key.DirectionRight)
        rule.onNodeWithText(L.updateStoreOpen).assertIsFocused()
        rule.onNodeWithText(L.updateStoreOpen).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf("open"), recorder.calls)
        rule.onNodeWithText(L.updateStoreUnavailable).assertIsDisplayed()
    }

    // ---- the phone and the tablet -------------------------------------------------------------

    @Test
    fun `phone, Update now asks Play and Later closes without asking`() {
        var dismissed = 0
        open(UpdateState.Available(release), flexible, dismissed = { dismissed++ })
        rule.onNodeWithText(L.updateStoreAvailableFlexible).assertIsDisplayed()
        rule.onNodeWithText(L.updateUpdateNow).performClick()
        assertEquals(listOf("start"), recorder.calls)
        rule.onNodeWithText(L.updateLater).performClick()
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun `phone, Restart to update is a press away once downloaded`() {
        open(UpdateState.Downloaded(release), flexible)
        rule.onNodeWithText(L.updateRestartToUpdate).performClick()
        assertEquals(listOf("restart"), recorder.calls)
    }

    @Config(qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    @Test
    fun `tablet, the same card with the same buttons`() {
        open(UpdateState.Available(release), flexible)
        rule.onNodeWithText(L.updateUpdateNow).assertIsDisplayed()
        rule.onNodeWithText(L.updateLater).assertIsDisplayed()
        rule.onNodeWithText(L.updateSkip).assertIsDisplayed()
    }

    @Config(qualifiers = "ldrtl-w411dp-h891dp-port-night-xhdpi")
    @Test
    fun `phone, right to left and a large font keep every button`() {
        open(UpdateState.Available(release), flexible)
        rule.onNodeWithText(L.updateUpdateNow).assertIsDisplayed()
        rule.onNodeWithText(L.updateLater).assertIsDisplayed()
    }

    @Test
    fun `phone, while Play downloads the dialog can only be hidden`() {
        var dismissed = 0
        open(UpdateState.Downloading(release, 0.4f), flexible, dismissed = { dismissed++ })
        rule.onNodeWithText(L.updateStoreDownloading).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText(L.updateUpdateNow).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText(L.commonClose).performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun `phone, up to date offers to ask Play again`() {
        open(UpdateState.Idle, null)
        rule.onNodeWithText(L.updateUpToDate).assertIsDisplayed()
        rule.onNodeWithText(L.updateCheckAgain).assertIsDisplayed()
    }
}
