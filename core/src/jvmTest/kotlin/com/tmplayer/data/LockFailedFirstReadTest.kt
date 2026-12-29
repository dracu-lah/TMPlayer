package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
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
    fun aToggleMadeFromTheStandInKeepsTheListOnDisk() = runBlocking<Unit> {
        val file = leftByLastRun {
            kidsOn()
            setHomeChannels(listOf("a", "b"), setOf("a"))
        }
        if (!file.takeAway()) return@runBlocking
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertEquals(emptySet(), store.appLock.first().kidsChats)
        file.setReadable(true, false)
        // What the screen does with a tap on a chat it shows as not allowed.
        store.editKidsChats(add = setOf(7L))
        store.setHomeChannelOn(listOf("a", "b"), "b", on = false)
        assertEquals(setOf(5L, 7L), store.kidsChatsNow())
        assertEquals(setOf("a", "b"), store.homeLayout.first().channelsOff)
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
    fun onlySettingsNeverReadAreMarkedAsSuch() = runBlocking<Unit> {
        val file = leftByLastRun { setHomeOrder(listOf("recent", "continue")) }
        if (!file.takeAway()) return@runBlocking
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertTrue(store.homeLayout.first().unread)
        file.setReadable(true, false)
        val read = withTimeout(60_000) { store.homeLayout.first { !it.unread } }
        assertEquals(listOf("recent", "continue"), read.order)
        // The mark is never saved.
        store.setHomeCarousel(false)
        assertFalse(store.homeLayout.first().unread)
    }

    @Test
    fun aFreshInstallHasNoLock() = runBlocking<Unit> {
        val file = Files.createTempDirectory("tm-lock-fresh").resolve(SettingsStore.FILE_NAME).toFile()
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertEquals(AppLockSettings(), store.appLock.first())
        assertNull(store.kidsAllowedChats.first())
        assertFalse(store.kidsLockedNow())
    }

    private val pinKey = stringPreferencesKey("app_pin")
    private val onOpenKey = booleanPreferencesKey("app_lock_on_open")
    private val kidsKey = booleanPreferencesKey("kids_lock")

    private fun locksAt(file: File) = LockMemory(file, pinKey, onOpenKey, kidsKey)

    private fun newLocksFile() = Files.createTempDirectory("tm-locks").resolve("s.locks").toFile()

    private fun LockMemory.allOn() = standIn().let { it[pinKey] != null && it[onOpenKey] == true && it[kidsKey] == true }

    @Test
    fun aLateEmissionOfAnOlderStateNeverOverwritesTheLocks() = runBlocking<Unit> {
        val locked = mutablePreferencesOf(pinKey to "set", onOpenKey to true, kidsKey to true).toPreferences()
        val heard = MutableStateFlow(emptyPreferences())
        var stored = emptyPreferences()
        // What a collector is handed lags behind what is written.
        val late = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = heard
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                transform(stored).also { stored = it }
        }
        val file = newLocksFile()
        val store = SafeDataStore(late, locksAt(file))
        val seen = mutableListOf<Preferences>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { store.data.collect { seen += it } }
        store.updateData { locked }
        heard.value = mutablePreferencesOf(probe to "older").toPreferences()
        withTimeout(30_000) { while (seen.none { it[probe] == "older" }) delay(10) }
        assertTrue(locksAt(file).allOn())
        collector.cancel()
    }

    @Test
    fun aReadThatWorksWakesTheCollectorsStillWaiting() = runBlocking<Unit> {
        var broken = true
        var failed = 0
        val stored = mutablePreferencesOf(probe to "real").toPreferences()
        val failing = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                if (broken) {
                    failed++
                    throw IOException("disk")
                }
                emit(stored)
                awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = transform(stored)
        }
        val store = SafeDataStore(failing)
        var latest: String? = null
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { store.data.collect { latest = it[probe] } }
        // The fourth failure waits four seconds.
        withTimeout(30_000) { while (failed < 4) delay(10) }
        broken = false
        assertEquals("real", store.data.first()[probe])
        withTimeout(1_500) { while (latest != "real") delay(10) }
        collector.cancel()
    }

    @Test
    fun anEmptyOrGarbageLocksFileLocksEverything() {
        for (bytes in listOf(byteArrayOf(), byteArrayOf(99), byteArrayOf(-1), byteArrayOf(0, 0), "not locks".encodeToByteArray())) {
            val file = newLocksFile().apply { writeBytes(bytes) }
            assertTrue(locksAt(file).allOn(), bytes.toList().toString())
        }
    }

    @Test
    fun aLocksFileThatCannotBeWrittenIsNotLeftSayingLess() {
        val file = newLocksFile().apply { writeBytes(byteArrayOf(0)) }
        file.setWritable(false, false)
        if (file.canWrite()) return
        val locks = locksAt(file)
        locks.keep(mutablePreferencesOf(pinKey to "set", kidsKey to true).toPreferences())
        assertFalse(file.exists())
        assertTrue(locks.allOn())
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
