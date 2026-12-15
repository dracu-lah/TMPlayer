package com.tmplayer.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.tmplayer.data.FirstUseAsks.Ask
import com.tmplayer.data.FirstUseAsks.Facts
import com.tmplayer.data.FirstUseAsks.Moment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * The first run lost its player, notifications and support pages (2026-12-08): the notification
 * question and the TV home screen question now come in context, and what an older version stored
 * for the old pages is read by nothing.
 */
class FirstUseAsksTest {

    private val phone = Facts(moment = Moment.DownloadStarted, notificationsAskable = true)

    @Test
    fun `the notification question comes at the first download or the first finished video, once`() {
        assertEquals(Ask.Notifications, FirstUseAsks.due(phone))
        assertEquals(Ask.Notifications, FirstUseAsks.due(phone.copy(moment = Moment.VideoFinished)))
        // Asked before, by the old page, the Settings switch or this ask: never by itself again.
        assertNull(FirstUseAsks.due(phone.copy(notificationsAsked = true)))
        assertNull(FirstUseAsks.due(phone.copy(moment = Moment.VideoFinished, notificationsAsked = true)))
    }

    @Test
    fun `nothing asks where the system has no question, on a television or over a playing video`() {
        // Android 12 and older, or already granted: not askable.
        assertNull(FirstUseAsks.due(phone.copy(notificationsAskable = false)))
        assertNull(FirstUseAsks.due(phone.copy(playing = true)))
        assertNull(FirstUseAsks.due(phone.copy(moment = Moment.VideoFinished, playing = true)))
        // A television never gets the notification question from here, even if the facts say askable.
        assertNull(FirstUseAsks.due(phone.copy(tv = true)))
    }

    private val tv = Facts(moment = Moment.VideoFinished, tv = true, watchNextSupported = true)

    @Test
    fun `the TV home screen question comes once after the first finished video, on a television only`() {
        assertEquals(Ask.WatchNext, FirstUseAsks.due(tv))
        assertNull(FirstUseAsks.due(tv.copy(moment = Moment.DownloadStarted)))
        assertNull(FirstUseAsks.due(tv.copy(watchNextAsked = true)))
        assertNull(FirstUseAsks.due(tv.copy(watchNextOn = true)))
        assertNull(FirstUseAsks.due(tv.copy(watchNextSupported = false)))
        assertNull(FirstUseAsks.due(tv.copy(restricted = true)))
        assertNull(FirstUseAsks.due(tv.copy(playing = true)))
        // A phone, a tablet or the desktop never gets it.
        assertNull(FirstUseAsks.due(tv.copy(tv = false)))
    }

    @Test
    fun `one prompt per moment, the sponsor prompt yields to a first use ask`() {
        assertTrue(FirstUseAsks.sponsorMayShow(askUp = false, askTookMoment = false))
        assertFalse(FirstUseAsks.sponsorMayShow(askUp = true, askTookMoment = false))
        assertFalse(FirstUseAsks.sponsorMayShow(askUp = false, askTookMoment = true))
        FirstUseAsks.reset()
        assertFalse(FirstUseAsks.up)
        FirstUseAsks.notificationsUp(true)
        assertTrue(FirstUseAsks.up)
        assertTrue(FirstUseAsks.upState.value)
        FirstUseAsks.watchNextUp(true)
        FirstUseAsks.notificationsUp(false)
        assertTrue("the second ask is still up", FirstUseAsks.up)
        FirstUseAsks.watchNextUp(false)
        assertFalse(FirstUseAsks.up)
        FirstUseAsks.reset()
    }

    @Test
    fun `a finished video is offered once`() {
        FirstUseAsks.reset()
        FirstUseAsks.videoFinished(5L)
        assertEquals(5L, FirstUseAsks.finished.value)
        FirstUseAsks.finishedHandled()
        assertEquals(0L, FirstUseAsks.finished.value)
    }

    private fun openStore(name: String): Pair<SettingsStore, androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>> {
        val data = SettingsStore.openDataStore(Files.createTempDirectory(name).resolve(SettingsStore.FILE_NAME).toFile())
        return SettingsStore(data) to data
    }

    private val legacyKeys = listOf("onboarding_steps", "engine_step_seen").map { stringPreferencesKey(it) }

    @Test
    fun `a state the removed pages left, whole, half done or garbage, is dropped on launch and never read`() = runBlocking {
        val saved = listOf(
            "armed;ask_engine;engine=picked;notifications=denied;support=opened",
            "armed;ask_engine",
            "armed;notifications=skipped",
            "armed",
            "",
            ";;;=;armed;notifications=maybe",
            "\u0000".repeat(50),
            "a".repeat(100_000),
        )
        for (text in saved) {
            val (store, data) = openStore("tm-legacy")
            data.edit { p -> legacyKeys.forEach { p[it] = text } }
            // Launch: the first seen call runs the clean up. No exception, no loop.
            store.noteSupportFirstSeen(1_000L)
            val after = data.data.first()
            for (key in legacyKeys) assertNull("left behind for ${text.take(20)}", after[key])
            // And the app still opens as before: the setup can finish and nothing is armed.
            store.armSetup()
            store.markSetupDone()
            for (key in legacyKeys) assertNull(data.data.first()[key])
        }
    }

    @Test
    fun `the first run no longer arms any step, and a replay changes nothing`() = runBlocking {
        val (store, data) = openStore("tm-first-run")
        store.armSetup()
        store.markSetupDone()
        for (key in legacyKeys) assertNull(data.data.first()[key])
        val armed = store.supportCountersNow().sponsor.armedAt
        // The sponsor flow's first ask still waits for day 3 of use, as the removed setup page made it.
        assertTrue(armed >= System.currentTimeMillis() + 2L * 24 * 60 * 60 * 1000)
        store.replaySetup()
        store.markSetupDone()
        assertEquals(armed, store.supportCountersNow().sponsor.armedAt)
    }

    @Test
    fun `the first ask of the sponsor ladder holds without the setup page`() {
        val day = 24L * 60 * 60 * 1000
        val first = 1_000_000L
        val armed = SponsorState(firstSeenAt = first, armedAt = SponsorPrompt.firstAskAt(first), watches = 5)
        // Day 1 and 2: five finished videos are not enough yet.
        assertFalse(SponsorPrompt.shouldAsk(SponsorPlace.FinishedVideo, first + 2 * day, armed))
        // Day 3: the ladder's first rung, after a finished video.
        assertTrue(SponsorPrompt.shouldAsk(SponsorPlace.FinishedVideo, first + 3 * day, armed))
    }

    @Test
    fun `retiring old keys leaves the support keys and other keys alone, twice is harmless`() = runBlocking {
        val keep = stringPreferencesKey("theme_choice")
        for (name in listOf("tm-retire-a", "tm-retire-b")) {
            val (store, data) = openStore(name)
            data.edit {
                it[stringPreferencesKey("support_places")] = "x"
                it[stringPreferencesKey("support_never")] = "true"
                it[stringPreferencesKey("sponsor_reminders")] = "false"
                it[keep] = "dark"
            }
            store.retireOldKeys()
            store.retireOldKeys()
            val after = data.data.first()
            assertEquals("x", after[stringPreferencesKey("support_places")])
            assertEquals("true", after[stringPreferencesKey("support_never")])
            assertEquals("false", after[stringPreferencesKey("sponsor_reminders")])
            assertEquals("dark", after[keep])
        }
    }

    @Test
    fun `a store without support keys reads the defaults after retiring`() = runBlocking {
        val (store, _) = openStore("tm-retire-fresh")
        store.retireOldKeys()
        assertEquals(SupportReminder.Counters(), store.supportCounters.first())
    }

    @Test
    fun `the TV home screen answer is remembered, Yes turns it on and Not now leaves it off`() = runBlocking {
        val (no, _) = openStore("tm-wn-no")
        assertFalse(no.watchNextAsked.first())
        no.answerWatchNextAsk(yes = false)
        assertTrue(no.watchNextAsked.first())
        assertFalse("off by default and after Not now", no.watchNext.first())

        val (yes, _) = openStore("tm-wn-yes")
        yes.answerWatchNextAsk(yes = true)
        assertTrue(yes.watchNextAsked.first())
        assertTrue(yes.watchNext.first())
        // The answer is the device's: a sign out keeps it, so a second sign in is not asked again.
        yes.clearEverything()
        assertTrue(yes.watchNextAsked.first())
        assertFalse(yes.watchNext.first())
    }
}
