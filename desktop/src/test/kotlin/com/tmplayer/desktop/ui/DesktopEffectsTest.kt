package com.tmplayer.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.BlurChoice
import androidx.compose.material3.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.Effects
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import java.io.File
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.desktop.os.AccessibilityReading
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.Frost
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * Desktop Settings, Appearance: a computer drawing without a graphics card starts with Frosted
 * glass and Heavy effects off, turning one on asks, and the answer is applied at once.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopEffectsTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-effects").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-effects-extras").toFile()
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val lowEnd = Motion.lowEnd
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-effects-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    @After
    fun tearDown() {
        scope.cancel()
        Motion.lowEnd = lowEnd
        Motion.level = Effects.Full
    }

    /** Not the machine's own reading: a CI Windows runner has animations off, which draws Off. */
    private val unreadSystem = flowOf(AccessibilityReading())

    private fun row() = hasText(L.settingsEffects) and hasClickAction()

    @Test
    fun `one switch turns glass and effects off and back, with no question asked`() = runComposeUiTest {
        Motion.lowEnd = true
        SystemDefaults.followEffects(scope, settings, unreadSystem)
        setContent { TmMaterialTheme(dark = true) { Surface { SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Appearance) } } }
        waitForIdle()
        assertTrue("Full by default on a slow computer too", Frost.on)
        onNode(row()).performScrollTo().assertIsOff().performClick()
        waitUntil(timeoutMillis = 5_000) { Motion.level == Effects.Subtle }
        assertFalse(Frost.on)
        assertEquals(Effects.Subtle, runBlocking { settings.effectsChoice.first() })
        onNode(row()).performScrollTo().assertIsOn()
        waitForIdle()
        File("../design/animations-setting-2026-12-23").apply { mkdirs() }.resolve("row-desktop.png").writeBytes(
            Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes,
        )

        onNode(row()).performClick()
        waitUntil(timeoutMillis = 5_000) { Motion.level == Effects.Full }
        assertTrue(Frost.on)
    }

    @Test
    fun `the keyboard reaches Reduce blur's answers and Enter picks one`() = runComposeUiTest {
        setContent { TmMaterialTheme(dark = true) { Surface { SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Appearance) } } }
        waitForIdle()
        // Fast mode's On comes first on the page, Reduce blur's second.
        val on = onAllNodes(hasText(L.commonOn) and hasClickAction() and hasAnySibling(hasText(L.settingsLanguageAutomatic)))
        val blurOn = on[on.fetchSemanticsNodes().size - 1]
        blurOn.performScrollTo().requestFocus().assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { runBlocking { settings.blurChoice.first() } == BlurChoice.On }
        blurOn.assertIsSelected()
    }

    @Test
    fun `a saved word shows on the switch, Off and garbage too`() = runComposeUiTest {
        SystemDefaults.followEffects(scope, settings, unreadSystem)
        runBlocking { settings.setEffects(Effects.Off) }
        setContent { TmMaterialTheme(dark = true) { Surface { SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Appearance) } } }
        waitForIdle()
        onNode(row()).performScrollTo().assertIsOn()
        for ((word, on) in listOf("subtle" to true, "full" to false, "sparkly" to false)) {
            runBlocking { settings.restoreEntries { mapOf("effects" to word) } }
            waitForIdle()
            if (on) onNode(row()).assertIsOn() else onNode(row()).assertIsOff()
        }
        runBlocking { settings.setEffects(Effects.Off) }
        waitForIdle()
        onNode(row()).performClick()
        waitUntil(timeoutMillis = 5_000) { runBlocking { settings.effectsChoice.first() } == Effects.Full }
    }

    @Test
    fun `the weak device card is drawn for the desktop`() = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = true) {
                Surface { com.tmplayer.ui.browse.EffectsCard(onReduce = {}, onNotNow = {}, start = 48.dp, end = 48.dp) }
            }
        }
        onNode(hasText(L.settingsEffects)).assertExists()
        File("../design/animations-setting-2026-12-23").apply { mkdirs() }.resolve("card-desktop.png").writeBytes(
            Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes,
        )
    }
}
