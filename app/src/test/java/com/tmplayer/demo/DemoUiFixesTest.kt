package com.tmplayer.demo

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onFirst
import com.tmplayer.data.WatchPoint
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.DataSandbox
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.DemoDetailDownloads
import com.tmplayer.ui.browse.LocalDemoDownloads
import com.tmplayer.ui.browse.MediaDetailOpened
import com.tmplayer.ui.settings.DemoSettings
import com.tmplayer.ui.settings.SettingsPage
import com.tmplayer.ui.settings.SettingsScreen
import com.tmplayer.ui.settings.railTag
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Demo UI fixes from the DM12 TV check: a clip's page shows its download, the Downloads title is
 * readable, the Account page says "Leaves the demo" once, and the Chats tab has no add-contact icon.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class DemoUiFixesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @Before
    fun setUp() {
        Motion.reduced = true
        FormFactor.override(true)
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        if (DataSandbox.active) DemoSession.leave(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    private fun page(state: DemoDetailDownloads.State?) {
        assertTrue(runBlocking { DemoSession.enter(ApplicationProvider.getApplicationContext()) })
        val item = DemoLibrary(DemoPictures.reader(rule.activity)).byChat.getValue(DemoClips.CHAT_ID).first()
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalDemoDownloads provides DemoDetailDownloads(state = { state }, cancel = {})) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        MediaDetailOpened(item = item, chatTitle = "", watched = null, finished = false, onPlay = {}, onSetWatched = {}, onDownload = {}, onDismiss = {})
                    }
                }
            }
        }
        repeat(30) { Thread.sleep(100); rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
    }

    /** The round Download beside Play names itself in its content description, with no text under it. */
    private fun shows(label: String) = hasText(label, substring = true) or hasContentDescription(label, substring = true)

    @Test
    fun `a clip's page says Downloaded once its download is saved`() {
        page(DemoDetailDownloads.State.Saved)
        assertTrue(rule.onAllNodes(shows(L.downloadsDownloaded)).fetchSemanticsNodes().isNotEmpty())
        assertTrue("no Fix this video in the demo", rule.onAllNodes(hasText(L.fixTitle)).fetchSemanticsNodes().isEmpty())
        assertTrue("no Remove in the demo", rule.onAllNodes(hasText(L.gridRemoveDownload)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a clip's page shows the download coming down and offers to stop it`() {
        page(DemoDetailDownloads.State.Coming(0.4f))
        assertTrue(rule.onAllNodes(shows(L.gridCancelRunning)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodes(shows(L.downloadsDownloaded)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `Start over in a television clip page's More marks it to start at 0 and then plays, and Resume does not`() =
        startOverOnAClip {
            // The television's one row keeps Start over in More, first there.
            assertTrue(rule.onAllNodes(hasText(L.detailStartOver)).fetchSemanticsNodes().isEmpty())
            rule.onNode(hasClickAction() and shows(L.commonMore)).performSemanticsAction(SemanticsActions.OnClick)
            rule.waitForIdle()
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `Start over under a phone clip page's Play does the same`() = startOverOnAClip {}

    private fun startOverOnAClip(reach: () -> Unit) {
        assertTrue(runBlocking { DemoSession.enter(ApplicationProvider.getApplicationContext()) })
        val item = DemoLibrary(DemoPictures.reader(rule.activity)).byChat.getValue(DemoClips.CHAT_ID).first { it.messageId == DemoClips.sintel.messageId }
        val restarted = mutableListOf<Long>()
        var played = 0
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalDemoDownloads provides DemoDetailDownloads(state = { null }, cancel = {}, startOver = { restarted += it.messageId })) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        MediaDetailOpened(item = item, chatTitle = "", watched = WatchPoint(18_000L, 60_000L), finished = false, onPlay = { played++ }, onSetWatched = {}, onDownload = {}, onDismiss = {})
                    }
                }
            }
        }
        repeat(30) { Thread.sleep(100); rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
        rule.onAllNodes(hasText(L.commonResume)).onFirst().performClick()
        rule.waitForIdle()
        assertEquals(1, played)
        assertTrue("Resume is not a restart", restarted.isEmpty())
        reach()
        rule.onAllNodes(hasText(L.detailStartOver)).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        repeat(20) { Thread.sleep(100); rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
        assertEquals(listOf(DemoClips.sintel.messageId), restarted)
        assertEquals(2, played)
    }

    @Test
    fun `a clip's page with no demo download offers Download`() {
        page(null)
        assertTrue(rule.onAllNodes(shows(L.gridDownload)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `the Downloads title is drawn in the text colour, never the default black`() {
        var ink = Color.Unspecified
        rule.setContent {
            TMPlayerTheme {
                ink = Tone.text
                Box(Modifier.fillMaxSize().background(Tone.background)) { DemoDownloadsScreen(onPlay = {}, onBack = {}) }
            }
        }
        rule.waitForIdle()
        val results = mutableListOf<TextLayoutResult>()
        rule.onAllNodes(hasText(L.downloadsTitle)).fetchSemanticsNodes().first().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val colour = results.first().layoutInput.style.color
        assertNotEquals(Color.Unspecified, colour)
        assertEquals(ink, colour)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `empty Downloads on a television has the remote on a button`() {
        com.tmplayer.data.FormFactor.override(true)
        try {
            rule.setContent {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) { DemoDownloadsScreen(onPlay = {}, onBack = {}) }
                }
            }
            val root = rule.activity.window.decorView.parent
            for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                    root, method,
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
                )
            }
            rule.waitForIdle()
            val held = rule.onAllNodes(androidx.compose.ui.test.isFocused() and hasText(L.browseGoToChats)).fetchSemanticsNodes()
            assertEquals("the button has the remote", 1, held.size)
        } finally {
            com.tmplayer.data.FormFactor.override(false)
        }
    }

    @Test
    fun `Settings, Account says Leaves the demo once`() {
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(
                        chats = emptyList(),
                        onLoggedOut = {},
                        accountFolders = emptyList(),
                        demo = DemoSettings(onSignIn = {}, credits = "credit"),
                    )
                }
            }
        }
        rule.waitForIdle()
        // To the Account page, where the Sign in row has the remote (the strip would say its detail again).
        rule.onNodeWithTag(railTag(SettingsPage.Accounts)).performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasText(L.demoSignInRow) and hasClickAction())[0].requestFocus()
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodes(hasText(L.demoSignInRowDetail)).fetchSemanticsNodes().size)
    }

    private fun chatsTab(inDemo: Boolean) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (inDemo) assertTrue(runBlocking { DemoSession.enter(context) })
        val pictures = DemoPictures.reader(rule.activity)
        val library = DemoLibrary(pictures)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    DemoShell(library, pictures, DemoActions(play = {}, download = {}, leave = {}))
                }
            }
        }
        repeat(6) { Thread.sleep(100); rule.waitForIdle() }
        rule.onAllNodes(hasText(L.browseTabChats)).fetchSemanticsNodes().ifEmpty { error("no Chats tab") }
        rule.onAllNodes(hasText(L.browseTabChats))[0].performClick()
        repeat(4) { Thread.sleep(100); rule.waitForIdle() }
    }

    @Test
    fun `the Chats tab has no add-contact icon in the demo`() {
        chatsTab(inDemo = true)
        assertTrue(rule.onAllNodes(hasContentDescription(L.pickerChooseChats)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the Chats tab keeps the add-contact icon outside the demo`() {
        chatsTab(inDemo = false)
        assertTrue(rule.onAllNodes(hasContentDescription(L.pickerChooseChats)).fetchSemanticsNodes().isNotEmpty())
    }
}
