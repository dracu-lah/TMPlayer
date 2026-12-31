package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.BlurChoice
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.automaticOnOffIcon
import com.tmplayer.ui.theme.blurChoiceLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * "Reduce blur" on a phone (Fast mode is the same row): all three answers in sight with an icon and a
 * word, the chosen one selected to a screen reader, a touch picking one, at twice the font in German too.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReduceBlurRowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var choice by mutableStateOf(BlurChoice.Automatic)
    private val picks = mutableListOf<BlurChoice>()

    private var words = Translator.english()

    private fun show(fontScale: Float = 1f) {
        FormFactor.override(false)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), LocalStrings provides words) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background).padding(16.dp)) {
                        SegmentedChoiceRow(
                            title = words.settingsReduceBlur,
                            icon = TmIcons.Layers,
                            choices = BlurChoice.entries,
                            selected = choice,
                            label = { words.blurChoiceLabel(it) },
                            detail = words.settingsReduceBlurDetail,
                            tag = { "reduce_blur_${it.stored}" },
                            switchTag = "reduce_blur_choices",
                            onPick = { picks += it; choice = it },
                            choiceIcon = { automaticOnOffIcon(it.ordinal) },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("../build/device-test/fast-blur/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `all three show, the chosen one is selected and a touch picks another`() {
        show()
        rule.onNodeWithTag("reduce_blur_automatic").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithTag("reduce_blur_on").assertIsDisplayed().assertIsNotSelected().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("reduce_blur_on").assertIsSelected()
        rule.onNodeWithTag("reduce_blur_off").assertIsNotSelected()
        assertEquals(listOf(BlurChoice.On), picks)
        shot("phone-row.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `long German at twice the font still shows all three`() {
        words = Translator.load("de")
        show(fontScale = 2f)
        for (answer in BlurChoice.entries) rule.onNodeWithTag("reduce_blur_${answer.stored}").assertIsDisplayed()
        shot("phone-row-de-2x.png")
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a remote reaches the row on the television and Right takes the next answer`() {
        FormFactor.override(true)
        val settings = SettingsStore(rule.activity)
        rule.setContent {
            TMPlayerTheme {
                SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Appearance, accountFolders = emptyList())
            }
        }
        rule.waitForIdle()
        val lists = rule.onAllNodes(hasScrollToKeyAction())
        lists[lists.fetchSemanticsNodes().size - 1].performScrollToKey("reduce_blur")
        val row = rule.onNode(hasText(words.settingsReduceBlur) and hasClickAction())
        row.requestFocus()
        row.assertIsFocused()
        row.performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitUntil(5_000) { runBlocking { settings.blurChoice.first() } == BlurChoice.On }
        runBlocking { settings.setBlurChoice(BlurChoice.Automatic) }
        FormFactor.override(false)
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a television itself has neither the row nor its search entry, and keeps the choice`() {
        FormFactor.override(true)
        com.tmplayer.ui.theme.Motion.television = true
        try {
            val settings = SettingsStore(rule.activity)
            runBlocking { settings.setBlurChoice(BlurChoice.On) }
            rule.setContent {
                TMPlayerTheme {
                    SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Appearance, accountFolders = emptyList())
                }
            }
            rule.waitForIdle()
            val lists = rule.onAllNodes(hasScrollToKeyAction())
            val page = lists[lists.fetchSemanticsNodes().size - 1]
            assertThrows(IllegalArgumentException::class.java) { page.performScrollToKey("reduce_blur") }
            val needs = SettingsNeeds(vlc = false, pictureInPicture = false, logInbox = false, playNext = false, channels = false, rotation = false)
            val ids = needs.rows(DeviceForm.Tv).map { it.id }
            assertTrue("fast_mode" in ids)
            assertFalse("reduce_blur" in ids)
            assertEquals(BlurChoice.On, runBlocking { settings.blurChoice.first() })
            runBlocking { settings.setBlurChoice(BlurChoice.Automatic) }
        } finally {
            com.tmplayer.ui.theme.Motion.television = false
            FormFactor.override(false)
        }
    }
}
