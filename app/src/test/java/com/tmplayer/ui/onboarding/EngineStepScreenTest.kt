package com.tmplayer.ui.onboarding

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.data.PlayerEngine
import com.tmplayer.i18n.L
import com.tmplayer.player.EngineAdvice
import com.tmplayer.player.EngineAdviceReason
import com.tmplayer.player.EngineChoice
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.settings.adviceReason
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

/**
 * The first run's player step on every form factor ([EngineStepScreen]): both engines as rows, the
 * recommended one wearing the badge, the reason under them, "Let TMPlayer choose" as the one
 * button. On a form factor with room everything is drawn on the screen at once; on a small one the
 * rest is reached by scrolling and never lost. On the remote (a television) focus lands on the
 * recommended row, Down walks the rows then the button, OK picks and Back is "Let TMPlayer
 * choose". Motion is reduced so each frame is the step at rest.
 */
@OptIn(ExperimentalTestApi::class)
abstract class EngineStepRender(
    private val tv: Boolean,
    private val roomy: Boolean = true,
) {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    protected val exo = EngineAdvice(PlayerEngine.ExoPlayer, EngineAdviceReason.Light)
    protected val vlc = EngineAdvice(PlayerEngine.Vlc, EngineAdviceReason.KnownVlc)

    private val picked = mutableListOf<EngineChoice>()
    private var skipped = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    /** A remote in hand, not a finger: focus requests land as they do on a television (as the engine sheet's test does). */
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

    private fun show(advice: EngineAdvice) {
        FormFactor.override(tv)
        if (tv) remoteMode()
        Motion.reduced = true
        picked.clear()
        skipped = 0
        rule.setContent {
            TMPlayerTheme { EngineStepScreen(advice = advice, onPick = { picked += it }, onSkip = { skipped++ }, position = StepOf(1, 3)) }
        }
        if (tv) remoteMode()
        rule.waitForIdle()
    }

    /** A press by the node's own click action: a huge font pushes a line past the edge, where a finger's centre point misses it. */
    private fun press(text: String) {
        rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun badges() = rule.onAllNodes(hasText(L.settingsEngineRecommended)).fetchSemanticsNodes().size

    private fun checkShown(advice: EngineAdvice) {
        show(advice)
        // A form factor too small for all of it at once reaches the rest by scrolling, never loses it.
        val seen = { text: String ->
            if (roomy) rule.onNodeWithText(text).assertIsDisplayed() else rule.onNodeWithText(text).assertExists()
        }
        seen(L.onboardingEngineTitle)
        seen(L.settingsEngineExoplayer)
        seen(L.settingsEngineVlc)
        seen(L.onboardingEngineExoplayerDetail)
        seen(L.onboardingEngineVlcDetail)
        seen(L.adviceReason(advice.reason))
        seen(L.onboardingEngineChoose)
        assertEquals("one badge, on the recommended row", 1, badges())
        // HW and SW are the player's own sheet, never here; and no logos, only words.
        assertEquals(0, rule.onAllNodes(hasText("HW", substring = true)).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("SW", substring = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun everythingIsOnTheScreenWhenExoPlayerIsRecommended() = checkShown(exo)

    @Test
    fun everythingIsOnTheScreenWhenVlcIsRecommended() = checkShown(vlc)

    @Test
    fun aRowPressedPicksThatEngineAndTheButtonLeavesAutomatic() {
        show(exo)
        press(L.settingsEngineVlc)
        press(L.settingsEngineExoplayer)
        press(L.onboardingEngineChoose)
        assertEquals(listOf(EngineChoice.Vlc, EngineChoice.ExoPlayer), picked)
        assertEquals(1, skipped)
    }

    @Test
    fun backIsLetTmplayerChoose() {
        show(exo)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(1, skipped)
        assertEquals(emptyList<EngineChoice>(), picked)
    }

    private fun landsOnTheRecommendedRow(advice: EngineAdvice, row: String) {
        show(advice)
        rule.waitUntil(5_000) { rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(row).assertIsFocused()
        rule.onNodeWithText(row).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(if (advice === exo) EngineChoice.ExoPlayer else EngineChoice.Vlc), picked)
    }

    @Test
    fun theRemoteLandsOnExoPlayerWhenItIsRecommendedAndOkPicksIt() {
        if (!tv) return
        landsOnTheRecommendedRow(exo, L.settingsEngineExoplayer)
    }

    @Test
    fun theRemoteLandsOnVlcWhenItIsRecommended() {
        if (!tv) return
        landsOnTheRecommendedRow(vlc, L.settingsEngineVlc)
    }

    @Test
    fun downWalksTheRowsThenTheButtonAndOkOnItLeavesAutomatic() {
        if (!tv) return
        show(exo)
        rule.waitUntil(5_000) { rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(L.settingsEngineExoplayer).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.settingsEngineVlc).assertIsFocused()
        rule.onNodeWithText(L.settingsEngineVlc).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.onboardingEngineChoose).assertIsFocused()
        rule.onNodeWithText(L.onboardingEngineChoose).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(1, skipped)
        assertEquals(emptyList<EngineChoice>(), picked)
        // Up from the button comes back to the rows, never off the step.
        rule.onNodeWithText(L.onboardingEngineChoose).performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.settingsEngineVlc).assertIsFocused()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class EngineStepPhonePortraitTest : EngineStepRender(tv = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-port-night-xhdpi")
class EngineStepSmallPhoneTest : EngineStepRender(tv = false, roomy = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xxhdpi")
class EngineStepPhoneLandscapeTest : EngineStepRender(tv = false, roomy = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
class EngineStepTabletTest : EngineStepRender(tv = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class EngineStepTv540Test : EngineStepRender(tv = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi")
class EngineStepTv1080Test : EngineStepRender(tv = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-night-xhdpi")
class EngineStepTvRtlTest : EngineStepRender(tv = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ldrtl-w411dp-h891dp-port-night-xxhdpi")
class EngineStepPhoneRtlTest : EngineStepRender(tv = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi", fontScale = 2.0f)
class EngineStepHugeFontPhoneTest : EngineStepRender(tv = false, roomy = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi", fontScale = 1.3f)
class EngineStepTvLargeFontTest : EngineStepRender(tv = true, roomy = false)
