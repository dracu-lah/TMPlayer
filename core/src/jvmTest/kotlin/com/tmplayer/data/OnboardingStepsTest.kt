package com.tmplayer.data

import com.tmplayer.data.OnboardingSteps.Inputs
import com.tmplayer.data.OnboardingSteps.Outcome
import com.tmplayer.data.OnboardingSteps.State
import com.tmplayer.data.OnboardingSteps.Step
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

/** The first run's notifications and support steps: order, skip paths, what is stored and when it is armed. */
class OnboardingStepsTest {

    private val both = Inputs(notificationsOff = true, supportOffered = true)
    private val armed = State(armed = true)

    @Test
    fun `notifications come first, then support, then nothing`() {
        assertEquals(Step.Notifications, OnboardingSteps.next(armed, both))
        val afterNotes = armed.with(Step.Notifications, Outcome.Skipped)
        assertEquals(Step.Support, OnboardingSteps.next(afterNotes, both))
        assertNull(OnboardingSteps.next(afterNotes.with(Step.Support, Outcome.Skipped), both))
    }

    @Test
    fun `nothing shows until the first run armed it, so an updated install sees none`() {
        assertNull(OnboardingSteps.next(State(), both))
        assertNull(OnboardingSteps.next(OnboardingSteps.decode(null), both))
        assertNull(OnboardingSteps.next(OnboardingSteps.decode("notifications=skipped"), both))
    }

    @Test
    fun `the notifications step is skipped where it does not apply or is already granted`() {
        // Android 12 and older, a television, the desktop, and granted: notificationsOff is false.
        val none = Inputs(notificationsOff = false, supportOffered = true)
        assertEquals(Step.Support, OnboardingSteps.next(armed, none))
        assertEquals(listOf(Step.Support), OnboardingSteps.applicable(none))
    }

    @Test
    fun `the support step is left out of a build without support links`() {
        val play = Inputs(notificationsOff = true, supportOffered = false)
        assertEquals(Step.Notifications, OnboardingSteps.next(armed, play))
        assertNull(OnboardingSteps.next(armed.with(Step.Notifications, Outcome.Skipped), play))
        assertNull(OnboardingSteps.next(armed, Inputs()))
    }

    @Test
    fun `a no keeps the notifications step in its settings form until it is skipped or granted`() {
        val denied = armed.with(Step.Notifications, Outcome.Denied)
        assertEquals(Step.Notifications, OnboardingSteps.next(denied, both))
        // Turned on in the system settings: nothing is off any more, on to support.
        assertEquals(Step.Support, OnboardingSteps.next(denied, both.copy(notificationsOff = false)))
        assertEquals(Step.Support, OnboardingSteps.next(denied.with(Step.Notifications, Outcome.Skipped), both))
    }

    @Test
    fun `a granted answer and an opened page are never shown again`() {
        val done = armed.with(Step.Notifications, Outcome.Done).with(Step.Support, Outcome.Opened)
        assertNull(OnboardingSteps.next(done, both))
    }

    @Test
    fun `step positions count the steps this device has`() {
        assertEquals(listOf(Step.Notifications, Step.Support), OnboardingSteps.applicable(both))
        assertEquals(listOf(Step.Notifications), OnboardingSteps.applicable(Inputs(notificationsOff = true)))
    }

    @Test
    fun `the stored text round trips and garbage reads as nothing armed`() {
        val state = armed.with(Step.Notifications, Outcome.Denied).with(Step.Support, Outcome.Opened)
        assertEquals("armed;notifications=denied;support=opened", OnboardingSteps.encode(state))
        assertEquals(state, OnboardingSteps.decode(OnboardingSteps.encode(state)))
        assertNull(OnboardingSteps.encode(State()))
        for (junk in listOf("", ";;;", "armed;;x=y;notifications=maybe", "\u0000", "a".repeat(100_000))) {
            val read = OnboardingSteps.decode(junk)
            // Never throws, and an unknown value shows nothing extra.
            assertEquals(emptyMap<Step, Outcome>(), read.outcomes)
        }
        assertEquals(State(armed = true), OnboardingSteps.decode("armed;notifications=maybe"))
    }

    @Test
    fun `the first run arms the steps once, a replay and an update do not, and outcomes are stored`() = runBlocking {
        val file = Files.createTempDirectory("tm-onboarding").resolve(SettingsStore.FILE_NAME).toFile()
        val store = SettingsStore(SettingsStore.openDataStore(file))
        // An install that was only updated: nothing armed, a recorded outcome changes nothing.
        store.markOnboardingStep(Step.Support, Outcome.Opened)
        assertEquals(State(), store.onboardingSteps.first())

        store.armSetup()
        store.markSetupDone()
        assertEquals(firstRun, store.onboardingSteps.first())

        store.markOnboardingStep(Step.Notifications, Outcome.Skipped)
        store.markOnboardingStep(Step.Support, Outcome.Opened)
        // A replay from Settings runs the question again and does not arm or reset anything.
        store.replaySetup()
        store.markSetupDone()
        assertEquals(
            firstRun.with(Step.Notifications, Outcome.Skipped).with(Step.Support, Outcome.Opened),
            store.onboardingSteps.first(),
        )
    }

    private val withEngine = Inputs(engineChoice = true, notificationsOff = true, supportOffered = true)
    private val firstRun = State(armed = true, engineOffered = true)

    @Test
    fun `the player step comes first, then notifications and support`() {
        assertEquals(Step.Engine, OnboardingSteps.next(firstRun, withEngine))
        val afterEngine = firstRun.with(Step.Engine, Outcome.Picked)
        assertEquals(Step.Notifications, OnboardingSteps.next(afterEngine, withEngine))
        assertEquals(listOf(Step.Engine, Step.Notifications, Step.Support), OnboardingSteps.applicable(withEngine, firstRun))
    }

    @Test
    fun `an answered or skipped player step is never shown again`() {
        for (outcome in listOf(Outcome.Picked, Outcome.Skipped)) {
            assertEquals(Step.Support, OnboardingSteps.next(firstRun.with(Step.Engine, outcome).with(Step.Notifications, Outcome.Done), withEngine))
        }
    }

    @Test
    fun `the player step is left out where there is no engine to choose`() {
        // F-Droid, a build without VLC, VLC failed to load, or the viewer already picked one.
        val noChoice = withEngine.copy(engineChoice = false)
        assertEquals(Step.Notifications, OnboardingSteps.next(firstRun, noChoice))
        assertEquals(listOf(Step.Notifications, Step.Support), OnboardingSteps.applicable(noChoice, firstRun))
        assertNull(OnboardingSteps.next(firstRun, Inputs()))
    }

    @Test
    fun `an existing install never sees the player step, whatever it has stored`() {
        // Armed by an older version: no marker.
        val old = OnboardingSteps.decode("armed;notifications=skipped")
        assertEquals(false, old.engineOffered)
        assertEquals(Step.Support, OnboardingSteps.next(old, withEngine))
        assertEquals(Step.Notifications, OnboardingSteps.next(OnboardingSteps.decode("armed"), withEngine))
        assertNull(OnboardingSteps.next(State(), withEngine))
        assertNull(OnboardingSteps.next(OnboardingSteps.decode("ask_engine"), withEngine))
        assertEquals(listOf(Step.Notifications, Step.Support), OnboardingSteps.applicable(withEngine, old))
    }

    @Test
    fun `the player step's stored text round trips and garbage around it is harmless`() {
        val state = firstRun.with(Step.Engine, Outcome.Picked).with(Step.Notifications, Outcome.Done)
        assertEquals("armed;ask_engine;engine=picked;notifications=done", OnboardingSteps.encode(state))
        assertEquals(state, OnboardingSteps.decode(OnboardingSteps.encode(state)))
        assertEquals(firstRun, OnboardingSteps.decode("armed;ask_engine;engine=banana;engine="))
        assertEquals(State(armed = true), OnboardingSteps.decode("armed;ask_engine_please;ENGINE"))
    }

    private fun storeIn(name: String): SettingsStore =
        SettingsStore(SettingsStore.openDataStore(Files.createTempDirectory(name).resolve(SettingsStore.FILE_NAME).toFile()))

    @Test
    fun `a fresh install arms the player step once, and answering it is remembered`() = runBlocking {
        val store = storeIn("tm-engine-first")
        store.armSetup()
        store.markSetupDone()
        assertEquals(firstRun, store.onboardingSteps.first())

        store.markOnboardingStep(Step.Engine, Outcome.Picked)
        assertEquals(firstRun.with(Step.Engine, Outcome.Picked), store.onboardingSteps.first())
        // A replay from Settings does not arm it again.
        store.replaySetup()
        store.markSetupDone()
        assertEquals(firstRun.with(Step.Engine, Outcome.Picked), store.onboardingSteps.first())
    }

    @Test
    fun `an install armed by an older version never gets the player step, even after its next sign in`() = runBlocking {
        val store = storeIn("tm-engine-old")
        // What an older version wrote: armed, no marker, no device flag.
        store.armSetup()
        store.markSetupDone()
        store.clearEverything()
        // Signed out and in again: the device was set up once, so it is not a first time device.
        store.armSetup()
        store.markSetupDone()
        assertEquals(armed, store.onboardingSteps.first())
    }

    @Test
    fun `signing out and in again does not ask a second time, after an answer or without one`() = runBlocking {
        for (answered in listOf(true, false)) {
            val store = storeIn("tm-engine-signout")
            store.armSetup()
            store.markSetupDone()
            if (answered) store.markOnboardingStep(Step.Engine, Outcome.Skipped)
            store.clearEverything()
            assertEquals(State(), store.onboardingSteps.first())
            store.armSetup()
            store.markSetupDone()
            assertFalse("answered=$answered", store.onboardingSteps.first().engineOffered)
        }
    }

    @Test
    fun `a profile signing out while others stay does not bring the step back for the next one`() = runBlocking {
        val store = storeIn("tm-engine-profile")
        store.armSetup()
        store.markSetupDone()
        store.markOnboardingStep(Step.Engine, Outcome.Picked)
        store.clearAccountData()
        // The step is the device's: its record stays with the device, not with the account.
        assertEquals(firstRun.with(Step.Engine, Outcome.Picked), store.onboardingSteps.first())
    }

    @Test
    fun `an unreadable device flag counts as seen, so a bad file shows nothing`() = runBlocking {
        val file = Files.createTempDirectory("tm-engine-garbage").resolve(SettingsStore.FILE_NAME).toFile()
        val data = SettingsStore.openDataStore(file)
        data.edit { it[androidx.datastore.preferences.core.stringPreferencesKey("engine_step_seen")] = "\u0000".repeat(50) }
        val store = SettingsStore(data)
        store.armSetup()
        store.markSetupDone()
        assertEquals(armed, store.onboardingSteps.first())
    }
}
