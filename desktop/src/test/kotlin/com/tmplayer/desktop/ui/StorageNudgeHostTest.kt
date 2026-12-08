package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.StorageChart
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.StorageNudgeHost
import com.tmplayer.ui.components.StorageNudgeSession
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * The storage popups' host on the desktop: nothing comes while anything else is up, the migration
 * popup comes once for an install with no stored answer, Stream writes it and opens the review,
 * and a popup that is up when the window gets busy goes away without an answer.
 */
@OptIn(ExperimentalTestApi::class)
class StorageNudgeHostTest {

    private val gib = 1024L * 1024 * 1024
    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-nudge-host").resolve(SettingsStore.FILE_NAME).toFile()),
    )

    @Before
    fun reset() {
        StorageNudgeSession.shown = false
        StorageNudgeSession.up = false
    }

    @After
    fun after() {
        StorageNudgeSession.shown = false
        StorageNudgeSession.up = false
    }

    private val figures = StorageChart.Figures(0, 0, 9 * gib, 0, 0, deviceTotal = 64 * gib, deviceFree = 5 * gib)

    @Test
    fun `nothing comes while the window is busy`() = runComposeUiTest {
        var reviews = 0
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1280.dp, 800.dp)) {
                    StorageNudgeHost(settings, quiet = false, refresh = 0, now = { 1_800_000_000_000L }, measure = { figures }, onOpenReview = { reviews++ })
                }
            }
        }
        mainClock.advanceTimeBy(20_000)
        waitForIdle()
        onNodeWithText(L.storagePopupMigrationTitle).assertDoesNotExist()
        assertFalse(StorageNudgeSession.shown)
        assertEquals(0, reviews)
    }

    @Test
    fun `an install with no stored answer is asked once, and Stream writes it and opens the review`() = runComposeUiTest {
        var reviews = 0
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1280.dp, 800.dp)) {
                    StorageNudgeHost(settings, quiet = true, refresh = 0, now = { 1_800_000_000_000L }, measure = { figures }, onOpenReview = { reviews++ })
                }
            }
        }
        mainClock.advanceTimeBy(7_000)
        waitUntil(timeoutMillis = 5_000) { StorageNudgeSession.shown }
        waitForIdle()
        onNodeWithText(L.storagePopupMigrationTitle).assertExists()
        assertTrue(StorageNudgeSession.up)
        assertTrue("nothing changed without a tap", runBlocking { settings.lowStorageModeUnset() })

        onNodeWithText(L.storagePopupSizeSwitch).performClick()
        waitUntil(timeoutMillis = 5_000) { reviews == 1 }
        waitForIdle()
        assertTrue(runBlocking { settings.lowStorageModeNow() })
        assertFalse(runBlocking { settings.lowStorageModeUnset() })
        onNodeWithText(L.storagePopupMigrationTitle).assertDoesNotExist()
        assertFalse(StorageNudgeSession.up)
    }

    @Test
    fun `Download while playing is stored as an answer and opens no review`() = runComposeUiTest {
        var reviews = 0
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1280.dp, 800.dp)) {
                    StorageNudgeHost(settings, quiet = true, refresh = 0, now = { 1_800_000_000_000L }, measure = { figures }, onOpenReview = { reviews++ })
                }
            }
        }
        mainClock.advanceTimeBy(7_000)
        waitUntil(timeoutMillis = 5_000) { StorageNudgeSession.shown }
        waitForIdle()
        onNodeWithText(L.storagePopupMigrationKeep).performClick()
        waitUntil(timeoutMillis = 5_000) { !runBlocking { settings.lowStorageModeUnset() } }
        assertFalse(runBlocking { settings.lowStorageModeNow() })
        assertEquals(0, reviews)
    }

    @Test
    fun `a popup that is up goes away without an answer when the window gets busy`() = runComposeUiTest {
        var quiet by mutableStateOf(true)
        setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(1280.dp, 800.dp)) {
                    StorageNudgeHost(settings, quiet = quiet, refresh = 0, now = { 1_800_000_000_000L }, measure = { figures }, onOpenReview = {})
                }
            }
        }
        mainClock.advanceTimeBy(7_000)
        waitUntil(timeoutMillis = 5_000) { StorageNudgeSession.shown }
        waitForIdle()
        onNodeWithText(L.storagePopupMigrationTitle).assertExists()
        quiet = false
        waitForIdle()
        onNodeWithText(L.storagePopupMigrationTitle).assertDoesNotExist()
        assertFalse(StorageNudgeSession.up)
        assertTrue("still no answer: the next start asks again", runBlocking { settings.lowStorageModeUnset() })
        assertEquals(com.tmplayer.data.StorageNudge.Migration.Pending, runBlocking { settings.storageNudgeNow() }.migration)
    }
}
