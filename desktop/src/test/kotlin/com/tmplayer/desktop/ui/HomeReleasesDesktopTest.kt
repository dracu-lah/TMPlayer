package com.tmplayer.desktop.ui

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.i18n.L
import com.tmplayer.ui.browse.HomeReleasesHold
import com.tmplayer.ui.browse.ReleasesNote
import com.tmplayer.ui.theme.TmMaterialTheme
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import kotlinx.coroutines.flow.first
import org.junit.Test
import java.nio.file.Files

/** New releases on the desktop's Home: its row, the line that says it is new, Recently added beside it, and the filters on See all. */
@OptIn(ExperimentalTestApi::class)
class HomeReleasesDesktopTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-rel").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-rel-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-rel-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    private fun video(n: Int, name: String) = MediaItem(
        chatId = -1, messageId = n.toLong(), fileId = n, title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = picture(n),
        date = 1_000_000 - n, fileName = "$name.mp4",
    )

    private fun picture(n: Int): ByteArray {
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(40, 24)
        val colours = intArrayOf(0xFF2AABEE.toInt(), 0xFFE5484D.toInt(), 0xFF46A758.toInt(), 0xFFF5A524.toInt())
        surface.canvas.drawRect(Rect.makeWH(40f, 24f), Paint().apply { color = colours[n % colours.size] })
        return surface.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 80)!!.bytes
    }

    private val fresh = listOf("Kite season", "Glass harbour", "Paper boats", "Salt road").mapIndexed { at, name -> ShelfEntry.File(video(at + 1, name)) }
    private val older = listOf("Night ferry", "Lamp post").mapIndexed { at, name -> ShelfEntry.File(video(at + 10, name)) }
    private val rows = listOf(
        HomeRow.Releases(fresh, listOf(-1L)),
        HomeRow.Recent(fresh + older, loaded = true, chatIds = listOf(-1L), beside = older),
    )

    @Before
    fun note() {
        ReleasesNote.thisStart = null
    }

    @After
    fun tidy() {
        ReleasesNote.thisStart = null
        HomeReleasesHold.held = false
    }

    private fun androidx.compose.ui.test.ComposeUiTest.home() {
        setContent { TmMaterialTheme(dark = true) { androidx.compose.material3.Surface(color = com.tmplayer.ui.theme.Tone.background) { HomeRowsView(shell, rows, emptyList(), emptyMap(), onRowShown = {}, onArtWanted = {}, onRefresh = {}, layout = com.tmplayer.data.HomeLayout(carousel = false)) } } }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.count(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    @Test
    fun `the row is drawn and Recently added leaves its cards out`() = runComposeUiTest {
        home()
        onNodeWithText(L.homeRowNewReleases).assertExists()
        // Once each: in New releases, not again under Recently added.
        for (name in listOf("Kite season", "Night ferry")) assert(count(name) == 1) { "$name drawn ${count(name)} times" }
        assertFalse(HomeReleasesHold.held)
    }

    @Test
    fun `the line says the row is new, and Hide turns it off`() = runComposeUiTest {
        home()
        waitUntil(timeoutMillis = 10_000) { count(L.homeRowNewReleasesNote) == 1 }
        onNode(hasText(L.commonHide) and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            kotlinx.coroutines.runBlocking { settings.homeLayout.first() }.releases == false
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.tag(tag: String) = onNode(androidx.compose.ui.test.hasTestTag(tag))

    private fun androidx.compose.ui.test.ComposeUiTest.seeAll(row: String) =
        onNode(androidx.compose.ui.test.hasContentDescription(L.homeSeeAllRow(row)) and hasClickAction()).performClick()

    @Test
    fun `See all on New releases is Recently added with its chip on, and Clear takes it off`() = runComposeUiTest {
        home()
        seeAll(L.homeRowNewReleases)
        tag("see-all-fresh").assertIsSelected()
        // Nothing in the index of a test is a new release, and the page says so.
        waitUntil(timeoutMillis = 10_000) { count(L.homeSeeAllNone) == 1 }
        tag("see-all-clear").performClick()
        tag("see-all-fresh").assertIsNotSelected()
        assert(count("Night ferry") == 1 && count("Kite season") == 1)
    }

    @Test
    fun `a Type picked filters the page, and leaving it forgets the filter`() = runComposeUiTest {
        home()
        seeAll(L.homeRowRecent)
        tag("see-all-fresh").assertIsNotSelected()
        tag("see-all-type").performClick()
        onAllNodesWithText(L.gridFilterShows).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { count(L.homeSeeAllNone) == 1 }
        onNode(hasText(L.searchClearFilters) and hasClickAction()).performClick()
        assert(count("Night ferry") == 1)
        tag("see-all-unwatched").performClick()
        onNode(androidx.compose.ui.test.hasContentDescription(L.commonBack)).performClick()
        seeAll(L.homeRowRecent)
        tag("see-all-unwatched").assertIsNotSelected()
    }

    @Test
    fun `the keyboard goes back from the first card to the chips, and Enter turns one on`() = runComposeUiTest {
        home()
        seeAll(L.homeRowRecent)
        val card = hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(hasText("Kite season", substring = true))
        onAllNodes(card, useUnmergedTree = true).onFirst().requestFocus()
        // Shift+Tab walks back from the first card, past the foot of the chips line.
        onNode(androidx.compose.ui.test.isFocused()).performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.ShiftLeft)
            pressKey(androidx.compose.ui.input.key.Key.Tab)
            keyUp(androidx.compose.ui.input.key.Key.ShiftLeft)
        }
        waitForIdle()
        onNode(androidx.compose.ui.test.isFocused()).assert(
            androidx.compose.ui.test.SemanticsMatcher("a filter chip") {
                it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("see-all-") == true
            },
        )
        val before = tag("see-all-unwatched")
        before.requestFocus()
        before.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
        before.assertIsSelected()
    }

    @Test
    fun `the Release date order is remembered and said on the line`() = runComposeUiTest {
        kotlinx.coroutines.runBlocking { settings.setRecentSort(com.tmplayer.data.VideoSort.Released) }
        home()
        seeAll(L.homeRowRecent)
        waitUntil(timeoutMillis = 10_000) { count(L.homeSeeAllReleasedOrder) == 1 }
        waitUntil(timeoutMillis = 10_000) { count("Night ferry") == 1 }
    }
}
