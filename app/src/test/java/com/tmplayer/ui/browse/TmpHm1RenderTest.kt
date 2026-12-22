package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.settings.HomeOrderSection
import com.tmplayer.ui.settings.rememberHomeOrderRows
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class TmpHm1RenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dir: File = Files.createTempDirectory("hm1-shots").toFile()
    private val settings by lazy { SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))) }
    private val names = listOf("Garden Notes", "Harbour diaries from the long northern coast of everything", "Bread Lab", "Night Sky", "Paper Boats", "Studio Seven")
    private fun channels(n: Int) = (0 until n).map {
        ChatSummary(it + 1L, names[it % names.size] + if (it >= names.size) " $it" else "", null, 0, ChatKind.Channel)
    }

    private var state by mutableStateOf("row")
    private var edit: HomeEdit? = null

    private fun shot(name: String, dialog: Boolean = false) {
        repeat(6) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeBy(300)
        }
        val bitmap = if (dialog) {
            val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { b -> rule.runOnUiThread { view.draw(android.graphics.Canvas(b)) } }
        } else {
            rule.onRoot().captureToImage().asAndroidBitmap()
        }
        val out = File("/tmp/claude-1000/s/113953150625/scratchpad/hm1").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun run(name: String, tv: Boolean, font: Float = 1f, rtl: Boolean = false) {
        rule.mainClock.autoAdvance = false
        FormFactor.override(tv)
        RuntimeEnvironment.setFontScale(font)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Surface(Modifier.fillMaxSize(), color = Tone.background) {
                        val layout = HomeLayout()
                        if (state == "editor") {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(if (tv) 48.dp else 16.dp)) {
                                HomeOrderSection(rememberHomeOrderRows(layout, channels(2)), false, {}, {}, remote = tv, onToggle = { _, _ -> })
                            }
                        } else {
                            val rows: List<HomeRow> = when (state) {
                                "empty" -> emptyList()
                                "one" -> listOf(HomeRow.MyChannels(channels(1)))
                                "many" -> listOf(HomeRow.MyChannels(channels(200)))
                                else -> listOf(HomeRow.MyChannels(channels(6)))
                            }
                            HomeEditHost(settings, channels(6), layout, onEditHome = {}, undoToast = null, remote = tv) {
                                edit = LocalHomeEdit.current
                                Box(Modifier.fillMaxSize()) {
                                    HomePane(
                                        rows = rows, watch = SeriesWatch(point = { null }, finished = { false }), art = emptyMap(),
                                        chatTitle = { "" }, start = if (tv) 48.dp else 16.dp, end = if (tv) 48.dp else 16.dp, bottom = 0.dp,
                                        onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> },
                                        onSeeContinue = {}, onOpenChat = {}, carouselOn = false, allOff = rows.isEmpty(), rowsReady = true,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        for (s in listOf("row", "empty", "one", "many", "editor")) {
            rule.runOnIdle { state = s }
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeByFrame()
            shot("$name-$s")
        }
        rule.runOnIdle { state = "row" }
        rule.mainClock.advanceTimeBy(500)
        rule.runOnIdle { edit!!.open("my-channels", "My channels") }
        shot("$name-menu", dialog = true)
        rule.runOnIdle {
            edit!!.menu = null
            edit!!.removed = HomeRowTarget("my-channels", "My channels")
        }
        shot("$name-undo", dialog = true)
        rule.runOnIdle {
            edit!!.removed = null
            edit!!.channels = true
        }
        shot("$name-channels", dialog = true)
    }

    @Test @Config(qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun phoneSmall() = run("phone360", tv = false)
    @Test fun phoneLargeRtl() = run("phone393-f13-rtl", tv = false, font = 1.3f, rtl = true)
    @Test @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun tv() = run("tv", tv = true)
    @Test @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun tvLarge() = run("tv-f13", tv = true, font = 1.3f)
}
