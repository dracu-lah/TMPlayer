package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import com.tmplayer.data.Effects
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import androidx.compose.ui.graphics.asAndroidBitmap
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of a folder's video row, on a television and a phone (folders plan, FD-C). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HomeFolderVideosShotTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        HomeFocusMemory.forget()
    }

    private fun video(n: Int) = MediaItem(
        chatId = 4, messageId = n.toLong(), fileId = n, title = "Workshop part $n.mp4", sizeBytes = 900_000_000,
        durationSec = 600, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_790_000_000 + n,
        fileName = "Workshop part $n.mp4",
    )

    private fun shot(tv: Boolean, name: String) {
        FormFactor.override(tv)
        val folders = listOf(ChatFolderSummary(2, "Lessons"), ChatFolderSummary(3, "Clips"))
        val rows = listOf(
            HomeRow.Folders(folders),
            HomeRow.FolderVideos(2, "Lessons", "Lessons", (1..5).map { ShelfEntry.File(video(it)) }, loaded = true, chatIds = listOf(4L)),
            HomeRow.FolderVideos(3, "Clips", "Clips", emptyList(), loaded = false, chatIds = listOf(4L)),
        )
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    HomePane(
                        rows = rows,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        art = emptyMap(),
                        chatTitle = { "Workshop" },
                        start = if (tv) 48.dp else 16.dp, end = if (tv) 48.dp else 16.dp, bottom = 0.dp,
                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                        onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        carouselOn = false,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasText("Lessons")).fetchSemanticsNodes().isNotEmpty())
        val out = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(out).apply { mkdirs() }.resolve(name).outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun television() = shot(tv = true, name = "folder-rows-tv.png")

    @Test
    @Config(qualifiers = "w393dp-h852dp-port-night-xxhdpi")
    fun phone() = shot(tv = false, name = "folder-rows-phone.png")
}
