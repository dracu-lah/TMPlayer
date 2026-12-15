package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SupportReminder
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.platform.Background
import com.tmplayer.ui.about.SponsorTags
import com.tmplayer.ui.about.SponsorThanksStep
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.components.StorageNudgeSession
import com.tmplayer.ui.sponsor.LocalSponsor
import com.tmplayer.ui.sponsor.SponsorHost
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.util.Locale

/**
 * The desktop's sponsor flow (S4a) in its shell host: the sheet as a dialog the keyboard walks,
 * Sponsor at an amount showing the code for a phone in its place (a computer has no UPI app), Back
 * bringing the sheet back, Done asking "Did it go through?", and outside India Buy Me a Coffee only.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopSponsorTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-sponsor").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-sponsor-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-sponsor-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )
    private val host = SponsorHost(settings, Background.scope)
    private val locale = Locale.getDefault()

    @Before
    fun before() {
        com.tmplayer.data.ChatGate.set(null)
        SupportReminder.resetSession()
        SupportReminder.asking = true
        SupportReminder.links = true
        SupportReminder.notify = true
        StorageNudgeSession.up = false
    }

    @After
    fun after() {
        SupportReminder.resetSession()
        SupportReminder.forcedRung = 0
        Locale.setDefault(locale)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.showShell() {
        setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalSponsor provides host) {
                    Box(Modifier.size(1280.dp, 800.dp)) { SupportAskHost(shell) }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { host.gatesRead }
    }

    @Test
    fun `in India Sponsor shows the code with the amount, Back brings the sheet, Done asks how it went`() = runComposeUiTest {
        Locale.setDefault(Locale.forLanguageTag("en-IN"))
        showShell()
        assertTrue("India: the rupee slider", host.way is SponsorWay.Upi)
        host.openFromSettings()
        waitForIdle()
        // The keyboard starts on Sponsor, then the list of ways, then UPI's slider.
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.SPONSOR).assertIsFocused() }.isSuccess }
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.WAY_UPI).performClick()
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.SLIDER).assertIsFocused() }.isSuccess }
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        val code = host.scan
        assertNotNull(code)
        code ?: return@runComposeUiTest
        assertNull("the sheet made way for the code", host.ask)
        assertEquals("₹99", code.label)
        assertTrue(code.link.contains("am=99.00"))
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.SCAN_DONE).assertIsFocused() }.isSuccess }
        onNodeWithTag(SponsorTags.SCAN_DONE).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertNull(host.scan)
        assertEquals(SponsorPlace.Settings, host.ask?.place)

        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.SCAN_DONE).performClick()
        waitForIdle()
        assertEquals(SponsorThanksStep.Return, host.thanks)
        assertTrue("a window of the flow is up for the storage popup", shell.supportUp)
    }

    @Test
    fun `a reminder is a full screen page with no Maybe later, the arrows step the slider, Enter sponsors, Esc continues`() = runComposeUiTest {
        Locale.setDefault(Locale.forLanguageTag("en-IN"))
        showShell()
        host.open(SponsorPlace.Notification)
        waitForIdle()
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.SLIDER).assertIsFocused() }.isSuccess }
        assertEquals(true, host.ask?.page)
        onNodeWithTag(SponsorTags.REMIND).assertDoesNotExist()
        onNodeWithTag(SponsorTags.CLOSE).assertDoesNotExist()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor ₹49")
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).assertTextEquals("Sponsor ₹99")
        onNodeWithTag(SponsorTags.SLIDER).performKeyInput { pressKey(Key.DirectionDown) }
        waitUntil(timeoutMillis = 2_000) { runCatching { onNodeWithTag(SponsorTags.SPONSOR).assertIsFocused() }.isSuccess }
        onNodeWithTag(SponsorTags.SPONSOR).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onNodeWithTag(SponsorTags.WAYS).assertExists()
        // Esc leaves like Continue: the ask is gone and the ladder moved on.
        onNodeWithTag(SponsorTags.WAYS).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertNull(host.ask)
    }

    @Test
    fun `outside India the list has Buy Me a Coffee and GitHub Sponsors, no UPI and no slider`() = runComposeUiTest {
        Locale.setDefault(Locale.forLanguageTag("en-GB"))
        showShell()
        assertTrue(host.way is SponsorWay.Coffee)
        host.openFromSettings()
        waitForIdle()
        onNodeWithTag(SponsorTags.SPONSOR).performClick()
        waitForIdle()
        onNodeWithTag(SponsorTags.SLIDER).assertDoesNotExist()
        onNodeWithTag(SponsorTags.WAY_UPI).assertDoesNotExist()
        onNodeWithTag(SponsorTags.COFFEE).assertExists()
        onNodeWithTag(SponsorTags.WAY_GITHUB).assertExists()
    }

    @Test
    fun `a forced ask opens the sheet with Maybe later, which closes it`() = runComposeUiTest {
        Locale.setDefault(Locale.forLanguageTag("en-IN"))
        SupportReminder.forcedRung = 1
        showShell()
        mainClock.advanceTimeBy(6_000)
        waitUntil(timeoutMillis = 5_000) { host.ask != null }
        assertEquals(true, host.ask?.asking)
        onNodeWithTag(SponsorTags.REMIND).performClick()
        waitForIdle()
        assertNull(host.ask)
    }
}
