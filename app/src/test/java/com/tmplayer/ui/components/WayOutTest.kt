package com.tmplayer.ui.components

import org.robolectric.util.ReflectionHelpers
import org.robolectric.shadows.ShadowDialog
import com.tmplayer.ui.browse.COPY_DETAILS_TAG
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.input.key.Key
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.player.CopiesSheet
import com.tmplayer.ui.browse.CopyDetails
import com.tmplayer.ui.browse.CopyDetailsSheet
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every sheet and dialog has a way out on screen (CB-1): the phone's full screen pickers, the
 * player's copies switcher among them, the floating panel a picker without a Close of its own used
 * to be, and the phone's bottom sheet. Pictures go to `CB_SHOTS_DIR`.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
class WayOutTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var closed = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        Motion.reduced = true
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) { TMPlayerTheme { content() } }
        }
        rule.waitForIdle()
    }

    private fun copy(id: Long, name: String) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 812L * 1024 * 1024, durationSec = 3_000,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private val copies = listOf(copy(1, "Harbour Lights 1080p"), copy(2, "Harbour Lights 720p"))

    private fun press(name: String) {
        val button = rule.onNodeWithTag(CLOSE_BUTTON_TAG)
        button.assertIsDisplayed()
        shot(name)
        button.performClick()
        rule.waitForIdle()
        assertEquals(1, closed)
    }

    private fun shot(name: String) {
        val dir = System.getenv("CB_SHOTS_DIR") ?: "../build/device-test/way-out"
        val roots = rule.onAllNodes(isDialog())
        val bitmap = if (roots.fetchSemanticsNodes().isEmpty()) return else roots[0].captureToImage().asAndroidBitmap()
        val file = File(dir, "$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theCopiesSwitcherHasCloseOnAPhone() {
        show { CopiesSheet(copies, "7:1", chatOf = { "" }, onPick = {}, onClose = { closed++ }) }
        press("phone-copies")
    }

    @Test
    fun theCopiesSwitcherHasCloseAtTheLargestFont() {
        show(2f) { CopiesSheet(copies, "7:1", chatOf = { "" }, onPick = {}, onClose = { closed++ }) }
        press("phone-copies-font2")
    }

    @Test
    fun theCopiesSwitcherHasCloseAtALargeFont() {
        show(1.3f) { CopiesSheet(copies, "7:1", chatOf = { "" }, onPick = {}, onClose = { closed++ }) }
        press("phone-copies-font13")
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w360dp-h740dp-port-night-xhdpi")
    fun theCopiesSwitcherHasCloseRightToLeft() {
        show { CopiesSheet(copies, "7:1", chatOf = { "" }, onPick = {}, onClose = { closed++ }) }
        press("phone-copies-rtl")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun aTelevisionListPickerHasThePill() {
        FormFactor.override(true)
        show(1.3f) {
            ChoiceSheet(title = "Add to a list", onDismiss = { closed++ }) {
                TvChoiceRow(title = "Weekend series", selected = true, onClick = {})
                TvChoiceRow(title = "Travel clips", selected = false, onClick = {})
            }
        }
        press("tv-picker-font13")
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w960dp-h540dp-land-television-night-xhdpi")
    fun aTelevisionDetailsSheetHasThePill() {
        FormFactor.override(true)
        show {
            CopyDetailsSheet(
                CopyDetails("Harbour Lights 1080p", null, listOf("Size" to "812 MB", "Chat" to "Weekend series", "Length" to "50:00")),
                onClose = { closed++ },
            )
        }
        press("tv-details-rtl")
    }

    @Test
    fun aPickerGivenNoCloseStillHasOne() {
        show { ChoiceSheet(title = "Add to a list", onDismiss = { closed++ }) { Text("A line") } }
        press("phone-picker")
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Test
    fun thePhoneSheetHasCloseInItsHandleRow() {
        show { PhoneSheet(onDismissRequest = { closed++ }) { Text("A line") } }
        press("phone-sheet")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun aTelevisionPickerHasThePill() {
        FormFactor.override(true)
        show { CopiesSheet(copies, "7:1", chatOf = { "" }, onPick = {}, onClose = { closed++ }) }
        press("tv-copies")
    }

    /** A window opened by a tap is in touch mode, where nothing takes focus: the remote's first press ends that. */
    private fun remote() {
        val window = checkNotNull(ShadowDialog.getLatestDialog()?.window).decorView.parent
        rule.runOnUiThread {
            ReflectionHelpers.callInstanceMethod<Any>(window, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
            ReflectionHelpers.callInstanceMethod<Any>(window, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    /** Walks Down until the remote stands on Close, then OK. */
    private fun walkToClose() {
        repeat(12) {
            if (runCatching { rule.onNodeWithTag(CLOSE_BUTTON_TAG).assertIsFocused() }.isSuccess) return@repeat
            press(Key.DirectionDown)
        }
        rule.onNodeWithTag(CLOSE_BUTTON_TAG).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(1, closed)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun aRemoteReachesCloseInTheCopies() {
        FormFactor.override(true)
        show { CopiesSheet(copies, "7:1", chatOf = { "" }, onPick = {}, onClose = { closed++ }) }
        remote()
        walkToClose()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun aLongDetailsCardOpensAtTheNameAndTheRemoteMovesItsWords() {
        FormFactor.override(true)
        val caption = (1..80).joinToString("\n") { "Line $it of the caption" }
        show {
            CopyDetailsSheet(
                CopyDetails("Harbour Lights 1080p", caption, listOf("Size" to "812 MB")),
                onClose = { closed++ },
            )
        }
        remote()
        rule.onNodeWithTag(COPY_DETAILS_TAG).assertIsDisplayed()
        rule.onNodeWithText("812 MB").assertIsNotDisplayed()
        rule.onNodeWithTag(CLOSE_BUTTON_TAG).assertIsFocused()
        repeat(20) { press(Key.DirectionDown) }
        rule.onNodeWithText("812 MB").assertIsDisplayed()
        repeat(20) { press(Key.DirectionUp) }
        rule.onNodeWithTag(COPY_DETAILS_TAG).assertIsDisplayed()
        press(Key.DirectionCenter)
        assertEquals(1, closed)
    }
}
