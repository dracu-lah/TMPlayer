package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.DetailAction
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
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

/**
 * DR-1: the television's details page keeps Play, Download, Trailer, Watch later, Watched and More
 * on one row; the rest is in the More dialog. The check is that the remote walks it, stays put
 * through a change of state and that OK runs each action.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvDetailRowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val dir = org.junit.rules.TemporaryFolder()

    private var metadata: com.tmplayer.online.OnlineMetadata? = null

    /**
     * No lookups unless a test brings its own: with a TMDB key in local.properties the app's real one
     * holds a trailer's place in the row while it waits on the network.
     */
    @org.junit.Before
    fun noLookups() {
        metadata = com.tmplayer.online.OnlineMetadata.current
        com.tmplayer.online.OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        com.tmplayer.online.OnlineMetadata.current = metadata
    }

    private val clip = MediaItem(
        chatId = 2, messageId = 500, fileId = 0, title = "Clip.2020.mkv", sizeBytes = 100L * 1024 * 1024,
        durationSec = 120, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_790_000_000,
        fileName = "Clip.2020.mkv", width = 1920, height = 1080,
    )

    private val ran = mutableListOf<DetailAction>()

    private fun row(action: DetailAction, label: String) =
        DetailRow(action, label, com.tmplayer.ui.icons.TmIcons.Check, onSelect = { ran += action })

    private fun named(label: String) = hasClickAction() and (hasText(label) or hasContentDescription(label))

    private fun focusedAny(): String = rule.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes()
        .filter { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        .joinToString { "${it.boundsInRoot} ${it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)}" }

    private fun focusedLabel(): String? = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        .firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        ?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { it.text }

    private fun focusedTag(): String? = rule.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes()
        .firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        ?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)

    private fun focusedDescription(): String? = rule.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes()
        .firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        ?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull()

    /** A key to the window opened last (the More dialog over the page), as a remote's press would reach it. */
    private fun pressInNewestWindow(keyCode: Int) {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        val view = org.robolectric.util.ReflectionHelpers.callInstanceMethod<android.view.View>(roots.last(), "getView")
        val now = android.os.SystemClock.uptimeMillis()
        view.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, keyCode, 0))
        view.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, keyCode, 0))
        rule.waitForIdle()
    }

    /** Remote mode and window focus for the newest window (the dialog), as a remote leaves them. */
    private fun remoteMode() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
        // Focus can land a frame after the key (a focus request queued behind the key's own
        // recomposition); virtual time lets it settle the same on a loaded machine as on a quiet one.
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
    }

    private fun rows(download: String = "Download", on: Boolean = false) = listOf(
        row(DetailAction.Play, "Play"),
        DetailRow(DetailAction.MarkWatched, "Watched", com.tmplayer.ui.icons.TmIcons.Check, onSelect = { ran += DetailAction.MarkWatched },
            stateIcon = com.tmplayer.ui.icons.TmIcons.Check.takeIf { on }),
        row(DetailAction.AddWatchLater, "Later"),
        row(DetailAction.AddToList, "List"),
        row(DetailAction.Download, download),
    )

    private val order = listOf("Download", "AddWatchLater", "MarkWatched", "more-overflow")
        .map { name ->
            PRIORITY_ACTION_TAG_PREFIX + when (name) {
                "Download" -> DetailAction.Download.toString()
                "AddWatchLater" -> DetailAction.AddWatchLater.toString()
                "MarkWatched" -> DetailAction.MarkWatched.toString()
                else -> name
            }
        }

    private fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun `the whole row is walked with Left and Right, stops at its ends and OK runs each`() {
        FormFactor.override(true)
        Motion.reduced = true
        var shown by mutableStateOf(rows())
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalSeriesWatch provides SeriesWatch.None) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        MediaDetailScreen(clip, "Clips", null, false, shown, onClose = {})
                    }
                }
            }
        }
        enterRemoteMode()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()

        // One row: Play and every button on one top and one height, evenly spaced, inside the margins.
        val all = listOf(bounds(PLAY_PILL_TAG)) + order.map(::bounds)
        all.forEach {
            assertEquals(all[0].top, it.top, 1f)
            assertEquals(all[0].height, it.height, 1f)
        }
        all.zipWithNext { a, b -> assertEquals(all[1].left - all[0].right, b.left - a.right, 1f) }
        val density = rule.activity.resources.displayMetrics.density
        assertTrue(all.last().right <= (960 - 48) * density + 1f)
        assertEquals(48f * density, all[0].height, 1f)

        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
        press(Key.DirectionLeft)
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
        order.forEach { tag ->
            press(Key.DirectionRight)
            assertEquals(tag, focusedTag())
        }
        press(Key.DirectionRight)
        assertEquals(order.last(), focusedTag())
        order.reversed().drop(1).forEach { tag ->
            press(Key.DirectionLeft)
            assertEquals(tag, focusedTag())
        }
        // Download: OK runs it, and a change of its state keeps the remote on it.
        press(Key.DirectionCenter)
        assertEquals(DetailAction.Download, ran.last())
        shown = rows(download = "Cancel", on = true)
        rule.waitForIdle()
        assertEquals(order[0], focusedTag())
        // Up and Down leave the row, and coming back lands on the button left.
        press(Key.DirectionRight)
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        assertEquals(order[1], focusedTag())
        // OK held: the key's repeats press nothing under the sheet More opens.
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        assertEquals(order.last(), focusedTag())
        ran.clear()
        rule.onAllNodes(isRoot())[0].performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(2_000)
            keyUp(Key.DirectionCenter)
        }
        rule.waitForIdle()
        remoteMode()
        assertEquals(emptyList<DetailAction>(), ran)
        // More opens on its first line, which OK runs; the remote comes back to More.
        pressInNewestWindow(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(DetailAction.AddToList, ran.last())
        remoteMode()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals(order.last(), focusedTag())
    }

    @Test
    fun `downloading, downloaded offline, protected and Malayalam all keep one row inside the margins`() {
        FormFactor.override(true)
        Motion.reduced = true
        var state by mutableStateOf<Pair<DetailAction?, String>>(DetailAction.CancelDownload to "en")
        rule.setContent {
            TMPlayerTheme {
                val s = com.tmplayer.i18n.Translator.load(state.second)
                CompositionLocalProvider(LocalSeriesWatch provides SeriesWatch.None, com.tmplayer.ui.i18n.LocalStrings provides s) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        val rows = listOf(
                            row(DetailAction.Play, s.commonPlay),
                            row(DetailAction.MarkWatched, s.gridMarkWatched),
                            row(DetailAction.AddWatchLater, s.detailWatchLaterAdd),
                            row(DetailAction.AddToList, s.listsAddTo),
                        ) + listOfNotNull(state.first?.let { tvDownloadRow(it, s) })
                        MediaDetailScreen(clip.copy(canBeSaved = state.first != null), "Clips", null, false, rows, onClose = {})
                    }
                }
            }
        }
        enterRemoteMode()
        val density = rule.activity.resources.displayMetrics.density
        listOf(
            DetailAction.CancelDownload to "en",
            DetailAction.InDownloads to "en",
            null to "en",
            DetailAction.Download to "ml",
        ).forEach { next ->
            state = next
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            val tags = if (next.first == null) order.drop(1) else order
            val all = listOf(bounds(PLAY_PILL_TAG)) + tags.map(::bounds)
            all.forEach {
                assertEquals("$next", all[0].top, it.top, 1f)
                assertEquals("$next", 48f * density, it.height, 1f)
            }
            assertTrue("$next", all.last().right <= (960 - 48) * density + 1f)
            if (next.first == null) rule.onNodeWithTag(order[0]).assertDoesNotExist()
        }
    }

    @Test
    fun `a watched video keeps Watched a pill like its neighbours, Play again and Trailer beside it`() {
        FormFactor.override(true)
        Motion.reduced = true
        val before = com.tmplayer.online.OnlineMetadata.current
        try {
            com.tmplayer.online.OnlineMetadata.current = com.tmplayer.online.OnlineMetadata(
                buildKey = "test-key",
                store = com.tmplayer.online.MetadataStore(dir.newFile()),
                cache = com.tmplayer.online.MetadataCache(dir.newFolder()),
                appVersion = "test",
                http = tvDetailTmdb(trailerKnown = true),
            )
            val item = clip.copy(title = "Meadow.Morning.2008.1080p.mkv", fileName = "Meadow.Morning.2008.1080p.mkv", durationSec = 5_400)
            val watched = listOf(
                row(DetailAction.Play, L.commonPlay),
                DetailRow(DetailAction.MarkUnwatched, L.gridMarkUnwatched, com.tmplayer.ui.icons.TmIcons.Close, onSelect = {},
                    stateIcon = com.tmplayer.ui.icons.TmIcons.Check),
                row(DetailAction.AddWatchLater, L.detailWatchLaterAdd),
                row(DetailAction.AddToList, L.listsAddTo),
                row(DetailAction.InDownloads, L.detailRoundDownloaded),
            )
            rule.setContent {
                TMPlayerTheme {
                    // A little over the default size stands for the Mi TV's wider letters, where the row overflowed.
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    CompositionLocalProvider(
                        LocalSeriesWatch provides SeriesWatch.None,
                        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1.1f),
                    ) {
                        Box(Modifier.fillMaxSize().background(Tone.background)) {
                            MediaDetailScreen(item, "Clips", null, true, watched, onClose = {})
                        }
                    }
                }
            }
            enterRemoteMode()
            val trailer = PRIORITY_ACTION_TAG_PREFIX + "trailer"
            rule.waitUntil(20_000) { rule.onAllNodesWithTag(trailer).fetchSemanticsNodes().isNotEmpty() }
            rule.mainClock.advanceTimeBy(2_000)
            rule.waitForIdle()
            val density = rule.activity.resources.displayMetrics.density
            listOf(order[0], trailer, order[1], order[2], order[3]).forEach { tag ->
                val button = bounds(tag)
                assertEquals(tag, 48f * density, button.height, 1f)
                assertTrue("$tag is round: $button", button.width > button.height * 1.3f)
            }
            assertTrue(bounds(order[3]).right <= (960 - 48) * density + 1f)
            val file = java.io.File("../build/device-test/review/detail-row", "tv-watched.png").absoluteFile
            file.parentFile?.mkdirs()
            val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            com.tmplayer.online.OnlineMetadata.current = before
        }
    }

    @Test
    fun `the actions and the versions stand where the design puts them`() {
        FormFactor.override(true)
        Motion.reduced = true
        val before = com.tmplayer.online.OnlineMetadata.current
        try {
            com.tmplayer.online.OnlineMetadata.current = com.tmplayer.online.OnlineMetadata(
                buildKey = "test-key",
                store = com.tmplayer.online.MetadataStore(dir.newFile()),
                cache = com.tmplayer.online.MetadataCache(dir.newFolder()),
                appVersion = "test",
                http = tvDetailTmdb(trailerKnown = true),
            )
            val item = clip.copy(title = "Meadow.Morning.2008.1080p.mkv", fileName = "Meadow.Morning.2008.1080p.mkv", durationSec = 5_400)
            val copies = listOf(item, item.copy(messageId = 501, fileId = 501, height = 720, width = 1280, sizeBytes = 40L * 1024 * 1024, fileName = "Meadow.Morning.2008.720p.mkv", title = "Meadow.Morning.2008.720p.mkv"))
            rule.setContent {
                TMPlayerTheme {
                    CompositionLocalProvider(LocalSeriesWatch provides SeriesWatch.None) {
                        Box(Modifier.fillMaxSize().background(Tone.background)) {
                            MediaDetailScreen(item.copy(versions = copies), "Clips", null, false, rows(), onClose = {}, onPickCopy = {})
                        }
                    }
                }
            }
            enterRemoteMode()
            val trailer = PRIORITY_ACTION_TAG_PREFIX + "trailer"
            rule.waitUntil(20_000) { rule.onAllNodesWithTag(trailer).fetchSemanticsNodes().isNotEmpty() }
            rule.mainClock.advanceTimeBy(2_000)
            rule.waitForIdle()
            val density = rule.activity.resources.displayMetrics.density
            val actions = bounds(PLAY_PILL_TAG)
            assertEquals("actions", 198f, actions.top / density, 6f)
            assertEquals("versions", 262f, bounds(DETAIL_VERSIONS_ROW_TAG).top / density, 8f)
        } finally {
            com.tmplayer.online.OnlineMetadata.current = before
        }
    }

    private fun enterRemoteMode() {
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
    }

    @Test
    fun `Left from the first cast face stays in the cast row`() {
        FormFactor.override(true)
        Motion.reduced = true
        val cast = listOf(
            com.tmplayer.online.MetaPerson("Ann Lee", "Role A"),
            com.tmplayer.online.MetaPerson("Bo Kim", "Role B"),
        )
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.material3.Text("Above", Modifier.focusable())
                        com.tmplayer.ui.online.MetaCastRow(cast)
                    }
                }
            }
        }
        enterRemoteMode()
        rule.onNode(hasText("Ann Lee") and hasClickAction()).requestFocus()
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        rule.onNode(hasText("Ann Lee") and hasClickAction()).assertIsFocused()
        press(Key.DirectionLeft)
        rule.onNode(hasText("Ann Lee") and hasClickAction()).assertIsFocused()
    }

    @Test
    fun `The cast row opens at its first face where rows glide`() {
        FormFactor.override(true)
        val television = Motion.television
        val level = Motion.level
        Motion.television = true
        Motion.level = com.tmplayer.data.Effects.Full
        try {
            val cast = List(12) { com.tmplayer.online.MetaPerson("Face $it", "Role") }
            rule.setContent {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        com.tmplayer.ui.online.MetaCastRow(cast)
                    }
                }
            }
            rule.waitForIdle()
            val first = rule.onNode(hasText("Face 0") and hasClickAction()).fetchSemanticsNode()
            val density = rule.activity.resources.displayMetrics.density
            // Six dp in from the row's edge, the space a focused face grows into.
            assertEquals(6f, first.positionInRoot.x / density, 1f)
        } finally {
            Motion.television = television
            Motion.level = level
        }
    }
}
