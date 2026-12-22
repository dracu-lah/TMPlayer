package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/** Home's row menu: Remove from Home and its Undo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class HomeEditTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val dir: File = Files.createTempDirectory("home-edit").toFile()
    private val settings by lazy { SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))) }
    private val channels = listOf("Garden Notes", "Harbour Diaries with a very long name that wraps", "Bread Lab", "Night Sky")
        .mapIndexed { i, name -> ChatSummary(i + 1L, name, miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel) }

    @After
    fun tearDown() {
        FormFactor.override(false)
        dir.deleteRecursively()
    }

    private val edit = arrayOfNulls<HomeEdit>(1)

    /** False leaves the name field out: see the channels editor test. */
    private var nameField = true

    private fun show(tv: Boolean, rows: List<HomeRow>, layout: HomeLayout = HomeLayout(), carousel: Boolean = false,
        offline: com.tmplayer.data.OfflineHome = com.tmplayer.data.OfflineHome.Online) {
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Surface(Modifier.fillMaxSize().background(Tone.background), color = Tone.background) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalOfflineHome provides offline,
                        LocalHomeNameField provides { value, change, hint, done -> if (nameField) com.tmplayer.ui.components.SheetTextField(value, change, hint, done) },
                    ) {
                    HomeEditHost(settings, channels, layout, onEditHome = {}, undoToast = null, remote = tv) {
                        edit[0] = LocalHomeEdit.current
                        Box(Modifier.fillMaxSize()) {
                            HomePane(
                                rows = rows,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                art = emptyMap(),
                                chatTitle = { "Clips" },
                                start = if (tv) 48.dp else 16.dp,
                                end = if (tv) 48.dp else 16.dp,
                                bottom = 0.dp,
                                onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> },
                                onSeeContinue = {}, onOpenChat = {},
                                carouselOn = carousel,
                                allOff = rows.isEmpty(),
                                rowsReady = true,
                                layout = layout,
                            )
                        }
                    }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private val row = listOf<HomeRow>(HomeRow.MyChannels(channels))

    /** A window the remote works in: out of touch mode and holding focus, as on a television. */
    private fun remoteWindow(view: Any) {
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            view, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            view, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun off() = runBlocking { settings.homeLayout.first().off }

    @Test
    fun `remove from Home switches the row off and Undo puts it back`() {
        show(tv = true, rows = row)
        rule.runOnIdle { edit[0]!!.open("my-channels", "My channels") }
        rule.onNodeWithText("Remove from Home").performClick()
        rule.waitUntil { off() == setOf("my-channels") }
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil { off().isEmpty() }
        assertEquals(emptySet<String>(), off())
    }

    @Test
    fun `a television's hold menu takes the row off, with Undo`() {
        show(tv = true, rows = row)
        rule.runOnIdle { HomeRowAsk.remove = HomeRowTarget("chat-7", "Garden Notes") }
        rule.waitUntil { off() == setOf("chat-7") }
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil { off().isEmpty() }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the channels editor opens on Done and the remote walks up into the list`() {
        // Without the name field: a text field here never lets Robolectric's clock settle.
        nameField = false
        show(tv = true, rows = row)
        // A television is never in touch mode, and a button takes no focus in it.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        rule.runOnIdle { edit[0]!!.channels = true }
        rule.waitForIdle()
        remoteWindow(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.parent)
        rule.waitForIdle()
        rule.onNodeWithText("Done").assertIsFocused()
        rule.onNodeWithText("Done").performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText("Done").assertIsNotFocused()
        rule.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).assertExists()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a carousel moved below a row is where Back returns the remote`() {
        // Offline the hero is the first video on the phone, so no metadata answer is needed.
        val record = com.tmplayer.data.ResumeRecord(
            chatId = -1L, messageId = 1, fileId = 1, title = "Harbour Notes", chatTitle = "Clips", sizeBytes = 900_000_000,
            durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 1,
        )
        HomeFocusMemory.spot = null
        show(
            tv = true, rows = listOf(HomeRow.Continue(listOf(record), onPhone = true)),
            layout = HomeLayout(order = listOf("continue", "carousel")), carousel = true,
            offline = com.tmplayer.data.OfflineHome(true, downloads = listOf(record)),
        )
        val press = androidx.compose.ui.test.hasClickAction() and
            (androidx.compose.ui.test.hasText("Play") or androidx.compose.ui.test.hasText("Resume"))
        remoteWindow(rule.activity.window.decorView.parent)
        rule.onNode(press).requestFocus()
        rule.waitForIdle()
        assertEquals("featured", HomeFocusMemory.spot)
    }
}
