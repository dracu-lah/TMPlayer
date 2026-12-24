package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.CoverSize
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoLayout
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.components.LocalLandscapeCards
import com.tmplayer.ui.theme.LocalCoverSize
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Card shape set to Landscape on a television: the See all tile's words, and the grid under the remote. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class CardShapeTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_024L

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        runBlocking { SettingsStore(ApplicationProvider.getApplicationContext<android.content.Context>()).setVideoLayout(VideoLayout.Posters) }
        FormFactor.override(false)
        HomeFocusMemory.forget()
        Motion.reduced = false
    }

    private fun film(n: Int) = "Harbour${'a' + n} (2019).mp4".let { name ->
        MediaItem(
            chatId = chatId, messageId = (100 - n).toLong() * 16, fileId = n + 1, title = name, sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = 1_700_000_000 - n, fileName = name,
        )
    }

    private fun picture(name: String) {
        val out = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(out).apply { mkdirs() }.resolve(name).outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun seeAll(font: Float, cover: CoverSize, shot: String) {
        FormFactor.override(true)
        Motion.reduced = true
        val rows = listOf<HomeRow>(
            HomeRow.Recent(listOf(ShelfEntry.File(film(0))), loaded = true, chatIds = listOf(chatId)),
        )
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, font)) {
                TMPlayerTheme {
                    // Inside the theme, which provides both from Settings.
                    CompositionLocalProvider(LocalLandscapeCards provides true, LocalCoverSize provides cover) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        HomePane(
                            rows = rows,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            art = emptyMap(),
                            chatTitle = { "Harbour" },
                            start = 48.dp, end = 48.dp, bottom = 0.dp,
                            onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                            onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                            carouselOn = false,
                        )
                    }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        picture(shot)
        val words = rule.onNode(hasText("See all"), useUnmergedTree = true).fetchSemanticsNode()
        val tile = rule.onNode(hasClickAction() and hasAnyDescendant(hasText("See all")), useUnmergedTree = true).fetchSemanticsNode()
        val label = tile.texts().last()
        assertFits(tile, words)
        assertFits(tile, label)
    }

    private fun SemanticsNode.texts(): List<SemanticsNode> =
        (if (config.getOrNull(SemanticsProperties.Text) != null) listOf(this) else emptyList()) + children.flatMap { it.texts() }

    /** The line lies wholly inside the tile, and was laid out without losing height. */
    private fun assertFits(tile: SemanticsNode, text: SemanticsNode) {
        val outer = tile.boundsInRoot
        val top = text.positionInRoot.y
        val bottom = top + text.size.height
        assertTrue("$top..$bottom inside ${outer.top}..${outer.bottom}", top >= outer.top && bottom <= outer.bottom + 0.5f)
        val layout = mutableListOf<TextLayoutResult>()
        text.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layout)
        // Not didOverflowHeight, which is also true of a line cut short with an ellipsis, as the label may be.
        assertTrue("cut in height", text.size.height + 0.5f >= layout.first().multiParagraph.height)
        assertEquals("one line", 1, layout.first().lineCount)
    }

    @Test fun seeAllFitsAtNormalText() = seeAll(1f, CoverSize.Normal, "tv-see-all.png")

    @Test fun seeAllFitsAtLargeText() = seeAll(1.3f, CoverSize.Compact, "tv-see-all-compact-font13.png")

    @Test fun seeAllFitsAtLargestText() = seeAll(2f, CoverSize.Compact, "tv-see-all-compact-font2.png")

    @Test
    fun theGridCountsWideColumnsAndTheRemoteMovesByThem() {
        FormFactor.override(true)
        Motion.reduced = true
        val films = (0 until 20).map(::film)
        runBlocking { SettingsStore(ApplicationProvider.getApplicationContext<android.content.Context>()).setVideoLayout(VideoLayout.Posters) }
        PageQueries.cache.put(QueryKey.ChatMedia(chatId), ChatGrid(items = films, cursors = MediaCursors(), endReached = true))
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalLandscapeCards provides true) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        MediaGridScreen(
                            chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                            minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {},
                            onPlay = {}, telegramConnected = true, offline = false, onOfflineAction = {},
                            connectionNotice = ConnectionNotice.Hidden,
                        )
                    }
                }
            }
        }
        val viewRoot = rule.activity.window.decorView.parent
        for (call in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, call.first,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, call.second),
            )
        }
        fun tile(n: Int) = isFocusable() and hasText("Harbour${'a' + n}", substring = true)
        rule.waitUntil(30_000) { rule.onAllNodes(tile(0)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        fun top(n: Int) = rule.onAllNodes(tile(n)).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
        val columns = (0 until 8).count { top(it) == top(0) }
        assertTrue("wide cards across: $columns", columns in 3..5)
        val first = rule.onAllNodes(tile(0)).fetchSemanticsNodes().first().boundsInRoot
        // The tile is the art and its line of facts, so wider than tall; a 2:3 one is about half as wide as tall.
        assertTrue("a wide tile: ${first.width} x ${first.height}", first.width > first.height * 1.2f)

        fun press(key: Key) {
            rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
            rule.waitForIdle()
        }
        fun focusedIs(n: Int) = rule.onAllNodes(tile(n) and isFocused()).fetchSemanticsNodes().isNotEmpty()

        rule.onAllNodes(tile(0))[0].requestFocus()
        rule.waitForIdle()
        picture("tv-grid.png")
        press(Key.DirectionDown)
        assertTrue("Down goes a whole line of $columns", focusedIs(columns))
        press(Key.DirectionRight)
        assertTrue("Right goes one card", focusedIs(columns + 1))
        press(Key.DirectionUp)
        assertTrue("Up comes back a line", focusedIs(1))
    }
}
