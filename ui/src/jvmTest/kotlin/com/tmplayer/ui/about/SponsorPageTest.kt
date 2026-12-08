package com.tmplayer.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.nav.BackStack
import com.tmplayer.ui.sponsor.SponsorAsk
import com.tmplayer.ui.nav.LocalBackStack
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The automatic ask as a full screen page (owner, 2026-12-08): the whole window, one slider that
 * starts on the second notch and one primary button, no close and no Maybe later; Continue at 0,
 * Sponsor at an amount, the list of ways with the amount already chosen, Back and Esc as Continue,
 * and the slider's semantics, remote and keyboard.
 */
@OptIn(ExperimentalTestApi::class)
class SponsorPageTest {

    private val s = Translator.english()
    private val upi = SponsorWay.Upi(SponsorWays.rupees(s))
    private val coffee = SponsorWay.Coffee(SponsorWays.dollars(s))
    private val play = SponsorWay.Play(
        SponsorWays.play(SupporterBilling.STEPS.mapIndexed { i, id -> SupporterStep(id, listOf("$0.99", "$1.99", "$2.99", "$5.99")[i]) }, s),
    )

    private class Calls {
        var continued = 0
        var back = 0
        var escape = 0
        var coffee = 0
        var github = 0
        val sponsored = mutableListOf<SponsorNotch>()
        val steps = mutableListOf<SponsorStep>()
        val picks = mutableListOf<Int>()
    }

    private fun ComposeUiTest.show(
        way: SponsorWay,
        calls: Calls,
        form: DeviceForm,
        stack: BackStack = BackStack(),
        widthDp: Int = 393,
        heightDp: Int = 800,
        rtl: Boolean = false,
        fontScale: Float = 1f,
    ) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                TmMaterialTheme(dark = true) {
                    CompositionLocalProvider(
                        LocalFocusStyle provides if (form == DeviceForm.Tv) FocusStyle.tv(false) else FocusStyle.Standard,
                        LocalBackStack provides stack,
                        LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    ) {
                        Box(Modifier.size(widthDp.dp, heightDp.dp)) { Page(way, calls, form) }
                    }
                }
            }
        }
        waitForIdle()
    }

    @Composable
    private fun Page(way: SponsorWay, calls: Calls, form: DeviceForm) {
        // The host's job: the step and the slider's index live outside the page, as in SponsorAsk.
        var step by remember { mutableStateOf(SponsorStep.Amount) }
        var index by remember { mutableIntStateOf(SponsorAsk.UNPICKED) }
        SponsorPage(
            way = way,
            step = step,
            onStep = { step = it; calls.steps += it },
            onSponsor = { calls.sponsored += it },
            onCoffee = { calls.coffee++ },
            onContinue = { calls.continued++ },
            onBack = { step.back(page = true)?.let { step = it } ?: run { calls.back++ } },
            onGithub = { calls.github++ },
            onEscape = { calls.escape++ },
            index = index,
            onPick = { index = it; calls.picks += it },
            form = form,
        )
    }

    private fun ComposeUiTest.stateText(): String? =
        onNodeWithTag(SponsorTags.SLIDER).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun `the page is the slider and one button, with no close and no Maybe later, centred in the window`() = runComposeUiTest {
        for ((form, size) in listOf(DeviceForm.Phone to (393 to 800), DeviceForm.Desktop to (900 to 700), DeviceForm.Tv to (960 to 540))) {
            val calls = Calls()
            show(upi, calls, form, widthDp = size.first, heightDp = size.second)
            onNodeWithTag(SponsorTags.SLIDER).assertExists()
            onNodeWithTag(SponsorTags.REMIND).assertDoesNotExist()
            onNodeWithTag(SponsorTags.CLOSE).assertDoesNotExist()
            onNodeWithTag(SponsorTags.BACK).assertDoesNotExist()
            // Second notch, a gentle nudge, never 0.
            onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor ₹49")
            assertEquals(s.supportSliderValue(49), stateText())
            val sponsor = onNodeWithTag(SponsorTags.SPONSOR).getUnclippedBoundsInRoot()
            assertEquals(size.first / 2f, (sponsor.left + sponsor.right).value / 2f, 1f)
            if (form == DeviceForm.Tv) {
                assertTrue("the button fits a 1080p television", sponsor.bottom.value <= size.second + 0.5f)
            }
        }
    }

    @Test
    fun `a short window drops the picture so the button shows without a scroll`() = runComposeUiTest {
        for ((form, size) in listOf(DeviceForm.Tv to (640 to 360), DeviceForm.Phone to (800 to 360))) {
            val calls = Calls()
            show(upi, calls, form, widthDp = size.first, heightDp = size.second)
            val sponsor = onNodeWithTag(SponsorTags.SPONSOR).getUnclippedBoundsInRoot()
            assertTrue("$form: the button (bottom ${sponsor.bottom}) is on a 360 dp window", sponsor.bottom.value <= size.second + 0.5f)
            val slider = onNodeWithTag(SponsorTags.SLIDER).getUnclippedBoundsInRoot()
            assertTrue("$form: the slider is on the window", slider.top.value >= 0f)
        }
    }

    @Test
    fun `at 0 the button continues without paying and the slider says so`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Tv, widthDp = 960, heightDp = 540)
        onNodeWithTag(SponsorTags.SLIDER).assertIsFocused()
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Continue")
        assertEquals("Nothing for now. Continue without sponsoring.", stateText())
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).assertIsFocused()
        onNodeWithTag(SponsorTags.SPONSOR).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals("Continue goes on without sponsoring", 1, calls.continued)
        assertTrue(calls.sponsored.isEmpty())
        assertTrue("no payment step was opened", calls.steps.isEmpty())
    }

    @Test
    fun `on a television the remote starts on the slider, Left and Right step it, Down reaches the button`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Tv, widthDp = 960, heightDp = 540)
        onNodeWithTag(SponsorTags.SLIDER).assertIsFocused()
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor ₹99")
        assertEquals(s.supportSliderValueSuggested(99), stateText())
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).assertIsFocused()
        // Up comes back to the slider; the remote never gets stuck on the button.
        onNodeWithTag(SponsorTags.SPONSOR).performKeyInput { pressKey(Key.DirectionUp) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SLIDER).assertIsFocused()
    }

    @Test
    fun `right to left mirrors the slider's arrows`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Tv, widthDp = 960, heightDp = 540, rtl = true)
        onNodeWithTag(SponsorTags.SLIDER).assertIsFocused()
        // Right points to the smaller amounts right to left: from the second notch to 0.
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Continue")
    }

    @Test
    fun `a paid amount goes to the list of ways with the amount chosen and the way pays it with no second picking`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Desktop, widthDp = 1280, heightDp = 800)
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        assertEquals(listOf(SponsorStep.Ways), calls.steps)
        onNodeWithTag(SponsorTags.WAYS).assertExists()
        // The amount is already chosen: no slider again.
        onNodeWithTag(SponsorTags.SLIDER).assertDoesNotExist()
        onNodeWithTag(SponsorTags.WAY_UPI).performClick()
        waitForIdle()
        assertEquals(listOf(99), calls.sponsored.map { it.amount })
        assertEquals("the step did not move on to an amount of its own", listOf(SponsorStep.Ways), calls.steps)
    }

    @Test
    fun `Back from the list returns to the slider at the same amount, Back from the slider is Continue`() = runComposeUiTest {
        val calls = Calls()
        val stack = BackStack()
        show(upi, calls, DeviceForm.Desktop, stack, 1280, 800)
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        assertTrue(stack.handleBack())
        waitForIdle()
        onNodeWithTag(SponsorTags.SLIDER).assertExists()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor ₹99")
        assertEquals("Back from the list is a step, not an exit", 0, calls.back)
        assertTrue(stack.handleBack())
        assertEquals("Back from the slider goes to the host's own Back, which is Continue", 1, calls.back)
    }

    @Test
    fun `Esc is Continue from the slider and from the list`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Desktop, widthDp = 1280, heightDp = 800)
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, calls.escape)
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.WAYS).performKeyInput { pressKey(Key.Escape) }
        assertEquals(2, calls.escape)
    }

    @Test
    fun `the Google Play page has the store's tiers, one way, and Sponsor buys the tier at once`() = runComposeUiTest {
        val calls = Calls()
        show(play, calls, DeviceForm.Phone, widthDp = 393, heightDp = 800)
        // The second notch is the first tier, at the store's own price.
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor $0.99")
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        // Only Play is a way: no list, no link, straight to the store's sheet with the tier chosen.
        onNodeWithTag(SponsorTags.WAYS).assertDoesNotExist()
        onNodeWithTag(SponsorTags.COFFEE).assertDoesNotExist()
        assertEquals(listOf("supporter_49"), calls.sponsored.map { it.productId })
        assertEquals(0, calls.coffee + calls.github)
        assertTrue(calls.steps.isEmpty())
    }

    @Test
    fun `outside India the notches are dollars and the list holds only the two pages`() = runComposeUiTest {
        val calls = Calls()
        show(coffee, calls, DeviceForm.Phone, widthDp = 393, heightDp = 800)
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor $1")
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.COFFEE).assertExists()
        onNodeWithTag(SponsorTags.WAY_GITHUB).assertExists()
        onNodeWithTag(SponsorTags.WAY_UPI).assertDoesNotExist()
        onNodeWithTag(SponsorTags.COFFEE).performClick()
        assertEquals(1, calls.coffee)
        assertNull(calls.sponsored.firstOrNull())
    }

    @Test
    fun `a notch the store does not offer is never the start`() = runComposeUiTest {
        val calls = Calls()
        val gap = SponsorWay.Play(SponsorWays.play(listOf(SupporterStep("supporter_199", "$2.99")), s))
        show(gap, calls, DeviceForm.Phone, widthDp = 393, heightDp = 800)
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor $2.99")
    }

    @Test
    fun `twice the font keeps every control reachable on a phone and the page scrolls`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Phone, widthDp = 393, heightDp = 800, fontScale = 2f)
        onNodeWithTag(SponsorTags.SLIDER).assertExists()
        onNodeWithTag(SponsorTags.SPONSOR).assertExists()
        val bounds = onNodeWithTag(SponsorTags.SPONSOR).getUnclippedBoundsInRoot()
        assertTrue("the button is at least 48 dp tall", (bounds.bottom - bounds.top).value >= 48f)
    }
}
