package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The headings and the order of the rows under them on Appearance, Playback, Downloads and Privacy, on a
 * phone and a television: what stands together stays together, the wallpaper's colours above the accent.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsOrderTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    /** The words of [expected] as the page draws them, top to bottom. */
    private fun check(page: SettingsPage, expected: List<String>) {
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = page, accountFolders = emptyList())
                }
            }
        }
        rule.waitForIdle()
        val drawn = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .filter { it.boundsInRoot.height > 0f }
            .sortedBy { it.boundsInRoot.top }
            .flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }
            .filter { it in expected }
        // The donut above Downloads has a part of the same name, so the page's own words are the last ones.
        assertEquals(expected, drawn.takeLast(expected.size))
    }

    private fun phone(page: SettingsPage, expected: () -> List<String>) {
        FormFactor.override(false)
        check(page, expected())
    }

    private fun tv(page: SettingsPage, expected: () -> List<String>) {
        FormFactor.override(true)
        check(page, expected())
    }

    @Test
    @Config(sdk = [35], qualifiers = PHONE)
    fun `appearance on a phone`() = phone(SettingsPage.Appearance) {
        listOf(
            L.settingsLanguage,
            L.settingsSectionThemeColours, L.settingsPureBlack, L.settingsWallpaperColours, L.settingsAccent, L.settingsHighContrast,
            L.settingsSectionTextLayout, L.settingsTypeface, L.interfaceSize, L.interfaceLayout,
            L.settingsSectionSpeedEffects, L.settingsFastMode, L.settingsReduceBlur, L.settingsEffects,
            L.settingsAppearanceDefaults,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = TV)
    fun `appearance on a television`() = tv(SettingsPage.Appearance) {
        listOf(
            L.settingsLanguage,
            L.settingsSectionThemeColours, L.settingsTheme, L.settingsPureBlack, L.settingsAccent, L.settingsHighContrast, L.settingsHighContrastFocus,
            L.settingsSectionTextLayout, L.settingsTypeface, L.interfaceSize, L.interfaceCoverSize, L.interfaceLayout,
            L.settingsSectionSpeedEffects, L.settingsFastMode, L.settingsEffects,
            L.settingsAppearanceDefaults,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = PHONE)
    fun `playback on a phone`() = phone(SettingsPage.Playback) {
        listOf(
            L.settingsSectionPlaysNext, L.settingsAutoplay, L.settingsResumeRewind,
            L.settingsSectionOpeningVideo, L.settingsDetailFirst, L.settingsVideosOpen, L.settingsDefaultPlayer, L.castAddEntry,
            L.settingsSectionPlayerControls, L.settingsControlsTimeout, L.settingsBackgroundAudio, L.settingsPageGestures,
            L.settingsAdvanced, L.settingsDecoder, L.settingsAdvanced,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = TV)
    fun `playback on a television`() = tv(SettingsPage.Playback) {
        listOf(
            L.settingsSectionPlaysNext, L.settingsAutoplay, L.settingsResumeRewind,
            L.settingsSectionOpeningVideo, L.settingsDetailFirst, L.settingsDefaultPlayer,
            L.settingsSectionPlayerControls, L.settingsControlsTimeout, L.settingsScanThenJump, L.settingsTvEpisodeButtons,
            L.settingsAdvanced, L.settingsDecoder, L.settingsAdvanced,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = PHONE)
    fun `downloads on a phone`() = phone(SettingsPage.Storage) {
        listOf(
            L.navDownloads, L.storageLocation, L.settingsDownloadFirst, L.settingsMobileDataTitle, L.settingsStreamTitle,
            L.storageTidyTitle, L.downloadsRemoveAfterWatching,
            L.backupSection, L.backupBackUp, L.backupRestore,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = TV)
    fun `downloads on a television`() = tv(SettingsPage.Storage) {
        listOf(
            L.navDownloads, L.storageLocation, L.settingsDownloadFirst, L.settingsStreamTitle,
            L.storageTidyTitle, L.downloadsRemoveAfterWatching,
            L.backupSection, L.backupBackUp, L.backupRestore,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = PHONE)
    fun `show sensitive media stands under Privacy, not App lock`() = phone(SettingsPage.Privacy) {
        listOf(L.lockTitle, L.lockKids, L.settingsPrivacy, L.settingsShowSensitive, L.aboutPrivacy)
    }

    private companion object {
        const val PHONE = "w411dp-h4000dp-port-night-xhdpi"
        const val TV = "w960dp-h4000dp-port-television-night-xhdpi"
    }
}
