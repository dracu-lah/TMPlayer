package com.tmplayer.ui.settings

import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.tmplayer.data.Accent
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.data.ThemeChoice
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Appearance, Playback, Downloads and Privacy, whole, for the eye, into build/settings-pages/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsPagesShots {
    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        Translator.use("en")
        FormFactor.override(false)
    }

    private fun shots(
        name: String,
        language: String = "en",
        font: Float = 1f,
        theme: ThemeChoice = ThemeChoice.Dark,
        black: Boolean = false,
        contrast: Boolean = false,
        wallpaper: Boolean = false,
        tv: Boolean = false,
        pages: List<SettingsPage> = listOf(SettingsPage.Appearance, SettingsPage.Playback, SettingsPage.Storage, SettingsPage.Privacy),
    ) {
        Translator.use(language)
        FormFactor.override(tv)
        runBlocking {
            settings.setThemeChoice(theme)
            settings.setPureBlack(black)
            settings.setHighContrast(contrast)
            settings.setDynamicColour(wallpaper)
            settings.setAccent(Accent.Default)
        }
        for (page in pages) {
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val activity = controller.get()
            activity.setContent {
                val base = LocalDensity.current
                TMPlayerTheme {
                    CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                        Box(Modifier.fillMaxSize().background(Tone.background)) {
                            SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = page, accountFolders = emptyList())
                        }
                    }
                }
            }
            idle(2_000)
            val view = activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = File("build/settings-pages/$name-${page.name}.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            controller.pause().stop().destroy()
        }
    }

    private fun idle(ms: Long) {
        var left = ms
        while (left > 0) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            left -= 20
        }
    }

    @Test @Config(sdk = [35], qualifiers = "w393dp-h2200dp-port-night-xhdpi")
    fun `phone dark`() = shots("393-dark")

    @Test @Config(sdk = [35], qualifiers = "w393dp-h2200dp-port-notnight-xhdpi")
    fun `phone light`() = shots("393-light", theme = ThemeChoice.Light)

    @Test @Config(sdk = [35], qualifiers = "w393dp-h2200dp-port-night-xhdpi")
    fun `phone black`() = shots("393-black", black = true, pages = listOf(SettingsPage.Appearance))

    @Test @Config(sdk = [35], qualifiers = "w393dp-h2200dp-port-night-xhdpi")
    fun `phone wallpaper`() = shots("393-wallpaper", wallpaper = true, pages = listOf(SettingsPage.Appearance))

    @Test @Config(sdk = [35], qualifiers = "w393dp-h2200dp-port-notnight-xhdpi")
    fun `phone high contrast`() = shots("393-contrast", theme = ThemeChoice.Light, contrast = true, pages = listOf(SettingsPage.Appearance, SettingsPage.Storage))

    @Test @Config(sdk = [35], qualifiers = "w393dp-h2600dp-port-night-xhdpi")
    fun `phone German at 1_3`() = shots("393-de-13", "de", 1.3f)

    @Test @Config(sdk = [35], qualifiers = "w320dp-h3600dp-port-night-xhdpi")
    fun `narrow phone at twice the font`() = shots("320-de-20", "de", 2f)

    @Test @Config(sdk = [35], qualifiers = "ar-ldrtl-w393dp-h2200dp-port-night-xhdpi")
    fun `phone Arabic`() = shots("393-ar", "ar")

    @Test @Config(sdk = [35], qualifiers = "w1000dp-h1600dp-land-night-xhdpi")
    fun `tablet two panes`() = shots("tablet", pages = listOf(SettingsPage.Appearance, SettingsPage.Storage))

    @Test @Config(sdk = [35], qualifiers = "w960dp-h1500dp-port-television-night-xhdpi")
    fun `television whole pages`() = shots("tv-tall", tv = true)

    @Test @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun `television at 540p`() = shots("tv-540", tv = true)

    @Test @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television light at 1080p`() = shots("tv-1080-light", tv = true, theme = ThemeChoice.Light)
}
