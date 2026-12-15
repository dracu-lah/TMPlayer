package com.tmplayer.ui.sponsor

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tmplayer.BuildConfig
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SupportReminder
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.about.SponsorTags
import com.tmplayer.ui.about.SponsorThanksStep
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.about.SponsorWays
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The sponsor flow on a television (S4c), by the remote alone: the dialog puts the remote on the
 * slider, Down walks to Sponsor, OK shows the code for a phone with Done focused (a television has
 * no UPI app), its Back brings the sheet back, Done asks "Did it go through?", and the Settings row gets
 * the remote back once everything has closed.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SponsorTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var host: SponsorHost

    @Before
    fun setUp() {
        // The UPI code exists only where the build may link out (not the Play build).
        assumeTrue(BuildConfig.SUPPORT_ENABLED)
        FormFactor.override(true)
        SupportReminder.resetSession()
        SupportReminder.asking = true
        SupportReminder.links = true
        SupportReminder.notify = true
        val store = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
        host = SponsorHost(store, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        host.way = SponsorWay.Upi(SponsorWays.rupees(Translator.english()))
        host.kidsLock = false
        host.pinProfile = false
        host.gatesRead = true
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        SupportReminder.resetSession()
    }

    private fun focused(tag: String) {
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag(tag).assertIsFocused() }.isSuccess }
    }

    private fun key(tag: String, key: Key) {
        rule.onNodeWithTag(tag).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun theRemoteWalksTheSheetToTheCodeAndBack() {
        rule.setContent { TMPlayerTheme { SponsorLayer(host, tv = true) } }
        host.openFromSettings()
        // The first step: Sponsor takes the remote, then the list of ways, then UPI's amount.
        focused(SponsorTags.SPONSOR)
        key(SponsorTags.SPONSOR, Key.DirectionCenter)
        focused(SponsorTags.WAY_UPI)
        key(SponsorTags.WAY_UPI, Key.DirectionCenter)
        focused(SponsorTags.SLIDER)
        key(SponsorTags.SLIDER, Key.DirectionDown)
        focused(SponsorTags.SPONSOR)
        key(SponsorTags.SPONSOR, Key.DirectionCenter)
        rule.waitUntil(5_000) { host.scan != null }
        assertNull("the sheet made way for the code", host.ask)
        assertEquals("₹99", host.scan?.label)
        assertTrue(host.scan?.link.orEmpty().contains("am=99.00"))
        focused(SponsorTags.SCAN_DONE)
        // Down to Back (a dialog's Back key is the platform's, not Compose's: the button is the remote's path too).
        key(SponsorTags.SCAN_DONE, Key.DirectionDown)
        focused(SponsorTags.SCAN_BACK)
        key(SponsorTags.SCAN_BACK, Key.DirectionCenter)
        rule.waitUntil(5_000) { host.ask?.place == SponsorPlace.Settings }
        assertNull(host.scan)
        focused(SponsorTags.SLIDER)
    }

    @Test
    fun theFullScreenAskPutsTheRemoteOnTheSliderAndPaysTheAmountPickedWithNoSecondSlider() {
        rule.setContent { TMPlayerTheme { SponsorLayer(host, tv = true) } }
        // The reminder's notification: the full screen page, no Maybe later, the slider first.
        host.open(SponsorPlace.Notification)
        focused(SponsorTags.SLIDER)
        rule.onNodeWithTag(SponsorTags.REMIND).assertDoesNotExist()
        rule.onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor ₹49")
        key(SponsorTags.SLIDER, Key.DirectionRight)
        rule.onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor ₹99")
        key(SponsorTags.SLIDER, Key.DirectionDown)
        focused(SponsorTags.SPONSOR)
        key(SponsorTags.SPONSOR, Key.DirectionCenter)
        // India has several ways: the list, and no slider again.
        focused(SponsorTags.WAY_UPI)
        rule.onNodeWithTag(SponsorTags.SLIDER).assertDoesNotExist()
        key(SponsorTags.WAY_UPI, Key.DirectionCenter)
        rule.waitUntil(5_000) { host.scan != null }
        assertEquals("₹99", host.scan?.label)
        assertTrue(host.scan?.link.orEmpty().contains("am=99.00"))
        focused(SponsorTags.SCAN_DONE)
        key(SponsorTags.SCAN_DONE, Key.DirectionDown)
        key(SponsorTags.SCAN_BACK, Key.DirectionCenter)
        // Back from the code returns to the list, the page still the same ask.
        rule.waitUntil(5_000) { host.ask?.place == SponsorPlace.Notification }
        assertEquals(true, host.ask?.page)
        focused(SponsorTags.WAY_UPI)
    }

    @Test
    fun theFullScreenAskContinuesAtZeroAndBackIsTheSame() {
        rule.setContent { TMPlayerTheme { SponsorLayer(host, tv = true) } }
        host.open(SponsorPlace.Notification)
        focused(SponsorTags.SLIDER)
        key(SponsorTags.SLIDER, Key.DirectionLeft)
        rule.onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Continue")
        key(SponsorTags.SLIDER, Key.DirectionDown)
        focused(SponsorTags.SPONSOR)
        key(SponsorTags.SPONSOR, Key.DirectionCenter)
        rule.waitUntil(5_000) { host.ask == null }
        // Again: the remote's Back from the slider leaves exactly the same way.
        host.open(SponsorPlace.Update)
        focused(SponsorTags.SLIDER)
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { host.ask == null }
    }

    @Test
    fun doneUnderTheCodeAsksWhetherItWentThrough() {
        rule.setContent { TMPlayerTheme { SponsorLayer(host, tv = true) } }
        host.openFromSettings()
        focused(SponsorTags.SPONSOR)
        key(SponsorTags.SPONSOR, Key.DirectionCenter)
        focused(SponsorTags.WAY_UPI)
        key(SponsorTags.WAY_UPI, Key.DirectionCenter)
        focused(SponsorTags.SLIDER)
        key(SponsorTags.SLIDER, Key.DirectionDown)
        key(SponsorTags.SPONSOR, Key.DirectionCenter)
        focused(SponsorTags.SCAN_DONE)
        key(SponsorTags.SCAN_DONE, Key.DirectionCenter)
        rule.waitUntil(5_000) { host.thanks == SponsorThanksStep.Return }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(com.tmplayer.ui.about.ThanksTags.YES)).fetchSemanticsNodes().isNotEmpty() }
        focused(com.tmplayer.ui.about.ThanksTags.YES)
    }

    @Test
    fun theSettingsRowGetsTheRemoteBackAfterTheSheet() {
        rule.setContent {
            TMPlayerTheme {
                Row(host)
                SponsorLayer(host, tv = true)
            }
        }
        rule.onNodeWithTag(ROW).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(5_000) { host.ask != null }
        focused(SponsorTags.SPONSOR)
        // Close (the sheet scrolls in its window here, so the host's own call, which Close makes).
        rule.runOnIdle { host.dismiss() }
        rule.waitUntil(5_000) { host.ask == null }
        focused(ROW)
    }

    /** A Settings row stand-in: focusable, OK opens the sheet through [rememberSponsorRowOpen]. */
    @Composable
    private fun Row(host: SponsorHost) {
        val row = remember { FocusRequester() }
        val open = rememberSponsorRowOpen(host, row, tv = true)
        Box(
            Modifier
                .size(200.dp, 56.dp)
                .testTag(ROW)
                .focusRequester(row)
                .onKeyEvent { event ->
                    val ok = event.type == KeyEventType.KeyUp && event.key == Key.DirectionCenter
                    if (ok) open()
                    ok
                }
                .focusable(),
        )
        LaunchedEffect(Unit) { row.requestFocus() }
    }

    private companion object {
        const val ROW = "settings-support-row"
    }
}
