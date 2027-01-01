package com.tmplayer.ui.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.VideosOpen
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Settings, "Videos open" (a phone's) and the one sound delay for every video, on a phone and a television. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerSettingRowsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun show(page: SettingsPage, tv: Boolean, fontScale: Float = 1f) {
        FormFactor.override(tv)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = page, accountFolders = emptyList())
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun drawn(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun save(name: String) {
        rule.waitForIdle()
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { root.draw(Canvas(bitmap)) }
        val file = File("../build/device-test/review/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun checkPhoneRow(fontScale: Float, picture: String) {
        show(SettingsPage.Playback, tv = false, fontScale = fontScale)
        assertTrue(drawn(L.settingsVideosOpen))
        assertTrue("says Sideways until changed", drawn(L.settingsVideosOpenSideways))
        save(picture)
        rule.onAllNodes(hasText(L.settingsVideosOpen)).onFirst().performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasText(L.settingsVideosOpenUpright)).onFirst().performClick()
        rule.waitUntil(5_000) { runBlocking { settings.videosOpen.first() } == VideosOpen.Upright }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h1400dp-port-night-xhdpi")
    fun `a phone picks which way videos open`() = checkPhoneRow(1f, "videos-open-phone")

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1600dp-port-night-xhdpi")
    fun `and at a 1_3 font`() = checkPhoneRow(1.3f, "videos-open-phone-13")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television has no such row`() {
        show(SettingsPage.Playback, tv = true)
        assertTrue(drawn(L.settingsAutoplay))
        assertTrue(rule.onAllNodes(hasText(L.settingsVideosOpen)).fetchSemanticsNodes().isEmpty())
    }

    private fun checkSoundRow(tv: Boolean, picture: String) {
        runBlocking { settings.setDeviceAudioDelay(200) }
        show(SettingsPage.Subtitles, tv = tv)
        val detail = L.settingsSoundDelayDetail(SyncDelays.label(200))
        rule.waitUntil(5_000) { drawn(L.settingsSoundDelay) }
        assertTrue(drawn(detail))
        rule.onAllNodes(hasText(L.settingsSoundDelay)).onFirst().performScrollTo()
        save(picture)
        rule.onAllNodes(hasText(L.settingsSoundDelay)).onFirst().performClick()
        rule.waitUntil(5_000) { runBlocking { settings.deviceAudioDelay.first() } == 0L }
        rule.waitUntil(5_000) { !drawn(detail) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h1800dp-port-night-xhdpi")
    fun `a phone shows the delay for every video and clears it`() = checkSoundRow(false, "sound-delay-phone")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h4000dp-port-television-night-xhdpi")
    fun `a television does the same`() = checkSoundRow(true, "sound-delay-tv")

    private fun checkVolumeRow(tv: Boolean) {
        runBlocking { settings.setPlayerVolume(80) }
        show(SettingsPage.Subtitles, tv = tv)
        val back = L.playerVolumeLevelFull(L.messages.formatter.scalePercent(100))
        rule.waitUntil(5_000) { drawn(back) }
        assertTrue(drawn(L.playerVolumeLevel))
        assertTrue(drawn(L.messages.formatter.scalePercent(80)))
        rule.onAllNodes(hasText(L.playerVolumeLevel)).onFirst().performScrollTo().performClick()
        rule.waitUntil(5_000) { runBlocking { settings.playerVolumeNow() } == 100 }
        rule.waitUntil(5_000) { !drawn(back) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h1800dp-port-night-xhdpi")
    fun `a phone shows a lowered player volume and puts it back`() = checkVolumeRow(false)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h4000dp-port-television-night-xhdpi")
    fun `a television does too`() = checkVolumeRow(true)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h1800dp-port-night-xhdpi")
    fun `at full volume there is no player volume row`() {
        runBlocking { settings.setPlayerVolume(100) }
        show(SettingsPage.Subtitles, tv = false)
        rule.waitUntil(5_000) { drawn(L.playerEvenVolume) }
        assertTrue(!drawn(L.playerVolumeLevel))
    }
}
