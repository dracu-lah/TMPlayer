package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The first read of the settings file failing (an I/O error, not a missing file): the kids lock and
 * the PIN must not read as off. The file is made unreadable by its permissions, so these pass over a
 * system that has none to take away (Windows, root).
 */
class LockFailedFirstReadTest {

    private val probe = stringPreferencesKey("probe")

    /**
     * A settings file as a run before this one left it, with what was kept beside it: written under
     * one name and copied, DataStore allowing one instance per file in a process.
     */
    private suspend fun leftByLastRun(set: suspend SettingsStore.() -> Unit): File {
        val before = Files.createTempDirectory("tm-lock-before").toFile()
        val store = SettingsStore.openDataStore(before.resolve(SettingsStore.FILE_NAME))
        store.edit { it[probe] = "old" }
        SettingsStore(store).set()
        SettingsStore(store).appLock.first()
        val now = Files.createTempDirectory("tm-lock-now").toFile()
        before.listFiles().orEmpty().filter { it.isFile }.forEach { it.copyTo(now.resolve(it.name)) }
        return now.resolve(SettingsStore.FILE_NAME)
    }

    private fun File.takeAway(): Boolean = setReadable(false, false) && !canRead()

    private val kidsOn: suspend SettingsStore.() -> Unit = {
        setPin("1234")
        setLockOnOpen(true)
        setKidsChats(setOf(5L))
        setKidsLock(true)
    }

    @Test
    fun aFailedFirstReadIsLockedAndRecoversByItself() = runBlocking<Unit> {
        val file = leftByLastRun(kidsOn)
        if (!file.takeAway()) return@runBlocking
        val store = SettingsStore(SettingsStore.openDataStore(file))
        val seen = mutableListOf<AppLockSettings>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { store.appLock.collect { seen += it } }
        withTimeout(30_000) { while (seen.isEmpty()) delay(10) }
        assertTrue(seen.first().let { it.pinSet && it.onOpen && it.kids })
        assertEquals(emptySet(), store.kidsAllowedChats.first())
        assertTrue(store.kidsLockedNow())
        file.setReadable(true, false)
        // No write and no new collector: the one in place reads again.
        withTimeout(60_000) { while (seen.size < 2) delay(50) }
        assertEquals(setOf(5L), seen.last().kidsChats)
        assertEquals(setOf(5L), store.kidsAllowedChats.first())
        assertEquals(PinCheck.Right, store.checkPin("1234"))
        collector.cancel()
    }

    @Test
    fun aReadThatKeepsFailingNeverOpensThePinPadAndNeverHangs() = runBlocking<Unit> {
        val file = leftByLastRun(kidsOn)
        val bytes = file.readBytes()
        if (!file.takeAway()) return@runBlocking
        val store = SettingsStore(SettingsStore.openDataStore(file))
        withTimeout(30_000) {
            repeat(3) { assertEquals(emptySet(), store.kidsAllowedChats.first()) }
            assertTrue(store.appLock.first().onOpen)
            // The pad opens on Right and on NoPin alike.
            val check = store.checkPin("1234")
            assertNotEquals<PinCheck>(PinCheck.NoPin, check)
            assertNotEquals<PinCheck>(PinCheck.Right, check)
            // Writes are passed over: nothing is written over a file that was not read.
            store.removePin()
            store.setKidsLock(false)
            assertTrue(store.appLock.first().kids)
        }
        file.setReadable(true, false)
        assertContentEquals(bytes, file.readBytes())
        assertEquals(PinCheck.Right, store.checkPin("1234"))
    }

    @Test
    fun aWriteWhileTheReadFailsKeepsTheOldData() = runBlocking<Unit> {
        val file = leftByLastRun(kidsOn)
        if (!file.takeAway()) return@runBlocking
        val raw = SettingsStore.openDataStore(file)
        raw.data.first()
        raw.edit { it[probe] = "new" }
        file.setReadable(true, false)
        assertEquals("old", raw.data.first()[probe])
        assertTrue(SettingsStore(raw).appLock.first().kids)
    }

    @Test
    fun withNoPinLastRunAnUnreadableFileLocksNothing() = runBlocking<Unit> {
        val file = leftByLastRun {}
        if (!file.takeAway()) return@runBlocking
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertEquals(AppLockSettings(), store.appLock.first())
        assertNull(store.kidsAllowedChats.first())
    }

    @Test
    fun aPinWithNoLockOnGuardsSettingsAlone() = runBlocking<Unit> {
        val file = leftByLastRun { setPin("1234") }
        if (!file.takeAway()) return@runBlocking
        val lock = SettingsStore(SettingsStore.openDataStore(file)).appLock.first()
        assertTrue(lock.pinSet)
        assertFalse(lock.onOpen || lock.kids)
    }

    @Test
    fun aPinRemovedLastRunIsNotAskedFor() = runBlocking<Unit> {
        val file = leftByLastRun {
            kidsOn()
            removePin()
        }
        if (!file.takeAway()) return@runBlocking
        assertEquals(AppLockSettings(), SettingsStore(SettingsStore.openDataStore(file)).appLock.first())
    }

    @Test
    fun withNothingKeptFromALastRunItIsLocked() = runBlocking<Unit> {
        // The first run of this version over an older one's file: nothing says whether it has a PIN.
        val file = leftByLastRun(kidsOn)
        file.parentFile.listFiles().orEmpty().filter { it != file }.forEach { it.delete() }
        if (!file.takeAway()) return@runBlocking
        val lock = SettingsStore(SettingsStore.openDataStore(file)).appLock.first()
        assertTrue(lock.pinSet && lock.onOpen && lock.kids)
    }

    @Test
    fun aFreshInstallHasNoLock() = runBlocking<Unit> {
        val file = Files.createTempDirectory("tm-lock-fresh").resolve(SettingsStore.FILE_NAME).toFile()
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertEquals(AppLockSettings(), store.appLock.first())
        assertNull(store.kidsAllowedChats.first())
        assertFalse(store.kidsLockedNow())
    }

    @Test
    fun aReadThatWorksIsMadeNoMoreOften() = runBlocking<Unit> {
        var reads = 0
        var stored = emptyPreferences()
        val counting = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                reads++
                emit(stored)
                awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                transform(stored).also { stored = it }
        }
        val store = SafeDataStore(counting)
        repeat(5) { store.data.first() }
        assertEquals(5, reads)
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { store.data.collect {} }
        store.edit { it[probe] = "new" }
        delay(400)
        // The collector's own, and the one after the write.
        assertEquals(7, reads)
        collector.cancel()
    }
}
