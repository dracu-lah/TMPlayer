package com.tmplayer.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The settings, watched and bookmark files cut short or written over with rubbish (a full disk,
 * a power cut, an old backup) start again instead of throwing at every read, which on
 * Android was a crash at every launch (HX10).
 */
class SafeDataStoreTest {

    @Test
    fun aCorruptSettingsFileStartsAgainAndIsUsable() = runBlocking<Unit> {
        val file = Files.createTempDirectory("tm-safe").resolve(SettingsStore.FILE_NAME).toFile()
        file.writeBytes(byteArrayOf(0x0A, 0x7F, -1, -1, -1, -1, 0x12, 0x00, 0x33))
        val store = SettingsStore.openDataStore(file)
        // Nothing was kept beside it, so a PIN may have existed: locked (LockDamagedFileTest).
        assertTrue(SettingsStore(store).pinSetNow())
        // And it is usable afterwards: a write lands and reads back.
        val key = stringPreferencesKey("probe")
        store.edit { it[key] = "kept" }
        assertEquals("kept", store.data.first()[key])
        // The store's own readers work over it too.
        SettingsStore(store).language.first()
    }

    @Test
    fun theOtherStoresRecoverTheSameWay() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("tm-safe-other").toFile()
        val watched = dir.resolve(WatchedStore.FILE_NAME).apply { writeText("not a protobuf at all") }
        val bookmarks = dir.resolve(BookmarkStore.FILE_NAME).apply { writeBytes(ByteArray(64) { -1 }) }
        assertTrue(WatchedStore.openDataStore(watched).data.first().asMap().isEmpty())
        assertTrue(BookmarkStore.openDataStore(bookmarks).data.first().asMap().isEmpty())
    }

    @Test
    fun aWriteThatCannotReachTheDiskIsPassedOver() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("tm-safe-ro").toFile()
        // The store's file sits under a path that is a file, so no folder can be made for it.
        val blocker = dir.resolve("blocker").apply { writeText("x") }
        val store = SettingsStore.openDataStore(blocker.resolve(SettingsStore.FILE_NAME))
        store.edit { it[stringPreferencesKey("probe")] = "lost" }
        store.data.first()
    }

    @Test
    fun aStoreThatCompletesWithoutAValueReadsAsEmpty() = runBlocking<Unit> {
        // A store whose scope ended hands out a flow that finishes at once; `first()` on it was HX33.
        val ended = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = emptyFlow()
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                emptyPreferences()
        }
        val store = SafeDataStore(ended)
        // Nothing but the mark of settings never read.
        assertEquals(setOf<Preferences.Key<*>>(SETTINGS_UNREAD), store.data.first().asMap().keys)
        assertEquals("system", SettingsStore(store).language.first().ifBlank { "system" })
    }

    @Test
    fun aCollectorThatMissedAWriteIsStillHandedIt() = runBlocking<Unit> {
        // DataStore's own miss: a collector that started while the file was being written keeps the
        // old values and hears nothing more.
        val key = stringPreferencesKey("probe")
        var stored = emptyPreferences()
        val missing = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                emit(stored)
                awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                transform(stored).also { stored = it }
        }
        val store = SafeDataStore(missing)
        val seen = CompletableDeferred<Unit>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            store.data.collect { if (it[key] == "kept") seen.complete(Unit) }
        }
        store.edit { it[key] = "kept" }
        withTimeout(30_000) { seen.await() }
        collector.cancel()
    }

    @Test
    fun aWriteCutShortByACrashKeepsTheOldSettings() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("tm-safe-crash").toFile()
        val key = stringPreferencesKey("probe")
        val before = dir.resolve("before.preferences_pb")
        SettingsStore.openDataStore(before).edit { it[key] = "old" }
        // What a process killed part way leaves: the whole old file and half a new one beside it.
        val file = before.copyTo(dir.resolve(SettingsStore.FILE_NAME))
        dir.resolve("${file.name}.tmp").writeBytes(file.readBytes().copyOf(5))
        val store = SettingsStore.openDataStore(file)
        assertEquals("old", store.data.first()[key])
        store.edit { it[key] = "new" }
        assertEquals("new", store.data.first()[key])
    }

    @Test
    fun theSettingsFileIsNeverGoneWhileANewOneReplacesIt() = runBlocking<Unit> {
        // A read that meets the gap takes the settings for empty: no PIN and no kids lock. A power cut in it loses them.
        val file = Files.createTempDirectory("tm-safe-replace").resolve(SettingsStore.FILE_NAME).toFile()
        val store = SettingsStore.openDataStore(file)
        val probe = intPreferencesKey("probe")
        store.edit { it[probe] = -1 }
        val writer = launch(Dispatchers.IO) { repeat(REPLACES) { n -> store.edit { it[probe] = n } } }
        val gone = withContext(Dispatchers.Default) {
            var missing = 0
            while (writer.isActive) if (!file.exists()) missing++
            missing
        }
        assertEquals(0, gone, "times the file was not there")
        writer.join()
        assertEquals(REPLACES - 1, store.data.first()[probe])
    }

    @Test
    fun aReadThatFailsAfterAValueNeverTurnsTheKidsLockOff() = runBlocking<Unit> {
        val probe = stringPreferencesKey("probe")
        var stored = mutablePreferencesOf(
            booleanPreferencesKey("kids_lock") to true,
            stringPreferencesKey("app_pin") to "set",
            stringSetPreferencesKey("kids_chats") to setOf("5"),
        ).toPreferences()
        var broken = false
        val failed = CompletableDeferred<Unit>()
        // A disk that stops answering: whoever subscribes while it is broken gets the error.
        val failing = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                if (broken) {
                    failed.complete(Unit)
                    throw IOException("disk")
                }
                emit(stored)
                awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                transform(stored).also { stored = it }
        }
        val store = SafeDataStore(failing)
        val allowed = mutableListOf<Set<Long>?>()
        val latest = CompletableDeferred<Unit>()
        val lock = launch(start = CoroutineStart.UNDISPATCHED) {
            SettingsStore(store).kidsAllowedChats.collect { allowed += it }
        }
        val raw = launch(start = CoroutineStart.UNDISPATCHED) {
            store.data.collect { if (it[probe] == "new") latest.complete(Unit) }
        }
        withTimeout(30_000) { while (allowed.isEmpty()) delay(10) }
        broken = true
        store.edit { it[probe] = "new" }
        withTimeout(30_000) { failed.await() }
        delay(200)
        // Read again with no further write once the disk answers.
        broken = false
        withTimeout(30_000) { latest.await() }
        assertEquals(listOf<Set<Long>?>(setOf(5L)), allowed.toList())
        lock.cancel()
        raw.cancel()
    }

    @Test
    fun aWriterCancelledWhileItsWriteWaitsStillHasItHandedOn() = runBlocking<Unit> {
        val key = stringPreferencesKey("probe")
        var stored = emptyPreferences()
        val disk = Mutex()
        val written = CompletableDeferred<Unit>()
        // As DataStore: the write is queued in the store's own scope and finishes without its caller.
        val queued = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                emit(stored)
                awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                this@runBlocking.async(NonCancellable, CoroutineStart.UNDISPATCHED) {
                    disk.withLock {
                        val next = transform(stored)
                        if (next != stored) written.await()
                        next.also { stored = it }
                    }
                }.await()
        }
        val store = SafeDataStore(queued)
        val seen = CompletableDeferred<Unit>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            store.data.collect { if (it[key] == "kept") seen.complete(Unit) }
        }
        val writer = launch(start = CoroutineStart.UNDISPATCHED) { store.edit { it[key] = "kept" } }
        writer.cancel()
        written.complete(Unit)
        withTimeout(30_000) { seen.await() }
        writer.join()
        assertTrue(writer.isCancelled)
        collector.cancel()
    }

    private companion object {
        /** Enough writes that a gap between the old file and the new one is seen on every run. */
        const val REPLACES = 200
    }
}
