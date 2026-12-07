package com.tmplayer.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.data.PlayerEngine
import com.tmplayer.i18n.L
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
 * The engine sheet (T9) by remote alone: it opens on the engine playing, Down walks every line (a
 * greyed one still takes the remote so its reason can be read, as every [com.tmplayer.ui.components.TvChoiceRow]
 * does, and OK there does nothing), OK on a line picks it with the switch's state, and the switch
 * under the lines is reached and flipped with OK while the sheet stays up.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class EngineSheetFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    /** The page drawn in place, as the More panel draws it, rather than in a window of its own. */
    @androidx.compose.runtime.Composable
    private fun Inline(content: @androidx.compose.runtime.Composable () -> Unit) {
        androidx.compose.runtime.CompositionLocalProvider(
            com.tmplayer.ui.components.LocalChoicePageHost provides { page -> Column { page.content(this) } },
            content = content,
        )
    }

    private fun remoteMode() {
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
    }

    private val facts = EngineSheetFacts(
        playing = EnginePick.Software,
        vlcInBuild = true,
        vlcOnDevice = true,
        mpvInBuild = false,
        mpvOnDevice = false,
        crashed = setOf(PlayerEngine.System),
    )

    @Test
    fun `the remote starts on the engine playing, walks the usable lines and reaches the switch`() {
        FormFactor.override(true)
        val picked = mutableListOf<Pair<EnginePick, Boolean>>()
        val forAllHeard = mutableListOf<Boolean>()
        var forAll by mutableStateOf(false)
        remoteMode()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    Inline {
                        EngineSheet(
                            options = EngineSwitch.options(facts),
                            forAll = forAll,
                            forAllOffered = true,
                            onForAll = { forAll = it; forAllHeard += it },
                            onPick = { picked += it to forAll },
                            onDismiss = {},
                            onClose = {},
                        )
                    }
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSwRow).assertIsFocused()

        // HW and SW sit under ExoPlayer's name, with its line; VLC and the system player each under their own name and line.
        rule.onNodeWithText(L.playerEngineGroupExo).assertExists()
        rule.onNodeWithText(L.playerEngineGroupExoDetail).assertExists()
        rule.onNodeWithText(L.playerEngineVlcLine).assertExists()
        rule.onNodeWithText(L.playerEngineVlcLineDetail).assertExists()
        rule.onNodeWithText(L.playerEngineSystem).assertExists()
        rule.onNodeWithText(L.playerEngineSystemDetail).assertExists()

        // mpv is not in this build of the app: no line for it at all, not a greyed one.
        rule.onNodeWithText(L.playerEngineMpv).assertDoesNotExist()
        rule.onNodeWithText(L.playerEngineBlockedBuild).assertDoesNotExist()
        // The system player stopped here before: said, still pickable.
        rule.onNodeWithText(L.playerEngineCrashedHere).assertExists()

        rule.onNodeWithText(L.playerEngineSwRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineVlcRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineVlcRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSystemRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineSystemRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineForAll).assertIsFocused()

        // OK on the switch flips it and the sheet stays.
        rule.onNodeWithText(L.playerEngineForAll).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(true), forAllHeard)
        rule.onNodeWithText(L.playerEngineForAll).assertIsFocused()

        // Up and OK on VLC picks it, for every video now.
        rule.onNodeWithText(L.playerEngineForAll).performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSystemRow).performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineVlcRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineVlcRow).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(EnginePick.Vlc to true), picked)
    }

    @Test
    fun `a video in pieces offers HW and SW only, and under the kids lock no switch`() {
        FormFactor.override(true)
        remoteMode()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    Inline {
                        EngineSheet(
                            options = EngineSwitch.options(facts.copy(playing = EnginePick.Hardware, exoOnly = true)),
                            forAll = false,
                            forAllOffered = false,
                            onForAll = {},
                            onPick = {},
                            onDismiss = {},
                            onClose = {},
                        )
                    }
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineHwRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineVlcRow).assertIsNotEnabled()
        rule.onNodeWithText(L.playerEngineSystemRow).assertIsNotEnabled()
        rule.onNodeWithText(L.playerEngineForAll).assertDoesNotExist()
        rule.onNodeWithText(L.playerEngineHwRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSwRow).assertIsFocused()
    }
}
