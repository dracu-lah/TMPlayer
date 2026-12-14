package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AccountSensitive
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.SensitiveGate
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * An 18+ video's card on a television, by remote alone (LG7): Down reaches the blurred card, OK
 * reveals it and the focus stays on it, the second OK opens the player. A video that is not 18+
 * opens on the first OK, and a card stays blurred when only the app's setting is on.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SensitiveRevealTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @Before
    fun setUp() {
        SensitiveGate.reset()
    }

    @After
    fun tearDown() {
        SensitiveGate.reset()
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun video(sensitive: Boolean) = MediaItem(
        chatId = 7, messageId = 5, fileId = 5, title = "Harbour Lights", sizeBytes = 1, durationSec = 60, mimeType = "video/mp4",
        thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "Harbour Lights.mp4", sensitive = sensitive,
    )

    private var opened = 0

    private fun show(item: MediaItem) {
        FormFactor.override(true)
        Motion.reduced = true
        opened = 0
        val top = FocusRequester()
        rule.setContent {
            TMPlayerTheme {
                Column {
                    Box(Modifier.size(40.dp).testTag("top").focusRequester(top).focusable())
                    MediaCard(item = item, watched = null, onClick = { opened++ }, onFocused = {}, modifier = Modifier.width(280.dp).testTag("card"))
                }
            }
        }
        remoteMode()
        rule.runOnIdle { top.requestFocus() }
        rule.waitForIdle()
    }

    /** Every window out of touch mode, the newest one holding focus, as under a remote. */
    private fun remoteMode() {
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

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `Down reaches a blurred card, OK reveals it with focus staying, the second OK opens it`() {
        show(video(sensitive = true))
        rule.onNodeWithTag("top").assertIsFocused()

        press(Key.DirectionDown)
        rule.onNodeWithTag("top").assertIsNotFocused()
        rule.onNodeWithText(L.settingsSensitiveLabel).assertIsDisplayed()
        rule.onNodeWithText(L.settingsSensitivePressOk).assertIsDisplayed()

        val focused = rule.onNode(isFocused())
        focused.assertExists()
        press(Key.DirectionCenter)
        // Revealed: the label and the hint are gone, nothing opened, and the focus did not move.
        rule.onNodeWithText(L.settingsSensitiveLabel).assertDoesNotExist()
        assertEquals(0, opened)
        rule.onNodeWithTag("top").assertIsNotFocused()
        rule.onNode(isFocused()).assertExists()

        press(Key.DirectionCenter)
        assertEquals(1, opened)
    }

    @Test
    fun `a video that is not 18+ opens on the first OK`() {
        show(video(sensitive = false))
        press(Key.DirectionDown)
        rule.onNodeWithText(L.settingsSensitiveLabel).assertDoesNotExist()
        press(Key.DirectionCenter)
        assertEquals(1, opened)
    }

    @Test
    fun `the app setting alone does not unblur, the account's own option must allow it too`() {
        SensitiveGate.set(show = true, account = AccountSensitive(ignores = false, canIgnore = true))
        show(video(sensitive = true))
        rule.onNodeWithText(L.settingsSensitiveLabel).assertIsDisplayed()
        SensitiveGate.set(show = true, account = AccountSensitive(ignores = true, canIgnore = true))
        rule.waitForIdle()
        rule.onNodeWithText(L.settingsSensitiveLabel).assertDoesNotExist()
    }
}
