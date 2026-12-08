package com.tmplayer.ui.about

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SponsorPrompt
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The code a television and a computer show in place of a UPI app (S4a, S4c): the amount in the
 * title, the UPI ID to type, Done taking the remote and the keyboard first, Back and Esc bringing
 * the sheet back, Copy only where a clipboard was given, and Buy Me a Coffee's page with no amount.
 */
@OptIn(ExperimentalTestApi::class)
class SponsorScanTest {

    private val s = Translator.english()
    private val upiLink = SponsorPrompt.upiLink(About.UPI_LINK, 99)

    private class Calls {
        var done = 0
        var back = 0
        var copied = 0
    }

    private fun ComposeUiTest.show(form: DeviceForm, label: String?, calls: Calls, copy: Boolean) {
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalFocusStyle provides if (form == DeviceForm.Tv) FocusStyle.tv(false) else FocusStyle.Standard) {
                    SponsorScanDialog(
                        link = if (label != null) upiLink else About.COFFEE,
                        label = label,
                        onDone = { calls.done++ },
                        onBack = { calls.back++ },
                        onCopy = if (copy) ({ calls.copied++; true }) else null,
                        form = form,
                    )
                }
            }
        }
        waitForIdle()
    }

    @Test
    fun `on a television the amount is in the title and Done has the remote`() = runComposeUiTest {
        val calls = Calls()
        show(DeviceForm.Tv, "₹99", calls, copy = false)
        onNodeWithText(s.supportScanTitle("₹99")).assertExists()
        onNodeWithText("${s.supportUpiId}: ${About.UPI_ID}").assertExists()
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.SCAN_DONE).assertIsFocused() }.isSuccess }
        // No clipboard on a television: no Copy button.
        onNodeWithTag(SponsorTags.SCAN_COPY).assertDoesNotExist()
        onNodeWithTag(SponsorTags.SCAN_DONE).performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SCAN_BACK).assertIsFocused()
        onNodeWithTag(SponsorTags.SCAN_BACK).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, calls.back)
        assertEquals(0, calls.done)
    }

    @Test
    fun `on a computer Copy puts the UPI ID on the clipboard and says so`() = runComposeUiTest {
        val calls = Calls()
        show(DeviceForm.Desktop, "₹199", calls, copy = true)
        onNodeWithTag(SponsorTags.SCAN_COPY).performClick()
        waitForIdle()
        assertEquals(1, calls.copied)
        onNodeWithText(s.supportUpiCopied).assertExists()
        onNodeWithTag(SponsorTags.SCAN_DONE).performClick()
        waitForIdle()
        assertEquals(1, calls.done)
    }

    @Test
    fun `Buy Me a Coffee's code names no amount and no UPI ID`() = runComposeUiTest {
        val calls = Calls()
        show(DeviceForm.Desktop, null, calls, copy = true)
        onNodeWithText(s.supportScanCoffee).assertExists()
        onNodeWithText(s.supportSponsorBmcNote).assertExists()
        onNodeWithText("${s.supportUpiId}: ${About.UPI_ID}").assertDoesNotExist()
        onNodeWithTag(SponsorTags.SCAN_COPY).assertDoesNotExist()
    }

    @Test
    fun `the UPI code carries the amount the slider chose`() {
        assertTrue(upiLink.contains("am=99.00"))
        assertTrue(upiLink.contains("cu=INR"))
    }
}
