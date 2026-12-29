package com.tmplayer.ui

import android.os.Looper
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.browse.FIX_CAPTION_TAG
import com.tmplayer.ui.browse.FIX_NAME_TAG
import com.tmplayer.ui.browse.FixVideoSheet
import com.tmplayer.ui.browse.FixVideoState
import com.tmplayer.ui.browse.rememberFixVideoState
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.SUBTITLE_QUERY_TAG
import com.tmplayer.ui.components.SUBTITLE_SEARCH_TAG
import com.tmplayer.ui.components.SubtitleQueryField
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * The TV keyboard that would not close (2026-12-29): on a television a field is closed until OK is
 * pressed on it, and Done, Back and leaving end the text input session, in the title sheet and in
 * the online subtitle search, both inside a dialog window. What this cannot prove is what a real
 * keyboard app does with Back: that needs the television.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvFieldKeyboardTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private val keyboard = FakeKeyboard()
    private val open = mutableStateOf(true)
    private var dismissed = 0
    private var saves = 0
    private var searches = 0
    private lateinit var state: FixVideoState

    private val item = MediaItem(
        chatId = -100L, messageId = 42, fileId = 42, title = "Night.Train.2019.mkv", sizeBytes = 1_000_000,
        durationSec = 5_400, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1,
        fileName = "Night.Train.2019.mkv", caption = "Dusk Road (2021)",
    )

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun takeKeys(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        val yes = ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true)
        // Android 11's takes the touch mode as a second word; later ones do not.
        if (android.os.Build.VERSION.SDK_INT > android.os.Build.VERSION_CODES.R) {
            ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", yes)
        } else {
            ReflectionHelpers.callInstanceMethod<Any>(
                root, "windowFocusChanged", yes,
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
        }
    }

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(true)
        rule.setContent { TmMaterialTheme(dark = true) { keyboard.Watch { if (open.value) content() } } }
        idle()
        takeKeys(rule.activity.window.decorView.parent)
        ShadowDialog.getLatestDialog()?.window?.decorView?.parent?.let { takeKeys(it) }
        idle()
    }

    private fun fixVideo() = show {
        state = rememberFixVideoState(item, null, null, false)
        FixVideoSheet(state, onSave = { saves++ }, onDismiss = { dismissed++ })
    }

    private fun subtitles() = show {
        ChoiceSheet(title = "Online", onDismiss = { dismissed++ }) {
            val query = androidx.compose.runtime.remember { mutableStateOf("batman") }
            SubtitleQueryField(query.value, { query.value = it }, "Title", "Search", onSearch = { searches++ })
            Text("Result", Modifier.testTag("result").clickable {})
        }
    }

    private fun field(tag: String): SemanticsNodeInteraction = rule.onNodeWithTag(tag)

    private fun focus(tag: String) {
        field(tag).performSemanticsAction(SemanticsActions.RequestFocus)
        idle()
        field(tag).assertIsFocused()
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun closed() {
        assertFalse("a text input session is still open", keyboard.up)
        assertFalse("a view is still a text editor", editorActive())
    }

    private fun opened(times: Int) {
        assertEquals(times, keyboard.opened)
        assertTrue(keyboard.up)
    }

    /** Back as Android 13 and newer deliver it: to the newest window's dispatcher, never as a key. */
    private fun backByDispatcher() {
        rule.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        idle()
    }

    /** Back as Android 12 and older deliver it: a key, offered before the keyboard first. */
    private fun backByKey() {
        rule.runOnUiThread {
            val decor = ShadowDialog.getLatestDialog().window!!.decorView
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = KeyEvent(action, KeyEvent.KEYCODE_BACK)
                if (!decor.dispatchKeyEventPreIme(event)) ShadowDialog.getLatestDialog().dispatchKeyEvent(event)
            }
        }
        idle()
    }

    @Test
    fun `focus alone opens no keyboard, OK does, and Done ends it on Save`() {
        fixVideo()
        focus(FIX_NAME_TAG)
        assertEquals(0, keyboard.opened)
        closed()
        press(Key.DirectionCenter)
        opened(1)
        assertTrue(editorActive())
        field(FIX_NAME_TAG).performTextInput(" two")
        idle()
        field(FIX_NAME_TAG).performImeAction()
        idle()
        closed()
        rule.onNode(hasText("Save") and hasClickAction()).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(1, saves)
        assertTrue(state.fix.name.contains("two"))
    }

    @Test
    fun `the release of OK without its press opens nothing`() {
        fixVideo()
        focus(FIX_NAME_TAG)
        // The test's key input refuses a release it never pressed, so the window is handed one.
        rule.runOnUiThread {
            ShadowDialog.getLatestDialog().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        }
        idle()
        assertEquals(0, keyboard.opened)
    }

    @Test
    fun `Back ends the session and stays on the field, the next Back leaves`() {
        fixVideo()
        focus(FIX_NAME_TAG)
        press(Key.DirectionCenter)
        backByDispatcher()
        closed()
        assertEquals(0, dismissed)
        field(FIX_NAME_TAG).assertIsFocused()
        backByDispatcher()
        assertEquals(1, dismissed)
    }

    @Test
    fun `the arrows end the session and leave the field`() {
        fixVideo()
        focus(FIX_NAME_TAG)
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        closed()
        assertFalse(field(FIX_NAME_TAG).fetchSemanticsNode().config[SemanticsProperties.Focused])
    }

    @Test
    fun `leaving the screen while typing ends the session`() {
        fixVideo()
        focus(FIX_NAME_TAG)
        press(Key.DirectionCenter)
        opened(1)
        rule.runOnUiThread { open.value = false }
        idle()
        assertFalse(keyboard.up)
    }

    @Test
    fun `a screen reader's click opens the field`() {
        fixVideo()
        field(FIX_NAME_TAG).performSemanticsAction(SemanticsActions.OnClick)
        idle()
        opened(1)
    }

    @Test
    fun `Use the caption opens no keyboard`() {
        fixVideo()
        rule.onNodeWithTag(FIX_CAPTION_TAG).performSemanticsAction(SemanticsActions.RequestFocus)
        idle()
        press(Key.DirectionCenter)
        assertEquals("Dusk Road (2021)", state.fix.name)
        assertEquals(0, keyboard.opened)
        rule.onNode(hasText("Automatic") and hasClickAction()).assertIsFocused()
    }

    @Test
    fun `subtitle search - focus alone opens nothing, Search ends the session on the button`() {
        subtitles()
        focus(SUBTITLE_QUERY_TAG)
        assertEquals(0, keyboard.opened)
        closed()
        press(Key.DirectionCenter)
        opened(1)
        field(SUBTITLE_QUERY_TAG).performImeAction()
        idle()
        closed()
        assertEquals(1, searches)
        rule.onNodeWithTag(SUBTITLE_SEARCH_TAG).assertIsFocused()
    }

    @Test
    fun `subtitle search - Back ends the session, the next Back leaves`() {
        subtitles()
        focus(SUBTITLE_QUERY_TAG)
        press(Key.DirectionCenter)
        backByDispatcher()
        closed()
        assertEquals(0, dismissed)
        field(SUBTITLE_QUERY_TAG).assertIsFocused()
        backByDispatcher()
        assertEquals(1, dismissed)
    }

    @Test
    fun `subtitle search - leaving the screen while typing ends the session`() {
        subtitles()
        focus(SUBTITLE_QUERY_TAG)
        press(Key.DirectionCenter)
        rule.runOnUiThread { open.value = false }
        idle()
        assertFalse(keyboard.up)
    }

    @Test
    @Config(sdk = [30])
    fun `Android 11 - one Back key with the keyboard up ends the session and keeps the page`() {
        subtitles()
        focus(SUBTITLE_QUERY_TAG)
        press(Key.DirectionCenter)
        opened(1)
        backByKey()
        closed()
        assertEquals(0, dismissed)
        field(SUBTITLE_QUERY_TAG).assertIsFocused()
        backByKey()
        assertEquals(1, dismissed)
    }
}
