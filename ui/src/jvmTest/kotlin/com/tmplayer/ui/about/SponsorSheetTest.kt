package com.tmplayer.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sponsor sheet, its cards and the thank-you under a finger, a remote and a keyboard: the Play
 * build shows no way out of the app, the exits are as large as Sponsor, 0 asks nothing, the remote
 *  walks the controls in order and moves the slider a notch at a time, and right to left mirrors it
 * (the clay float is ClayArtTest's).
 */
@OptIn(ExperimentalTestApi::class)
class SponsorSheetTest {

    private val s = Translator.english()
    private val upi = SponsorWays.rupees(s).let { SponsorWay.Upi(it) }
    private val play = SponsorWay.Play(
        SponsorWays.play(SupporterBilling.STEPS.mapIndexed { i, id -> SupporterStep(id, listOf("$0.99", "$1.99", "$2.99", "$5.99")[i]) }, s),
    )

    @After
    fun reset() {
        Motion.reduced = false
    }

    private fun ComposeUiTest.show(
        widthDp: Int = 393,
        tv: Boolean = false,
        rtl: Boolean = false,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                TmMaterialTheme(dark = true) {
                    CompositionLocalProvider(
                        LocalFocusStyle provides if (tv) FocusStyle.tv(false) else FocusStyle.Standard,
                        LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    ) {
                        // Scrolling, as every host is, so a tall sheet is laid out whole.
                        Box(Modifier.requiredWidth(widthDp.dp).verticalScroll(rememberScrollState())) { content() }
                    }
                }
            }
        }
        waitForIdle()
    }

    private class Calls {
        val sponsored = mutableListOf<SponsorNotch>()
        var coffee = 0
        var remind = 0
        var never = 0
        var close = 0
        var continued = 0
    }

    @Composable
    private fun Sheet(
        way: SponsorWay,
        calls: Calls,
        form: DeviceForm = DeviceForm.Phone,
        step: Int = 0,
        asks: Boolean = true,
    ) {
        SponsorSheet(
            way = way,
            onSponsor = { calls.sponsored += it },
            onCoffee = { calls.coffee++ },
            onRemind = if (asks) ({ calls.remind++ }) else null,
            onNever = if (asks) ({ calls.never++ }) else null,
            onClose = { calls.close++ },
            onContinue = { calls.continued++ },
            snoozeStep = step,
            form = form,
        )
    }

    private fun ComposeUiTest.texts(): List<String> =
        onAllNodes(isRoot().not(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                listOfNotNull(node.config.getOrNull(SemanticsProperties.ContentDescription)).flatten()
        }

    @Test
    fun `the Play sheet has no UPI, no Buy Me a Coffee and no link, and prices from the store`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(play, calls) }
        val words = texts().joinToString("\n")
        // The domain is named as a cost ("The tmplayer.org domain"), never linked.
        for (banned in listOf(s.supportBuyCoffee, s.supportSponsorBmc, s.supportSponsorBmcNote, s.supportPayUpi, "UPI", "Coffee", "tmplayer.org/", "http", "upi:", "₹")) {
            assertFalse("Play sheet shows \"$banned\":\n$words", banned in words)
        }
        onNodeWithTag(SponsorTags.COFFEE).assertDoesNotExist()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("$1.99")
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        assertEquals(listOf("supporter_99"), calls.sponsored.map { it.productId })
        assertEquals(0, calls.coffee)
    }

    @Test
    fun `UPI starts on the suggested 99 and Sponsor gives that notch`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls) }
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹99")
        onNodeWithTag(SponsorTags.SUGGESTED, useUnmergedTree = true).assertExists()
        onNodeWithText(s.supportSponsorAmount("₹99")).assertExists()
        onNodeWithText(s.supportSheetOneTime).assertExists()
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        assertEquals(listOf(99), calls.sponsored.map { it.amount })
        onNodeWithTag(SponsorTags.COFFEE).performClick()
        assertEquals(1, calls.coffee)
    }

    @Test
    fun `at 0 the button reads Continue and asks for nothing`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls) }
        onNodeWithText("₹0", useUnmergedTree = true).performClick()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals(s.supportSliderZero)
        onNodeWithTag(SponsorTags.SUGGESTED, useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals(s.supportSheetContinue).performClick()
        assertEquals(1, calls.continued)
        assertTrue(calls.sponsored.isEmpty())
        onNodeWithText(s.supportSheetOneTime).assertDoesNotExist()
    }

    @Test
    fun `both exits are as tall and as wide as Sponsor, one press each`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls) }
        val sponsor = onNodeWithTag(SponsorTags.SPONSOR).fetchSemanticsNode().size
        for (tag in listOf(SponsorTags.REMIND, SponsorTags.NEVER)) {
            val size = onNodeWithTag(tag).fetchSemanticsNode().size
            assertEquals(tag, sponsor, size)
        }
        onNodeWithTag(SponsorTags.REMIND).assertTextEquals(s.supportRemindDays(7)).performClick()
        onNodeWithTag(SponsorTags.NEVER).assertTextEquals(s.supportNever).performClick()
        assertEquals(1, calls.remind)
        assertEquals(1, calls.never)
    }

    @Test
    fun `Remind me follows the ladder, and Close replaces it once the ladder is done`() {
        runComposeUiTest {
            show { Sheet(upi, Calls(), step = 2) }
            onNodeWithTag(SponsorTags.REMIND).assertTextEquals(s.supportRemindDays(30))
        }
        runComposeUiTest {
            val calls = Calls()
            show { Sheet(upi, calls, step = 3) }
            onNodeWithTag(SponsorTags.REMIND).assertDoesNotExist()
            onNodeWithTag(SponsorTags.CLOSE).performClick()
            assertEquals(1, calls.close)
        }
    }

    @Test
    fun `opened from Settings it has one Close and no decline`() = runComposeUiTest {
        show { Sheet(upi, Calls(), asks = false) }
        onNodeWithTag(SponsorTags.CLOSE).assertExists()
        onNodeWithTag(SponsorTags.REMIND).assertDoesNotExist()
        onNodeWithTag(SponsorTags.NEVER).assertDoesNotExist()
    }

    @Test
    fun `outside India there is no slider, one button to Buy Me a Coffee`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(SponsorWay.Coffee, calls) }
        onNodeWithTag(SponsorTags.SLIDER).assertDoesNotExist()
        onNodeWithText(s.supportSponsorBmcNote).assertExists()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals(s.supportSponsorBmc).performClick()
        assertEquals(1, calls.coffee)
        assertFalse(texts().any { "₹" in it })
    }

    @Test
    fun `the remote moves the slider a notch at a time and walks the controls in order`() = runComposeUiTest {
        show(widthDp = 760, tv = true) { Sheet(upi, Calls(), form = DeviceForm.Tv) }
        val slider = onNodeWithTag(SponsorTags.SLIDER)
        slider.requestFocus()
        waitForIdle()
        slider.assertIsFocused()
        fun press(key: Key) {
            onRoot().performKeyInput { pressKey(key) }
            waitForIdle()
        }
        press(Key.DirectionRight)
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹199")
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹499")
        press(Key.DirectionLeft)
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹199")
        slider.assertIsFocused()
        for (tag in listOf(SponsorTags.SPONSOR, SponsorTags.COFFEE, SponsorTags.REMIND, SponsorTags.NEVER)) {
            press(Key.DirectionDown)
            onNodeWithTag(tag).assertIsFocused()
        }
        for (tag in listOf(SponsorTags.REMIND, SponsorTags.COFFEE, SponsorTags.SPONSOR, SponsorTags.SLIDER)) {
            press(Key.DirectionUp)
            onNodeWithTag(tag).assertIsFocused()
        }
    }

    @Test
    fun `right to left mirrors the arrows`() = runComposeUiTest {
        show(rtl = true) { Sheet(upi, Calls(), form = DeviceForm.Desktop) }
        onNodeWithTag(SponsorTags.SLIDER).requestFocus()
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹199")
    }

    @Test
    fun `a Play step the store does not offer is stepped over`() = runComposeUiTest {
        val gap = SponsorWay.Play(SponsorWays.play(listOf(SupporterStep("supporter_99", "$1"), SupporterStep("supporter_499", "$6")), s))
        show { Sheet(gap, Calls(), form = DeviceForm.Desktop) }
        onNodeWithTag(SponsorTags.SLIDER).requestFocus()
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("$6")
    }

    @Test
    fun `the screen reader hears the amount and that it is suggested`() = runComposeUiTest {
        show { Sheet(upi, Calls()) }
        val node = onNodeWithTag(SponsorTags.SLIDER).fetchSemanticsNode()
        assertEquals(s.supportSliderValueSuggested(99), node.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(listOf(s.supportSliderLabel), node.config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun `every control is a 48 dp target on a phone at twice the font`() = runComposeUiTest {
        show(widthDp = 360, fontScale = 2f) { Sheet(upi, Calls()) }
        val density = onRoot().fetchSemanticsNode().layoutInfo.density.density
        val small = onAllNodes(hasClickAction()).fetchSemanticsNodes()
            .filter { it.size.height / density < 47.5f || it.size.width / density < 47.5f }
            .map { it.config.getOrNull(SemanticsProperties.Text) ?: it.config.getOrNull(SemanticsProperties.TestTag) }
        assertTrue("controls under 48 dp: $small", small.isEmpty())
    }

    @Test
    fun `on a television the two panes fit the screen without scrolling`() = runComposeUiTest {
        // A 960 x 540 dp television: the dialog's 16 dp margins and 28 dp padding leave 764 x 484.
        show(widthDp = 764, tv = true) { Sheet(upi, Calls(), form = DeviceForm.Tv) }
        val density = onRoot().fetchSemanticsNode().layoutInfo.density.density
        val height = onNodeWithTag(SponsorTags.SHEET).fetchSemanticsNode().size.height / density
        assertTrue("the TV sheet is $height dp tall", height <= 484f)
    }

    @Test
    fun `the thank-you asks whether it went through, then thanks with the medal`() = runComposeUiTest {
        var supported = 0
        var notThisTime = 0
        show {
            SponsorThanks(
                start = SponsorThanksStep.Return,
                since = "Supporter since 7 Dec 2026",
                onSupported = { supported++ },
                onNotThisTime = { notThisTime++ },
                onShare = {},
                onWrite = null,
                onDone = {},
                form = DeviceForm.Phone,
            )
        }
        onNodeWithText(s.supportReturnTitle).assertExists()
        assertEquals(
            onNodeWithTag(ThanksTags.YES).fetchSemanticsNode().size,
            onNodeWithTag(ThanksTags.NO).fetchSemanticsNode().size,
        )
        onNodeWithTag(ThanksTags.YES).performClick()
        waitForIdle()
        assertEquals(1, supported)
        onNodeWithText(s.supportThanksHeadline).assertExists()
        onNode(hasText("Supporter since 7 Dec 2026", substring = true), useUnmergedTree = true).assertExists()
        onNodeWithTag(ThanksTags.SHARE).assertExists()
        onNodeWithTag(ThanksTags.WRITE).assertDoesNotExist()
        assertEquals(0, notThisTime)
    }

    @Test
    fun `Not this time is kind and ends with Done`() = runComposeUiTest {
        var done = 0
        var notThisTime = 0
        show {
            SponsorThanks(SponsorThanksStep.Return, null, {}, { notThisTime++ }, {}, {}, { done++ }, form = DeviceForm.Phone)
        }
        onNodeWithTag(ThanksTags.NO).performClick()
        waitForIdle()
        onNodeWithText(s.supportReturnNoNote).assertExists()
        onNodeWithTag(ThanksTags.DONE).performClick()
        assertEquals(1, notThisTime)
        assertEquals(1, done)
    }

    @Test
    fun `the card opens the sheet, its X is Remind me, the quiet row has no X`() {
        runComposeUiTest {
            var open = 0
            var dismissed = 0
            show(tv = true) { SponsorCard(s.supportPlaceCard, { open++ }, { dismissed++ }, form = DeviceForm.Tv) }
            onNodeWithText(s.supportPlaceCard, substring = true, useUnmergedTree = true).assertExists()
            onNode(hasClickAction() and hasContentDescription(s.supportSheetClose)).performClick()
            onNodeWithTag(SponsorTags.CARD).onChildren().onFirst().performClick()
            assertEquals(1, dismissed)
            assertEquals(1, open)
        }
        runComposeUiTest {
            show { SponsorCard(s.supportPlaceEmpty, {}, {}, quiet = true, form = DeviceForm.Phone) }
            onNode(hasContentDescription(s.supportSheetClose)).assertDoesNotExist()
        }
    }

    @Test
    fun `the player's card never takes the remote's focus by itself, and has no second button on a TV`() = runComposeUiTest {
        show(tv = true) { SponsorEndCard(onOpen = {}, onDismiss = {}, form = DeviceForm.Tv) }
        onNode(isFocused()).assertDoesNotExist()
        onNodeWithText(s.supportMaybeLater).assertDoesNotExist()
        onNodeWithText(s.supportSponsorButton).assertExists()
    }
}
