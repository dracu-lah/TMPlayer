package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.Account
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ClearButton
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.HapticSeam
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The buzz on the phone's main controls (user, 2026-12-08: the bottom bar gave none). A stand-in for
 * the motor ([HapticSeam]) counts what gets past every gate, so these also prove the "Vibrate on tap"
 * setting and the television gate, not only the call sites.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
class MainControlHapticsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val played = mutableListOf<Haptic>()
    private val current = mutableStateOf<TouchDestination?>(TouchDestination.Home)
    private var wentChats = 0
    private var wentHome = 0

    @Before
    fun setUp() {
        HapticSeam.motor = { played += it; true }
        Micro.haptics = true
        Motion.reduced = true
        FormFactor.override(false)
    }

    @After
    fun tearDown() {
        HapticSeam.motor = null
        Micro.haptics = true
        Motion.reduced = false
        FormFactor.override(false)
    }

    private fun showBar() {
        val nav = TouchNav(
            account = Account(name = "Asha Rao", username = "asha", miniThumbnail = null, photoFileId = 0),
            favoriteCount = 0, downloadCount = 0, watchingCount = 0, watchedCount = 0, updateVersion = null,
            onHome = { wentHome++ }, onChats = { wentChats++ }, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        val chrome = TouchChrome()
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    TouchNavHost(nav, chrome, "home") {
                        CompositionLocalProvider(LocalTouchPageKey provides "home") {
                            TouchPage(TouchPageSpec(current = current.value))
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun press(label: String) {
        rule.onNode(hasContentDescription(label, substring = true)).performClick()
        rule.waitForIdle()
    }

    @Test
    fun `switching tab buzzes once`() {
        showBar()
        press(L.browseTabChats)
        assertEquals(1, wentChats)
        assertEquals(listOf(Haptic.Tap), played)
    }

    @Test
    fun `pressing the chosen tab again buzzes too`() {
        showBar()
        press(L.browseTabHome)
        assertEquals("a re-press goes to the top, not to Home again", 0, wentHome)
        assertEquals(listOf(Haptic.Tap), played)
        press(L.browseTabHome)
        assertEquals(listOf(Haptic.Tap, Haptic.Tap), played)
    }

    @Test
    fun `with Vibrate on tap off the bar buzzes nothing`() {
        Micro.haptics = false
        showBar()
        press(L.browseTabChats)
        press(L.browseTabHome)
        assertEquals(emptyList<Haptic>(), played)
        assertEquals("the press still works", 1, wentChats)
    }

    @Test
    fun `on a television nothing buzzes`() {
        FormFactor.override(true)
        showBar()
        press(L.browseTabChats)
        assertEquals(emptyList<Haptic>(), played)
    }

    @Test
    fun `a filled button buzzes a tap, a destructive one a confirm, and null is silent`() {
        var presses = 0
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    Column {
                        TmButton(onClick = { presses++ }) { Text("Plain") }
                        TmButton(onClick = { presses++ }, destructive = true) { Text("Remove") }
                        TmButton(onClick = { presses++ }, haptic = null) { Text("Quiet") }
                    }
                }
            }
        }
        rule.onNodeWithText("Plain").performClick()
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Quiet").performClick()
        rule.waitForIdle()
        assertEquals(3, presses)
        assertEquals(listOf(Haptic.Tap, Haptic.Confirm), played)
    }

    @Test
    fun `the clear cross ticks once`() {
        var cleared = 0
        rule.setContent { TMPlayerTheme { ClearButton(label = "Clear", onClick = { cleared++ }) } }
        rule.onNode(hasContentDescription("Clear")).performClick()
        rule.waitForIdle()
        assertEquals(1, cleared)
        assertEquals(listOf(Haptic.Tick), played)
    }
}
