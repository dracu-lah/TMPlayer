package com.tmplayer.demo

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.promo.PromoCatalog
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.TopMessageHost
import com.tmplayer.ui.settings.DemoSettings
import com.tmplayer.ui.settings.SettingsPage
import com.tmplayer.ui.settings.SettingsRail
import com.tmplayer.ui.settings.SettingsScreen
import com.tmplayer.ui.settings.railTag
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The reviewer demo on a television by remote (CP35 DM5): Home opens on a card, never on the
 * banner; Up walks to the banner's Sign in and then the top bar; OK on Sign in, and Back on Home's
 * bar, leave the demo. A browse only video's Play says so and keeps the remote; a sample's page
 * shows its CC BY credit and its Play starts the player. Settings' Account page has the Sign in
 * row, reached from the rail, and none of the account's rows.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class DemoShellTvFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var leaves = 0
    private val played = mutableListOf<DemoClip>()
    private val downloaded = mutableListOf<DemoClip>()

    @Before
    fun setUp() {
        // Where the remote stood on Home is kept for the process: another test's must not carry over.
        com.tmplayer.ui.browse.HomeFocusMemory.forget()
        SettingsRail.last = null
        Motion.reduced = true
        FormFactor.override(true)
        // Use the demo's canned metadata so Big Buck Bunny does not hit live TMDB and hide its CC BY credit.
        DemoMetadata.install(rule.activity)
    }

    @After
    fun tearDown() {
        DemoMetadata.restore()
        FormFactor.override(false)
        SettingsRail.last = null
        Motion.reduced = false
    }

    /** Every window (the activity's and a page drawn in a dialog) out of touch mode and holding focus, as on a television. */
    private fun remoteWindow() {
        val roots = runCatching {
            val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
            @Suppress("UNCHECKED_CAST")
            (org.robolectric.util.ReflectionHelpers.getField<Any>(global, "mViews") as List<android.view.View>).toList()
        }.getOrNull().orEmpty().plus(rule.activity.window.decorView).distinct().mapNotNull { it.parent }
        for (viewRoot in roots) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            )
        }
    }

    private fun show(start: String = DemoScreen.HOME) {
        val pictures = DemoPictures.reader(rule.activity)
        val library = DemoLibrary(pictures)
        val actions = DemoActions(play = { played += it }, download = { downloaded += it }, leave = { leaves++ })
        // The shell comes up in a window already out of touch mode and holding focus, as on a
        // television: Home asks for the remote in its first frames, which touch mode refuses.
        var ready by mutableStateOf(false)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    if (ready) DemoShell(library, pictures, actions, start = start)
                    TopMessageHost()
                }
            }
        }
        rule.waitForIdle()
        remoteWindow()
        ready = true
        // Disk reads (settings) answer on their own threads, as TvUxChecklistTest waits for them.
        repeat(6) { Thread.sleep(100); settle(300) }
    }

    private fun settle(ms: Long = 600) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        settle()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    /** The words on the focused node (a dialog's over the page's), its own or its merged children's. */
    private fun focusedText(): String {
        val node = rule.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull() ?: return ""
        return (node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
            ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty())
    }

    private fun signInFocused(): Boolean =
        rule.onAllNodes(isFocused() and hasText(L.demoSignIn)).fetchSemanticsNodes().isNotEmpty()

    /** Up until the banner's Sign in has the remote; how many presses it took. */
    private fun upToSignIn(): Int {
        var presses = 0
        val walk = mutableListOf(focusedText())
        while (!signInFocused()) {
            check(presses++ < 4) { "Sign in not reached by Up: $walk" }
            press(Key.DirectionUp)
            walk += focusedText()
        }
        return presses
    }

    @Test
    fun `Home opens on a card, Up reaches the banner's Sign in, then the bar, and OK on Sign in leaves`() {
        show()
        rule.onNode(hasText(L.demoBanner)).assertExists()
        assertFalse("the banner is never the first focus", signInFocused())
        assertTrue("something on Home has the remote", rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
        assertTrue("Up reaches Sign in", upToSignIn() >= 1)
        press(Key.DirectionUp)
        assertFalse("Up again leaves the banner", signInFocused())
        assertTrue("the bar has the remote: ${focusedText()}", rule.onAllNodes(isFocused() and hasText(L.browseTabHome)).fetchSemanticsNodes().isNotEmpty())
        press(Key.DirectionDown)
        upToSignIn()
        assertEquals(0, leaves)
        press(Key.DirectionCenter)
        assertEquals(1, leaves)
    }

    @Test
    fun `Back from Home's page goes to the bar, and Back on Home's bar leaves the demo`() {
        show()
        back()
        assertEquals(0, leaves)
        assertTrue("the bar has the remote: ${focusedText()}", rule.onAllNodes(isFocused() and hasText(L.browseTabHome)).fetchSemanticsNodes().isNotEmpty())
        back()
        assertEquals(1, leaves)
    }

    /** Down from the chat's header pill until a video's card has the remote; its words. */
    private fun downToCard(): String {
        var presses = 0
        while (focusedText().isBlank() || focusedText().contains(L.gridBackToChats)) {
            check(presses++ < 3) { "no card reached; on \"${focusedText()}\"" }
            press(Key.DirectionDown)
        }
        return focusedText()
    }

    /**
     * The remote onto the open page's Play (Resume at, for a video stopped part way). Where the page
     * first puts it varies under Robolectric (Play or Close), so the test puts it there itself.
     */
    private fun focusPlay() {
        val play = hasClickAction() and (hasText(L.commonPlay) or hasText(L.detailResumeAt("").trim(), substring = true))
        rule.onAllNodes(play).onFirst().requestFocus()
        settle()
    }

    @Test
    fun `a browse only video's Play says it is a demo and keeps the remote on Play`() {
        show(DemoScreen.chat(PromoCatalog.CINEMA))
        downToCard()
        // OK on a card opens its page.
        press(Key.DirectionCenter)
        remoteWindow()
        settle()
        focusPlay()
        val on = focusedText()
        press(Key.DirectionCenter)
        assertTrue("the note after OK on \"$on\"", rule.onAllNodes(hasText(L.demoBrowseOnly)).fetchSemanticsNodes().isNotEmpty())
        assertTrue("nothing played", played.isEmpty())
        assertEquals("the remote stayed where it was", on, focusedText())
    }

    @Test
    fun `a sample's page shows its CC BY credit and its Play starts the player`() {
        show(DemoScreen.chat(DemoClips.CHAT_ID))
        val card = downToCard()
        val first = DemoClips.all.first { card.contains(it.title) }
        press(Key.DirectionCenter)
        remoteWindow()
        settle()
        rule.onNode(hasText(first.credit, substring = true)).assertExists()
        focusPlay()
        val on = focusedText()
        press(Key.DirectionCenter)
        assertEquals("OK on \"$on\"", listOf(first), played)
    }

    @Test
    fun `Settings, Account has the Sign in row from the rail, the credits, and no account rows`() {
        var signIns = 0
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(
                        chats = emptyList(),
                        onLoggedOut = {},
                        accountFolders = emptyList(),
                        demo = DemoSettings(onSignIn = { signIns++ }, credits = DemoClips.all.joinToString("\n") { DemoLibrary.creditOf(it) }),
                    )
                }
            }
        }
        rule.waitForIdle()
        remoteWindow()
        settle()
        rule.onNodeWithTag(railTag(SettingsPage.Playback)).assertIsFocused()
        press(Key.DirectionUp)
        rule.onNodeWithTag(railTag(SettingsPage.Accounts)).assertIsFocused()
        press(Key.DirectionRight)
        rule.onNode(hasText(L.demoSignInRow) and hasClickAction()).assertIsFocused()
        rule.onNode(hasText(L.demoAccount)).assertExists()
        rule.onNode(hasText("peach.blender.org", substring = true)).assertExists()
        rule.onNode(hasText(L.settingsSignOut)).assertDoesNotExist()
        rule.onNode(hasText(L.settingsDevices)).assertDoesNotExist()
        rule.onNode(hasText(L.syncplaceSwitch)).assertDoesNotExist()
        press(Key.DirectionCenter)
        assertEquals(1, signIns)
    }
}

/** The demo's Home on a phone: the banner under the carousel, its Sign in a tap that leaves. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xxhdpi")
class DemoShellPhoneTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @Test
    fun `the banner shows on Home and its Sign in leaves the demo`() {
        var leaves = 0
        val pictures = DemoPictures.reader(rule.activity)
        val library = DemoLibrary(pictures)
        rule.setContent {
            TMPlayerTheme {
                DemoShell(library, pictures, DemoActions(play = {}, download = {}, leave = { leaves++ }))
            }
        }
        rule.waitForIdle()
        rule.onNode(hasText(L.demoBanner)).assertExists()
        rule.onNode(hasText(L.demoSignIn) and hasClickAction()).performClick()
        rule.waitForIdle()
        assertEquals(1, leaves)
    }
}
