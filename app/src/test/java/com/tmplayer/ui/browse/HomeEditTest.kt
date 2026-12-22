package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/** Home's row menu: Remove from Home and its Undo, and (with -Pshots=true) pictures of the states. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class HomeEditTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val dir: File = Files.createTempDirectory("home-edit").toFile()
    private val settings by lazy { SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))) }
    private val channels = listOf("Garden Notes", "Harbour Diaries with a very long name that wraps", "Bread Lab", "Night Sky")
        .mapIndexed { i, name -> ChatSummary(i + 1L, name, miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel) }

    @After
    fun tearDown() {
        FormFactor.override(false)
        dir.deleteRecursively()
    }

    private val edit = arrayOfNulls<HomeEdit>(1)

    private fun show(tv: Boolean, rows: List<HomeRow>, layout: HomeLayout = HomeLayout()) {
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Surface(Modifier.fillMaxSize().background(Tone.background), color = Tone.background) {
                    HomeEditHost(settings, channels, layout, onEditHome = {}, undoToast = null, remote = tv) {
                        edit[0] = LocalHomeEdit.current
                        Box(Modifier.fillMaxSize()) {
                            HomePane(
                                rows = rows,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                art = emptyMap(),
                                chatTitle = { "Clips" },
                                start = if (tv) 48.dp else 16.dp,
                                end = if (tv) 48.dp else 16.dp,
                                bottom = 0.dp,
                                onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> },
                                onSeeContinue = {}, onOpenChat = {},
                                carouselOn = false,
                                allOff = rows.isEmpty(),
                                rowsReady = true,
                                layout = layout,
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private val row = listOf<HomeRow>(HomeRow.MyChannels(channels))

    private fun off() = runBlocking { settings.homeLayout.first().off }

    @Test
    fun `remove from Home switches the row off and Undo puts it back`() {
        show(tv = true, rows = row)
        rule.runOnIdle { edit[0]!!.open("my-channels", "My channels") }
        rule.onNodeWithText("Remove from Home").performClick()
        rule.waitUntil { off() == setOf("my-channels") }
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil { off().isEmpty() }
        assertEquals(emptySet<String>(), off())
    }

    private fun shot(name: String, dialog: Boolean = false) {
        val bitmap = (if (dialog) rule.onNode(isDialog()) else rule.onRoot()).captureToImage().asAndroidBitmap()
        val out = File("/tmp/claude-1000/s/113953150625/scratchpad/hm1").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shots(name: String, tv: Boolean, font: Float = 1f) {
        Assume.assumeTrue(System.getProperty("hm1.shots") != null || File("/tmp/claude-1000/s/113953150625/scratchpad/hm1").isDirectory)
        RuntimeEnvironment.setFontScale(font)
        show(tv, row)
        shot("$name-home")
        rule.runOnIdle { edit[0]!!.open("my-channels", "My channels") }
        rule.waitForIdle()
        shot("$name-menu", dialog = true)
        rule.runOnIdle {
            edit[0]!!.menu = null
            edit[0]!!.channels = true
        }
        rule.waitForIdle()
        shot("$name-channels", dialog = true)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `pictures phone small`() = shots("phone360", tv = false)

    @Test
    fun `pictures phone large font`() = shots("phone393-f13", tv = false, font = 1.3f)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `pictures tv`() = shots("tv", tv = true)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `pictures tv large font`() = shots("tv-f13", tv = true, font = 1.3f)
}
