package com.tmplayer.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.nav.BackStack
import com.tmplayer.ui.nav.LocalBackStack
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first run's sponsor card as a page of its own (owner, 2026-12-08): the whole window, the intro's
 * two buttons and nothing else, the remote or the keyboard on Sponsor from the first frame, Back as
 * one step back and then Maybe later, Esc as Maybe later, and the same list of ways as everywhere.
 */
@OptIn(ExperimentalTestApi::class)
class SponsorPageTest {

    private val s = Translator.english()
    private val upi = SponsorWay.Upi(SponsorWays.rupees(s))
    private val play = SponsorWay.Play(
        SponsorWays.play(SupporterBilling.STEPS.mapIndexed { i, id -> SupporterStep(id, listOf("$0.99", "$1.99", "$2.99", "$5.99")[i]) }, s),
    )

    private class Calls {
        var close = 0
        var back = 0
        var escape = 0
        var coffee = 0
        var github = 0
        val steps = mutableListOf<SponsorStep>()
    }

    private fun ComposeUiTest.show(
        way: SponsorWay,
        calls: Calls,
        form: DeviceForm,
        stack: BackStack = BackStack(),
        widthDp: Int = 393,
        heightDp: Int = 800,
    ) {
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(
                    LocalFocusStyle provides if (form == DeviceForm.Tv) FocusStyle.tv(false) else FocusStyle.Standard,
                    LocalBackStack provides stack,
                ) {
                    Box(Modifier.size(widthDp.dp, heightDp.dp)) { Page(way, calls, form) }
                }
            }
        }
        waitForIdle()
    }

    @Composable
    private fun Page(way: SponsorWay, calls: Calls, form: DeviceForm) {
        var step by remember { mutableStateOf(SponsorStep.Intro) }
        SponsorPage(
            way = way,
            step = step,
            onStep = { step = it; calls.steps += it },
            onSponsor = {},
            onCoffee = { calls.coffee++ },
            onClose = { calls.close++ },
            onBack = { if (step != SponsorStep.Intro) step = step.back() ?: step else calls.back++ },
            onGithub = { calls.github++ },
            onEscape = { calls.escape++ },
            form = form,
        )
    }

    @Test
    fun `the page is the intro and nothing else, and fills the window`() = runComposeUiTest {
        for ((form, size) in listOf(DeviceForm.Phone to (393 to 800), DeviceForm.Desktop to (900 to 700), DeviceForm.Tv to (960 to 540))) {
            val calls = Calls()
            show(upi, calls, form, widthDp = size.first, heightDp = size.second)
            // The picture, the title, the line and two buttons: Sponsor and Maybe later.
            onAllNodes(hasClickAction()).assertCountEquals(2)
            onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals(s.supportSponsorButton)
            onNodeWithTag(SponsorTags.REMIND).assertTextEquals(s.supportMaybeLater)
            // One centred column in the middle of the window, not a sheet at an edge.
            val sponsor = onNodeWithTag(SponsorTags.SPONSOR).getUnclippedBoundsInRoot()
            assertEquals(size.first / 2f, (sponsor.left + sponsor.right).value / 2f, 1f)
            val later = onNodeWithTag(SponsorTags.REMIND).getUnclippedBoundsInRoot()
            val top = onRoot().getUnclippedBoundsInRoot().top.value
            assertTrue("the column sits in the window, not above it", sponsor.top.value >= top && later.bottom.value <= size.second + 0.5f)
        }
    }

    @Test
    fun `Sponsor opens the list of ways and Back walks one step back, then is Maybe later`() = runComposeUiTest {
        val calls = Calls()
        val stack = BackStack()
        show(upi, calls, DeviceForm.Desktop, stack, 1280, 800)
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.WAYS).assertExists()
        assertEquals(listOf(SponsorStep.Ways), calls.steps)
        assertTrue(stack.handleBack())
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).assertExists()
        assertEquals("Back from the list is a step, not a decline", 0, calls.back)
        assertTrue(stack.handleBack())
        assertEquals("Back from the first step goes to the host's own Back (Maybe later)", 1, calls.back)
        onNodeWithTag(SponsorTags.REMIND).performClick()
        assertEquals(1, calls.close)
    }

    @Test
    fun `Esc is Maybe later for the whole card, from any step`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Desktop, widthDp = 1280, heightDp = 800)
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.WAYS).performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, calls.escape)
    }

    @Test
    fun `on a television the remote lands on Sponsor and walks down to Maybe later`() = runComposeUiTest {
        val calls = Calls()
        show(upi, calls, DeviceForm.Tv, widthDp = 960, heightDp = 540)
        onNodeWithTag(SponsorTags.SPONSOR).assertIsFocused()
        onNodeWithTag(SponsorTags.SPONSOR).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag(SponsorTags.REMIND).assertIsFocused()
        onNodeWithTag(SponsorTags.REMIND).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, calls.close)
        assertFalse(calls.back > 0)
    }

    @Test
    fun `the Google Play card lists only Play, with no link of any kind`() = runComposeUiTest {
        val calls = Calls()
        show(play, calls, DeviceForm.Phone, widthDp = 393, heightDp = 800)
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.WAY_PLAY).assertExists()
        onNodeWithTag(SponsorTags.WAY_UPI).assertDoesNotExist()
        onNodeWithTag(SponsorTags.COFFEE).assertDoesNotExist()
        onNodeWithTag(SponsorTags.WAY_GITHUB).assertDoesNotExist()
        assertEquals(0, calls.coffee + calls.github)
    }
}
