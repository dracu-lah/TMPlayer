package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SyncChoice
import com.tmplayer.data.SyncConflict
import com.tmplayer.data.SyncSide
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sync question's answers on a television (HX96), by remote alone: the remote starts on
 * "Merge", Down walks to "Use this device" and "Use Mi TV", Up walks back, OK answers.
 * The answers are drawn inline here: Robolectric gives no focus order inside a dialog window, and
 * the panel's Back is the window's own dismiss (FloatingWindow), which puts the question off.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SyncConflictTvFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    /** A window the remote works in, as on a television: out of touch mode, with window focus. */
    private fun remoteWindow() {
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `the remote starts on merge, Down and Up walk the answers, OK answers`() {
        FormFactor.override(true)
        val chosen = mutableListOf<SyncChoice>()
        val asked = SyncConflict("Mi TV", 1_780_000_000_000L, SyncSide(2, 0, 1), SyncSide(4, 1, 0), firstSync = false)
        remoteWindow()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    SyncConflictChoices(asked, onChoose = { chosen += it }, takeFocus = true) { TvSyncOption(it) }
                }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasTestTag(SyncConflictTags.MERGE)).assertIsFocused()
        press(Key.DirectionDown)
        rule.onNode(hasTestTag(SyncConflictTags.HERE)).assertIsFocused()
        press(Key.DirectionDown)
        rule.onNode(hasTestTag(SyncConflictTags.THERE)).assertIsFocused()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        rule.onNode(hasTestTag(SyncConflictTags.MERGE)).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf(SyncChoice.Merge), chosen)
    }

    @Test
    fun `use the other device asks once more, the remote starts on Back, and Back returns to the answer`() {
        FormFactor.override(true)
        val chosen = mutableListOf<SyncChoice>()
        val asked = SyncConflict(
            "Mi TV", 1_780_000_000_000L, SyncSide(2, 0, 1), SyncSide(4, 1, 0), firstSync = false,
            onlyHere = SyncSide(12, 0, 0), onlyThere = SyncSide(14, 1, 0),
        )
        remoteWindow()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    SyncConflictChoices(asked, onChoose = { chosen += it }, takeFocus = true) { TvSyncOption(it) }
                }
            }
        }
        rule.waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNode(hasTestTag(SyncConflictTags.THERE)).assertIsFocused()
        press(Key.DirectionCenter)
        // Nothing answered yet: the second step, with the safe press under the remote.
        assertEquals(emptyList<SyncChoice>(), chosen)
        rule.onNode(hasTestTag(SyncConflictTags.BACK)).assertIsFocused()
        press(Key.DirectionCenter)
        rule.onNode(hasTestTag(SyncConflictTags.THERE)).assertIsFocused()
        // The clock is held from here, so the second step's first moment can be pressed in.
        rule.mainClock.autoAdvance = false
        press(Key.DirectionCenter)
        rule.mainClock.advanceTimeBy(50)
        press(Key.DirectionDown)
        rule.mainClock.advanceTimeBy(50)
        rule.onNode(hasTestTag(SyncConflictTags.CONFIRM)).assertIsFocused()
        // Straight after the step appears OK does nothing there: a repeated press removes nothing.
        press(Key.DirectionCenter)
        assertEquals(emptyList<SyncChoice>(), chosen)
        rule.mainClock.advanceTimeBy(400)
        press(Key.DirectionCenter)
        assertEquals(listOf(SyncChoice.TakeThere), chosen)
    }
}
