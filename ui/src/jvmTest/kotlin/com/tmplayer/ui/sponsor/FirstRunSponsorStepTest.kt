package com.tmplayer.ui.sponsor

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SupportReminder
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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
 * The first run's last step over a real settings store and the real sponsor host: the card is claimed
 * once, stays until it is answered, and then the setup is done; where a sponsor screen may not show
 * (the kids lock, a PIN profile, no way to pay, no sponsor flow at all) the step ends without it and
 * without counting an ask.
 */
@OptIn(ExperimentalTestApi::class)
class FirstRunSponsorStepTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val job = SupervisorJob()
    private lateinit var store: SettingsStore
    private lateinit var host: SponsorHost

    @Before
    fun setUp() {
        SupportReminder.resetSession()
        SupportReminder.asking = true
        SupportReminder.links = true
        store = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
        host = SponsorHost(store, CoroutineScope(job + Dispatchers.Default))
        runBlocking {
            store.armSetup()
            store.finishChatsStep(allChats = true)
        }
    }

    @After
    fun tearDown() {
        SupportReminder.resetSession()
        com.tmplayer.data.FirstUseAsks.reset()
    }

    private fun open() {
        host.kidsLock = false
        host.pinProfile = false
        host.gatesRead = true
        host.way = SponsorWay.Coffee()
    }

    private fun pending() = runBlocking { store.setupPending.first() }

    private fun shown() = runBlocking { store.supportCountersNow() }.places[SponsorPlace.Setup]?.shown ?: 0

    @Test
    fun `the card is claimed once, stays up until it is put off, and then the setup is done`() = runComposeUiTest {
        open()
        setContent { TmMaterialTheme(dark = true) { FirstRunSponsorStep(store, host) } }
        waitUntil(timeoutMillis = 30_000) { host.firstRunOpen }
        assertEquals(SponsorPlace.Setup, host.ask?.place)
        assertTrue("the setup is still on while the card is", pending())
        assertEquals(1, shown())
        host.putOff()
        waitUntil(timeoutMillis = 30_000) { !pending() }
        assertNull(host.ask)
        assertFalse(runBlocking { store.setupCard.first() })
        // Maybe later is the ladder's first rung, written beside the end of the setup, in either order.
        waitUntil(timeoutMillis = 30_000) { runBlocking { store.supportCountersNow() }.snoozeStep > 0 }
        assertEquals(1, runBlocking { store.supportCountersNow() }.snoozeStep)
    }

    @Test
    fun `a card left for a payment page ends the step, and Home shows behind the thank you`() = runComposeUiTest {
        open()
        setContent { TmMaterialTheme(dark = true) { FirstRunSponsorStep(store, host) } }
        waitUntil(timeoutMillis = 30_000) { host.firstRunOpen }
        host.linkedOut()
        waitUntil(timeoutMillis = 30_000) { !pending() }
        assertEquals(1, shown())
    }

    @Test
    fun `the kids lock and a PIN profile skip the card and count nothing`() = runComposeUiTest {
        for (blocked in listOf("kids", "pin")) {
            open()
            if (blocked == "kids") host.kidsLock = true else host.pinProfile = true
            setContent { TmMaterialTheme(dark = true) { FirstRunSponsorStep(store, host) } }
            waitUntil(timeoutMillis = 30_000) { !pending() }
            assertNull(host.ask)
            assertEquals(0, shown())
            runBlocking {
                store.armSetup()
                store.finishChatsStep()
            }
        }
    }

    @Test
    fun `a host that is never ready ends the step after the wait, counting nothing`() = runComposeUiTest {
        // Gates never read (no profile answer): not ready, nothing fails open.
        setContent { TmMaterialTheme(dark = true) { FirstRunSponsorStep(store, host) } }
        waitUntil(timeoutMillis = FIRST_RUN_CARD_WAIT_MS + 6_000) { !pending() }
        assertNull(host.ask)
        assertEquals(0, shown())
    }

    @Test
    fun `without a sponsor flow the step is skipped at once, and a second sign in gets no second card`() = runComposeUiTest {
        setContent { TmMaterialTheme(dark = true) { FirstRunSponsorStep(store, null) } }
        waitUntil(timeoutMillis = 30_000) { !pending() }
        assertEquals(0, shown())
        // Shown once ever: a sign in on a device that showed it (sign out wipes the setup, not the count).
        open()
        runBlocking { store.noteSupportFirstSeen(System.currentTimeMillis()) }
        assertTrue(runBlocking { host.showFirstRun() })
        host.dismiss()
        runBlocking {
            store.clearEverything()
            store.armSetup()
            store.finishChatsStep(allChats = true)
        }
        setContent { TmMaterialTheme(dark = true) { FirstRunSponsorStep(store, host) } }
        waitUntil(timeoutMillis = 30_000) { !pending() }
        assertEquals("the count survives a sign out, so no second card", 1, shown())
        assertNull(host.ask)
    }
}
