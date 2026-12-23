package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderGlyph
import com.tmplayer.data.FolderHue
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarks
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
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

/** Folder marks on Home's tiles and the Change icon grid under a remote, with their pictures. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class FolderIconTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private val glyphs = ArrayList<FolderGlyph>()
    private val hues = ArrayList<FolderHue>()
    private var automatic = 0
    private var mark by mutableStateOf(FolderMark(FolderGlyph.WORK, FolderHue.BLUE))

    private fun window() {
        val root = rule.activity.window.decorView.parent
        for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                root, method,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
            )
        }
    }

    private fun picker(tv: Boolean) {
        FormFactor.override(tv)
        if (tv) {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
            window()
        }
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Surface(Modifier.fillMaxSize(), color = Tone.surface) {
                    FolderIconPicker("Work", mark, onGlyph = { glyphs.add(it) }, onHue = { hues.add(it) }, onAutomatic = { automatic++ }, onDone = {})
                }
            }
        }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun at(name: String) {
        rule.onNodeWithContentDescription(name).assertIsFocused()
    }

    @Test
    fun `the remote starts on the glyph in use and walks cell by cell to the colours and Automatic`() {
        picker(tv = true)
        at("Work")
        press(Key.DirectionLeft)
        // The first cell of the second row: the edge holds.
        at("Work")
        press(Key.DirectionRight)
        at("Study")
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        at("Orange")
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        rule.onNodeWithText("Automatic").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf(FolderGlyph.STUDY), glyphs)
        assertEquals(listOf(FolderHue.ORANGE), hues)
        assertEquals(1, automatic)
        save("tv-change-icon")
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun `the phone's picker`() {
        picker(tv = false)
        save("phone-change-icon")
    }

    private val names = listOf("Work", "Family", "Study", "Clips", "Travel", "Movie", "Movies", "movies ", "My movies", "Zq", "🎬 Reels", "Kids")

    private fun tiles(tv: Boolean, dark: Boolean, file: String) {
        FormFactor.override(tv)
        val folders = names.mapIndexed { i, name -> ChatFolderSummary(i + 2, name) }
        val marks = FolderMarks.of(folders)
        val width = if (tv) 144.dp else 112.dp
        rule.setContent {
            TmMaterialTheme(dark = dark) {
                Box(Modifier.fillMaxSize().background(Tone.background).padding(if (tv) 24.dp else 8.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        folders.chunked(if (tv) 6 else 3).forEachIndexed { row, line ->
                            Row {
                                line.forEachIndexed { i, folder ->
                                    // The first stands as the remote leaves it on a television.
                                    val lit = tv && row == 0 && i == 0
                                    HomeFolderTile(folder, marks.getValue(folder.id), width, focused = if (tv) mutableStateOf(lit) else null)
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        save(file)
    }

    @Test
    fun `tiles on a television`() = tiles(tv = true, dark = true, file = "tv-folder-tiles")

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun `tiles on a phone`() = tiles(tv = false, dark = true, file = "phone-folder-tiles")

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun `tiles on a phone in the light theme`() = tiles(tv = false, dark = false, file = "phone-folder-tiles-light")

    private fun save(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val dirs = listOfNotNull(
            File("../build/device-test/review").absoluteFile,
            System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File),
        )
        for (dir in dirs) {
            val file = dir.apply { mkdirs() }.resolve("$name.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(file.length() > 500)
        }
    }
}
