package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FreeUpReview
import com.tmplayer.data.FreeUpReview.Group
import com.tmplayer.data.StorageChart
import com.tmplayer.desktop.DesktopSettings
import com.tmplayer.desktop.assumeShots
import com.tmplayer.ui.components.StorageForm
import com.tmplayer.ui.components.StorageUsage
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * The desktop Storage page (UI refresh, UR-08): the shared Storage use over the desktop's figures,
 * the tidy card with its slider, and the keyboard. The pictures go to
 * `design/ui-refresh-2026-12-15/storage/` under `-Pshots=true`; the checks (Tab order, Space, the
 * slider's stops) run always.
 */
@OptIn(ExperimentalTestApi::class)
class StorageUsageDesktopShots {

    private val mb = 1024L * 1024
    private val gb = 1024 * mb

    private val figures = StorageChart.Figures(
        downloads = 6 * gb, unfinished = 800 * mb, recent = 3 * gb, unmatched = 0, pictures = 300 * mb,
        deviceTotal = 512 * gb, deviceFree = 300 * gb,
    )

    private val sections = listOf(
        FreeUpReview.Section(Group.Downloads, 6 * gb, items = listOf(FreeUpReview.Item("a", "A", 6 * gb))),
        FreeUpReview.Section(Group.Recent, 3 * gb, count = 2),
        FreeUpReview.Section(Group.Unfinished, 800 * mb, count = 1),
        FreeUpReview.Section(Group.Pictures, 300 * mb),
    )

    @Composable
    private fun Page(limit: Long, onLimit: (Long) -> Unit, picksOut: (FreeUpReview.Picks) -> Unit = {}, cleared: () -> Unit = {}) {
        var picks by remember { mutableStateOf(FreeUpReview.initial(sections)) }
        Column(Modifier.size(1280.dp, 1500.dp).background(Tone.background).testTag("stage").wrapContentHeight(Alignment.Top, unbounded = true)) {
            StorageUsage(
                figures = figures, measured = true, sections = sections, picks = picks,
                onPicks = { picks = it; picksOut(it) }, onClear = cleared, onChoose = {}, form = StorageForm.Desktop,
            )
            SettingsColumn {
                Group("Keeps itself tidy")
                Setting("Space for recently played", "${limit / gb} GB", icon = com.tmplayer.ui.icons.TmIcons.Archive) {
                    CacheLimitSlider(limit, "Space for recently played", onLimit)
                }
                Setting("Pictures and posters", "Removed after 30 days unused", icon = com.tmplayer.ui.icons.TmIcons.Image) {}
            }
        }
    }

    private fun SemanticsNodeInteractionsProvider.rowNode(i: Int) = onAllNodesWithTag("usage-row")[i]

    @Test
    fun `the slider's stops are the stepper's stops from 2 to 100 GB and include the default`() {
        val stops = cacheLimitStops()
        assertEquals(2 * gb, stops.first())
        assertEquals(100 * gb, stops.last())
        assertTrue(DesktopSettings.DEFAULT_CACHE_LIMIT_BYTES in stops)
        assertEquals(stops.sorted(), stops)
        assertEquals(stops.size, stops.toSet().size)
        stops.zipWithNext().forEach { (a, b) -> assertEquals(b, DesktopSettings.stepCacheLimit(a, 1)) }
    }

    @Test
    fun `Tab walks the rows then Clear then Choose videos and Space ticks a row`() = runComposeUiTest {
        var cleared = 0
        setContent { TmMaterialTheme(dark = false) { Page(DesktopSettings.DEFAULT_CACHE_LIMIT_BYTES, {}, cleared = { cleared++ }) } }
        val rows = onAllNodesWithTag("usage-row").fetchSemanticsNodes().size
        assertEquals(4, rows)
        rowNode(0).requestFocus()
        rowNode(0).assertIsFocused()
        for (i in 1 until rows) {
            rowNode(i - 1).performKeyInput { pressKey(Key.Tab) }
            rowNode(i).assertIsFocused()
        }
        rowNode(rows - 1).performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("usage-clear").assertIsFocused()
        onNodeWithTag("usage-clear").performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("usage-choose").assertIsFocused()
        // Space on a row ticks it and unticks it.
        val first = rowNode(0)
        val before = first.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
        first.requestFocus()
        first.performKeyInput { pressKey(Key.Spacebar) }
        val after = rowNode(0).fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
        assertTrue("Space changed the tick", before != after)
        // Enter on Clear presses it.
        onNodeWithTag("usage-clear").requestFocus()
        onNodeWithTag("usage-clear").performKeyInput { pressKey(Key.Enter) }
        assertEquals(1, cleared)
    }

    @Test
    fun `an arrow key on the slider moves one stop and the limit is the next stop down`() = runComposeUiTest {
        val set = mutableListOf<Long>()
        mainClock.autoAdvance = false
        setContent { TmMaterialTheme(dark = false) { Page(DesktopSettings.DEFAULT_CACHE_LIMIT_BYTES, { set += it }) } }
        mainClock.advanceTimeBy(100)
        onNodeWithTag("cache-limit-slider").requestFocus()
        onNodeWithTag("cache-limit-slider").assertIsFocused()
        onNodeWithTag("cache-limit-slider").performKeyInput { pressKey(Key.DirectionLeft) }
        mainClock.advanceTimeBy(1000)
        // One step, one limit: the next stop down, and only that.
        assertEquals(setOf(9 * gb), set.toSet())
    }

    @Test
    fun `a move made and left within the rest time is still saved`() = runComposeUiTest {
        val set = mutableListOf<Long>()
        var show by mutableStateOf(true)
        mainClock.autoAdvance = false
        setContent {
            TmMaterialTheme(dark = false) {
                if (show) Page(DesktopSettings.DEFAULT_CACHE_LIMIT_BYTES, { set += it })
            }
        }
        mainClock.advanceTimeBy(100)
        val stops = cacheLimitStops()
        // A drag still held: the value moves but the thumb has not been let go.
        onNodeWithTag("cache-limit-slider").performTouchInput { down(center) }
        mainClock.advanceTimeBy(32)
        onNodeWithTag("cache-limit-slider").performTouchInput { moveTo(centerLeft + androidx.compose.ui.geometry.Offset(2f, 0f)) }
        mainClock.advanceTimeBy(32)
        mainClock.advanceTimeBy(50)
        assertTrue("nothing saved while the thumb is held: $set", set.isEmpty())
        assertEquals("3 GB", onNodeWithTag("cache-limit-slider").fetchSemanticsNode().config[SemanticsProperties.StateDescription].replace("\u00a0", " "))
        mainClock.advanceTimeBy(50)
        show = false
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        // Gone well inside the 400 ms rest: the value was handed over on the way out, not by the timer.
        assertEquals("saved on leaving", setOf(3 * gb), set.toSet())
        mainClock.advanceTimeBy(1000)
        assertEquals("saved on leaving", setOf(3 * gb), set.toSet())
    }

    @Test
    fun `the page in light dark and right to left`() {
        assumeShots()
        val out = File("../design/ui-refresh-2026-12-15/storage").apply { mkdirs() }
        for (dark in listOf(false, true)) for (rtl in listOf(false, true)) {
            runComposeUiTest {
                setContent {
                    TmMaterialTheme(dark = dark) {
                        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                            Page(DesktopSettings.DEFAULT_CACHE_LIMIT_BYTES, {})
                        }
                    }
                }
                waitForIdle()
                // The page says what it should: one tick row per part, the Clear pill, the slider set to the default.
                assertEquals(4, onAllNodesWithTag("usage-row").fetchSemanticsNodes().size)
                val clear = onNodeWithTag("usage-clear").getBoundsInRoot()
                assertEquals(52f, (clear.bottom - clear.top).value, 0.6f)
                onAllNodesWithTag("usage-row").fetchSemanticsNodes().indices.forEach {
                    val b = rowNode(it).getBoundsInRoot()
                    assertTrue(b.bottom - b.top >= 56.dp - 0.5.dp)
                }
                val figure = onNodeWithTag("cache-limit-slider").fetchSemanticsNode().config[SemanticsProperties.StateDescription]
                assertTrue("slider reads the default: $figure", figure.contains("10"))
                val name = "desktop-${if (dark) "dark" else "light"}${if (rtl) "-rtl" else ""}.png"
                val png = onNodeWithTag("stage").captureToImage().toAwtImage()
                assertTrue(png.width > 1000)
                ImageIO.write(png, "png", out.resolve(name))
            }
        }
    }

    /** The real Storage page of Settings, with one download on disk so the rows and Clear exist. */
    @Test
    fun `on the real Storage page Tab goes rows then Clear then Choose videos then on to the slider`() = runComposeUiTest {
        val dir = java.nio.file.Files.createTempDirectory("tm-storage-page").toFile()
        val video = dir.resolve("clip.mkv").apply { writeBytes(ByteArray(4096)) }
        val store = com.tmplayer.data.SettingsStore.openDataStore(dir.resolve(com.tmplayer.data.SettingsStore.FILE_NAME))
        kotlinx.coroutines.runBlocking {
            store.updateData { prefs ->
                prefs.toMutablePreferences().apply {
                    this[androidx.datastore.preferences.core.stringPreferencesKey("dl_-1_7")] = com.tmplayer.data.ResumeRecord.encode(
                        fileId = 7, title = "Clip", chatTitle = "Chat", sizeBytes = 4096, durationSec = 60, updatedAt = 1L, localPath = video.path,
                    )
                }
            }
        }
        val settings = com.tmplayer.data.SettingsStore(store)
        val shell = ShellState(
            settings,
            object : com.tmplayer.data.DownloadRunner {
                override fun download(request: com.tmplayer.data.DownloadRequest) = Unit
                override fun cancel(fileId: Int) = Unit
                override fun pause(fileId: Int) = Unit
            },
            com.tmplayer.data.WatchedStore(com.tmplayer.data.WatchedStore.openDataStore(dir.resolve("w-" + com.tmplayer.data.WatchedStore.FILE_NAME))),
            services = {
                DesktopExtras(
                    prefs = com.tmplayer.desktop.DesktopPrefs(dir.resolve("desktop.properties")),
                    updates = com.tmplayer.data.UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                    watchCache = com.tmplayer.desktop.DesktopWatchCache(settings, { dir.resolve("cache") }),
                )
            },
        )
        setContent {
            TmMaterialTheme(dark = false) {
                Box(Modifier.size(1280.dp, 1600.dp).background(Tone.background)) {
                    SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Storage)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000L) { onAllNodesWithTag("usage-row").fetchSemanticsNodes().isNotEmpty() }
        rowNode(0).requestFocus()
        rowNode(0).assertIsFocused()
        // The download is not ticked to start with, so Clear is off until Space ticks it.
        rowNode(0).performKeyInput { pressKey(Key.Spacebar) }
        waitForIdle()
        rowNode(0).performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("usage-clear").assertIsFocused()
        onNodeWithTag("usage-clear").performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("usage-choose").assertIsFocused()
        onNodeWithTag("usage-choose").performKeyInput { pressKey(Key.Tab) }
        // The downloads rows (where the files live, how they arrive, the folder scan) stand between the figures and the tidying card.
        val slider = { onNodeWithTag("cache-limit-slider").fetchSemanticsNode().config[SemanticsProperties.Focused] }
        var presses = 0
        while (!slider() && presses++ < 8) onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("cache-limit-slider").assertIsFocused()
    }
}
