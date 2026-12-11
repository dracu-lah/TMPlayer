package com.tmplayer.data

import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * The settings file is opened once per path for the process. Robolectric gives each test its own
 * files folder, and a job the previous test's application left on the shared background scope
 * still builds its stores from that application: going back to a folder opened before opened a
 * second DataStore on its file, which DataStore refuses ("There are multiple DataStores active for
 * the same file"), and the next test's first settings read threw (TvFocusSettingsRenderTest,
 * 2026-12-11).
 */
@RunWith(RobolectricTestRunner::class)
class SettingsFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** An application whose files folder is [dir], as the previous test's was. */
    private fun appAt(dir: File): Context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = dir
    }

    @Test
    fun aFolderOpenedBeforeGetsItsOwnStoreBack() = runBlocking {
        val before = appAt(folder.newFolder("before"))
        val now = appAt(folder.newFolder("now"))

        SettingsStore(before).setThemeChoice(ThemeChoice.Dark)
        SettingsStore(now).setThemeChoice(ThemeChoice.Light)
        // A late job of the previous test, then the current test again: both threw before.
        SettingsStore(before).setPureBlack(true)
        SettingsStore(now).setPureBlack(false)

        assertEquals(ThemeChoice.Dark, SettingsStore(before).themeChoice.first())
        assertEquals(ThemeChoice.Light, SettingsStore(now).themeChoice.first())
    }
}
