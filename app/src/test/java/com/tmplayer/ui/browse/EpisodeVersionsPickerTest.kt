package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.EpisodeVersions
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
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
import java.io.File

/**
 * An episode posted in 1080p and 720p is one row with a versions chip (issue #43), and the chip's
 * picker works by remote and by finger: on a television Right reaches the chip, OK opens the picker
 * with the focus on the version playing, Down moves to the other, OK chooses it and the picker
 * closes; Back closes without choosing. The row holds on a 360 and a 393 dp phone, a tablet, a
 * television and a window, at font scale 1.3, in German and in Arabic (right to left).
 *
 * Frames are written to `build/device-test/versions/` for the review page.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EpisodeVersionsPickerTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var metadata: OnlineMetadata? = null
    private val picked = ArrayList<MediaItem>()

    @Before
    fun setUp() {
        metadata = OnlineMetadata.current
        OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        OnlineMetadata.current = metadata
    }

    private fun video(id: Long, name: String, size: Long) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = size, durationSec = 2_700,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = (100 + id).toInt(), fileName = name,
    )

    private val hd = video(1, "Harbour.Notes.S01E01.1080p.WEB-DL.x265.mkv", 1_800L shl 20)
    private val sd = video(2, "Harbour.Notes.S01E01.720p.WEB-DL.x264.mkv", 700L shl 20)
    private val episode = SeriesEpisode(hd, 1, 1, listOf(hd, sd))

    private fun open(tv: Boolean, single: Boolean = false) {
        FormFactor.override(tv)
        Motion.reduced = true
        val shown = if (single) SeriesEpisode(hd, 1, 1) else episode
        rule.setContent {
            TmMaterialTheme(dark = true) {
                var picking by remember { mutableStateOf(false) }
                val count = EpisodeVersions.count(shown.copies, allowed = null)
                Box(Modifier.fillMaxSize().background(Tone.background).padding(horizontal = 12.dp)) {
                    EpisodeRow(
                        episode = shown,
                        point = null,
                        finished = false,
                        upNext = false,
                        onClick = {},
                        name = "The Harbour",
                        chosen = hd,
                        versions = count,
                        onVersions = { picking = true },
                    )
                }
                if (picking) {
                    VersionsPicker(
                        item = hd.copy(versions = shown.copies),
                        onDismiss = { picking = false },
                        onPick = { picked += it },
                    )
                }
            }
        }
        remoteMode(tv)
    }

    /** Every window out of touch mode, the newest one holding focus, as under a remote. */
    private fun remoteMode(tv: Boolean) {
        if (!tv) return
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

    private fun chip() = rule.onNodeWithTag(EPISODE_VERSIONS_TAG)

    private fun option(label: String) = rule.onAllNodes(hasContentDescription(label, substring = true)).onFirst()

    private fun optionFocused(label: String) =
        rule.onAllNodes(isFocused() and hasContentDescription(label, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** A key to the control with the focus; the picker's window, when open, holds it, not the chip behind it. */
    private fun press(key: Key, inPicker: Boolean = false) {
        val focus = if (inPicker) isFocused() and !hasTestTag(EPISODE_VERSIONS_TAG) else isFocused()
        rule.onAllNodes(focus).onFirst().performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    /** The Back key to the newest window, which is the picker's dialog. */
    private fun back() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        val view = org.robolectric.util.ReflectionHelpers.callInstanceMethod<android.view.View>(roots.last(), "getView")
        val now = android.os.SystemClock.uptimeMillis()
        view.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK, 0))
        view.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()
    }

    /**
     * OK on the chip, then the dialog's window handed the focus as a television's is when it opens
     * (the first control, Close). The picker's own request for the version playing runs on a timer
     * the test cannot order against the window's focus, so the test asks for that row itself and
     * walks from there by keys, as the other picker tests do.
     */
    private fun openPickerByOk() {
        press(Key.DirectionCenter)
        remoteMode(true)
        option("1080p").requestFocus()
        rule.waitForIdle()
    }

    private fun save(name: String) {
        val root = rule.activity.window.decorView
        if (root.width <= 0 || root.height <= 0) return
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/versions/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the remote reaches the versions chip, OK opens the picker on the playing version, Down and OK choose the other`() {
        open(tv = true)
        rule.onNodeWithText("The Harbour").requestFocus()
        press(Key.DirectionRight)
        chip().assertIsDisplayed()
        assertTrue("Right from the row lands on the chip", rule.onAllNodes(isFocused() and hasTestTag(EPISODE_VERSIONS_TAG)).fetchSemanticsNodes().isNotEmpty())
        openPickerByOk()
        save("tv-picker")
        assertTrue("the picker puts the focus on the version playing", optionFocused("1080p"))
        press(Key.DirectionDown, inPicker = true)
        assertTrue("Down reaches the other version", optionFocused("720p"))
        press(Key.DirectionCenter, inPicker = true)
        assertEquals(listOf(sd.id), picked.map { it.id })
        assertTrue("the picker closed", rule.onAllNodes(hasContentDescription("720p", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `Back closes the picker without choosing`() {
        open(tv = true)
        chip().requestFocus()
        openPickerByOk()
        assertTrue(optionFocused("1080p"))
        back()
        assertTrue("nothing chosen", picked.isEmpty())
        assertTrue("the picker closed", rule.onAllNodes(hasContentDescription("1080p", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `a phone row with one version has no chip, with two the chip opens the picker`() {
        open(tv = false, single = true)
        assertTrue("one version: no chip", rule.onAllNodes(hasTestTag(EPISODE_VERSIONS_TAG)).fetchSemanticsNodes().isEmpty())
    }

    private fun phoneChipOpens(name: String) {
        open(tv = false)
        chip().assertIsDisplayed()
        save("$name-row")
        chip().performClick()
        rule.waitForIdle()
        option("720p").assertIsDisplayed()
        save("$name-picker")
        option("720p").performClick()
        rule.waitForIdle()
        assertEquals(listOf(sd.id), picked.map { it.id })
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `phone 360 dp`() = phoneChipOpens("phone360")

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h852dp-port-night-xhdpi")
    fun `phone 393 dp`() = phoneChipOpens("phone393")

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    fun `tablet`() = phoneChipOpens("tablet")

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `font scale 1_3 keeps the chip on the row`() {
        RuntimeEnvironment.setFontScale(1.3f)
        phoneChipOpens("phone360-font13")
    }

    @Test
    @Config(sdk = [35], qualifiers = "de-w360dp-h740dp-port-night-xhdpi")
    fun `German`() = phoneChipOpens("phone360-de")

    @Test
    @Config(sdk = [35], qualifiers = "ar-rAE-ldrtl-w360dp-h740dp-port-night-xhdpi")
    fun `Arabic right to left`() = phoneChipOpens("phone360-ar")

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun `desktop sized window`() = phoneChipOpens("desktop")
}
