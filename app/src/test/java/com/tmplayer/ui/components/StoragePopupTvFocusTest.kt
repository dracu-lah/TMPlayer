package com.tmplayer.ui.components

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * The two storage popups under a television remote: the remote lands on the button that helps
 * (Stream, Clean up), Down walks the answers in order, OK presses, every button is large, and
 * Back is the quiet answer (Ask me later, Not now). Nothing changes by itself.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class StoragePopupTvFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val answers = mutableListOf<String>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun open(content: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(true)
        Motion.reduced = true
        rule.mainClock.autoAdvance = true
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background))
                content()
            }
        }
        windowTakesKeys()
        waitFor { rule.onNode(androidx.compose.ui.test.isFocused()).assertExists() }
    }

    private fun migration(laterOffered: Boolean = true) = open {
        StorageModePopup(
            laterOffered = laterOffered,
            onSaveSpace = { answers += "save" },
            onKeepVideo = { answers += "keep" },
            onLater = { answers += "later" },
        )
    }

    private fun size(switchOffered: Boolean = true) = open {
        StorageSizePopup(
            cacheBytes = 3L * 1024 * 1024 * 1024,
            freeBytes = 4L * 1024 * 1024 * 1024,
            switchOffered = switchOffered,
            onCleanUp = { answers += "clean" },
            onSwitch = { answers += "switch" },
            onNotNow = { answers += "notnow" },
            onNever = { answers += "never" },
        )
    }

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    }

    /** The newest window (the popup) takes the remote, as on a television. */
    private fun windowTakesKeys() {
        leaveTouchMode(rule.activity.window.decorView.parent)
        ShadowDialog.getLatestDialog()?.window?.decorView?.parent?.let { leaveTouchMode(it) }
        idle()
    }

    private fun waitFor(check: () -> Unit) {
        var last: Throwable? = null
        repeat(100) {
            idle()
            try {
                check()
                return
            } catch (e: AssertionError) {
                last = e
            }
        }
        throw last ?: AssertionError("never")
    }

    private fun press(key: Key) {
        rule.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun back() {
        ShadowDialog.getLatestDialog().onBackPressed()
        idle()
    }

    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())

    @Test
    fun `the migration popup starts on Stream, Down lands on the quiet row and Right and Left walk it`() {
        migration()
        button("Stream").assertIsFocused()
        press(Key.DirectionDown)
        button("Download while playing").assertIsFocused()
        press(Key.DirectionRight)
        button("Ask me later").assertIsFocused()
        press(Key.DirectionLeft)
        button("Download while playing").assertIsFocused()
        press(Key.DirectionUp)
        button("Stream").assertIsFocused()
        assertEquals("nothing is answered by moving", emptyList<String>(), answers)
    }

    @Test
    fun `OK on each migration button answers it once`() {
        migration()
        press(Key.DirectionCenter)
        assertEquals(listOf("save"), answers)
    }

    @Test
    fun `OK on Download while playing and on Ask me later answer those`() {
        migration()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf("keep", "later"), answers)
    }

    @Test
    fun `the second ask leaves Ask me later out`() {
        migration(laterOffered = false)
        rule.onAllNodesWithText("Ask me later").assertCountEquals(0)
        button("Stream").assertIsFocused()
        press(Key.DirectionDown)
        button("Download while playing").assertIsFocused()
    }

    @Test
    fun `Back on the migration popup is Ask me later, never a change`() {
        migration()
        back()
        assertEquals(listOf("later"), answers)
    }

    @Test
    fun `the size popup walks Clean up, then the quiet row Switch to Stream and Don't ask again left to right`() {
        size()
        button("Clean up").assertIsFocused()
        press(Key.DirectionDown)
        button("Switch to Stream").assertIsFocused()
        press(Key.DirectionRight)
        button("Don't ask again").assertIsFocused()
        press(Key.DirectionLeft)
        button("Switch to Stream").assertIsFocused()
        press(Key.DirectionUp)
        button("Clean up").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf("never"), answers)
        rule.onAllNodesWithText("Not now").assertCountEquals(0)
    }

    @Test
    fun `Switch to Stream is left out once Stream is on, and Don't ask again is the one quiet button`() {
        size(switchOffered = false)
        rule.onAllNodesWithText("Switch to Stream").assertCountEquals(0)
        rule.onAllNodesWithText("Keeps only what you are watching.").assertCountEquals(0)
        press(Key.DirectionDown)
        button("Don't ask again").assertIsFocused()
    }

    @Test
    fun `Back on the size popup is Not now`() {
        size()
        back()
        assertEquals(listOf("notnow"), answers)
    }

    @Test
    fun `every button is large enough for a remote`() {
        size()
        for (label in listOf("Clean up", "Switch to Stream", "Don't ask again")) {
            button(label).assertHeightIsAtLeast(56.dp)
        }
    }
}
