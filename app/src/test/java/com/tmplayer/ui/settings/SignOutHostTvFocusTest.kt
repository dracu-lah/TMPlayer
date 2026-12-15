package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.AccountList
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Profile
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sign out by remote (UR-15, tv-keys.md): the question opens with Cancel focused, so OK pressed
 * out of habit keeps the account; the busy page holds the remote (Back and the arrows do nothing)
 * until "Sign out here anyway" appears, which takes the focus.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SignOutHostTvFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val state = SignOutState()
    private val waiting = MutableStateFlow(false)
    private val go = CompletableDeferred<Unit>()
    private var skipped = 0
    private var loggedOut = 0

    @Before
    fun setUp() {
        Motion.reduced = true
        FormFactor.override(true)
        SignOutDownloads.forget()
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        SignOutDownloads.forget()
    }

    private fun show() {
        val context = RuntimeEnvironment.getApplication()
        val world = SignOutWorld(
            offline = { false },
            waiting = waiting,
            skip = { skipped++ },
            measureDownloads = { 0L },
            run = { _, _ ->
                waiting.value = true
                go.await()
                waiting.value = false
                SignOutEnd.Out(profileLeft = false)
            },
            warmUpAfterMs = 600_000L,
        )
        rule.setContent {
            TMPlayerTheme {
                SignOutHostWith(
                    world = world,
                    state = state,
                    name = "Alex",
                    settings = SettingsStore(context),
                    watchedStore = WatchedStore(context),
                    onLoggedOut = { loggedOut++ },
                    settingsUnlocked = true,
                    severalProfiles = null,
                    appLocked = false,
                    afterSignOut = {},
                    profiles = MutableStateFlow(AccountList(listOf(Profile("a", null, telegramId = 1L, name = "Alex")), activeId = "a")),
                )
            }
        }
        rule.waitForIdle()
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
    }

    private fun has(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun busy() = rule.onAllNodes(hasTestTag(SIGN_OUT_BUSY_TAG)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the question opens with Cancel focused, and OK on it keeps the account`() {
        show()
        rule.runOnIdle { assertTrue(state.request()) }
        rule.waitUntil(5_000) { has(L.settingsSignOutTitleNamed("Alex")) }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val cancel = rule.onNode(hasText(L.commonCancel) and hasClickAction())
        cancel.assertIsFocused()
        cancel.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(5_000) { !has(L.settingsSignOutTitleNamed("Alex")) }
        assertEquals(SignOutPhase.Idle, state.phase)
        assertEquals(0, loggedOut)
    }

    @Test
    fun `the busy page holds the remote, and the skip takes the focus when it appears`() {
        show()
        rule.runOnIdle {
            assertTrue(state.request())
            state.backupFirst = false
        }
        rule.waitUntil(5_000) { has(L.settingsSignOutConfirm) }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        // Cancel has the remote; Right reaches Sign out.
        rule.onNode(hasText(L.commonCancel) and hasClickAction()).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        val confirm = rule.onNode(hasText(L.settingsSignOutConfirm) and hasClickAction())
        confirm.assertIsFocused()
        confirm.performKeyInput { pressKey(Key.DirectionCenter) }
        val start = System.currentTimeMillis() + 10_000
        while (!busy() && System.currentTimeMillis() < start) {
            Thread.sleep(20)
            rule.waitForIdle()
        }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val page = rule.onNode(hasTestTag(SIGN_OUT_BUSY_TAG))
        page.assertIsFocused()
        page.performKeyInput {
            pressKey(Key.DirectionUp)
            pressKey(Key.Back)
        }
        rule.waitForIdle()
        assertTrue("Back does nothing while it works", busy())
        page.assertIsFocused()
        // Telegram is slow: after the offer's wait the way out comes, with the remote on it.
        rule.mainClock.advanceTimeBy(com.tmplayer.data.LogOutWait.OFFER_SKIP_MS + 100)
        rule.waitUntil(5_000) { has(L.profilesSignOutHereAnyway) }
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
        val skip = rule.onNode(hasText(L.profilesSignOutHereAnyway) and hasClickAction())
        skip.assertIsFocused()
        skip.performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(1, skipped)
        go.complete(Unit)
        // The sign out ends on the app's scope: waited for by the wall clock, not the test clock.
        val end = System.currentTimeMillis() + 10_000
        while (busy() && System.currentTimeMillis() < end) {
            Thread.sleep(20)
            rule.waitForIdle()
        }
        assertEquals(1, loggedOut)
    }
}
