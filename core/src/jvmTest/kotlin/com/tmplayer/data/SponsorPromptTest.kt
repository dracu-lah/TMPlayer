package com.tmplayer.data

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * The one clock for every place that may ask for a sponsorship: the snooze ladder, never,
 * supporter, the safety gates, the setup step, the atomic claim, the slider and the UPI link, and
 * what an install from before the clock sees.
 */
class SponsorPromptTest {

    private val dir = Files.createTempDirectory("tm-sponsor").toFile()
    private val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))

    private val day = 24L * 60 * 60 * 1000
    private val start = 1_800_000_000_000L

    @Before
    fun fresh() {
        ChatGate.set(null)
        Accounts.resetForTest(AccountBook(AccountStore(java.io.File(java.nio.file.Files.createTempDirectory("gate").toFile(), Accounts.FILE_NAME))))
        SupportReminder.resetSession()
    }

    @After
    fun reset() {
        SupportReminder.asking = true
        SupportReminder.links = true
        SupportReminder.notify = true
        SupportReminder.forcedRung = 0
        SupportReminder.resetSession()
    }

    /** An install that has been used for 20 days with 9 finished videos and 5 downloads. */
    private fun used(
        step: Int = 0,
        snoozedUntil: Long = 0L,
        never: Boolean = false,
        supporter: Boolean = false,
        ladderDone: Boolean = false,
        armedAt: Long = 0L,
    ) = SponsorState(
        firstSeenAt = start - 20 * day,
        watches = 9,
        downloads = 5,
        snoozedUntil = snoozedUntil,
        step = step,
        never = never,
        supporter = supporter,
        ladderDone = ladderDone,
        armedAt = armedAt,
    )

    private val asking = listOf(
        SponsorPlace.Home, SponsorPlace.FinishedVideo, SponsorPlace.PlayerEnd, SponsorPlace.Download,
        SponsorPlace.Empty, SponsorPlace.Update, SponsorPlace.Notification, SponsorPlace.Web,
    )

    // ---- the ladder --------------------------------------------------------------------------

    @Test
    fun `remind me climbs 7, 14, 30 days and then only Settings is left`() {
        var state = used()
        var now = start
        val named = mutableListOf<Int?>()
        repeat(4) {
            val decline = SponsorPrompt.remindLater(state, now)
            named += decline.days
            state = decline.state
            if (decline.days != null) {
                assertEquals(now + decline.days!! * day, state.snoozedUntil)
                // Every place waits, the Settings row and the thank you do not.
                for (place in asking) assertFalse("$place", SponsorPrompt.shouldAsk(place, now + 1, state))
                assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Settings, now + 1, state))
                now = state.snoozedUntil
            }
        }
        assertEquals(listOf(7, 14, 30, null), named)
        assertEquals(SponsorSnooze.MAX_STEP, state.step)
        assertTrue(state.silent)
        // Long after the 30 days: still only the Settings row and the thank you.
        for (place in asking) assertFalse("$place", SponsorPrompt.shouldAsk(place, now + 400 * day, state))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Settings, now + 400 * day, state))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Thanks, now + 400 * day, state))
    }

    @Test
    fun `the step stays between zero and three whatever it is given`() {
        assertEquals(0, SponsorSnooze.clamp(-5))
        assertEquals(3, SponsorSnooze.clamp(99))
        assertEquals(7, SponsorSnooze.days(-1))
        assertNull(SponsorSnooze.days(3))
        assertNull(SponsorSnooze.days(Int.MAX_VALUE))
        assertEquals(3, SponsorSnooze.next(Int.MAX_VALUE))
        // A state with a step out of range still decides.
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.Home, start, used(step = 99)))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Home, start, used(step = -4)))
    }

    @Test
    fun `a decline hands back the state before, for the ten second undo`() {
        val before = used(step = 1, snoozedUntil = start - 1)
        val decline = SponsorPrompt.remindLater(before, start, SponsorPlace.Home)
        assertEquals(before, decline.undo)
        assertEquals(2, decline.state.step)
        assertEquals(1, decline.state.count(SponsorPlace.Home).reminded)
        val never = SponsorPrompt.dontAskAgain(before)
        assertEquals(before, never.undo)
        assertTrue(never.state.never)
        assertNull(never.days)
        assertEquals(10_000L, SponsorPrompt.UNDO_MS)
    }

    @Test
    fun `a shown ask starts the seven day gap for every place, whatever the answer`() {
        val after = SponsorPrompt.shown(used(), SponsorPlace.FinishedVideo, start)
        assertEquals(start + 7 * day, after.snoozedUntil)
        assertEquals(1, after.count(SponsorPlace.FinishedVideo).shown)
        for (place in asking) assertFalse("$place", SponsorPrompt.shouldAsk(place, start + 7 * day - 1, after))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Home, start + 7 * day, after))
        // Settings and the thank you leave the clock alone.
        assertEquals(0L, SponsorPrompt.shown(used(), SponsorPlace.Settings, start).snoozedUntil)
        assertEquals(0L, SponsorPrompt.shown(used(), SponsorPlace.Thanks, start).snoozedUntil)
    }

    // ---- who stays silent --------------------------------------------------------------------

    @Test
    fun `never silences every place but Settings and the thank you`() {
        val state = used(never = true)
        for (place in asking + SponsorPlace.Setup) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, state))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Settings, start, state))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Thanks, start, state))
    }

    @Test
    fun `a supporter and the old ladder's end see no ask`() {
        for (state in listOf(used(supporter = true), used(ladderDone = true))) {
            for (place in asking + SponsorPlace.Setup) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, state))
            assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Settings, start, state))
            assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Thanks, start, state))
        }
    }

    @Test
    fun `an install that never asked starts at step zero and is asked once it has used the app`() {
        for (place in asking) assertTrue("$place", SponsorPrompt.shouldAsk(place, start, used()))
    }

    // ---- the safety gates --------------------------------------------------------------------

    @Test
    fun `the kids lock and a PIN protected profile mean no payment screen anywhere`() {
        for (gates in listOf(SponsorGates(kidsLock = true), SponsorGates(pinProfile = true))) {
            for (place in SponsorPlace.entries) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, used(), gates))
        }
    }

    @Test
    fun `nothing asks over a playing, buffering or stalled video`() {
        for (gates in listOf(SponsorGates(playingVideo = true), SponsorGates(bufferingOrStalled = true))) {
            for (place in asking + SponsorPlace.Setup) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, used(), gates))
        }
        // Paused or finished: the player's end card may show.
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.PlayerEnd, start, used(), SponsorGates()))
    }

    @Test
    fun `the first minutes of the first run are quiet`() {
        val gates = SponsorGates(firstMinutesOfFirstRun = true)
        for (place in asking) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, used(), gates))
        // The setup step is the first run's own page.
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Setup, start, SponsorState(), gates))
    }

    @Test
    fun `one ask per run of the app, but the background notification is not counted per run`() {
        val gates = SponsorGates(sessionAsked = true)
        for (place in asking - SponsorPlace.Notification) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, used(), gates))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Notification, start, used(), gates))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Settings, start, used(), gates))
    }

    @Test
    fun `the notification keeps to eight in the morning until ten at night, and a wrong hour counts as night`() {
        for (hour in 8..21) assertTrue("$hour", SponsorPrompt.shouldAsk(SponsorPlace.Notification, start, used(), SponsorGates(localHour = hour)))
        for (hour in listOf(22, 23, 0, 1, 7, -1, 24, 99, Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertFalse("$hour", SponsorPrompt.shouldAsk(SponsorPlace.Notification, start, used(), SponsorGates(localHour = hour)))
        }
        // Night does not stop a card in the app, only the notification.
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Home, start, used(), SponsorGates(localHour = 3)))
    }

    // ---- use thresholds ----------------------------------------------------------------------

    @Test
    fun `each place waits for its own use`() {
        val day2 = SponsorState(firstSeenAt = start - 2 * day, watches = 5, downloads = 3)
        // Five finished videos on day 2: the video places and the notification, not the day 3 ones.
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.FinishedVideo, start, day2))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.PlayerEnd, start, day2))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Notification, start, day2))
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.Home, start, day2))
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.Empty, start, day2))
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.Update, start, day2))
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.Web, start, day2))
        // The download line waits for the third finished download.
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Download, start, day2))
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.Download, start, day2.copy(downloads = 2)))
        // Day 3 with nothing watched: Home, but not the video places.
        val day3 = SponsorState(firstSeenAt = start - 3 * day)
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Home, start, day3))
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.FinishedVideo, start, day3))
        // The first day, whatever was done.
        val first = SponsorState(firstSeenAt = start - 2 * 3_600_000L, watches = 40, downloads = 40)
        for (place in asking) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, first))
        // Never counted at all.
        for (place in asking) assertFalse("$place", SponsorPrompt.shouldAsk(place, start, SponsorState(watches = 99, downloads = 99)))
    }

    // ---- the setup step ----------------------------------------------------------------------

    @Test
    fun `the setup step never spends the clock, it only moves the first ask to day three`() {
        val fresh = SponsorState(firstSeenAt = start)
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.Setup, start, fresh))
        val after = SponsorPrompt.shown(fresh, SponsorPlace.Setup, start)
        assertEquals(0L, after.snoozedUntil)
        assertEquals(0, after.step)
        assertEquals(start + 3 * day, after.armedAt)
        // Shown once, first run only.
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.Setup, start + 1, after))
        // Five videos on day 2 would be enough elsewhere, but not before day 3.
        val busy = after.copy(watches = 9)
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.FinishedVideo, start + 2 * day, busy))
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.FinishedVideo, start + 3 * day, busy))
    }

    // ---- the store: the claim, the race, the migration, the undo -----------------------------

    @Test
    fun `two places racing for the same moment cannot both pass`() = runBlocking {
        settings.noteSupportFirstSeen(start - 20 * day)
        repeat(6) { settings.noteSupportCompleted("1_$it", start - 10 * day + it * 3_600_000L) }
        val racers = listOf(SponsorPlace.FinishedVideo, SponsorPlace.PlayerEnd, SponsorPlace.Home, SponsorPlace.Notification)
        val results = racers.map { place -> async { settings.claimSponsorAsk(place, start, SponsorGates()) } }.awaitAll()
        assertEquals(results.toString(), 1, results.count { it })
        val counters = settings.supportCountersNow()
        assertEquals(1, counters.windows)
        assertEquals(start + 7 * day, counters.snoozedUntil)
        // The loser is not recorded as shown.
        assertEquals(1, counters.places.values.sumOf { it.shown })
    }

    @Test
    fun `claiming through the reminder marks the run, and Settings and the setup do not`() = runBlocking {
        settings.noteSupportFirstSeen(start - 20 * day)
        repeat(6) { settings.noteSupportCompleted("1_$it", start - 10 * day + it * 3_600_000L) }
        assertTrue(SupportReminder.claim(settings, start, SponsorPlace.Settings))
        assertTrue(SupportReminder.claim(settings, start, SponsorPlace.Thanks))
        assertFalse(SupportReminder.sessionShown)
        assertEquals(0L, settings.supportCountersNow().snoozedUntil)
        assertTrue(SupportReminder.claim(settings, start, SponsorPlace.Home))
        assertTrue(SupportReminder.sessionShown)
        assertFalse(SupportReminder.claim(settings, start + 30 * day, SponsorPlace.Home))
    }

    @Test
    fun `the notification and its star rung count as one ask on the shared clock`() = runBlocking {
        settings.noteSupportFirstSeen(start - 20 * day)
        repeat(6) { settings.noteSupportCompleted("1_$it", start - 10 * day + it * 3_600_000L) }
        assertEquals(SupportReminder.NudgeRung.Star, SupportReminder.claimNudgeRung(settings, start, localHour = 12))
        val after = settings.supportCountersNow()
        assertEquals(start, after.nudgedAt)
        assertEquals(start, after.starAskedAt)
        assertEquals(start + 7 * day, after.snoozedUntil)
        // Not a second one in the week, from the notification or from a window.
        assertNull(SupportReminder.claimNudgeRung(settings, start + 6 * day, localHour = 12))
        assertFalse(SupportReminder.claim(settings, start + 6 * day))
        // A week on, the star rung is behind it: money, once.
        assertEquals(SupportReminder.NudgeRung.Coffee, SupportReminder.claimNudgeRung(settings, start + 7 * day, localHour = 12))
    }

    @Test
    fun `an install from before the clock keeps its history and loses its fourteen day snooze`() = runBlocking {
        // What the last release wrote: a window shown 5 days ago, snoozed for 14 days, and no
        // clock marker. Nothing else of the new keys exists.
        val file = Files.createTempDirectory("tm-sponsor-old").toFile().resolve(SettingsStore.FILE_NAME)
        val data = SettingsStore.openDataStore(file)
        data.edit {
            it[androidx.datastore.preferences.core.longPreferencesKey("support_first_seen")] = start - 40 * day
            it[androidx.datastore.preferences.core.longPreferencesKey("support_watches")] = 9L
            it[androidx.datastore.preferences.core.longPreferencesKey("support_asked_at")] = start - 5 * day
            it[androidx.datastore.preferences.core.longPreferencesKey("support_windows")] = 2L
            it[androidx.datastore.preferences.core.longPreferencesKey("support_snoozed_until")] = start + 9 * day
        }
        val legacy = SettingsStore(data)
        // Read as it is before any write: the old snooze is ignored, the history is kept.
        val before = legacy.supportCountersNow()
        assertEquals(0L, before.snoozedUntil)
        assertEquals(2, before.windows)
        assertEquals(0, before.snoozeStep)
        assertFalse(before.finished)
        // The next launch clears it for good, and the first ask starts the shared clock at step 0.
        legacy.noteSupportFirstSeen(start)
        assertEquals(start - 40 * day, legacy.supportCountersNow().firstSeenAt)
        assertTrue(SupportReminder.claim(legacy, start))
        val after = legacy.supportCountersNow()
        assertEquals(start + 7 * day, after.snoozedUntil)
        assertEquals(0, after.snoozeStep)
        assertEquals(3, after.windows)
    }

    @Test
    fun `an old install that said never or supported or finished the ladder stays silent`() = runBlocking {
        for (key in listOf("support_never", "support_supporter")) {
            val file = Files.createTempDirectory("tm-sponsor-old").toFile().resolve(SettingsStore.FILE_NAME)
            val data = SettingsStore.openDataStore(file)
            data.edit {
                it[androidx.datastore.preferences.core.longPreferencesKey("support_first_seen")] = start - 40 * day
                it[androidx.datastore.preferences.core.longPreferencesKey("support_watches")] = 9L
                it[androidx.datastore.preferences.core.booleanPreferencesKey(key)] = true
            }
            SupportReminder.resetSession()
            assertFalse(key, SupportReminder.claim(SettingsStore(data), start))
            assertFalse(key, SupportReminder.claimNudge(SettingsStore(data), start, localHour = 12))
        }
        val file = Files.createTempDirectory("tm-sponsor-old").toFile().resolve(SettingsStore.FILE_NAME)
        val data = SettingsStore.openDataStore(file)
        data.edit {
            it[androidx.datastore.preferences.core.longPreferencesKey("support_first_seen")] = start - 40 * day
            it[androidx.datastore.preferences.core.longPreferencesKey("support_watches")] = 9L
            it[androidx.datastore.preferences.core.longPreferencesKey("support_asked")] = 3L
        }
        SupportReminder.resetSession()
        assertFalse(SupportReminder.claim(SettingsStore(data), start))
    }

    @Test
    fun `remind me, never and undo work through the store and survive sign out`() = runBlocking {
        settings.noteSupportFirstSeen(start - 20 * day)
        val first = settings.sponsorRemindLater(start, SponsorPlace.Home)
        assertEquals(7, first.days)
        assertEquals(1, settings.supportCountersNow().snoozeStep)
        assertEquals(start + 7 * day, settings.supportCountersNow().snoozedUntil)
        settings.undoSponsorDecline(first)
        assertEquals(0, settings.supportCountersNow().snoozeStep)
        assertEquals(0, settings.supportCountersNow().places.size)
        settings.sponsorRemindLater(start)
        settings.sponsorRemindLater(start + 7 * day)
        val third = settings.sponsorRemindLater(start + 21 * day)
        assertEquals(30, third.days)
        assertEquals(3, settings.supportCountersNow().snoozeStep)
        val never = settings.sponsorDontAskAgain()
        assertTrue(settings.supportCountersNow().neverAgain)
        settings.undoSponsorDecline(never)
        assertFalse(settings.supportCountersNow().neverAgain)
        settings.sponsorDontAskAgain()
        settings.noteSponsorTapped(SponsorPlace.Home)
        settings.markSupporter(start)
        settings.markSupporter(start + day)
        settings.noteSupportDownloadFinished()
        settings.clearEverything()
        val kept = settings.supportCountersNow()
        assertTrue(kept.neverAgain)
        assertEquals(3, kept.snoozeStep)
        assertEquals(start, kept.supporterSince)
        assertEquals(1, kept.downloads)
        assertEquals(1, kept.places.getValue(SponsorPlace.Home).tapped)
    }

    @Test
    fun `an undo keeps a badge earned in between`() = runBlocking {
        val decline = settings.sponsorRemindLater(start)
        settings.markSupporter(start + 1)
        settings.undoSponsorDecline(decline)
        val c = settings.supportCountersNow()
        assertTrue(c.supporter)
        assertEquals(0, c.snoozeStep)
    }

    // ---- the slider and the UPI link ---------------------------------------------------------

    @Test
    fun `the slider has five notches and defaults to 99`() {
        assertEquals(listOf(0, 49, 99, 199, 499), SponsorPrompt.NOTCHES)
        assertEquals(99, SponsorPrompt.DEFAULT_NOTCH)
        assertEquals(99, SponsorPrompt.notchOrDefault(-3))
        assertEquals(99, SponsorPrompt.notchOrDefault(1234))
        assertEquals(499, SponsorPrompt.notchOrDefault(499))
        assertEquals("49.00", SponsorPrompt.upiAmount(49))
        assertEquals("99.00", SponsorPrompt.upiAmount(99))
        assertEquals("199.00", SponsorPrompt.upiAmount(199))
        assertEquals("499.00", SponsorPrompt.upiAmount(499))
        assertNull(SponsorPrompt.upiAmount(0))
        assertNull(SponsorPrompt.upiAmount(50))
        assertNull(SponsorPrompt.upiAmount(-99))
        assertNull(SponsorPrompt.upiAmount(Int.MAX_VALUE))
    }

    @Test
    fun `the upi link gets the amount and the rupee once`() {
        val base = "upi://pay?pa=someone@bank&pn=TMPlayer&cu=INR&tn=TMPlayer%20support"
        assertEquals(
            "upi://pay?pa=someone@bank&pn=TMPlayer&tn=TMPlayer%20support&am=99.00&cu=INR",
            SponsorPrompt.upiLink(base, 99),
        )
        // An older amount is replaced, never doubled.
        val twice = SponsorPrompt.upiLink(SponsorPrompt.upiLink(base, 49), 499)
        assertEquals(1, Regex("am=").findAll(twice).count())
        assertEquals(1, Regex("cu=INR").findAll(twice).count())
        assertTrue(twice.endsWith("am=499.00&cu=INR"))
        // "Maybe later" and a value that is no notch leave the link as it was.
        assertEquals(base, SponsorPrompt.upiLink(base, 0))
        assertEquals(base, SponsorPrompt.upiLink(base, 7))
        // A link with no query, and an empty one, do not throw.
        assertEquals("upi://pay?am=49.00&cu=INR", SponsorPrompt.upiLink("upi://pay", 49))
        assertEquals("?am=49.00&cu=INR", SponsorPrompt.upiLink("", 49))
    }

    // ---- garbage and extremes ----------------------------------------------------------------

    @Test
    fun `the places string survives its own encoding and any garbage`() {
        val places = mapOf(
            SponsorPlace.Home to SponsorPlaceCount(2, 1, 0),
            SponsorPlace.Setup to SponsorPlaceCount(1, 0, 0),
        )
        assertEquals(places, SponsorPrompt.decodePlaces(SponsorPrompt.encodePlaces(places)))
        assertEquals("", SponsorPrompt.encodePlaces(mapOf(SponsorPlace.Web to SponsorPlaceCount())))
        assertTrue(SponsorPrompt.decodePlaces(null).isEmpty())
        assertTrue(SponsorPrompt.decodePlaces("").isEmpty())
        assertTrue(SponsorPrompt.decodePlaces("garbage").isEmpty())
        assertTrue(SponsorPrompt.decodePlaces("Nowhere=1,2,3;Home=a,b,c;Home=1,2;=;;;").isEmpty())
        assertTrue(SponsorPrompt.decodePlaces("x".repeat(100_000)).isEmpty())
        // Counts out of range are pulled in.
        val wild = SponsorPrompt.decodePlaces("Home=-5,2147483647,3")
        assertEquals(SponsorPlaceCount(0, 1_000_000, 3), wild.getValue(SponsorPlace.Home))
    }

    @Test
    fun `the rules are total, even for the extreme clocks`() {
        val extremes = listOf(Long.MIN_VALUE, -1L, 0L, 1L, start, Long.MAX_VALUE)
        for (now in extremes) for (place in SponsorPlace.entries) {
            SponsorPrompt.shouldAsk(place, now, used())
            SponsorPrompt.shouldAsk(place, now, SponsorState(firstSeenAt = Long.MAX_VALUE, snoozedUntil = Long.MAX_VALUE))
            SponsorPrompt.shown(used(), place, now)
            SponsorPrompt.remindLater(used(), now, place)
        }
        // A clock at the end of time saturates instead of wrapping around into the past.
        assertEquals(Long.MAX_VALUE, SponsorPrompt.remindLater(used(), Long.MAX_VALUE).state.snoozedUntil)
        assertEquals(Long.MAX_VALUE, SponsorPrompt.shown(used(), SponsorPlace.Home, Long.MAX_VALUE).snoozedUntil)
    }
}
