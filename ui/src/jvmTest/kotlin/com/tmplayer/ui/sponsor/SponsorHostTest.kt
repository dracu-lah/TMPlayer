package com.tmplayer.ui.sponsor

import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorDecline
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SupportReminder
import com.tmplayer.ui.about.SponsorThanksStep
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.components.StorageNudgeSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The shell's sponsor host (S3a, S4a, S4c) over a real settings store: the gates, the shared clock through
 * `SupportReminder.claim`, the Remind me ladder, Don't ask again with Undo, cards, the payment
 * return and the store's thanks. Plain JVM: the host touches no Android class.
 */
class SponsorHostTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val job = SupervisorJob()
    private lateinit var store: SettingsStore
    private lateinit var host: SponsorHost
    private val declines = mutableListOf<SponsorDecline>()
    private var clock = NOW

    @Before
    fun setUp() {
        SupportReminder.resetSession()
        SupportReminder.asking = true
        SupportReminder.links = true
        SupportReminder.notify = true
        SupportReminder.forcedRung = 0
        store = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
        host = SponsorHost(store, CoroutineScope(job + Dispatchers.Default)) { clock }
        host.onDeclined = { synchronized(declines) { declines += it } }
    }

    @After
    fun tearDown() {
        SupportReminder.resetSession()
        StorageNudgeSession.up = false
        com.tmplayer.data.FirstUseAsks.reset()
    }

    /** The gates read and open, and a way to pay. */
    private fun open() {
        host.kidsLock = false
        host.pinProfile = false
        host.gatesRead = true
        host.way = SponsorWay.Coffee()
        // The device's note flag is read in the host's first moment; wait for it.
        settle()
    }

    /** Ten days of use and a video watched to the end: every place's threshold but the download's. */
    private fun realUse() = runBlocking {
        store.noteSupportFirstSeen(NOW - 10 * DAY)
        store.noteSupportCompleted("1_1", NOW - DAY)
    }

    private fun settle() = runBlocking { job.children.toList().joinAll() }

    private fun counters() = runBlocking { store.supportCountersNow() }

    @Test
    fun aFirstUseQuestionThatIsUpKeepsEveryPromptAwayAndCountsNothingAsAsked() {
        open()
        realUse()
        // The notification question or the TV home screen question is on screen: one prompt per moment.
        for (up in listOf({ com.tmplayer.data.FirstUseAsks.notificationsUp(true) }, { com.tmplayer.data.FirstUseAsks.watchNextUp(true) })) {
            com.tmplayer.data.FirstUseAsks.reset()
            up()
            assertFalse(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
            assertNull(host.ask)
            assertFalse(runBlocking { host.claimCard(SponsorPlace.Home) })
            assertFalse(runBlocking { host.claimLine(SponsorPlace.Download) })
            assertEquals("nothing was counted as shown", 0, counters().windows)
        }
        // Answered: the same prompt may come at the next moment.
        com.tmplayer.data.FirstUseAsks.reset()
        assertTrue(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
    }

    @Test
    fun theSupportNoteShowsOnceInTheAskAndNotAgainAfterItIsDismissedAndSettingsAlwaysHasIt() {
        open()
        realUse()
        settle()
        assertTrue(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertTrue("the first ask carries the note", host.ask?.note == true)
        host.putOff()
        settle()
        assertTrue("dismissing stored that it was seen", runBlocking { store.supportNoteSeenNow() })
        // A fresh host on the same store, a later ask: no note.
        val again = SponsorHost(store, CoroutineScope(job + Dispatchers.Default)) { clock }
        again.kidsLock = false
        again.pinProfile = false
        again.gatesRead = true
        again.way = SponsorWay.Coffee()
        settle()
        clock += 40 * DAY
        SupportReminder.resetSession()
        assertTrue(runBlocking { again.prompt(SponsorPlace.FinishedVideo) })
        assertFalse("seen once, never again", again.ask?.note == true)
        again.dismiss()
        // Settings always shows it.
        again.openFromSettings()
        assertTrue(again.ask?.note == true)
    }

    @Test
    fun aBuildWithSupportOffShowsNothingAndTheFirstRunDoesNotWaitForIt() {
        // The Play build and -PtmSupport=off: App turns all three gates off.
        SupportReminder.asking = false
        SupportReminder.links = false
        SupportReminder.notify = false
        host.kidsLock = false
        host.pinProfile = false
        host.gatesRead = true
        host.way = null
        realUse()
        assertFalse(host.available)
        assertTrue("the first run's card is skipped at once, not after a wait", host.firstRunReady)
        assertFalse(runBlocking { host.showFirstRun() })
        assertFalse(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertFalse(runBlocking { host.claimCard(SponsorPlace.Home) })
        assertFalse(runBlocking { host.claimLine(SponsorPlace.Download) })
        host.openFromSettings()
        assertNull(host.ask)
        assertEquals("nothing was counted as shown", 0, counters().windows)
    }

    @Test
    fun aKidsLockNotReadYetCountsAsOnSoNothingPaysOnAKidsProfile() {
        assertTrue(kidsLockReading(null, loaded = false))
        assertTrue(kidsLockReading(setOf(1L), loaded = true))
        assertFalse(kidsLockReading(null, loaded = true))
        // The wiring sets the host from it: unread, the host is locked and nothing shows or counts.
        host.kidsLock = kidsLockReading(null, loaded = false)
        host.pinProfile = false
        host.gatesRead = false
        host.way = SponsorWay.Coffee()
        realUse()
        assertFalse(host.available)
        assertFalse(runBlocking { host.showFirstRun() })
        assertFalse(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertFalse(runBlocking { host.claimCard(SponsorPlace.Home) })
        host.openFromSettings()
        assertNull(host.ask)
    }

    @Test
    fun nothingPaysBeforeTheGatesAreRead() {
        host.way = SponsorWay.Coffee()
        assertFalse(host.available)
        host.openFromSettings()
        assertNull(host.ask)
    }

    @Test
    fun theKidsLockAndAPinProfileShowNoPaymentScreenAnywhere() {
        open()
        realUse()
        host.kidsLock = true
        host.openFromSettings()
        assertNull(host.ask)
        assertFalse(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertFalse(runBlocking { host.claimCard(SponsorPlace.Home) })
        host.kidsLock = false
        host.pinProfile = true
        host.openFromSettings()
        assertNull(host.ask)
        assertFalse(runBlocking { host.claimSetup() })
    }

    @Test
    fun noWayToPayMeansNoAsk() {
        open()
        host.way = null
        host.openFromSettings()
        assertNull(host.ask)
    }

    @Test
    fun settingsOpensTheSheetWithCloseAndLeavesTheClockAlone() {
        open()
        realUse()
        host.openFromSettings()
        assertEquals(SponsorAsk(SponsorPlace.Settings, asking = false, note = true), host.ask)
        host.dismiss()
        assertNull(host.ask)
        assertEquals(0L, counters().snoozedUntil)
        // The real ask is still free to come.
        assertTrue(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
    }

    @Test
    fun aPromptWaitsForRealUseAndAsksOncePerRun() {
        open()
        assertFalse(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        realUse()
        assertTrue(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertEquals(SponsorAsk(SponsorPlace.FinishedVideo, asking = true, note = true), host.ask)
        host.dismiss()
        // One ask per run, whatever the place.
        assertFalse(runBlocking { host.claimCard(SponsorPlace.Home) })
    }

    @Test
    fun aPromptWaitsWhileAStoragePopupIsUpAndCountsNoAsk() {
        open()
        realUse()
        StorageNudgeSession.up = true
        assertFalse(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertNull(host.ask)
        assertFalse("no ask was spent on a sheet nobody saw", SupportReminder.sessionShown)
        StorageNudgeSession.up = false
        assertTrue(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
    }

    @Test
    fun remindMeClimbsTheLadderAndSaysSoWithUndo() {
        open()
        realUse()
        assertTrue(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        host.remindLater(SponsorPlace.FinishedVideo)
        settle()
        assertNull(host.ask)
        assertEquals(7, declines.single().days)
        assertEquals(1, counters().snoozeStep)
        assertTrue(counters().snoozedUntil >= NOW + 7 * DAY)
        host.undo(declines.single())
        settle()
        assertEquals(0, counters().snoozeStep)
    }

    @Test
    fun dontAskAgainSilencesEveryPlaceButSettings() {
        open()
        realUse()
        assertTrue(runBlocking { host.claimCard(SponsorPlace.Home) })
        host.never(SponsorPlace.Home)
        settle()
        assertFalse(SponsorPlace.Home in host.cards)
        assertTrue(counters().neverAgain)
        SupportReminder.resetSession()
        clock = NOW + 60 * DAY
        assertFalse(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertFalse(runBlocking { host.claimCard(SponsorPlace.Empty) })
        host.openFromSettings()
        assertEquals(SponsorPlace.Settings, host.ask?.place)
    }

    @Test
    fun aCardIsLetInOnceAndItsPressOpensTheAskingSheet() {
        open()
        realUse()
        assertTrue(runBlocking { host.claimCard(SponsorPlace.Home) })
        // Asked again in the same run (the screen came back): still shown, not a second ask.
        assertTrue(runBlocking { host.claimCard(SponsorPlace.Home) })
        assertEquals(1, counters().places[SponsorPlace.Home]?.shown)
        host.open(SponsorPlace.Home)
        settle()
        assertFalse(SponsorPlace.Home in host.cards)
        assertEquals(SponsorAsk(SponsorPlace.Home, asking = true, note = true), host.ask)
        assertEquals(1, counters().places[SponsorPlace.Home]?.tapped)
    }

    @Test
    fun onlyTheAsksThatComeUpByThemselvesAreFullScreenAndNotTheFinishedVideoOnes() {
        val full = SponsorPlace.entries.filter { it.fullScreen }.toSet()
        assertEquals(setOf(SponsorPlace.Setup, SponsorPlace.Notification, SponsorPlace.Update), full)
        open()
        realUse()
        // After a finished video the small prompt stays: the sheet, its Intro, its Maybe later.
        assertTrue(runBlocking { host.prompt(SponsorPlace.FinishedVideo) })
        assertFalse(host.ask?.page ?: true)
        assertEquals(com.tmplayer.ui.about.SponsorStep.Intro, host.ask?.step)
        host.dismiss()
        // Settings and About, and a card the person pressed, keep the sheet they asked for.
        host.openFromSettings()
        assertFalse(host.ask?.page ?: true)
        host.dismiss()
        host.open(SponsorPlace.Home)
        assertFalse(host.ask?.page ?: true)
        host.dismiss()
        // The reminder's notification and the update's ask are the page: no close, the slider first.
        host.open(SponsorPlace.Notification)
        assertEquals(true, host.ask?.page)
        assertEquals(com.tmplayer.ui.about.SponsorStep.Amount, host.ask?.step)
        host.dismiss()
        SupportReminder.resetSession()
        clock += 8 * DAY
        assertTrue(runBlocking { host.prompt(SponsorPlace.Update) })
        assertEquals(true, host.ask?.page)
    }

    @Test
    fun theFullScreenAskKeepsItsAmountAndBackWalksTheListBackToTheSliderThenIsContinue() {
        open()
        runBlocking { store.noteSupportFirstSeen(NOW) }
        assertTrue(runBlocking { host.showFirstRun() })
        assertEquals(SponsorAsk.UNPICKED, host.ask?.index)
        host.pick(3)
        host.go(com.tmplayer.ui.about.SponsorStep.Ways)
        assertEquals(3, host.ask?.index)
        // Back from the list returns to the slider with the amount kept; nothing was declined.
        assertTrue(host.back())
        assertEquals(com.tmplayer.ui.about.SponsorStep.Amount, host.ask?.step)
        assertEquals(3, host.ask?.index)
        assertEquals(0, counters().snoozeStep)
        // Back from the slider (system, remote) is Continue: the page goes, the ladder moves on.
        assertFalse(host.back())
        host.backOrPutOff()
        settle()
        assertNull(host.ask)
        assertEquals(1, counters().snoozeStep)
    }

    @Test
    fun aPersonAtZeroOnEveryAskClimbsTheWholeLadderThenIsLeftAlone() {
        open()
        runBlocking { store.noteSupportFirstSeen(NOW - 10 * DAY) }
        runBlocking { store.noteSupportCompleted("1_1", NOW - DAY) }
        val days = mutableListOf<Int?>()
        for (rung in 1..3) {
            SupportReminder.resetSession()
            clock += 31 * DAY
            assertTrue("ask $rung comes up", runBlocking { host.prompt(SponsorPlace.Update) })
            assertEquals(true, host.ask?.page)
            // Continue at the slider's 0 is putOff.
            host.putOff()
            settle()
            assertNull(host.ask)
            days += declines.last().days
        }
        assertEquals(listOf<Int?>(7, 14, 30), days)
        SupportReminder.resetSession()
        clock += 400 * DAY
        assertFalse("the ladder is done: no page, ever", runBlocking { host.prompt(SponsorPlace.Update) })
        assertFalse(runBlocking { host.prompt(SponsorPlace.Notification) })
        // Settings stays.
        host.openFromSettings()
        assertEquals(SponsorPlace.Settings, host.ask?.place)
    }

    @Test
    fun anExistingSupporterIsNeverShownAFullScreenAsk() {
        open()
        realUse()
        runBlocking { store.markSupporter(NOW) }
        assertFalse(runBlocking { host.prompt(SponsorPlace.Update) })
        assertFalse(runBlocking { host.showFirstRun() })
        assertNull(host.ask)
    }

    @Test
    fun theFirstRunPageOnlyMovesTheFirstAskToDayThree() {
        open()
        runBlocking { store.noteSupportFirstSeen(NOW) }
        assertTrue(runBlocking { host.claimSetup() })
        val after = counters()
        assertEquals(0L, after.snoozedUntil)
        assertTrue(after.armedAt >= NOW + 2 * DAY)
        // It is not this run's ask either.
        assertFalse(SupportReminder.sessionShown)
    }

    @Test
    fun theFirstRunCardIsTheIntroOnceAndIsTheLadderFirstRung() {
        open()
        runBlocking { store.noteSupportFirstSeen(NOW) }
        assertTrue(host.firstRunReady)
        assertFalse(host.firstRunOpen)
        assertTrue(runBlocking { host.showFirstRun() })
        assertEquals(SponsorAsk(SponsorPlace.Setup, asking = true, note = true), host.ask)
        assertTrue(host.firstRunOpen)
        val shown = counters()
        assertEquals(1, shown.places[SponsorPlace.Setup]?.shown)
        // It does not spend the shared clock or this run's ask: only the first ask waits for day 3.
        assertEquals(0L, shown.snoozedUntil)
        assertTrue(shown.armedAt >= NOW + 2 * DAY)
        assertFalse(SupportReminder.sessionShown)
        // Sponsor goes to the list of ways as everywhere, and the card is still the first run's.
        host.go(com.tmplayer.ui.about.SponsorStep.Ways)
        assertTrue(host.firstRunOpen)
        assertTrue(host.back())
        // Maybe later (Back from the first step too) is the ladder's first rung: 7 days, nothing is shown after.
        host.backOrPutOff()
        settle()
        assertNull(host.ask)
        assertFalse(host.firstRunOpen)
        assertEquals(1, counters().snoozeStep)
        assertTrue(counters().snoozedUntil >= NOW + 6 * DAY)
        // Never twice: a second sign in on this device (or a replay) gets no card.
        assertFalse(runBlocking { host.showFirstRun() })
        assertNull(host.ask)
    }

    @Test
    fun theFirstRunCardWaitsForTheGatesAndNeverShowsWhereASponsorScreenMayNot() {
        // Not read yet: not ready, and nothing shows (nothing fails open).
        assertFalse(host.firstRunReady)
        assertFalse(runBlocking { host.showFirstRun() })
        // Read, but no way to pay yet (Play before its prices): not ready.
        host.kidsLock = false
        host.pinProfile = false
        host.gatesRead = true
        assertFalse(host.firstRunReady)
        assertFalse(runBlocking { host.showFirstRun() })
        assertEquals(0, counters().places[SponsorPlace.Setup]?.shown ?: 0)
        // A kids lock or a PIN profile is a read answer too, so the step ends without a card, counted as nothing.
        host.kidsLock = true
        assertTrue(host.firstRunReady)
        assertFalse(runBlocking { host.showFirstRun() })
        host.kidsLock = false
        host.pinProfile = true
        assertTrue(host.firstRunReady)
        assertFalse(runBlocking { host.showFirstRun() })
        // Asking off (the switch every ask obeys).
        host.pinProfile = false
        host.way = SponsorWay.Coffee()
        SupportReminder.asking = false
        assertFalse(runBlocking { host.showFirstRun() })
        SupportReminder.asking = true
        // "Don't ask again" and a supporter stay silent: a card that asks is an ask.
        runBlocking { store.sponsorDontAskAgain() }
        assertFalse(runBlocking { host.showFirstRun() })
        assertEquals(0, counters().places[SponsorPlace.Setup]?.shown ?: 0)
    }

    @Test
    fun theFirstRunCardWaitsForAFirstUseQuestionAndAnotherSponsorWindow() {
        open()
        com.tmplayer.data.FirstUseAsks.notificationsUp(true)
        assertFalse(runBlocking { host.showFirstRun() })
        assertEquals(0, counters().places[SponsorPlace.Setup]?.shown ?: 0)
        com.tmplayer.data.FirstUseAsks.notificationsUp(false)
        host.openFromSettings()
        assertFalse(runBlocking { host.showFirstRun() })
        host.dismiss()
        assertTrue(runBlocking { host.showFirstRun() })
    }

    @Test
    fun theFirstRunCardLeavesWhenTheLockComesOnUnderIt() {
        open()
        assertTrue(runBlocking { host.showFirstRun() })
        host.kidsLock = true
        assertFalse("the step ends and the card is not drawn", host.firstRunOpen)
    }

    @Test
    fun theCodeThatStandsInForTheFirstRunCardKeepsItOpenAndBackComesBack() {
        open()
        assertTrue(runBlocking { host.showFirstRun() })
        host.showScan(SponsorScan("upi://pay?pa=x", "₹99", SponsorPlace.Setup))
        assertNull(host.ask)
        assertTrue(host.firstRunOpen)
        host.scanBack()
        assertEquals(SponsorPlace.Setup, host.ask?.place)
        assertTrue(host.firstRunOpen)
    }

    @Test
    fun aLinkOutAsksHowItWentOnTheNextReturnOnly() {
        open()
        host.openFromSettings()
        host.resumed()
        assertNull(host.thanks)
        host.linkedOut()
        assertNull(host.ask)
        host.resumed()
        assertEquals(SponsorThanksStep.Return, host.thanks)
        host.thanksDone()
        host.resumed()
        assertNull(host.thanks)
    }

    @Test
    fun yesISupportedKeepsTheHonourBadgeWithItsDate() {
        open()
        host.linkedOut()
        host.resumed()
        host.supported()
        settle()
        assertTrue(counters().supporter)
        assertEquals(NOW, counters().supporterSince)
    }

    @Test
    fun theCodeTakesTheSheetsPlaceAndBackBringsTheSheetBack() {
        open()
        host.open(SponsorPlace.Home)
        val code = SponsorScan("upi://pay?pa=x&am=99.00&cu=INR", "₹99", SponsorPlace.Home)
        host.showScan(code)
        assertNull("the sheet makes way for the code", host.ask)
        assertEquals(code, host.scan)
        assertTrue(host.up)
        host.scanBack()
        assertNull(host.scan)
        assertEquals(SponsorAsk(SponsorPlace.Home, asking = true, note = true), host.ask)
        settle()
        // The card's press and then Sponsor's, each counted at the place.
        assertEquals(2, counters().places[SponsorPlace.Home]?.tapped)
    }

    @Test
    fun doneUnderTheCodeAsksWhetherItWentThrough() {
        open()
        host.openFromSettings()
        host.showScan(SponsorScan("https://buymeacoffee.com/x", null, SponsorPlace.Settings))
        host.scanDone()
        assertNull(host.scan)
        assertNull(host.ask)
        assertEquals(SponsorThanksStep.Return, host.thanks)
    }

    @Test
    fun backOnTheSetupPagesCodeLeavesNothingUp() {
        open()
        host.showScan(SponsorScan("upi://pay?pa=x", "₹49", SponsorPlace.Setup))
        host.scanBack()
        assertFalse(host.up)
    }

    @Test
    fun aLockThatCameOnUnderTheCodeShowsNoSheetOrThanks() {
        open()
        host.openFromSettings()
        host.showScan(SponsorScan("upi://pay?pa=x", "₹99", SponsorPlace.Settings))
        host.kidsLock = true
        host.scanBack()
        assertNull(host.ask)
        host.showScan(SponsorScan("upi://pay?pa=x", "₹99", SponsorPlace.Settings))
        host.scanDone()
        assertNull(host.thanks)
    }

    @Test
    fun aPromptWaitsWhileTheCodeIsUp() = runBlocking {
        open()
        realUse()
        host.showScan(SponsorScan("upi://pay?pa=x", "₹99", SponsorPlace.Settings))
        assertFalse(host.prompt(SponsorPlace.FinishedVideo))
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
        const val NOW = 1_780_000_000_000L
    }
}
