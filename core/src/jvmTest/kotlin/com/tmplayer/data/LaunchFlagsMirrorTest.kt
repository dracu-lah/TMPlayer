package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The launch flags the Android shell mirrors for its first frame follow the whole store, never one edit. */
class LaunchFlagsMirrorTest {

    private lateinit var dir: File
    private val seen = ArrayList<Triple<String?, Boolean, Boolean>>()

    @Before
    fun setUp() {
        Accounts.resetForTest(null)
        dir = Files.createTempDirectory("launch-flags-test").toFile()
        SettingsStore.onLaunchFlagsChanged = { folder, locked, openLast -> seen += Triple(folder, locked, openLast) }
    }

    @After
    fun tearDown() {
        SettingsStore.onLaunchFlagsChanged = null
        Accounts.resetForTest(null)
        dir.deleteRecursively()
    }

    private class SandboxStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = mutex.withLock {
            transform(state.value).toPreferences().also { state.value = it }
        }
    }

    @Test
    fun `every change mirrors what the store holds after it`() = runBlocking {
        val store = SettingsStore(SettingsStore.openDataStore(File(dir, SettingsStore.FILE_NAME)))
        store.setPin("2468")
        store.setLockOnOpen(true)
        assertEquals(Triple(null, true, false), seen.last())
        store.setOpenLastChat(true)
        assertEquals("a later change keeps the lock mirrored", Triple(null, true, true), seen.last())
        // Signing one profile out keeps the device's app lock: the mirror must not read "unlocked".
        store.clearAccountData()
        assertTrue("the lock survives a profile sign out", seen.last().second)
        store.setLockOnOpen(false)
        assertEquals(false, seen.last().second)
        store.setKidsLock(true)
        assertTrue("the kids lock in force asks first too", seen.last().second)
        store.clearAppLock()
        assertEquals(false, seen.last().second)
    }

    @Test
    fun `a sandbox store never touches the real launch mirror`() = runBlocking {
        val sandbox = SettingsStore(SandboxStore())
        sandbox.setPin("1357")
        sandbox.setLockOnOpen(false)
        sandbox.clearAppLock()
        sandbox.setOpenLastChat(true)
        assertTrue("demo mode wrote $seen", seen.isEmpty())
    }

}
