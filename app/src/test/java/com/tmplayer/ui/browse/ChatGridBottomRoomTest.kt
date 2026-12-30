package com.tmplayer.ui.browse

import com.tmplayer.ui.theme.Tone
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import androidx.core.graphics.Insets
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.theme.TMPlayerTheme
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

/**
 * GitHub #69 (T4): the chat grid's last row must end above the floating Favourite, Search and
 * Sort bar, at phone sizes, big fonts and a longer language. The grid pads its end by
 * [LocalBottomChrome] plus 16 dp, as `MediaGridScreen` does; the tiles carry a two-line title.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatGridBottomRoomTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Translator.use(Languages.ENGLISH)
    }

    private fun lastTileClearsTheBar(font: Float) {
        FormFactor.override(false)
        Translator.use("pt-BR")
        val grid = LazyGridState()
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, font)) {
                TMPlayerTheme {
                    TouchMediaScaffold(
                        chatTitle = "Videos", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                        query = "", onQuery = {}, onSubmit = {}, onBack = {}, onToggleFavorite = {}, onRefresh = {}, onSort = {},
                    ) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = grid,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = LocalBottomChrome.current + 16.dp),
                        ) {
                            items((0 until 50).toList(), key = { it }) { i ->
                                Box(Modifier.fillMaxWidth().height(200.dp).testTag("tile-$i")) { Text("Video number $i with a long name", maxLines = 2) }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        runBlocking { grid.scrollToItem(49) }
        rule.waitForIdle()
        val bar = rule.onNodeWithTag("sticky-action-bar").fetchSemanticsNode().boundsInRoot
        val last = rule.onNodeWithTag("tile-49").fetchSemanticsNode().boundsInRoot
        assertTrue("last tile bottom ${last.bottom} must clear the bar top ${bar.top}", last.bottom <= bar.top + 0.5f)
        val first = rule.onNodeWithTag("tile-48").fetchSemanticsNode().boundsInRoot
        assertEquals("equal tile heights", first.height, last.height, 0.5f)
    }

    @Test @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun `nothing of the grid shows between the find field and the keyboard`() {
        FormFactor.override(false)
        val words = Color(0xFFFF0000)
        var ground = Color.Unspecified
        rule.setContent {
            TMPlayerTheme {
                ground = Tone.background
                TouchMediaScaffold(
                    chatTitle = "Videos", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                    query = "harbour", onQuery = {}, onSubmit = {}, onBack = {}, onToggleFavorite = {}, onRefresh = {}, onSort = {},
                ) { Box(Modifier.fillMaxSize().background(words)) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Search").performClick()
        rule.waitForIdle()
        val keyboard = 600
        rule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build()
            val content = rule.activity.findViewById<ViewGroup>(android.R.id.content)
            ViewCompat.dispatchApplyWindowInsets(content.getChildAt(0), insets)
        }
        rule.waitForIdle()
        val bar = rule.onNodeWithTag("sticky-action-bar").fetchSemanticsNode().boundsInRoot
        assertTrue("the keyboard did not come up: ${bar.bottom}", bar.bottom < 640 * 2 - keyboard + 1)
        val shot = rule.onRoot().captureToImage().toPixelMap()
        // Beside the field: its lower half, and the margin between it and the keyboard.
        assertEquals(ground, shot[4, (bar.bottom - bar.height / 4).toInt()])
        assertEquals(ground, shot[4, (bar.bottom + 4).toInt()])
        // Well above the field the grid is as it was.
        assertEquals(words, shot[4, (bar.top - 100).toInt()])
    }

    @Test @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun `360x640 font 1`() = lastTileClearsTheBar(1f)

    @Test @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun `360x640 font 1_3`() = lastTileClearsTheBar(1.3f)

    @Test @Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
    fun `360x640 font 2`() = lastTileClearsTheBar(2f)

    @Test @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun `412x915 font 1`() = lastTileClearsTheBar(1f)

    @Test @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun `412x915 font 1_3`() = lastTileClearsTheBar(1.3f)

    @Test @Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
    fun `412x915 font 2`() = lastTileClearsTheBar(2f)
}
