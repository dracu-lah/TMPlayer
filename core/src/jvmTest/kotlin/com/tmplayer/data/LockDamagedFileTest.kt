package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * A settings file damaged or emptied never opens a lock it may have held. The way back in is the one
 * for a forgotten PIN: the session ended in Telegram, whose sign out clears the settings.
 */
class LockDamagedFileTest {

    private val rubbish = byteArrayOf(0x0A, 0x7F, -1, -1, -1, -1, 0x12, 0x00, 0x33)

    /** A settings file as a run before this one left it, then written over with [bytes]. */
    private suspend fun damaged(bytes: ByteArray, set: (suspend SettingsStore.() -> Unit)?): File {
        val before = Files.createTempDirectory("tm-damage-before").toFile()
        val now = Files.createTempDirectory("tm-damage-now").toFile()
        if (set != null) {
            val store = SettingsStore.openDataStore(before.resolve(SettingsStore.FILE_NAME))
            store.edit { it[stringPreferencesKey("probe")] = "old" }
            SettingsStore(store).set()
            SettingsStore(store).appLock.first()
            before.listFiles().orEmpty().filter { it.isFile && it.extension != "tmp" }.forEach { it.copyTo(now.resolve(it.name)) }
        }
        return now.resolve(SettingsStore.FILE_NAME).apply { writeBytes(bytes) }
    }

    private val kidsOn: suspend SettingsStore.() -> Unit = {
        setPin("1234")
        setKidsChats(setOf(5L))
        setKidsLock(true)
    }

    private fun copiesOf(file: File) = file.parentFile.listFiles().orEmpty().filter { it.name.endsWith(".damaged") }

    @Test
    fun aDamagedFileThatHeldTheKidsLockStaysLocked() = runBlocking<Unit> {
        val file = damaged(rubbish, kidsOn)
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertTrue(store.kidsLockedNow())
        assertTrue(store.appLock.first().standIn)
        assertEquals(emptySet(), store.kidsAllowedChats.first())
        assertNotEquals(PinCheck.Right, store.checkPin("1234"))
        assertNotEquals(PinCheck.NoPin, store.checkPin("0000"))
        assertContentEquals(rubbish, copiesOf(file).single().readBytes())
        // The way back in: the sign out.
        store.clearEverything()
        assertFalse(store.pinSetNow())
        assertFalse(store.kidsLockedNow())
        assertTrue(copiesOf(file).isEmpty())
    }

    @Test
    fun withOtherProfilesAnEndedSessionTakesOffTheStandInOnly() = runBlocking<Unit> {
        val damaged = SettingsStore(SettingsStore.openDataStore(damaged(rubbish, kidsOn)))
        damaged.clearAppLock(onlyStandIn = true)
        assertFalse(damaged.pinSetNow())
        assertFalse(damaged.kidsLockedNow())
        // A PIN somebody chose stays.
        damaged.setPin("1234")
        assertFalse(damaged.appLock.first().standIn)
        damaged.clearAppLock(onlyStandIn = true)
        assertEquals(PinCheck.Right, damaged.checkPin("1234"))
    }

    @Test
    fun anUnreadFilesStandInIsGivenUpAndItsLocksComeBackWithTheFile() = runBlocking<Unit> {
        var broken = true
        val real = mutablePreferencesOf(
            stringPreferencesKey("app_pin") to PinHash.hash("1234"),
            booleanPreferencesKey("kids_lock") to true,
        ).toPreferences()
        val disk = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                if (broken) throw IOException("disk")
                emit(real)
                awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                if (broken) throw IOException("disk")
                return transform(real)
            }
        }
        val byte = Files.createTempDirectory("tm-unread").resolve("s.locks").toFile().apply { writeBytes(byteArrayOf(5)) }
        val locks = LockMemory(byte, stringPreferencesKey("app_pin"), booleanPreferencesKey("app_lock_on_open"), booleanPreferencesKey("kids_lock"))
        val store = SettingsStore(SafeDataStore(disk, locks))
        val seen = mutableListOf<AppLockSettings>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { store.appLock.collect { seen += it } }
        withTimeout(30_000) { while (seen.isEmpty()) delay(10) }
        assertTrue(seen.last().pinSet)
        store.clearAppLock(onlyStandIn = true)
        // The screens already up hear it, not only the next run.
        withTimeout(60_000) { while (seen.last().pinSet) delay(50) }
        broken = false
        withTimeout(60_000) { while (!seen.last().pinSet) delay(50) }
        assertTrue(seen.last().kids)
        assertEquals(PinCheck.Right, store.checkPin("1234"))
        collector.cancel()
    }

    @Test
    fun aDamagedFileWithNothingKeptBesideItOpens() = runBlocking<Unit> {
        val store = SettingsStore(SettingsStore.openDataStore(damaged(rubbish, null)))
        assertEquals(AppLockSettings(), store.appLock.first())
    }

    @Test
    fun onlyTheNewestDamagedCopyIsKept() = runBlocking<Unit> {
        val file = damaged(rubbish, null)
        File(file.path + ".damaged").writeText("older")
        SettingsStore(SettingsStore.openDataStore(file)).appLock.first()
        assertContentEquals(rubbish, copiesOf(file).single().readBytes())
    }

    @Test
    fun anEmptiedFileThatHeldAPinStaysLocked() = runBlocking<Unit> {
        val store = SettingsStore(SettingsStore.openDataStore(damaged(ByteArray(0), kidsOn)))
        assertTrue(store.kidsLockedNow())
        assertNotEquals(PinCheck.Right, store.checkPin("1234"))
    }

    @Test
    fun aDamagedFileThatHeldNoPinOpens() = runBlocking<Unit> {
        val store = SettingsStore(SettingsStore.openDataStore(damaged(rubbish) {}))
        assertEquals(AppLockSettings(), store.appLock.first())
    }

    @Test
    fun anEmptyFileWithNothingKeptBesideItOpens() = runBlocking<Unit> {
        val file = damaged(ByteArray(0), null)
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertEquals(AppLockSettings(), store.appLock.first())
        assertTrue(copiesOf(file).isEmpty())
    }
}
