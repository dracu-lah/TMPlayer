package com.tmplayer.data

import com.tmplayer.data.StorageNudge.Migration
import com.tmplayer.data.StorageNudge.State
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The two storage popups: when each is due, the ladder, the limit, the stored text and the clock. */
class StorageNudgeTest {

    private val day = 24L * 60 * 60 * 1000
    private val gib = 1024L * 1024 * 1024
    private val t0 = 1_800_000_000_000L

    @Test
    fun `the limit is a tenth of the device, at least 1 GB and at most 10 GB`() {
        assertEquals(gib, StorageNudge.limitBytes(8 * gib))
        assertEquals(gib, StorageNudge.limitBytes(0))
        assertEquals(gib, StorageNudge.limitBytes(-5))
        assertEquals(gib, StorageNudge.limitBytes(Long.MIN_VALUE))
        assertEquals(4 * gib, StorageNudge.limitBytes(40 * gib))
        assertEquals(10 * gib, StorageNudge.limitBytes(256 * gib))
        assertEquals(10 * gib, StorageNudge.limitBytes(Long.MAX_VALUE))
        assertEquals(64 * gib / 10, StorageNudge.limitBytes(64 * gib))
    }

    @Test
    fun `cache bytes leave the kept downloads out and cannot wrap`() {
        val figures = StorageChart.Figures(
            downloads = 50 * gib, unfinished = 1, recent = 2, unmatched = 3, pictures = 4, deviceTotal = 0, deviceFree = 0,
        )
        assertEquals(10L, StorageNudge.cacheBytes(figures))
        val wild = figures.copy(unfinished = Long.MAX_VALUE, recent = Long.MAX_VALUE, unmatched = -9, pictures = Long.MAX_VALUE)
        assertEquals(Long.MAX_VALUE, StorageNudge.cacheBytes(wild))
    }

    @Test
    fun `the migration popup asks only an install with no stored answer, and only once`() {
        assertTrue(StorageNudge.migrationDue(unset = true, state = State(), now = t0))
        // An explicit answer, either way, is never asked about.
        assertFalse(StorageNudge.migrationDue(unset = false, state = State(), now = t0))
        // Answered, or asked twice: done.
        assertFalse(StorageNudge.migrationDue(true, StorageNudge.migrationAnswered(State()), t0))
    }

    @Test
    fun `Ask me later waits seven days and is offered once`() {
        val first = State()
        assertTrue(StorageNudge.laterOffered(first))
        val later = StorageNudge.migrationLater(first, t0)
        assertEquals(Migration.Later, later.migration)
        assertFalse(StorageNudge.laterOffered(later))
        assertFalse(StorageNudge.migrationDue(true, later, t0 + 6 * day))
        assertTrue(StorageNudge.migrationDue(true, later, t0 + 7 * day))
        // Closed again without a choice: it was the last ask.
        val last = StorageNudge.migrationLater(later, t0 + 7 * day)
        assertEquals(Migration.Done, last.migration)
        assertFalse(StorageNudge.migrationDue(true, last, t0 + 400 * day))
    }

    @Test
    fun `a clock set back never makes the wait years long`() {
        // Written at a clock far ahead, read at a normal one: the stamp is further off than any wait.
        val later = StorageNudge.migrationLater(State(), t0 + 900 * day)
        assertTrue(StorageNudge.migrationDue(true, later, t0))
        val asked = StorageNudge.sizeAsked(State(), t0 + 900 * day)
        assertTrue(StorageNudge.sizeDue(2 * gib, gib, asked, t0))
        // A clock that moves forward a lot just ends the wait.
        assertTrue(StorageNudge.sizeDue(2 * gib, gib, StorageNudge.sizeAsked(State(), t0), t0 + 8 * day))
        // Stamps near the numeric ends neither throw nor wrap.
        assertTrue(StorageNudge.migrationDue(true, State(Migration.Later, laterUntil = Long.MAX_VALUE), Long.MIN_VALUE))
        assertTrue(StorageNudge.migrationDue(true, State(Migration.Later, laterUntil = Long.MAX_VALUE), t0))
        assertTrue(StorageNudge.migrationDue(true, State(Migration.Later, laterUntil = -1), t0))
        StorageNudge.sizeAsked(State(), Long.MAX_VALUE)
        StorageNudge.sizeAsked(State(), Long.MIN_VALUE)
    }

    @Test
    fun `the size popup is due only past the limit`() {
        assertFalse(StorageNudge.sizeDue(gib, gib, State(), t0))
        assertFalse(StorageNudge.sizeDue(0, gib, State(), t0))
        assertTrue(StorageNudge.sizeDue(gib + 1, gib, State(), t0))
        assertFalse(StorageNudge.sizeDue(Long.MAX_VALUE, 0, State(), t0))
        assertFalse(StorageNudge.sizeDue(Long.MAX_VALUE, -1, State(), t0))
    }

    @Test
    fun `the size ladder waits 7, 14 and 30 days and then stops after the fourth ask`() {
        var state = State()
        var now = t0
        val waits = listOf(7, 14, 30)
        for ((index, wait) in waits.withIndex()) {
            assertTrue("ask ${index + 1} is due", StorageNudge.sizeDue(5 * gib, gib, state, now))
            state = StorageNudge.sizeAsked(state, now)
            assertFalse(StorageNudge.sizeDue(5 * gib, gib, state, now + 1))
            assertFalse(StorageNudge.sizeDue(5 * gib, gib, state, now + wait * day - 1))
            now += wait * day
            assertTrue(StorageNudge.sizeDue(5 * gib, gib, state, now))
        }
        state = StorageNudge.sizeAsked(state, now)
        assertEquals(StorageNudge.MAX_ASKS, state.sizeAsks)
        assertFalse(StorageNudge.sizeDue(5 * gib, gib, state, now + 1_000 * day))
        // Asking more never moves past the last rung.
        assertEquals(StorageNudge.MAX_ASKS, StorageNudge.sizeAsked(state, now).sizeAsks)
    }

    @Test
    fun `Don't ask again stops it at any rung and a clean cache never undoes that`() {
        val never = StorageNudge.sizeNever(StorageNudge.sizeAsked(State(), t0))
        assertFalse(StorageNudge.sizeDue(5 * gib, gib, never, t0 + 100 * day))
        val measured = StorageNudge.sizeMeasured(never, cacheBytes = 0, limit = gib)
        assertTrue(measured.sizeNever)
        assertEquals(0, measured.sizeAsks)
        assertFalse(StorageNudge.sizeDue(5 * gib, gib, measured, t0 + 100 * day))
    }

    @Test
    fun `back under the limit starts the ladder over, still over leaves it alone`() {
        val asked = StorageNudge.sizeAsked(StorageNudge.sizeAsked(State(), t0), t0 + 7 * day)
        assertEquals(asked, StorageNudge.sizeMeasured(asked, cacheBytes = 3 * gib, limit = gib))
        val clean = StorageNudge.sizeMeasured(asked, cacheBytes = gib, limit = gib)
        assertEquals(0, clean.sizeAsks)
        assertEquals(0L, clean.sizeUntil)
        assertTrue(StorageNudge.sizeDue(3 * gib, gib, clean, t0 + 8 * day))
        // An unknown limit changes nothing.
        assertEquals(asked, StorageNudge.sizeMeasured(asked, cacheBytes = 0, limit = 0))
    }

    @Test
    fun `a popup waits for every reason there is`() {
        val clear = StorageNudge.Surroundings()
        assertTrue(StorageNudge.mayAsk(clear))
        for (blocked in listOf(
            clear.copy(notSettled = true), clear.copy(playing = true), clear.copy(locked = true), clear.copy(kidsLock = true),
            clear.copy(firstRunSteps = true), clear.copy(anotherWindow = true), clear.copy(offPage = true),
        )) {
            assertFalse("$blocked", StorageNudge.mayAsk(blocked))
        }
    }

    @Test
    fun `the ladder says whether it could ask without measuring`() {
        assertTrue(StorageNudge.sizeMayAsk(State(), t0))
        val asked = StorageNudge.sizeAsked(State(), t0)
        assertFalse(StorageNudge.sizeMayAsk(asked, t0 + day))
        assertTrue(StorageNudge.sizeMayAsk(asked, t0 + 7 * day))
        assertFalse(StorageNudge.sizeMayAsk(StorageNudge.sizeNever(State()), t0))
    }

    @Test
    fun `the stored text round trips and garbage reads as the untouched state`() {
        val state = State(Migration.Later, t0 + 7 * day, 2, t0 + 14 * day, true)
        assertEquals(state, StorageNudge.decode(StorageNudge.encode(state)))
        assertNull(StorageNudge.encode(State()))
        assertEquals(State(), StorageNudge.decode(null))
        val junk = listOf(
            "", " ", ";;;;", "p;0;0;0", "p;0;0;0;0;0", "x;0;0;0;0", "p;-1;0;0;0", "p;0;9;0;0", "p;0;-1;0;0", "p;0;0;-3;0",
            "p;0;0;0;2", "p;a;b;c;d", "p;99999999999999999999;0;0;0", "\u0000", "a".repeat(100_000), "p;0;0;0;1".repeat(50),
        )
        for (text in junk) {
            val read = StorageNudge.decode(text)
            // Never throws, and what it returns is a state the rules can use.
            StorageNudge.migrationDue(true, read, t0)
            StorageNudge.sizeDue(2 * gib, gib, read, t0)
            assertEquals(State(), read)
        }
    }

    @Test
    fun `the store tells an unset Stream from an explicit Download while playing and keeps the popups' memory`() = runBlocking {
        val file = Files.createTempDirectory("tm-nudge").resolve(SettingsStore.FILE_NAME).toFile()
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertTrue("an updated install has no stored answer", store.lowStorageModeUnset())
        assertFalse(store.lowStorageModeNow())
        assertEquals(State(), store.storageNudge.first())

        store.updateStorageNudge { StorageNudge.migrationLater(it, t0) }
        store.updateStorageNudge { StorageNudge.sizeAsked(it, t0) }
        assertEquals(Migration.Later, store.storageNudgeNow().migration)
        assertEquals(1, store.storageNudgeNow().sizeAsks)

        // Download while playing on purpose is a stored false: no longer unset, and still off.
        store.setLowStorageMode(false)
        assertFalse(store.lowStorageModeUnset())
        assertFalse(store.lowStorageModeNow())

        // Back to the untouched state removes the key.
        store.updateStorageNudge { State() }
        assertEquals(State(), store.storageNudgeNow())
    }

    @Test
    fun `a fresh install is given Stream by its first sign in screen so it is never unset`() = runBlocking {
        val file = Files.createTempDirectory("tm-nudge-fresh").resolve(SettingsStore.FILE_NAME).toFile()
        val store = SettingsStore(SettingsStore.openDataStore(file))
        store.armSetup()
        assertFalse(store.lowStorageModeUnset())
        assertTrue(store.lowStorageModeNow())
    }
}
