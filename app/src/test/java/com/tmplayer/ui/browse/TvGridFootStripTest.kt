package com.tmplayer.ui.browse

import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SeriesShelf
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.components.UiState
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * A television's chat grid and History run to the screen's foot under the hint pill, and a walk
 * down to the last row and back never leaves what has focus under the pill.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = GRID_1080)
class TvGridFootStripTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_031L
    private val total = 33

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        FormFactor.override(false)
        Motion.reduced = false
        Translator.use(Languages.ENGLISH)
    }

    private fun video(index: Int): MediaItem {
        val word = "Harbour walk ${'A' + index % 26}${index / 26} along the quiet northern quay at first light, part two"
        return MediaItem(
            chatId = chatId, messageId = (total - index).toLong() * 16, fileId = index + 1, title = word, sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = 1_700_000_000 - index, fileName = "$word.mp4",
        )
    }

    /** Names too long for one line of the pill, so only its line limit sets its height. */
    private var endless = false

    private val videos by lazy {
        (0 until total).map(::video).map { if (endless) it.copy(title = "${it.title}, ${it.title}", fileName = "${it.title}, ${it.title}.mp4") else it }
    }

    private fun show(font: Float, arabic: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) {
        Translator.use(if (arabic) "ar" else Languages.ENGLISH)
        FormFactor.override(true)
        Motion.reduced = true
        // As a real television: the platform then holds the focused item at its pivot.
        shadowOf(rule.activity.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        val root = rule.activity.window.decorView.parent
        for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                root, method,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
            )
        }
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, font),
                LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TMPlayerTheme { Box(Modifier.fillMaxSize().background(Tone.background)) { content() } }
            }
        }
    }

    private var gridShown = false

    private fun grid(font: Float, arabic: Boolean) {
        gridShown = true
        val oldest = videos.minOf { it.messageId }
        PageQueries.cache.put(
            QueryKey.ChatMedia(chatId),
            ChatGrid(items = videos, cursors = MediaCursors(video = oldest, document = oldest, animation = oldest), endReached = true),
        )
        show(font, arabic) {
            MediaGridScreen(
                chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {}, onPlay = {},
                telegramConnected = true, offline = false, onOfflineAction = {}, connectionNotice = ConnectionNotice.Hidden,
            )
        }
        val first = SeriesShelf.tileTitle(videos[0])
        rule.waitUntil(30_000) { all().any { first in said(it) } }
        rule.onAllNodes(androidx.compose.ui.test.isFocusable() and androidx.compose.ui.test.hasText(first, substring = true))[0].requestFocus()
        settle()
    }

    private fun history(font: Float, arabic: Boolean) {
        val records = videos.take(12).map {
            ResumeRecord(
                chatId = it.chatId, messageId = it.messageId, fileId = it.fileId, title = it.title, chatTitle = "Harbour",
                sizeBytes = it.sizeBytes, durationSec = it.durationSec, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 100L - it.fileId,
            )
        }
        show(font, arabic) {
            BrowseScreen(
                state = UiState.Content(BrowseData(emptyList<com.tmplayer.data.ChatSummary>())), favorites = emptySet(), continueWatching = records,
                onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                tvNav = TouchNav(
                    account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
                    onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
                    onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
                ),
                picked = BrowseSection.of(BrowseTab.History), onPickTab = {},
            )
        }
        runCatching { rule.waitUntil(30_000) { all().any { "walk A0" in said(it) } } }
            .onFailure { throw AssertionError(all().map(::said).filter { it.isNotEmpty() }.toString()) }
        rule.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("walk A0", substring = true))[0].requestFocus()
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    private fun all(): List<SemanticsNode> = rule.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()

    private fun said(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }

    private fun textsOf(n: SemanticsNode): String = (said(n) + " " + n.children.joinToString(" ") { textsOf(it) }).trim()

    private fun focused(): SemanticsNode = rule.onAllNodes(isFocused()).fetchSemanticsNodes().single()

    private fun strip(): SemanticsNode? = all().firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == TV_FOOT_STRIP }

    private val faults = ArrayList<String>()

    /** The focused card, ring room included, stands above the pill and inside the window. */
    private fun check(step: String) {
        val box = focused().boundsInRoot
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        // The pill's top; with none showing, where its tallest would be.
        val room = with(rule.density) { 27.dp.toPx() }
        val top = strip()?.boundsInRoot?.top ?: (screen.bottom - room)
        val clear = with(rule.density) { 4.dp.toPx() }
        // A grid card, its grown ring included, starts under the filter row.
        all().firstOrNull { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
            ?.takeIf { gridShown }?.let { grid ->
                val head = focused().positionInRoot.y - clear
                if (head < grid.boundsInRoot.top) faults += "$step: focus top ${focused().positionInRoot.y} above the grid's ${grid.boundsInRoot.top}"
            }
        // With no pill, nothing lies over the card: the safe area is the only line.
        if (box.bottom > top - (if (strip() == null) 0f else clear)) faults += "$step: focus $box under the pill at $top"
    }

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/grid-foot/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Down until the focus stops moving, then Up until it leaves the listing's cards. */
    private fun walk(name: String, last: Regex, arabic: Boolean) {
        check("start")
        shot("$name-first")
        val image = rule.onRoot().captureToImage()
        val pixels = image.toPixelMap()
        val ground = pixels[2, image.height - 1]
        // History's rows are boxless with gaps between them, so there the list's own foot is read.
        if (name.startsWith("history")) {
            val list = all().filter { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null && "walk " in textsOf(it) }
            val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
            assertEquals("$name: an empty band under the list", screen.bottom, list.maxOf { it.boundsInRoot.bottom }, 1f)
        }
        if (name.startsWith("grid")) assertTrue(
            "$name: a plain band at the foot",
            (1..with(rule.density) { 27.dp.roundToPx() }).any { up -> (0 until image.width step 7).any { pixels[it, image.height - up] != ground } },
        )
        var steps = 0
        var before = textsOf(focused())
        while (steps < 40) {
            press(Key.DirectionDown)
            val now = textsOf(focused())
            if (now == before) break
            before = now
            steps++
            check("down $steps")
            if (steps == 2) shot("$name-mid")
        }
        // Along the last row too.
        press(if (arabic) Key.DirectionLeft else Key.DirectionRight)
        press(if (arabic) Key.DirectionLeft else Key.DirectionRight)
        check("last row, along")
        shot("$name-last")
        assertTrue("$name: reached the last row, on ${textsOf(focused())}", last.containsMatchIn(textsOf(focused())))
        repeat(steps - 1) {
            press(Key.DirectionUp)
            check("up $it")
        }
        shot("$name-back")
        assertEquals("$name", emptyList<String>(), faults)
    }

    /** The pill at every step down a grid of uneven cards, long names filling it. */
    private fun pillHeights(font: Float) {
        endless = true
        grid(font, arabic = false)
        val heights = LinkedHashSet<Float>()
        var before = ""
        var steps = 0
        while (steps < 40) {
            strip()?.let { heights += it.boundsInRoot.height }
            press(Key.DirectionDown)
            val now = textsOf(focused())
            if (now == before) break
            before = now
            steps++
        }
        assertTrue("walked $steps rows", steps >= 3)
        assertEquals("the pill's height changed", 1, heights.size)
    }

    @Test @Config(qualifiers = GRID_540) fun `pill 540`() = pillHeights(1f)

    @Test @Config(qualifiers = GRID_540) fun `pill 540 large text`() = pillHeights(1.3f)

    private fun gridWalk(name: String, font: Float, arabic: Boolean = false) {
        grid(font, arabic)
        walk("grid-$name", Regex("walk [C-G]1 "), arabic)
    }

    private fun historyWalk(name: String, font: Float, arabic: Boolean = false) {
        history(font, arabic)
        walk("history-$name", Regex("walk L0 "), arabic)
    }

    @Test fun `grid 1080`() = gridWalk("1080-10", 1f)

    @Test fun `grid 1080 large text`() = gridWalk("1080-13", 1.3f)

    @Test fun `grid 1080 Arabic large text`() = gridWalk("1080-13-ar", 1.3f, arabic = true)

    @Test @Config(qualifiers = GRID_540) fun `grid 540`() = gridWalk("540-10", 1f)

    @Test @Config(qualifiers = GRID_540) fun `grid 540 large text`() = gridWalk("540-13", 1.3f)

    @Test @Config(qualifiers = GRID_540) fun `grid 540 Arabic`() = gridWalk("540-10-ar", 1f, arabic = true)

    @Test @Config(qualifiers = GRID_540) fun `grid 540 Arabic large text`() = gridWalk("540-13-ar", 1.3f, arabic = true)

    @Test fun `history 1080`() = historyWalk("1080-10", 1f)

    @Test fun `history 1080 Arabic large text`() = historyWalk("1080-13-ar", 1.3f, arabic = true)

    @Test @Config(qualifiers = GRID_540) fun `history 540`() = historyWalk("540-10", 1f)

    @Test @Config(qualifiers = GRID_540) fun `history 540 large text`() = historyWalk("540-13", 1.3f)
}

private const val GRID_1080 = "w960dp-h540dp-land-television-night-xhdpi"
private const val GRID_540 = "w960dp-h540dp-land-television-night-mdpi"
