package com.tmplayer.ui.sponsor

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.tmplayer.data.OnboardingSteps.Outcome
import com.tmplayer.data.OnboardingSteps.Step
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SupportReminder
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.about.SponsorTags
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.onboarding.OnboardingStepsHost
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The phone's sponsor surfaces as drawn (S3a): the first run's page after the other steps (Remind
 * me, Back, a PIN profile) and the quiet line of the empty Downloads page and Chats.
 * Android 11, so the notifications step (Android 13) is not in the way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SponsorSurfacesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var store: SettingsStore
    private lateinit var host: SponsorHost
    private var drew = false

    @Before
    fun setUp() {
        SupportReminder.resetSession()
        SupportReminder.asking = true
        SupportReminder.links = true
        SupportReminder.notify = true
        store = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
        host = SponsorHost(store, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        host.way = SponsorWay.Coffee
        host.kidsLock = false
        host.pinProfile = false
        host.gatesRead = true
    }

    @After
    fun tearDown() {
        SupportReminder.resetSession()
    }

    private fun firstRun() = runBlocking {
        store.armSetup()
        store.markSetupDone()
        store.noteSupportFirstSeen(System.currentTimeMillis())
    }

    private fun outcome() = runBlocking { store.onboardingSteps.first().outcomes[Step.Support] }

    private fun showSteps() {
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalSponsor provides host) {
                    drew = OnboardingStepsHost(store, lockRead = true, locked = false, vlcOffered = false)
                }
            }
        }
    }

    @Test
    fun theFirstRunPageIsTheSheetAndRemindMeEndsItForSevenDays() {
        firstRun()
        showSteps()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(SPONSOR_SETUP_TAG)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(SponsorTags.SHEET).assertExists()
        rule.waitUntil(5_000) { runBlocking { store.supportCountersNow().armedAt } > 0L }
        rule.onNodeWithTag(SponsorTags.REMIND).performScrollTo().performClick()
        rule.waitUntil(5_000) { outcome() == Outcome.Skipped }
        rule.waitUntil(5_000) { runBlocking { store.supportCountersNow().snoozeStep } == 1 }
        rule.waitUntil(5_000) { !drew }
    }

    @Test
    fun backEndsTheFirstRunPageAndLeavesTheClockAlone() {
        firstRun()
        showSteps()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(SPONSOR_SETUP_TAG)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { runBlocking { store.supportCountersNow().armedAt } > 0L }
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { outcome() == Outcome.Skipped }
        val counters = runBlocking { store.supportCountersNow() }
        assertEquals(0, counters.snoozeStep)
        assertEquals(0L, counters.snoozedUntil)
        assertFalse(counters.neverAgain)
    }

    @Test
    fun aPinProfileGetsNoSponsorPage() {
        host.pinProfile = true
        firstRun()
        showSteps()
        rule.waitForIdle()
        Thread.sleep(300)
        rule.waitForIdle()
        assertFalse(drew)
        assertEquals(0, rule.onAllNodes(hasTestTag(SPONSOR_SETUP_TAG)).fetchSemanticsNodes().size)
        assertEquals(null, outcome())
    }

    @Test
    fun theQuietLineIsLetInAndOpensTheSheet() {
        runBlocking {
            store.noteSupportFirstSeen(System.currentTimeMillis() - 10L * 24 * 60 * 60 * 1000)
        }
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalSponsor provides host) { SponsorQuietRow() }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(L.supportPlaceEmpty, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(SponsorPlace.Empty in host.cards)
        rule.onNodeWithTag(SponsorTags.CARD).performClick()
        rule.waitUntil(5_000) { host.ask?.place == SponsorPlace.Empty }
        assertTrue(host.ask?.asking == true)
    }
}
