package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The flag the setup after sign in is gated on, on every device. */
class SetupFlagTest {

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-setup").resolve(SettingsStore.FILE_NAME).toFile()),
    )

    @Test
    fun `an install that never saw a sign in screen is not asked`() = runBlocking {
        // Somebody signed in before the setup existed: no sign in screen, so nothing arms it.
        assertFalse(store().setupPending.first())
    }

    @Test
    fun `a sign in screen arms it and finishing or skipping ends it`() = runBlocking {
        val settings = store()
        settings.armSetup()
        assertTrue(settings.setupPending.first())
        // Arming twice (every sign in step arms) changes nothing.
        settings.armSetup()
        assertTrue(settings.setupPending.first())
        settings.markSetupDone()
        assertFalse(settings.setupPending.first())
    }

    @Test
    fun `signing out and in again asks again`() = runBlocking {
        val settings = store()
        settings.armSetup()
        settings.markSetupDone()
        settings.clearEverything()
        assertFalse("not before the sign in screen", settings.setupPending.first())
        settings.armSetup()
        assertTrue(settings.setupPending.first())
    }

    @Test
    fun `settings can run it again`() = runBlocking {
        val settings = store()
        settings.replaySetup()
        assertTrue(settings.setupPending.first())
        settings.markSetupDone()
        assertFalse(settings.setupPending.first())
    }

    @Test
    fun `the flag is separate from the choices the setup makes`() = runBlocking {
        val settings = store()
        settings.armSetup()
        settings.setLowStorageMode(true)
        settings.markSetupDone()
        settings.replaySetup()
        assertTrue(settings.lowStorageMode.first())
    }

    @Test
    fun `finishing the setup leaves the tour to be offered on its own`() = runBlocking {
        val settings = store()
        settings.armSetup()
        settings.markSetupDone()
        // No longer part of the setup: the shell offers it once, after the chat choice.
        assertEquals(SettingsStore.TourState.Never, settings.tourState.first())
        // Waiting to be shown from an earlier offer: put back to the offer, not marked done.
        settings.openTour()
        settings.replaySetup()
        settings.markSetupDone()
        assertEquals(SettingsStore.TourState.Never, settings.tourState.first())
    }

    @Test
    fun `a tour already taken or turned down stays done through the setup`() = runBlocking {
        val settings = store()
        settings.markTourDone()
        settings.replaySetup()
        settings.markSetupDone()
        assertEquals(SettingsStore.TourState.Done, settings.tourState.first())
    }

    @Test
    fun `the Tips card is due until the tour is taken or dismissed, then never again`() = runBlocking {
        val settings = store()
        settings.armSetup()
        settings.markSetupDone()
        assertTrue(SettingsStore.tipsDue(settings.tourState.first()))
        // Dismissed for good: one tap, and a rerun of the setup does not bring it back.
        settings.markTourDone()
        assertFalse(SettingsStore.tipsDue(settings.tourState.first()))
        settings.replaySetup()
        settings.markSetupDone()
        assertFalse(SettingsStore.tipsDue(settings.tourState.first()))
        // Taking it is not due either.
        assertFalse(SettingsStore.tipsDue(SettingsStore.TourState.Pending))
    }

    @Test
    fun `running it again from Settings is a replay, a sign in is not`() = runBlocking {
        val settings = store()
        settings.armSetup()
        assertTrue(settings.setupPending.first())
        assertFalse(settings.setupReplay.first())
        settings.markSetupDone()
        settings.replaySetup()
        assertTrue(settings.setupPending.first())
        assertTrue(settings.setupReplay.first())
        // A sign in screen over a replay is a sign in again: the strict question.
        settings.armSetup()
        assertFalse(settings.setupReplay.first())
        settings.markSetupDone()
        assertFalse(settings.setupPending.first())
        assertFalse(settings.setupReplay.first())
    }

    @Test
    fun `a fresh install ends with streaming mode on and crash reports off`() = runBlocking {
        val settings = store()
        settings.armSetup()
        settings.markSetupDone()
        assertTrue("streaming mode (Stream) is on for a fresh install", settings.lowStorageModeNow())
        assertFalse("crash reports are off until Settings turns them on", settings.crashReportsNow())
        assertFalse(settings.crashReports.first())
        // Nothing in the setup writes the answer: it stays unanswered, so Settings asks once.
        assertFalse("the crash switch was never written", settings.crashReportsAsked.first())
    }

    @Test
    fun `only my folders is read once and forgotten`() = runBlocking {
        val settings = store()
        assertFalse(settings.takeOnlyFolders())
        settings.storeOnlyFoldersForTest(true)
        assertTrue(settings.takeOnlyFolders())
        assertFalse(settings.takeOnlyFolders())
    }

    @Test
    fun `a fresh install starts with Low storage mode on, an updated or answered one does not change`() = runBlocking {
        val fresh = store()
        assertFalse("off until a sign in screen", fresh.lowStorageModeNow())
        fresh.armSetup()
        assertTrue(fresh.lowStorageModeNow())
        // Turned off by the viewer: arming again (every sign in step arms) does not turn it back on.
        fresh.setLowStorageMode(false)
        fresh.armSetup()
        assertFalse(fresh.lowStorageModeNow())

        val signedIn = store()
        signedIn.markSignedIn()
        signedIn.armSetup()
        assertFalse("an install that was signed in before keeps off", signedIn.lowStorageModeNow())

        val answered = store()
        answered.setLowStorageMode(false)
        answered.armSetup()
        assertFalse(answered.lowStorageModeNow())
    }

    @Test
    fun `the retired mini player switch is removed on first read and never read again`() = runBlocking {
        val settings = store()
        // Nothing stored: nothing to do, no crash.
        settings.dropRetiredMiniPlayer()
        assertFalse(settings.hasMiniPlayerForTest())
        settings.storeMiniPlayerForTest(false)
        assertTrue(settings.hasMiniPlayerForTest())
        settings.dropRetiredMiniPlayer()
        assertFalse(settings.hasMiniPlayerForTest())
        settings.dropRetiredMiniPlayer()
        assertFalse(settings.hasMiniPlayerForTest())
    }

    // ---- T0.5: every fresh install starts in Dark, existing stores keep System ----------------

    @Test
    fun `a fresh television install starts in Dark`() = runBlocking {
        val settings = store()
        settings.armSetup(tvDarkByDefault = true)
        assertEquals(ThemeChoice.Dark, settings.themeChoice.first())
        // Arming again (every sign in step arms) and finishing leave it as it is.
        settings.armSetup(tvDarkByDefault = true)
        settings.markSetupDone()
        assertEquals(ThemeChoice.Dark, settings.themeChoice.first())
    }

    @Test
    fun `a phone, a tablet or a desktop first run also starts in Dark`() = runBlocking {
        val settings = store()
        settings.armSetup()
        assertEquals(ThemeChoice.Dark, settings.themeChoice.first())
    }

    @Test
    fun `an install that was already used keeps what it has, even a theme that was never written`() = runBlocking {
        // Signed in before the new default existed: not fresh, so System is written once and kept.
        val updatedData = SettingsStore.openDataStore(Files.createTempDirectory("tm-setup").resolve(SettingsStore.FILE_NAME).toFile())
        updatedData.updateData {
            it.toMutablePreferences().apply { this[androidx.datastore.preferences.core.booleanPreferencesKey("signed_in")] = true }.toPreferences()
        }
        val updated = SettingsStore(updatedData)
        updated.armSetup(tvDarkByDefault = true)
        assertEquals(ThemeChoice.System, updated.themeChoice.first())
        // Setup already seen on an older store with no explicit theme: stays System.
        val seenData = SettingsStore.openDataStore(Files.createTempDirectory("tm-setup").resolve(SettingsStore.FILE_NAME).toFile())
        seenData.updateData {
            it.toMutablePreferences().apply { this[androidx.datastore.preferences.core.stringPreferencesKey("setup")] = "done" }.toPreferences()
        }
        val seen = SettingsStore(seenData)
        seen.armSetup(tvDarkByDefault = true)
        assertEquals(ThemeChoice.System, seen.themeChoice.first())
        // A theme that was chosen stays chosen.
        val chosen = store()
        chosen.setThemeChoice(ThemeChoice.Light)
        chosen.armSetup(tvDarkByDefault = true)
        assertEquals(ThemeChoice.Light, chosen.themeChoice.first())
    }

    @Test
    fun `a theme chosen or restored after the default wins`() = runBlocking {
        val settings = store()
        settings.armSetup(tvDarkByDefault = true)
        settings.setThemeChoice(ThemeChoice.Light)
        assertEquals(ThemeChoice.Light, settings.themeChoice.first())
    }

    @Test
    fun `a first run turns All chats on in the write that ends the chats step, once`() = runBlocking {
        val settings = store()
        settings.armSetup()
        assertEquals(AddedMode.Unanswered, settings.addedChats.first().mode)
        settings.finishChatsStep(allChats = true)
        val choice = settings.addedChats.first()
        assertEquals(AddedMode.All, choice.mode)
        assertTrue(choice.answered)
        assertEquals(null, choice.ids)
        // Switched off in Settings (the picker writes Picked): a later setup never turns it back on.
        settings.markSetupDone()
        settings.setAddedChats(listOf(AddedChat(7, "Seven")))
        settings.replaySetup()
        settings.finishChatsStep(allChats = true)
        assertEquals(AddedChoice(AddedMode.Picked, listOf(AddedChat(7, "Seven"))), settings.addedChats.first())
    }

    @Test
    fun `without the flag, and for a stored answer, the choice is left alone`() = runBlocking {
        val plain = store()
        plain.armSetup()
        plain.finishChatsStep()
        assertEquals(AddedMode.Unanswered, plain.addedChats.first().mode)
        val picked = store()
        picked.setAddedChats(listOf(AddedChat(3, "Three")))
        picked.armSetup()
        picked.finishChatsStep(allChats = true)
        assertEquals(AddedChoice(AddedMode.Picked, listOf(AddedChat(3, "Three"))), picked.addedChats.first())
        // All chats with picks kept beside it stays as it is.
        val all = store()
        all.setAddedChoice(AddedChoice(AddedMode.All, listOf(AddedChat(5, "Five"))))
        all.armSetup()
        all.finishChatsStep(allChats = true)
        assertEquals(AddedChoice(AddedMode.All, listOf(AddedChat(5, "Five"))), all.addedChats.first())
    }

    @Test
    fun `a first run goes from the chats step to the sponsor card to done, and stays pending in between`() = runBlocking {
        val settings = store()
        settings.armSetup()
        assertFalse(settings.setupCard.first())
        settings.finishChatsStep(allChats = true)
        // The card is still part of the setup: nothing else of the shell may show.
        assertTrue(settings.setupPending.first())
        assertTrue(settings.setupCard.first())
        assertFalse(settings.setupReplay.first())
        assertEquals(AddedMode.All, settings.addedChats.first().mode)
        // A second call (a late effect) does not skip the card.
        settings.finishChatsStep()
        assertTrue(settings.setupCard.first())
        // The card's end, shown or skipped, ends the setup and keeps the first ask at day 3.
        settings.markSetupDone()
        assertFalse(settings.setupPending.first())
        assertFalse(settings.setupCard.first())
        assertTrue(settings.supportCountersNow().armedAt >= System.currentTimeMillis() + 2 * 24L * 60 * 60 * 1000)
        // A late chats step after it changes nothing (the tour offer, a replay's answer).
        settings.finishChatsStep(allChats = true)
        assertFalse(settings.setupPending.first())
    }

    @Test
    fun `a replay from Settings ends at the chats step with no card`() = runBlocking {
        val settings = store()
        settings.setAddedChats(listOf(AddedChat(2, "Two")))
        settings.replaySetup()
        settings.finishChatsStep(allChats = true)
        assertFalse(settings.setupPending.first())
        assertFalse(settings.setupCard.first())
        assertEquals(AddedChoice(AddedMode.Picked, listOf(AddedChat(2, "Two"))), settings.addedChats.first())
        assertEquals("a replay never moves the first ask", 0L, settings.supportCountersNow().armedAt)
    }

    @Test
    fun `an install that never armed the setup is not walked into the card or given All chats`() = runBlocking {
        val settings = store()
        settings.finishChatsStep(allChats = true)
        assertFalse(settings.setupCard.first())
        assertFalse(settings.setupPending.first())
        assertEquals(AddedMode.Unanswered, settings.addedChats.first().mode)
    }

    @Test
    fun `garbage in the stored mode counts as unanswered and is overwritten by the default`() = runBlocking {
        // The store reads the mode through AddedChats.modeOf: unknown, empty and huge text are all "unanswered".
        assertEquals(AddedMode.Unanswered, AddedChats.modeOf("\u0000 ???"))
        assertEquals(AddedMode.Unanswered, AddedChats.modeOf(""))
        assertEquals(AddedMode.Unanswered, AddedChats.modeOf("x".repeat(100_000)))
        val settings = store()
        settings.armSetup()
        settings.finishChatsStep(allChats = true)
        assertEquals(AddedMode.All, settings.addedChats.first().mode)
    }

    @Test
    fun `sign out wipes the choice, so the next first run gets the default again`() = runBlocking {
        val settings = store()
        settings.armSetup()
        settings.finishChatsStep(allChats = true)
        settings.markSetupDone()
        settings.setAddedChats(listOf(AddedChat(9, "Nine")))
        settings.clearEverything()
        assertEquals(AddedMode.Unanswered, settings.addedChats.first().mode)
        settings.armSetup()
        settings.finishChatsStep(allChats = true)
        assertEquals(AddedMode.All, settings.addedChats.first().mode)
    }
}
