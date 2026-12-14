package com.tmplayer.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.tmplayer.online.MetadataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/**
 * T0.1 and T0.5: fresh installs default to [Accent.Monochrome] and [ThemeChoice.Dark]; stored
 * accents ("Telegram" included) are kept, and existing stores with any saved key and no explicit
 * theme migrate once to [ThemeChoice.System].
 */
class AccentDefaultTest {

    private val themeKey = stringPreferencesKey("theme_choice")
    private val accentKey = stringPreferencesKey("accent")

    private fun newDataStore() = SettingsStore.openDataStore(
        Files.createTempDirectory("tm-accent-default").resolve(SettingsStore.FILE_NAME).toFile(),
    )

    @Test
    fun `accent defaults to Monochrome for null or unknown values and keeps an explicit Telegram choice`() {
        assertEquals(Accent.Monochrome, Accent.Default)
        assertEquals(Accent.Monochrome, Accent.from(null))
        assertEquals(Accent.Telegram, Accent.from("Telegram"))
        assertEquals(Accent.Monochrome, Accent.from("garbage"))
        assertEquals(Accent.Monochrome, Accent.from(""))
        for (entry in Accent.entries) {
            assertEquals(entry, Accent.from(entry.name))
        }
    }

    @Test
    fun `SettingsStore writes explicit accent names and resetAppearance restores fresh defaults with Undo`() = runBlocking {
        val data = newDataStore()
        val store = SettingsStore(data)
        assertEquals(Accent.Monochrome, store.accent.first())

        store.setAccent(Accent.Telegram)
        assertEquals("Telegram", data.data.first()[accentKey])
        assertEquals(Accent.Telegram, store.accent.first())

        val snapshot = store.resetAppearance()
        assertEquals(Accent.Monochrome, store.accent.first())
        assertEquals(ThemeChoice.Dark, store.themeChoice.first())

        store.restoreAppearance(snapshot)
        assertEquals(Accent.Telegram, store.accent.first())
    }

    @Test
    fun `a fresh store starts on Dark and stays Dark across subsequent writes and restarts`() = runBlocking {
        val data = newDataStore()
        val firstSession = SettingsStore(data)
        assertEquals(ThemeChoice.Dark, ThemeChoice.Default)
        assertEquals(ThemeChoice.Dark, ThemeChoice.from(null))
        assertEquals(ThemeChoice.Dark, firstSession.themeChoice.first())

        // Changing an unrelated setting on a fresh install pins Dark so the next launch stays Dark.
        firstSession.setAutoplayNext(false)
        assertEquals("Dark", data.data.first()[themeKey])

        val secondSession = SettingsStore(data)
        assertEquals(ThemeChoice.Dark, secondSession.themeChoice.first())
    }

    @Test
    fun `an existing store with any key and no theme migrates once to System and keeps later choices`() = runBlocking {
        val data = newDataStore()
        data.edit { it[booleanPreferencesKey("autoplay_next")] = false }

        val store = SettingsStore(data)
        assertEquals(ThemeChoice.System, store.themeChoice.first())
        assertEquals("System", data.data.first()[themeKey])

        // Written once: picking Dark or Light afterwards sticks across restarts.
        store.setThemeChoice(ThemeChoice.Dark)
        assertEquals(ThemeChoice.Dark, SettingsStore(data).themeChoice.first())
    }

    @Test
    fun `an existing store with a stored Light theme keeps Light`() = runBlocking {
        val data = newDataStore()
        data.edit {
            it[themeKey] = "Light"
            it[booleanPreferencesKey("autoplay_next")] = true
        }
        val store = SettingsStore(data)
        assertEquals(ThemeChoice.Light, store.themeChoice.first())
        assertEquals("Light", data.data.first()[themeKey])
    }

    @Test
    fun `restoring an old backup with no accent or theme key gives Monochrome and System`() = runBlocking {
        val dir = Files.createTempDirectory("tm-old-backup").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        val service = BackupService(
            settings = settings,
            watched = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME))),
            metadata = MetadataStore(dir.resolve("metadata.properties")),
            appVersion = "1.30.0",
            now = { 0L },
            bookmarks = BookmarkStore(BookmarkStore.openDataStore(dir.resolve(BookmarkStore.FILE_NAME))),
        )
        val oldBackup = Backup(
            createdAt = 0L,
            appVersion = "1.20.0",
            settings = mapOf("autoplay_next" to false),
            metadata = emptyMap(),
            favourites = emptySet(),
            recentSearches = emptyList(),
            memory = emptyMap(),
            resume = emptyList(),
            watched = emptyList(),
        )
        service.restore(oldBackup)
        assertEquals(Accent.Monochrome, settings.accent.first())
        assertEquals(ThemeChoice.System, settings.themeChoice.first())
    }
}
