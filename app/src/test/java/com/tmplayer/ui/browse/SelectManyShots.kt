package com.tmplayer.ui.browse

import android.graphics.Bitmap
import kotlinx.coroutines.runBlocking
import com.tmplayer.data.ThemeChoice
import com.tmplayer.data.SettingsStore
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.FormFactor
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of a chat's grid while videos are ticked on a phone: build/shots/select-*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-night-xhdpi")
class SelectManyShots {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_102L

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        Motion.reduced = false
    }

    private fun video(index: Int): MediaItem {
        val word = listOf("Harbour walk", "Orchard notes", "Lantern talk", "Meadow tour", "Canyon diary", "River lesson")[index]
        return MediaItem(
            chatId = chatId, messageId = (10_000 - index).toLong() * 16, fileId = index + 1, title = word, sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = still(index),
            date = 1_700_000_000 - index * 90_000, fileName = "$word.mp4", canBeSaved = true,
        )
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val out = File("build/shots/select-$name.png").apply { parentFile?.mkdirs() }
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun theme(light: Boolean) = runBlocking {
        SettingsStore(rule.activity).setThemeChoice(if (light) ThemeChoice.Light else ThemeChoice.Dark)
    }

    /** A poster as pale or as dark as a real one, so the empty ring is judged on both. */
    private fun still(index: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(listOf(0xFFF2EEE4, 0xFF1B2330, 0xFFD9A066, 0xFF2F6F62, 0xFFECECEC, 0xFF5B2A4A)[index].toInt())
        return java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test
    fun gridDark() = grid("dark")

    @Test
    fun gridLight() = grid("light")

    @Test
    fun rowsDark() = rows("dark")

    @Test
    fun rowsLight() = rows("light")

    /** A History row and a Details row, ticked and not. */
    private fun rows(mode: String) {
        FormFactor.override(false)
        Motion.reduced = true
        theme(mode == "light")
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0..1) {
                        TickedCard(i == 0, row = true) {
                            VideoListRow(
                                item = video(i), title = video(i).title, detail = "Stopped at 12:40", chatTitle = "Harbour",
                                fraction = 0.4f, finished = false, onClick = {}, onHold = {}, onMore = null,
                            )
                        }
                    }
                    for (i in 2..3) {
                        VideoDetailRow(item = video(i), watched = null, finished = false, onClick = {}, onPlay = {}, selected = i == 2)
                    }
                }
            }
        }
        rule.waitForIdle()
        shot("rows-$mode")
    }

    private fun grid(mode: String) {
        val videos = (0 until 6).map(::video)
        FormFactor.override(false)
        Motion.reduced = true
        theme(mode == "light")
        PageQueries.cache.put(QueryKey.ChatMedia(chatId), ChatGrid(items = videos, cursors = MediaCursors(), endReached = true))
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaGridScreen(
                        chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                        minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {}, onPlay = {},
                        telegramConnected = true, offline = false, onOfflineAction = {}, connectionNotice = ConnectionNotice.Hidden,
                    )
                }
            }
        }
        val names = videos.map(SeriesShelf::tileTitle)
        rule.waitUntil(30_000) { rule.onAllNodes(hasText(names[0], substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasText(names[0], substring = true))[0].performTouchInput { longClick() }
        shot("grid-$mode-one")
        rule.onAllNodes(hasText(names[1], substring = true))[0].performClick()
        shot("grid-$mode-two")
    }
}
