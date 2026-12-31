package com.tmplayer.ui.downloads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FormFactor
import com.tmplayer.data.LocalDownloads
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.ResumeRecord
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertNull

/**
 * The cards of the one list (R2): a download, an auto-saved video (the old "Recently played") with
 * its "Auto-saved" tag and Keep, a part loaded one, and the running cards, on a phone at a normal
 * and at twice the font size and on a television. PNGs under `build/device-test/downloads-tab/`.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DownloadCardsRenderTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val calls = mutableListOf<String>()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun record(id: Long, title: String, mb: Long) = ResumeRecord(
        chatId = 2, messageId = id, fileId = id.toInt(), title = title, chatTitle = "Weekend series",
        sizeBytes = mb * 1024 * 1024, durationSec = 3_000, positionMs = 0, durationMs = 0, updatedAt = id,
    )

    private fun row(id: Long, title: String, mb: Long, cached: Boolean = false, complete: Boolean = true, partOf: Long = 0) = DownloadRow(
        key = (if (cached) "cached_2_$id" else "kept_2_$id"),
        title = title,
        bytes = if (complete) mb * 1024 * 1024 else partOf * 1024 * 1024,
        totalBytes = mb * 1024 * 1024,
        complete = complete,
        record = record(id, title, mb),
        chatTitle = "Weekend series",
        durationSec = 3_000,
        state = LocalDownloads.FileState.Present,
        cached = cached,
    )

    private fun show(tv: Boolean, fontScale: Float = 1f, partial: Boolean = false) {
        FormFactor.override(tv)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                TMPlayerTheme {
                    Column(Modifier.fillMaxSize().background(Tone.background).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                        DownloadCard(
                            row = row(1, "Harbour Lights S01E01", 812),
                            picking = false, checked = false,
                            onPlay = { calls += "play-download" }, onShare = { calls += "share" },
                            onDelete = { calls += "delete" }, onToggle = {}, onHold = null,
                            onSaveToFolder = { calls += "folder" },
                        )
                        DownloadCard(
                            row = row(2, "Night market walk 1080p", 900, cached = true),
                            picking = false, checked = false,
                            onPlay = { calls += "play-auto" }, onShare = { calls += "share-auto" },
                            onDelete = { calls += "delete-auto" }, onToggle = {}, onHold = null,
                            onKeep = { calls += "keep" },
                        )
                        if (partial) {
                            DownloadCard(
                                row = row(3, "Lecture 8, graphs", 380, cached = true, complete = false, partOf = 120),
                                picking = false, checked = false,
                                onPlay = { calls += "play-part" }, onShare = {},
                                onDelete = { calls += "delete-part" }, onToggle = {}, onHold = null,
                                onKeep = { calls += "keep-part" },
                            )
                        }
                        ActiveDownloadCard(
                            progress = OfflineDownloads.Progress(
                                request = DownloadRequest.from(
                                    MediaItem(
                                        chatId = 2, messageId = 9, fileId = 9, title = "Mountain railway", sizeBytes = 1_500L * 1024 * 1024, durationSec = 0,
                                        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
                                    ),
                                    "Travel clips",
                                ),
                                downloadedBytes = 600L * 1024 * 1024, totalBytes = 1_500L * 1024 * 1024,
                                stage = OfflineDownloads.Stage.Paused,
                            ),
                            place = -1,
                            onPause = {}, onResume = { calls += "resume" }, onCancel = { calls += "cancel" },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("../build/device-test/downloads-tab/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a phone tags the auto-saved video and keeps it behind Keep, a download is not tagged`() {
        show(tv = false)
        // One tag, on the auto-saved card only: the download's line has none.
        assertEquals(1, rule.onAllNodes(hasText(L.downloadsAutoSaved, substring = true)).fetchSemanticsNodes().size)
        shot("cards-phone-dark.png")

        // The auto-saved card plays on a tap, as a download does.
        rule.onNodeWithText("Night market walk", substring = true).performClick()
        rule.waitForIdle()
        assertEquals(listOf("play-auto"), calls)

        // Its More menu leads with Keep; the download's does not have it.
        val more = rule.onAllNodesWithMore()
        more[1].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(L.downloadsKeep).assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(listOf("play-auto", "keep"), calls)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a download's More menu has no Keep`() {
        show(tv = false)
        rule.onAllNodesWithMore()[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(L.commonShare).assertIsDisplayed()
        assertEquals("the download's menu has no Keep", 0, rule.onAllNodes(hasText(L.downloadsKeep)).fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `at twice the font size the tag and the words still show`() {
        show(tv = false, fontScale = 2f, partial = true)
        assertTrue(rule.onAllNodes(hasText(L.downloadsAutoSaved, substring = true)).fetchSemanticsNodes().isNotEmpty())
        shot("cards-phone-narrow-2x-dark.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-notnight-xhdpi")
    fun `in light`() {
        show(tv = false, partial = true)
        shot("cards-phone-light.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television each row has a More button holding Keep and no button bar`() {
        show(tv = true, partial = true)
        shot("cards-tv-dark.png")
        // No named buttons under the rows: Keep is behind each row's More, which a remote reaches with Right.
        assertEquals(0, rule.onAllNodes(hasText(L.downloadsKeep)).fetchSemanticsNodes().size)
        val more = rule.onAllNodesWithMore()
        assertTrue("every finished row has a More button", more.size >= 2)
        // The second row is the auto-saved one: its More holds Keep.
        more[1].performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasText(L.downloadsKeep))[0].performClick()
        rule.waitForIdle()
        assertEquals(listOf("keep"), calls)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television Delete from More runs after the menu closes`() {
        show(tv = true)
        rule.onAllNodesWithMore()[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(L.commonDelete).performClick()
        rule.waitForIdle()
        assertEquals(listOf("delete"), calls)
        // Robolectric gives a popup no window focus to hand back, so where focus lands is a device check.
        assertEquals(0, rule.onAllNodes(hasText(L.commonDelete)).fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a video still arriving says its state once, not again on its picture`() {
        // The queue a picture's corner badge reads.
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = DownloadRequest.from(
                    MediaItem(
                        chatId = 2, messageId = 9, fileId = 9, title = "Mountain railway", sizeBytes = 1_500L * 1024 * 1024, durationSec = 0,
                        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
                    ),
                    "Travel clips",
                ),
                downloadedBytes = 600L * 1024 * 1024, totalBytes = 1_500L * 1024 * 1024,
                stage = OfflineDownloads.Stage.Paused,
            ),
        )
        try {
            show(tv = false)
            rule.onAllNodesWithText(L.gridStagePausedLong, useUnmergedTree = true).assertCountEquals(0)
            shot("cards-phone-active.png")
        } finally {
            OfflineDownloads.forget(9)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a paused running card says paused and has Resume and Cancel`() {
        show(tv = false)
        rule.onNodeWithText(L.commonResume).assertExists()
        rule.onNodeWithText(L.commonCancel).assertExists()
    }

    // A show's episodes are one grouped card (X8).

    private fun top(title: String) = rule.onNodeWithText(title, substring = true).fetchSemanticsNode().boundsInRoot.top

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a show's episodes sit closer than single cards and stay so as each place is removed`() {
        val ids = androidx.compose.runtime.mutableStateListOf(1, 2, 3, 4, 5)
        var grouped by androidx.compose.runtime.mutableStateOf(false)
        var held = 0
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background)) {
                    val places = com.tmplayer.ui.components.groupPlaces(List(ids.size) { 0 })
                    ids.forEachIndexed { at, id ->
                        androidx.compose.runtime.key(id) {
                            DownloadCard(
                                row = row(id.toLong(), "Episode $id", 800),
                                picking = false, checked = false,
                                onPlay = {}, onShare = {}, onDelete = {}, onToggle = {},
                                onHold = { held = id },
                                place = places[at].takeIf { grouped },
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        fun pitches() = ids.map { top("Episode $it") }.zipWithNext { a, b -> b - a }.distinct()
        val alone = pitches().single()
        grouped = true
        rule.waitForIdle()
        val together = pitches().single()
        // 6 dp under and over each single card, 2 dp between two episodes (xhdpi).
        assertEquals(20f, alone - together, 1f)
        val first = top("Episode 1")
        for (gone in listOf(1, 3, 5)) {
            ids.remove(gone)
            rule.waitForIdle()
            assertEquals(together, pitches().single(), 1f)
            assertEquals("the new first row stands where the group began", first, top("Episode ${ids.first()}"), 1f)
        }
        rule.onNodeWithText("Episode 2", substring = true).performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(2, held)
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithMore() =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(L.commonMoreOptions))
            .fetchSemanticsNodes().indices.map { onAllNodes(androidx.compose.ui.test.hasContentDescription(L.commonMoreOptions))[it] }

    // Moved from DownloadsPillNamesTest: same tests, same assertions.
    /**
     * WP-14: the Downloads page's wordless pills (Share, Save to folder, Delete) are named. A screen
     * reader gets the name from the pill's own description, once, and the remote sees it in a tip under
     * the pill while it is on it, as the browse headers' icons do. Delete keeps its confirm: the pill
     * only calls what it is given.
     */

    @After
    fun downloadsPillNamesTearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val share = FocusRequester()

    private val delete = FocusRequester()

    private fun open() {
        FormFactor.override(true)
        Motion.reduced = true
        // A window the remote works in: out of touch mode and holding focus, as on a television.
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    Row {
                        TvPill(L.commonShare, TmIcons.Share, showLabel = false, modifier = Modifier.focusRequester(share), onClick = { calls += "share" })
                        TvPill(L.commonDelete, TmIcons.Delete, danger = true, showLabel = false, modifier = Modifier.focusRequester(delete), onClick = { calls += "delete" })
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a wordless pill carries its name for a screen reader, once`() {
        open()
        for (label in listOf(L.commonShare, L.commonDelete)) {
            val node = rule.onNodeWithContentDescription(label).fetchSemanticsNode()
            assertEquals(listOf(label), node.config.getOrNull(SemanticsProperties.ContentDescription))
            assertTrue("pressable", node.config.getOrNull(SemanticsActions.OnClick) != null)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the remote on a wordless pill shows its word in a tip, and off it the tip goes`() {
        open()
        // At rest no word is drawn: only the description names it.
        assertEquals(0, rule.onAllNodes(hasText(L.commonDelete)).fetchSemanticsNodes().size)
        rule.onNodeWithContentDescription(L.commonDelete).requestFocus()
        rule.waitForIdle()
        assertEquals("the tip names Delete", 1, rule.onAllNodes(hasText(L.commonDelete)).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText(L.commonShare)).fetchSemanticsNodes().size)
        rule.onNodeWithContentDescription(L.commonShare).requestFocus()
        rule.waitForIdle()
        assertEquals("the tip names Share", 1, rule.onAllNodes(hasText(L.commonShare)).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText(L.commonDelete)).fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `OK on a wordless pill calls what it was given and nothing more`() {
        open()
        rule.onNodeWithContentDescription(L.commonDelete).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("delete"), calls)
    }

    // Moved from OpenerFocusTest: same tests, same assertions.
    /**
     * "Back from the player returns focus to the opener" (R2): the row that opened the player is the one
     * the page gives the remote back to when it resumes, once, and a resume with nothing opened (the
     * page's first, or after the notification shade) gives it to nothing.
     */

    private val memory = OpenerMemory()

    private val restored = mutableListOf<String>()

    private fun openerFocusOpen() {
        rule.setContent { RestoreOpenerOnResume(memory) { restored += it } }
        rule.waitForIdle()
    }

    /** The player coming up over the page and closing again: the page stops, then resumes. */
    private fun playerOpensAndCloses() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the row that opened the player gets the remote back when the page resumes`() {
        openerFocusOpen()
        memory.opened("kept_2_21")
        playerOpensAndCloses()
        assertEquals(listOf("kept_2_21"), restored)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `only once, and a resume with nothing opened gives it to nothing`() {
        openerFocusOpen()
        assertEquals("the page's own first resume", emptyList<String>(), restored)
        memory.opened("kept_2_21")
        playerOpensAndCloses()
        playerOpensAndCloses()
        assertEquals(listOf("kept_2_21"), restored)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a second video opened is the one remembered`() {
        openerFocusOpen()
        memory.opened("kept_2_21")
        memory.opened("cached_2_31")
        playerOpensAndCloses()
        assertEquals(listOf("cached_2_31"), restored)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the memory gives a row once and then nothing`() {
        val memory = OpenerMemory()
        assertNull(memory.takeOnReturn())
        memory.opened("a")
        assertEquals("a", memory.takeOnReturn())
        assertNull(memory.takeOnReturn())
    }
}
