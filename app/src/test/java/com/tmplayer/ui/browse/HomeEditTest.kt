package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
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
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        HomeChannelOrder.ids = emptyList()
        HomeRowAsk.focused = null
        HomeRowAsk.remove = null
        folders(emptyList())
        dir.deleteRecursively()
    }

    private val edit = arrayOfNulls<HomeEdit>(1)

    /** False leaves the name field out: see the channels editor test. */
    private var nameField = true

    private fun show(tv: Boolean, rows: List<HomeRow>, layout: HomeLayout = HomeLayout(), carousel: Boolean = false,
        offline: com.tmplayer.data.OfflineHome = com.tmplayer.data.OfflineHome.Online) {
        FormFactor.override(tv)
        shownRows = rows
        rule.setContent {
            TmMaterialTheme(dark = true) {
                accent = Tone.accent
                Surface(Modifier.fillMaxSize().background(Tone.background), color = Tone.background) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalOfflineHome provides offline,
                    ) {
                    com.tmplayer.ui.components.TvHomeNameField {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalHomeNameField provides { value, change, hint, done -> if (nameField) com.tmplayer.ui.components.SheetTextField(value, change, hint, done) },
                    ) {
                    HomeEditHost(settings, channels, layout, onEditHome = {}, undoToast = null, remote = tv) {
                        edit[0] = LocalHomeEdit.current
                        Box(Modifier.fillMaxSize()) {
                            HomePane(
                                rows = shownRows,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                art = emptyMap(),
                                chatTitle = { "Clips" },
                                start = if (tv) 48.dp else 16.dp,
                                end = if (tv) 48.dp else 16.dp,
                                bottom = 0.dp,
                                onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> },
                                onSeeContinue = {}, onOpenChat = {},
                                carouselOn = carousel,
                                allOff = shownRows.isEmpty(),
                                rowsReady = true,
                                layout = layout,
                            )
                        }
                    }
                    }
                    }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    /** The theme's accent, which a focus ring is drawn in. */
    private var accent = androidx.compose.ui.graphics.Color.Unspecified

    /** What Home shows, for a test that changes it under an open window. */
    private var shownRows by androidx.compose.runtime.mutableStateOf<List<HomeRow>>(emptyList())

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
    fun `a folder's menu changes its icon, and Automatic takes the choice off`() {
        val folders = listOf(com.tmplayer.data.ChatFolderSummary(2, "Work"), com.tmplayer.data.ChatFolderSummary(3, "Study"))
        show(tv = true, rows = listOf(HomeRow.Folders(folders)))
        rule.runOnIdle { edit[0]!!.openFolder("folders", "Folders", folders.first(), folders) }
        rule.onNodeWithText("Change icon").performClick()
        rule.onNodeWithContentDescription("Cat", useUnmergedTree = false).assertDoesNotExist()
        rule.onNodeWithContentDescription("Music").performClick()
        rule.waitUntil { marks()[2]?.glyph == com.tmplayer.data.FolderGlyph.MUSIC }
        rule.onNodeWithText("Automatic").performClick()
        rule.waitUntil { marks().isEmpty() }
    }

    private fun marks() = runBlocking { settings.homeLayout.first().folderMarks }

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

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television's channel tile draws no outline under the remote, and has no border layer`() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show(tv = true, rows = row)
        remoteWindow(rule.activity.window.decorView.parent)
        rule.waitForIdle()
        val tile = rule.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Garden Notes"))
        // The other tile takes the remote first, so this one is seen without it whatever Home did.
        val other = rule.onNode(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("Bread Lab"))
        other.requestFocus()
        rule.waitForIdle()
        // The middle of the tile's start edge, where a ring would run and no picture or name stands.
        fun edge() = tile.captureToImage().toPixelMap().let { it[1, it.height / 2] }
        val bare = edge()
        tile.requestFocus()
        rule.waitForIdle()
        tile.assertIsFocused()
        // It grows and its name lights instead (HomeFoldersRowTest); no accent is drawn round it.
        assertTrue(edge().toArgb() != accent.toArgb())
        other.requestFocus()
        rule.waitForIdle()
        assertEquals(bare.toArgb(), edge().toArgb())
        assertTrue(bare.toArgb() != accent.toArgb())
        val layers = tile.fetchSemanticsNode().layoutInfo.getModifierInfo().map { it.modifier.javaClass.simpleName }
        assertTrue("no border on the tile: $layers", layers.none { it.startsWith("Border") })
    }

    /** The OK of a hold that opened the window goes on repeating into it, then comes up. */
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the held OK that opened the row menu presses nothing, a fresh press does`() {
        show(tv = true, rows = row)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        rule.runOnIdle { edit[0]!!.open("my-channels", "My channels") }
        rule.waitForIdle()
        val window = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        remoteWindow(window.parent)
        rule.waitForIdle()
        rule.onNodeWithText("Remove from Home").assertIsFocused()
        fun ok(action: Int, repeat: Int) {
            rule.runOnIdle {
                window.dispatchKeyEvent(android.view.KeyEvent(0L, 0L, action, android.view.KeyEvent.KEYCODE_DPAD_CENTER, repeat))
            }
            rule.waitForIdle()
        }
        ok(android.view.KeyEvent.ACTION_DOWN, 1)
        ok(android.view.KeyEvent.ACTION_DOWN, 2)
        ok(android.view.KeyEvent.ACTION_UP, 0)
        rule.onNodeWithText("Remove from Home").assertIsFocused()
        assertEquals(emptySet<String>(), off())
        ok(android.view.KeyEvent.ACTION_DOWN, 0)
        ok(android.view.KeyEvent.ACTION_UP, 0)
        rule.waitUntil { off() == setOf("my-channels") }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `closing the channels editor puts the remote back though its tile is gone`() {
        nameField = false
        HomeFocusMemory.spot = null
        // A row above, where a remote left to itself would land.
        val record = com.tmplayer.data.ResumeRecord(
            chatId = -1L, messageId = 1, fileId = 1, title = "Harbour Notes", chatTitle = "Clips", sizeBytes = 900_000_000,
            durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 1,
        )
        val above = HomeRow.Continue(listOf(record))
        show(tv = true, rows = listOf(above) + row)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        remoteWindow(rule.activity.window.decorView.parent)
        rule.onNodeWithText("Bread Lab").requestFocus()
        rule.waitForIdle()
        rule.runOnIdle { edit[0]!!.channels = true }
        rule.waitForIdle()
        rule.runOnIdle { shownRows = listOf(above, HomeRow.MyChannels(channels.filterNot { it.title == "Bread Lab" })) }
        rule.waitForIdle()
        remoteWindow(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.parent)
        rule.onNodeWithText("Done").performClick()
        rule.waitForIdle()
        remoteWindow(rule.activity.window.decorView.parent)
        rule.waitForIdle()
        rule.onNode(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Garden Notes")).assertExists()
    }

    @Test
    fun `the offline on-this-phone row has no Remove from Home`() {
        show(tv = true, rows = row)
        rule.runOnIdle { edit[0]!!.open(ON_PHONE_KEY, "On this phone") }
        rule.waitForIdle()
        rule.onNodeWithText("Remove from Home").assertDoesNotExist()
        rule.onNode(androidx.compose.ui.test.hasText("Edit Home") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).assertExists()
    }

    @Test
    fun `Edit Home lists the channels in the order Home draws them`() {
        FormFactor.override(false)
        HomeChannelOrder.ids = listOf(3L, 1L, 4L, 2L)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                // Without the name field, which never lets Robolectric's clock settle.
                androidx.compose.runtime.CompositionLocalProvider(LocalHomeNameField provides { _, _, _, _ -> }) {
                    HomeChannelsSetting(settings, channels, HomeLayout(), remote = false)
                }
            }
        }
        rule.onNodeWithText("Choose channels").performClick()
        rule.waitForIdle()
        val tops = listOf("Bread Lab", "Garden Notes", "Night Sky").map { rule.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals(tops.sorted(), tops)
    }

    private val woodwork = com.tmplayer.data.ChatFolderSummary(2, "Woodwork")
    private val folderRows = listOf<HomeRow>(
        HomeRow.Folders(listOf(woodwork, com.tmplayer.data.ChatFolderSummary(3, "Recipes"))),
        HomeRow.FolderVideos(2, "Woodwork", "Woodwork", emptyList(), loaded = false, chatIds = listOf(1L)),
    )

    private fun folders(list: List<com.tmplayer.data.ChatFolderSummary>) {
        org.robolectric.util.ReflectionHelpers.getField<kotlinx.coroutines.flow.MutableStateFlow<List<com.tmplayer.data.ChatFolderSummary>>>(
            com.tmplayer.data.Td, "_folders",
        ).value = list
    }

    private fun folderMenu(tv: Boolean, name: String) {
        folders((folderRows[0] as HomeRow.Folders).folders)
        show(tv, folderRows, HomeLayout(folders = listOf(2)))
        shoot("$name-row")
        rule.runOnUiThread { edit[0]!!.openFolder("folders", "Folders", woodwork, listOf(woodwork)) }
        rule.waitForIdle()
        for (line in listOf("Remove from Home", "Choose chats", "Open TMPlayer here", "Hide folder", "Change icon")) {
            rule.onNodeWithText(line).assertExists()
        }
        shoot("$name-menu")
    }

    private fun shoot(name: String) {
        // A menu or dialog is a window of its own: every window gets a picture.
        val roots = rule.onAllNodes(androidx.compose.ui.test.isRoot())
        val dir = File("../build/device-test/review").absoluteFile.apply { mkdirs() }
        repeat(roots.fetchSemanticsNodes().size) { i ->
            val bitmap = roots[i].captureToImage().asAndroidBitmap()
            dir.resolve("$name-$i.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun `a folder tile's menu hides the folder and gives it back`() {
        folderMenu(tv = false, "phone-folder-hold")
        // The lock is read first: without a PIN the line acts at once.
        rule.waitUntil(5_000) { runBlocking { settings.appLock.first() }.pinSet.not() }
        rule.onNodeWithText("Hide folder").performClick()
        rule.waitForIdle()
        rule.waitUntil(5_000) { runBlocking { settings.homeLayout.first() }.hidden == setOf(2) }
        rule.onNodeWithText("Woodwork is hidden").assertExists()
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5_000) { runBlocking { settings.homeLayout.first() }.hidden.isEmpty() }
    }

    @Test
    fun `the app's lock alone asks no PIN to hide a folder, the kids lock does`() {
        runBlocking { settings.setPin("1234") }
        folderMenu(tv = false, "phone-folder-hold-pin")
        rule.onNodeWithText("Open TMPlayer here").performClick()
        rule.waitUntil(5_000) { runBlocking { settings.homeLayout.first() }.openOn == 2 }
        runBlocking { settings.setKidsLock(true) }
        rule.runOnUiThread { edit[0]!!.openFolder("folders", "Folders", woodwork, listOf(woodwork)) }
        rule.waitForIdle()
        rule.onNodeWithText("Hide folder").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Woodwork is hidden").assertDoesNotExist()
        assertEquals(emptySet<Int>(), runBlocking { settings.homeLayout.first() }.hidden)
    }

    private fun emptyFolderAndOpenOn(name: String) {
        folders((folderRows[0] as HomeRow.Folders).folders)
        var none = ""
        rule.setContent {
            TmMaterialTheme(dark = true) {
                none = com.tmplayer.ui.i18n.LocalStrings.current.foldersNoVideos
                androidx.compose.material3.Surface { androidx.compose.foundation.layout.Column {
                    OpenOnSetting(settings, HomeLayout(openOn = 2), remote = false)
                    HomeFoldersDialog(settings, HomeLayout(folders = listOf(2)), remote = false) {}
                } }
            }
        }
        rule.runOnUiThread { HomeEmptyFolders.ids = setOf(2) }
        rule.waitForIdle()
        rule.onNodeWithText(none).assertExists()
        shoot("$name-empty")
        rule.runOnUiThread { HomeEmptyFolders.ids = emptySet() }
    }

    @Test
    fun `an added folder with no video says so`() = emptyFolderAndOpenOn("phone-folder")

    @Test
    fun `an added folder with no video says so at large text`() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        emptyFolderAndOpenOn("phone-folder-13")
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w393dp-h851dp-port-night-xhdpi")
    fun `the folder list right to left`() = emptyFolderAndOpenOn("rtl-folder")

    @Test
    fun `the Open on setting`() {
        folders((folderRows[0] as HomeRow.Folders).folders)
        rule.setContent { TmMaterialTheme(dark = true) { androidx.compose.material3.Surface { OpenOnSetting(settings, HomeLayout(openOn = 2), remote = false) } } }
        rule.onNodeWithText("Open on: Woodwork").assertExists()
        shoot("phone-open-on-setting")
        rule.onNodeWithText("Open on: Woodwork").performClick()
        rule.waitForIdle()
        shoot("phone-open-on-choices")
    }

    @Test
    fun `Open TMPlayer here is kept`() {
        folderMenu(tv = false, "phone-folder-hold-open")
        rule.onNodeWithText("Open TMPlayer here").performClick()
        rule.waitUntil(5_000) { runBlocking { settings.homeLayout.first() }.openOn == 2 }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the folder menu on a television`() = folderMenu(tv = true, "tv-folder-hold")

    @Test
    fun `the folder menu at large text`() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        folderMenu(tv = false, "phone-folder-hold-13")
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w393dp-h851dp-port-night-xhdpi")
    fun `the folder row and its mark right to left`() {
        folders((folderRows[0] as HomeRow.Folders).folders)
        show(false, folderRows, HomeLayout(folders = listOf(2)))
        shoot("rtl-folder-row")
    }
}
