package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.AccountList
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.IntroRules
import com.tmplayer.data.LogOutEnd
import com.tmplayer.data.LogOutWait
import com.tmplayer.data.Profile
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The sign out flow on a phone (UR-15): the question, Cancel, the busy page that holds Back, the
 * offline sign out that never hangs, a failure that comes back with Try again, the landing (the
 * intro after the last profile, the next profile otherwise), and the question opening at its final
 * height from the cached downloads' size. Telegram and the profiles are stood in for by [SignOutWorld].
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-night-xxhdpi")
class SignOutFlowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val state = SignOutState()
    private val waiting = MutableStateFlow(false)
    private var skipped = 0
    private var runs = 0
    private var offline = false
    private var measured = 1_200_000_000L
    private var measureGate: CompletableDeferred<Unit>? = null
    private var answer: suspend () -> SignOutEnd = { SignOutEnd.Out(profileLeft = false) }

    /** What the shell was told, in order. */
    private val told = mutableListOf<String>()
    private val profiles = MutableStateFlow<AccountList?>(AccountList(listOf(Profile("a", null, telegramId = 1L, name = "Alex")), activeId = "a"))

    private val world get() = SignOutWorld(
        offline = { offline },
        waiting = waiting,
        skip = { skipped++ },
        measureDownloads = {
            measureGate?.await()
            measured
        },
        run = { _, _ ->
            runs++
            answer()
        },
        warmUpAfterMs = 600_000L,
        giveUpAfterMs = giveUpAfterMs,
    )

    private var giveUpAfterMs = SignOutWorld.GIVE_UP_MS

    @Before
    fun setUp() {
        Motion.reduced = true
        SignOutDownloads.forget()
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        SignOutDownloads.forget()
    }

    private fun show() {
        val context = RuntimeEnvironment.getApplication()
        val settings = SettingsStore(context)
        val watched = WatchedStore(context)
        val w = world
        rule.setContent {
            TMPlayerTheme {
                SignOutHostWith(
                    world = w,
                    state = state,
                    name = "Alex",
                    settings = settings,
                    watchedStore = watched,
                    onLoggedOut = { told += "loggedOut" },
                    settingsUnlocked = true,
                    severalProfiles = null,
                    appLocked = false,
                    afterSignOut = { left -> told += "after:$left" },
                    profiles = profiles,
                )
            }
        }
        rule.waitForIdle()
    }

    private fun ask() {
        rule.runOnIdle { assertTrue(state.request()) }
        settle { has(L.settingsSignOutTitleNamed("Alex")) }
    }

    private fun has(text: String, substring: Boolean = false) =
        rule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    /**
     * Waits by the wall clock for work on other threads (the sign out runs on the app's scope): the
     * rule's own wait counts the test clock's time, which runs out before a real thread answers.
     */
    private fun settle(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            rule.waitForIdle()
            if (condition()) return
            check(System.currentTimeMillis() < end) { "still not settled after 10 s" }
            Thread.sleep(20)
        }
    }

    /** The downloads' tick's words, or null when it is not drawn. */
    private fun tickWords(): String? = rule.onAllNodes(hasText("GB", substring = true)).fetchSemanticsNodes()
        .firstNotNullOfOrNull { node ->
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString { text -> text.text }
        }

    private fun busy() = rule.onAllNodes(androidx.compose.ui.test.hasTestTag(SIGN_OUT_BUSY_TAG)).fetchSemanticsNodes().isNotEmpty()

    private fun button(text: String): SemanticsNodeInteraction = rule.onNode(hasText(text) and hasClickAction())

    /** Sign out, with the backup tick off: the backup is Saved Messages, Telegram's, and has its own tests. */
    private fun confirm() {
        rule.runOnIdle { state.backupFirst = false }
        rule.onNodeWithTag(SIGN_OUT_CONFIRM_TAG).performClick()
    }

    @Test
    fun `Cancel closes the question and signs nothing out`() {
        show()
        ask()
        button(L.commonCancel).performClick()
        settle { !has(L.settingsSignOutTitleNamed("Alex")) }
        assertEquals(SignOutPhase.Idle, state.phase)
        assertEquals(0, runs)
        assertFalse(busy())
    }

    @Test
    fun `Sign out shows the busy page, which holds Back, then the last profile lands on the intro`() {
        val go = CompletableDeferred<Unit>()
        answer = {
            go.await()
            SignOutEnd.Out(profileLeft = false)
        }
        show()
        ask()
        confirm()
        settle { busy() }
        assertTrue("Signing out… is said", has(L.settingsSigningOut))
        assertFalse("the question is gone", has(L.settingsSignOutTitleNamed("Alex")))
        rule.onNodeWithTag(SIGN_OUT_BUSY_TAG).performKeyInput { pressKey(Key.Back) }
        rule.waitForIdle()
        assertTrue("Back does nothing while it works", busy())
        assertTrue(told.isEmpty())
        // A second request while it works asks nothing.
        rule.runOnIdle { assertFalse(state.request()) }
        go.complete(Unit)
        settle { !busy() }
        assertEquals("the landing first, then the shell's root switches", listOf("after:false", "loggedOut"), told)
        assertEquals(1, runs)
        assertEquals(SignOutPhase.Idle, state.phase)
        // The shell turns that into the intro on touch (and the sign in on a TV).
        assertEquals(IntroRules.Landing.Intro, IntroRules.afterSignOut(DeviceForm.Phone, profileLeft = false))
        assertEquals(IntroRules.Decision.Show, IntroRules.decide(DeviceForm.Phone, seen = true, anySignedIn = false, afterLastSignOut = true, demo = false, ready = false))
    }

    @Test
    fun `with one other profile the page says it opens that one, and no intro follows`() {
        profiles.value = AccountList(
            listOf(Profile("a", null, telegramId = 1L, name = "Alex"), Profile("b", "b", telegramId = 2L, name = "Maya")),
            activeId = "a",
        )
        val go = CompletableDeferred<Unit>()
        answer = {
            go.await()
            SignOutEnd.Out(profileLeft = true)
        }
        show()
        ask()
        confirm()
        settle { busy() }
        assertTrue(has(L.profilesSwitching("Maya")))
        go.complete(Unit)
        settle { !busy() }
        assertEquals(listOf("after:true", "loggedOut"), told)
        assertEquals(IntroRules.Landing.NextProfile, IntroRules.afterSignOut(DeviceForm.Phone, profileLeft = true))
    }

    @Test
    fun `offline the page says so at once, offers the skip as soon as the logout waits, and the wait ends within 3 s`() {
        offline = true
        val skip = CompletableDeferred<Unit>()
        var end: LogOutEnd? = null
        var took = 0L
        answer = {
            waiting.value = true
            val start = System.nanoTime()
            // Telegram never answers: the offline wait ends it.
            end = LogOutWait.run(LogOutWait.answerMs(offline = true), skip) { awaitCancellation() }
            took = (System.nanoTime() - start) / 1_000_000
            waiting.value = false
            SignOutEnd.Out(profileLeft = false)
        }
        show()
        ask()
        confirm()
        settle { busy() }
        assertTrue("the offline line from the start", has(L.settingsSignOutOffline))
        settle { has(L.profilesSignOutHereAnyway) }
        settle { !busy() }
        assertEquals(LogOutEnd.TimedOut, end)
        assertTrue("ended in ${took} ms", took < 4_000)
        assertEquals(listOf("after:false", "loggedOut"), told)
    }

    @Test
    fun `Sign out here anyway takes one press`() {
        offline = true
        val go = CompletableDeferred<Unit>()
        answer = {
            waiting.value = true
            go.await()
            waiting.value = false
            SignOutEnd.Out(profileLeft = false)
        }
        show()
        ask()
        confirm()
        settle { has(L.profilesSignOutHereAnyway) }
        button(L.profilesSignOutHereAnyway).performClick()
        rule.waitForIdle()
        assertEquals(1, skipped)
        assertFalse("the choice is gone once made", has(L.profilesSignOutHereAnyway))
        go.complete(Unit)
        settle { !busy() }
    }

    @Test
    fun `a failure lifts the page and says it did not finish, with Try again`() {
        answer = { throw java.io.IOException("disk gone") }
        show()
        ask()
        confirm()
        settle { has(L.settingsSignOutDidNotFinish) }
        assertFalse(busy())
        assertTrue("nothing moves on", told.isEmpty())
        answer = { SignOutEnd.Out(profileLeft = false) }
        // The failed job ends a moment after its prompt is drawn.
        settle { state.job?.isActive != true }
        button(L.commonTryAgain).performClick()
        settle { told.isNotEmpty() }
        assertEquals(2, runs)
        assertEquals(listOf("after:false", "loggedOut"), told)
    }

    @Test
    fun `a sign out that never answers still lifts the page by the hard timeout, with Try again`() {
        answer = { awaitCancellation() }
        giveUpAfterMs = 300L
        show()
        ask()
        confirm()
        settle { busy() }
        settle { has(L.settingsSignOutDidNotFinish) }
        assertFalse(busy())
        assertTrue("nothing moves on", told.isEmpty())
        assertTrue(has(L.commonTryAgain))
    }

    @Test
    fun `a sign out the profiles refused lifts the page and leaves the shell as it was`() {
        answer = { SignOutEnd.Stayed }
        show()
        ask()
        confirm()
        settle { runs == 1 && !busy() }
        assertTrue(told.isEmpty())
        assertEquals(SignOutPhase.Idle, state.phase)
    }

    private val behind = CompletableDeferred<Unit>()

    @Test
    fun `the question opens at its final height from the cached downloads' size`() {
        runBlocking { SignOutDownloads.refresh { 1_200_000_000L } }
        // A fresh measure behind the question finds a different figure: the tick's words change, its room does not.
        measured = 3_400_000_000L
        measureGate = behind
        show()
        ask()
        // The dialog's own open animation is not what is under test: let it end while the measure is still held.
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val first = rule.onNode(isDialog()).fetchSemanticsNode().boundsInRoot.height
        val cached = tickWords()
        assertTrue("the downloads' tick is there with the question: $cached", cached != null)
        behind.complete(Unit)
        settle { tickWords() != cached }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val settled = rule.onNode(isDialog()).fetchSemanticsNode().boundsInRoot.height
        assertEquals("no change of height after it opens", first, settled, 0.5f)
    }

    @Test
    fun `never measured, the downloads' room is kept so the size landing changes no height`() {
        measured = 5_000_000_000L
        val measure = CompletableDeferred<Unit>()
        val slowWorld = SignOutWorld(
            measureDownloads = {
                measure.await()
                measured
            },
            run = { _, _ -> SignOutEnd.Stayed },
            warmUpAfterMs = 600_000L,
        )
        val context = RuntimeEnvironment.getApplication()
        val settings = SettingsStore(context)
        val watched = WatchedStore(context)
        rule.setContent {
            TMPlayerTheme {
                SignOutHostWith(slowWorld, state, "Alex", settings, watched, {}, true, null, false, {}, profiles)
            }
        }
        ask()
        val before = rule.onNode(isDialog()).fetchSemanticsNode().boundsInRoot.height
        assertFalse("nothing readable while unknown", has("GB", substring = true))
        measure.complete(Unit)
        settle { has("GB", substring = true) }
        val after = rule.onNode(isDialog()).fetchSemanticsNode().boundsInRoot.height
        assertEquals(before, after, 0.5f)
    }
}
