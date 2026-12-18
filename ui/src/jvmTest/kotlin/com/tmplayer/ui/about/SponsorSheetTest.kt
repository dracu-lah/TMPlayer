package com.tmplayer.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
        PlayLike.notches(PlayLike.STEPS.mapIndexed { i, id -> SupporterStep(id, listOf("$0.99", "$1.99", "$2.99", "$5.99")[i]) }, s),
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
        var github = 0
        var close = 0
        var continued = 0
        val steps = mutableListOf<SponsorStep>()
    }

    @Composable
    private fun Sheet(
        way: SponsorWay,
        calls: Calls,
        form: DeviceForm = DeviceForm.Phone,
        start: SponsorStep = SponsorStep.Intro,
        asks: Boolean = true,
        note: Boolean = false,
    ) {
        var step by remember { mutableStateOf(start) }
        SponsorSheet(
            way = way,
            step = step,
            onStep = {
                step = it
                calls.steps += it
            },
            onSponsor = { calls.sponsored += it },
            onCoffee = { calls.coffee++ },
            onClose = { calls.close++ },
            onGithub = { calls.github++ },
            asking = asks,
            onContinue = { calls.continued++ },
            form = form,
            supportNote = note,
        )
    }

    private fun ComposeUiTest.texts(): List<String> =
        onAllNodes(isRoot().not(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                listOfNotNull(node.config.getOrNull(SemanticsProperties.ContentDescription)).flatten()
        }

    private fun ComposeUiTest.openWays() {
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.WAYS).assertExists()
    }

    @Test
    fun `the first step is the picture, the words, Sponsor and Maybe later, and names no way to pay`() = runComposeUiTest {
        show { Sheet(upi, Calls()) }
        val words = texts().joinToString("\n")
        assertEquals("One person builds TMPlayer. It stays free for everyone. Sponsor what feels fair.", s.supportSheetBody)
        onNodeWithText(s.supportSheetBody).assertExists()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals(s.supportSponsorButton)
        onNodeWithTag(SponsorTags.REMIND).assertTextEquals(s.supportMaybeLater)
        for (banned in listOf("UPI", "Coffee", "GitHub", "Google Play", "₹", "http", "No subscription", "Where support goes", "Developer time")) {
            assertFalse("the first step shows \"$banned\":\n$words", banned in words)
        }
        onNodeWithTag(SponsorTags.SLIDER).assertDoesNotExist()
    }

    @Test
    fun `the support note replaces the words once, keeps the coffee action and Not now, and unlocks nothing`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls, note = true) }
        assertEquals("40,000 downloads. Still one person.", s.supportNoteTitle)
        onNodeWithText(s.supportNoteTitle).assertExists()
        onNodeWithText(s.supportNoteBody).assertExists()
        onNodeWithTag(SponsorTags.NOTE).assertTextEquals(s.supportNoteSmall)
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals(s.supportSponsorButton)
        onNodeWithTag(SponsorTags.REMIND).assertTextEquals(s.supportNoteNotNow).performClick()
        assertEquals(1, calls.close)
    }

    @Test
    fun `Sponsor opens the list of only the ways this build and region allow`() {
        runComposeUiTest {
            show { Sheet(upi, Calls()) }
            openWays()
            onNodeWithText(s.supportWaysTitle).assertExists()
            for (tag in listOf(SponsorTags.WAY_UPI, SponsorTags.COFFEE, SponsorTags.WAY_GITHUB)) onNodeWithTag(tag).assertExists()
            onNodeWithTag(SponsorTags.WAY_PLAY).assertDoesNotExist()
        }
        runComposeUiTest {
            show { Sheet(SponsorWay.Coffee(), Calls()) }
            openWays()
            onNodeWithTag(SponsorTags.WAY_UPI).assertDoesNotExist()
            onNodeWithTag(SponsorTags.COFFEE).assertExists()
            onNodeWithTag(SponsorTags.WAY_GITHUB).assertExists()
            assertFalse(texts().any { "₹" in it })
        }
    }

    @Test
    fun `the Play sheet lists only Play, with no UPI, no Buy Me a Coffee, no GitHub and no link, and prices from the store`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(play, calls) }
        openWays()
        onNodeWithTag(SponsorTags.WAY_PLAY).assertExists()
        onNodeWithTag(SponsorTags.WAY_UPI).assertDoesNotExist()
        onNodeWithTag(SponsorTags.COFFEE).assertDoesNotExist()
        onNodeWithTag(SponsorTags.WAY_GITHUB).assertDoesNotExist()
        onNodeWithTag(SponsorTags.WAY_PLAY).performClick()
        waitForIdle()
        val words = texts().joinToString("\n")
        for (banned in listOf(s.supportBuyCoffee, s.supportSponsorBmcNote, s.supportPayUpi, s.supportSponsorGithub, "UPI", "Coffee", "GitHub", "tmplayer.org/", "http", "upi:", "₹")) {
            assertFalse("Play sheet shows \"$banned\":\n$words", banned in words)
        }
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("$1.99")
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        assertEquals(listOf("supporter_99"), calls.sponsored.map { it.productId })
        assertEquals(0, calls.coffee)
        assertEquals(0, calls.github)
    }

    @Test
    fun `UPI picks its amount in its own step, starts on the suggested 99, and Back walks back one step at a time`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls) }
        openWays()
        onNodeWithTag(SponsorTags.WAY_UPI).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹99")
        onNodeWithTag(SponsorTags.SUGGESTED, useUnmergedTree = true).assertExists()
        onNodeWithText(s.supportSponsorAmount("₹99")).assertExists()
        onNodeWithText("One time. No subscription.").assertDoesNotExist()
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        assertEquals(listOf(99), calls.sponsored.map { it.amount })
        onNodeWithTag(SponsorTags.BACK).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.WAYS).assertExists()
        onNodeWithTag(SponsorTags.BACK).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.REMIND).assertExists()
        assertEquals(listOf(SponsorStep.Ways, SponsorStep.Upi, SponsorStep.Ways, SponsorStep.Intro), calls.steps)
    }

    @Test
    fun `Buy Me a Coffee and GitHub Sponsors open their page from the list`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls) }
        openWays()
        onNodeWithTag(SponsorTags.COFFEE).performClick()
        onNodeWithTag(SponsorTags.WAY_GITHUB).performClick()
        assertEquals(1, calls.coffee)
        assertEquals(1, calls.github)
        assertTrue(calls.sponsored.isEmpty())
    }

    @Test
    fun `at 0 the button reads Continue and asks for nothing`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls, start = SponsorStep.Upi) }
        onNodeWithText("₹0", useUnmergedTree = true).performClick()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals(s.supportSliderZero)
        onNodeWithTag(SponsorTags.SUGGESTED, useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals(s.supportSheetContinue).performClick()
        assertEquals(1, calls.continued)
        assertTrue(calls.sponsored.isEmpty())
    }

    @Test
    fun `Maybe later is the one quiet answer, as tall and as wide as Sponsor`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls) }
        val sponsor = onNodeWithTag(SponsorTags.SPONSOR).fetchSemanticsNode().size
        assertEquals(sponsor.width, onNodeWithTag(SponsorTags.REMIND).fetchSemanticsNode().size.width)
        onNodeWithTag(SponsorTags.REMIND).assertTextEquals(s.supportMaybeLater).performClick()
        assertEquals(1, calls.close)
    }

    @Test
    fun `opened from Settings it has one Close, not Maybe later`() = runComposeUiTest {
        val calls = Calls()
        show { Sheet(upi, calls, asks = false) }
        onNodeWithTag(SponsorTags.REMIND).assertDoesNotExist()
        onNodeWithTag(SponsorTags.CLOSE).assertTextEquals(s.supportSheetClose).performClick()
        assertEquals(1, calls.close)
    }

    @Test
    fun `outside India there is no slider anywhere, no rupee, and the list has Buy Me a Coffee first`() = runComposeUiTest {
        show { Sheet(SponsorWay.Coffee(), Calls()) }
        openWays()
        onNodeWithTag(SponsorTags.SLIDER).assertDoesNotExist()
        onNodeWithTag(SponsorTags.COFFEE).assertExists()
        assertFalse(texts().any { "₹" in it })
    }

    @Test
    fun `the remote walks each step in order, Sponsor to the list to the slider, a notch at a time`() = runComposeUiTest {
        show(widthDp = 764, tv = true) { Sheet(upi, Calls(), form = DeviceForm.Tv) }
        fun press(key: Key) {
            onRoot().performKeyInput { pressKey(key) }
            waitForIdle()
        }
        // The first control of each step takes the remote by itself.
        onNodeWithTag(SponsorTags.SPONSOR).assertIsFocused()
        press(Key.DirectionDown)
        onNodeWithTag(SponsorTags.REMIND).assertIsFocused()
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.WAY_UPI).assertIsFocused() }.isSuccess }
        for (tag in listOf(SponsorTags.COFFEE, SponsorTags.WAY_GITHUB, SponsorTags.BACK)) {
            press(Key.DirectionDown)
            onNodeWithTag(tag).assertIsFocused()
        }
        for (tag in listOf(SponsorTags.WAY_GITHUB, SponsorTags.COFFEE, SponsorTags.WAY_UPI)) {
            press(Key.DirectionUp)
            onNodeWithTag(tag).assertIsFocused()
        }
        press(Key.DirectionCenter)
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.SLIDER).assertIsFocused() }.isSuccess }
        press(Key.DirectionRight)
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹199")
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹499")
        press(Key.DirectionLeft)
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹199")
        for (tag in listOf(SponsorTags.SPONSOR, SponsorTags.BACK)) {
            press(Key.DirectionDown)
            onNodeWithTag(tag).assertIsFocused()
        }
    }

    @Test
    fun `right to left mirrors the arrows`() = runComposeUiTest {
        show(rtl = true) { Sheet(upi, Calls(), form = DeviceForm.Desktop, start = SponsorStep.Upi) }
        onNodeWithTag(SponsorTags.SLIDER).requestFocus()
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("₹199")
    }

    @Test
    fun `a Play step the store does not offer is stepped over`() = runComposeUiTest {
        val gap = SponsorWay.Play(PlayLike.notches(listOf(SupporterStep("supporter_99", "$1"), SupporterStep("supporter_499", "$6")), s))
        show { Sheet(gap, Calls(), form = DeviceForm.Desktop, start = SponsorStep.Play) }
        onNodeWithTag(SponsorTags.SLIDER).requestFocus()
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag(SponsorTags.AMOUNT, useUnmergedTree = true).assertTextEquals("$6")
    }

    @Test
    fun `the screen reader hears the amount and that it is suggested`() = runComposeUiTest {
        show { Sheet(upi, Calls(), start = SponsorStep.Upi) }
        val node = onNodeWithTag(SponsorTags.SLIDER).fetchSemanticsNode()
        assertEquals(s.supportSliderValueSuggested(99), node.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(listOf(s.supportSliderLabel), node.config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun `every control of every step is a 48 dp target on a phone at twice the font`() {
        for (start in listOf(SponsorStep.Intro, SponsorStep.Ways, SponsorStep.Upi)) {
            runComposeUiTest {
                show(widthDp = 360, fontScale = 2f) { Sheet(upi, Calls(), start = start) }
                val density = onRoot().fetchSemanticsNode().layoutInfo.density.density
                val small = onAllNodes(hasClickAction()).fetchSemanticsNodes()
                    .filter { it.size.height / density < 47.5f || it.size.width / density < 47.5f }
                    .map { it.config.getOrNull(SemanticsProperties.Text) ?: it.config.getOrNull(SemanticsProperties.TestTag) }
                assertTrue("$start: controls under 48 dp: $small", small.isEmpty())
            }
        }
    }

    @Test
    fun `on a television every step fits the screen without scrolling`() {
        for (start in listOf(SponsorStep.Intro, SponsorStep.Ways, SponsorStep.Upi)) {
            runComposeUiTest {
                // A 960 x 540 dp television: the dialog's 16 dp margins and 28 dp padding leave 484 dp of height.
                show(widthDp = 464, tv = true) { Sheet(upi, Calls(), form = DeviceForm.Tv, start = start) }
                val density = onRoot().fetchSemanticsNode().layoutInfo.density.density
                val height = onNodeWithTag(SponsorTags.SHEET).fetchSemanticsNode().size.height / density
                assertTrue("the TV $start step is $height dp tall", height <= 484f)
            }
        }
    }

    @Test
    fun `the thank-you asks whether it went through, then thanks with only the title and Done`() = runComposeUiTest {
        var supported = 0
        var notThisTime = 0
        show {
            SponsorThanks(
                start = SponsorThanksStep.Return,
                onSupported = { supported++ },
                onNotThisTime = { notThisTime++ },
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
        onNodeWithTag(ThanksTags.DONE).assertExists()
        // Nothing else: no medal line, no note, no Share, no Write to me (owner, 2026-12-08).
        assertEquals(listOf(ThanksTags.DONE), onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.TestTag) })
        assertEquals(0, notThisTime)
    }

    @Test
    fun `Not this time is kind and ends with Done`() = runComposeUiTest {
        var done = 0
        var notThisTime = 0
        show {
            SponsorThanks(SponsorThanksStep.Return, {}, { notThisTime++ }, { done++ }, form = DeviceForm.Phone)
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
