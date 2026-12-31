package com.tmplayer.ui.components

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.Translator
import com.tmplayer.player.CopiesSheet
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.COPY_PLAYING_TAG
import com.tmplayer.ui.browse.COPY_TAGS_INFO_TAG
import com.tmplayer.ui.browse.COPY_TAGS_PANEL_TAG
import com.tmplayer.ui.browse.VersionsPicker
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** "What the labels mean" behind the info icon of the player's copies sheet, on a phone and on a television. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
class CopyTagsInfoTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val s get() = Translator.english()
    private var closed = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun copy(id: Long, name: String) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = id * 812L * 1024 * 1024, durationSec = 3_000,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = name,
    )

    private val labelled = listOf(copy(1, "Harbour.Lights.1080p.WEB-DL.HEVC.mkv"), copy(2, "Harbour.Lights.720p.HDRip.mkv"))
    private val plain = listOf(copy(1, "Harbour Lights 1080p"), copy(2, "Harbour Lights 720p"))

    private fun show(copies: List<MediaItem>) {
        Motion.reduced = true
        rule.setContent { TMPlayerTheme { CopiesSheet(copies, "7:1", chatOf = { "" }, onPick = {}, onClose = { closed++ }) } }
        rule.waitForIdle()
    }

    private fun exists(tag: String) = rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    /** Back on the window in front, as the system delivers it. */
    private fun back() {
        val view = ShadowDialog.getLatestDialog().window!!.decorView
        val now = SystemClock.uptimeMillis()
        rule.runOnUiThread {
            view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
            view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onAllNodes(isFocused())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun aPhoneHidesTheMeaningsBehindTheNamedIcon() {
        show(labelled)
        rule.onNodeWithText(s.detailCopyTagWebDl).assertDoesNotExist()
        val icon = rule.onNodeWithTag(COPY_TAGS_INFO_TAG)
        icon.assertIsDisplayed().assertContentDescriptionEquals(s.detailCopyTagsHeading)
        icon.performClick()
        rule.waitForIdle()
        rule.onNodeWithText(s.detailCopyTagWebDl).assertIsDisplayed()
        rule.onNodeWithText(s.detailCopyTagHevc).assertIsDisplayed()
        back()
        assertEquals(false, exists(COPY_TAGS_PANEL_TAG))
        assertEquals("Back closes only the meanings", 0, closed)
    }

    @Test
    fun theSheetHasNoAudioRow() {
        show(labelled)
        rule.onNodeWithText(s.playerAudio).assertDoesNotExist()
    }

    @Test
    fun noLabelsNoIcon() {
        show(plain)
        assertEquals(false, exists(COPY_TAGS_INFO_TAG))
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theRemoteReachesTheIconAndComesBackToIt() {
        FormFactor.override(true)
        // A television is never in touch mode, where nothing clickable takes focus.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show(labelled)
        // Opening leaves the icon alone: the remote starts on the copy playing, as before.
        rule.onNodeWithTag(COPY_TAGS_INFO_TAG).assertIsNotFocused()
        rule.onNodeWithTag(COPY_PLAYING_TAG).assertIsFocused()
        var steps = 0
        while (steps++ < 8 && rule.onAllNodes(isFocused() and androidx.compose.ui.test.hasTestTag(CLOSE_BUTTON_TAG)).fetchSemanticsNodes().isEmpty()) {
            press(Key.DirectionDown)
        }
        press(Key.DirectionLeft)
        rule.onNodeWithTag(COPY_TAGS_INFO_TAG).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(true, exists(COPY_TAGS_PANEL_TAG))
        rule.onNodeWithText(s.detailCopyTagWebDl).assertIsDisplayed()
        back()
        assertEquals(false, exists(COPY_TAGS_PANEL_TAG))
        rule.onNodeWithTag(COPY_TAGS_INFO_TAG).assertIsFocused()
        assertEquals(0, closed)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theVersionsPageReachesTheIconUnderItsList() {
        FormFactor.override(true)
        Motion.reduced = true
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val episode = labelled.first().copy(versions = labelled)
        rule.setContent { TMPlayerTheme { VersionsPicker(item = episode, onDismiss = { closed++ }, onPick = {}) } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithTag(COPY_PLAYING_TAG).assertIsFocused()
        var steps = 0
        while (steps++ < 8 && rule.onAllNodes(isFocused() and androidx.compose.ui.test.hasTestTag(CLOSE_BUTTON_TAG)).fetchSemanticsNodes().isEmpty()) {
            press(Key.DirectionDown)
        }
        press(Key.DirectionLeft)
        rule.onNodeWithTag(COPY_TAGS_INFO_TAG).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(true, exists(COPY_TAGS_PANEL_TAG))
        back()
        assertEquals(false, exists(COPY_TAGS_PANEL_TAG))
        rule.onNodeWithTag(COPY_TAGS_INFO_TAG).assertIsFocused()
        assertEquals("Back closes only the meanings", 0, closed)
    }

    @Test
    @Config(qualifiers = "de-rDE-w320dp-h640dp-port-night-xhdpi")
    fun aSmallPhoneAtTheLargestFontPutsTheButtonsUnderTheTitle() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        rule.activityRule.scenario.recreate()
        Motion.reduced = true
        rule.activityRule.scenario.onActivity { activity ->
            activity.setContentView(
                ComposeView(activity).apply {
                    setContent { TMPlayerTheme { CopiesSheet(labelled, "7:1", chatOf = { "" }, onPick = {}, onClose = {}) } }
                },
            )
        }
        rule.waitForIdle()
        val title = rule.onNodeWithText("2 Versionen").getUnclippedBoundsInRoot()
        val icon = rule.onNodeWithTag(COPY_TAGS_INFO_TAG).getUnclippedBoundsInRoot()
        assertTrue("$icon under $title", icon.top >= title.bottom)
    }
}
