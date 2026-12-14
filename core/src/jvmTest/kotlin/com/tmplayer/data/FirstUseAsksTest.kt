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
    fun `one prompt per moment`() {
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
            // Launch: the clean up runs. No exception, no loop.
            store.retireOldKeys()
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
        store.replaySetup()
        store.markSetupDone()
        for (key in legacyKeys) assertNull(data.data.first()[key])
    }

    @Test
    fun `the removed donation keys are dropped on launch and the old sponsor card step counts as done`() = runBlocking {
        val (store, data) = openStore("tm-donation-keys")
        data.edit { p ->
            p[stringPreferencesKey("support_places")] = "garbage;;;"
            p[androidx.datastore.preferences.core.longPreferencesKey("support_first_seen")] = 5L
            p[androidx.datastore.preferences.core.booleanPreferencesKey("support_supporter")] = true
            p[androidx.datastore.preferences.core.booleanPreferencesKey("sponsor_reminders")] = true
            p[stringPreferencesKey("setup")] = "card"
        }
        store.retireOldKeys()
        val after = data.data.first()
        assertNull(after[stringPreferencesKey("support_places")])
        assertNull(after[androidx.datastore.preferences.core.longPreferencesKey("support_first_seen")])
        assertNull(after[androidx.datastore.preferences.core.booleanPreferencesKey("support_supporter")])
        assertNull(after[androidx.datastore.preferences.core.booleanPreferencesKey("sponsor_reminders")])
        assertFalse(store.setupPending.first())
    }

    @Test
    fun `retiring the donation keys cleans each profile's own store, twice is harmless, and other keys stay`() = runBlocking {
        val keep = stringPreferencesKey("theme_choice")
        for (name in listOf("tm-retire-a", "tm-retire-b")) {
            val (store, data) = openStore(name)
            data.edit {
                it[stringPreferencesKey("support_places")] = "x"
                it[keep] = "dark"
            }
            store.retireOldKeys()
            store.retireOldKeys()
            val after = data.data.first()
            assertNull(after[stringPreferencesKey("support_places")])
            assertEquals("dark", after[keep])
        }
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
