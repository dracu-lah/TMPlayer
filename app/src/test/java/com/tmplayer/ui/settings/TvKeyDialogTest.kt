package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.online.MetaWords
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The TMDB key prompt by remote (Mi TV, 2026-12-07): OK on the field opened the on-screen keyboard on its press, so the
 * same press typed the keyboard's first key ("q") into the key; the keyboard covered Cancel and OK, and the remote's Down
 * moved inside it. Now OK opens the keyboard only when it is let go, the panel moves to the top of the screen with its
 * title, field and buttons while the keyboard is up, and the keyboard's Done (or Enter) closes it and puts the remote on
 * OK. The keyboard itself is the device's: here a stand-in counts what was asked of it. The OMDb prompt is built the same.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvKeyDialogTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val dir = TemporaryFolder()

    private var before: OnlineMetadata? = null
    private var closed = 0
    private lateinit var online: OnlineMetadata

    /** What the prompt asked of the on-screen keyboard. */
    private val keyboard = object : SoftwareKeyboardController {
        var shown = 0
        var hidden = 0

        override fun show() {
            shown++
        }

        override fun hide() {
            hidden++
        }
    }

    @Before
    fun setUp() {
        before = OnlineMetadata.current
        Motion.reduced = true
        FormFactor.override(true)
        online = OnlineMetadata(buildKey = "", store = MetadataStore(dir.newFile()), cache = MetadataCache(dir.newFolder()), appVersion = "test")
        OnlineMetadata.current = online
    }

    @After
    fun tearDown() {
        OnlineMetadata.current = before
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun show() {
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    MetadataKeyDialog(onClose = { closed++ })
                }
            }
        }
        rule.waitForIdle()
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        settle()
    }

    private fun settle() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    private fun field(): SemanticsNodeInteraction = rule.onNode(hasSetTextAction())

    private fun ok(): SemanticsNodeInteraction = rule.onNode(hasText(L.commonOk) and hasClickAction())

    private fun messageShown(): Boolean = rule.onAllNodes(hasText(MetaWords.keyMessage(false))).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `OK on the field opens the keyboard when it is let go, types nothing, and lifts the panel above it`() {
        show()
        field().assertIsFocused()
        assertTrue("the prompt opens with its words", messageShown())
        field().performKeyInput { keyDown(Key.DirectionCenter) }
        settle()
        assertEquals("nothing opens on the press: the keyboard would take the release as a key", 0, keyboard.shown)
        field().performKeyInput { keyUp(Key.DirectionCenter) }
        settle()
        assertEquals("the release opens the keyboard", 1, keyboard.shown)
        assertEquals("the press typed nothing", "", field().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
        field().assertIsFocused()
        assertTrue("while the keyboard is up only the title, the field and the buttons are drawn", !messageShown())
    }

    @Test
    fun `the keyboard's Done puts the remote on OK, and OK saves the key`() {
        show()
        field().performTextInput("0123456789abcdef0123456789abcdef")
        settle()
        assertTrue("text arriving means a keyboard is up: the panel is lifted", !messageShown())
        field().performImeAction()
        settle()
        ok().assertIsFocused()
        assertTrue("Done closes the keyboard", keyboard.hidden >= 1)
        assertTrue("the words are back once the keyboard is down", messageShown())
        ok().performKeyInput { pressKey(Key.DirectionCenter) }
        settle()
        assertEquals("0123456789abcdef0123456789abcdef", online.store.now.ownKey)
        assertEquals(1, closed)
    }

    @Test
    fun `Enter in the field is Done, and Down from the field reaches the buttons`() {
        show()
        field().performTextInput("abc")
        settle()
        field().performKeyInput { pressKey(Key.Enter) }
        settle()
        ok().assertIsFocused()
        // Back on the field with the keyboard down: Down goes to the buttons.
        ok().performKeyInput { pressKey(Key.DirectionUp) }
        settle()
        field().assertIsFocused()
        field().performKeyInput { pressKey(Key.DirectionDown) }
        settle()
        assertTrue(
            "Down from the field lands on Cancel or OK",
            rule.onAllNodes(androidx.compose.ui.test.isFocused() and hasClickAction()).fetchSemanticsNodes().isNotEmpty(),
        )
    }
}
