package com.tmplayer.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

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
            before.listFiles().orEmpty().filter { it.isFile }.forEach { it.copyTo(now.resolve(it.name)) }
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
        damaged.clearAppLock(onlyStandIn = true)
        assertEquals(PinCheck.Right, damaged.checkPin("1234"))
    }

    @Test
    fun aStandInOverAFileThatStaysUnreadableHasAWayBackToo() = runBlocking<Unit> {
        val file = damaged(rubbish, kidsOn)
        if (!(file.setReadable(false, false) && !file.canRead())) return@runBlocking
        val store = SettingsStore(SettingsStore.openDataStore(file))
        assertTrue(store.kidsLockedNow())
        store.clearAppLock(onlyStandIn = true)
        assertFalse(store.pinSetNow())
        assertFalse(store.kidsLockedNow())
        assertEquals(1, copiesOf(file).size)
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
