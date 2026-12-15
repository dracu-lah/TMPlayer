package com.tmplayer.ui.auth

import android.app.Dialog
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AuthState
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The phone's QR pane (UR-11): a 200 dp plate that opens the code large, closed again by a tap,
 * Back or a scan, at full brightness while it is open; the television keeps its words.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-xxhdpi")
class QrPanePhoneTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val state = mutableStateOf<AuthState>(AuthState.Qr("tg://login?token=AAAA"))
    private var phoneTaps = 0

    @After
    fun tearDown() = FormFactor.override(false)

    private fun pane(tv: Boolean = false, dark: Boolean = false) {
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = dark) {
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Tone.background, contentColor = Tone.text) {
                    LoginScreen(
                        state = state.value,
                        onSubmitPassword = {},
                        submitError = null,
                        onChooseMethod = { phoneTaps++ },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun plate() = rule.onNode(hasClickAction() and hasContentDescription(L.loginQrDescription))

    private fun open() {
        plate().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText(L.loginQrEnlargedCloseHint).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun isOpen() = rule.onAllNodesWithText(L.loginQrEnlargedCloseHint).fetchSemanticsNodes().isNotEmpty()

    private fun awaitClosed() = rule.waitUntil(5_000) { !isOpen() }

    private fun dialog(): Dialog = checkNotNull(ShadowDialog.getLatestDialog()) { "no dialog is showing" }

    @Test
    fun `the plate is 200 dp at 393 dp width and the words are the phone's`() {
        pane()
        plate().assertIsDisplayed().assertWidthIsEqualTo(200.dp)
        rule.onNodeWithText(L.loginQrPhoneTitle).assertIsDisplayed()
        rule.onNodeWithText(L.loginQrPhoneStepOpen).assertIsDisplayed()
        rule.onNodeWithText(L.loginQrPhoneStepDevices).assertIsDisplayed()
        rule.onNodeWithText(L.loginQrPhoneStepLink).assertIsDisplayed()
        rule.onNodeWithText(L.loginQrPhonePrivate).assertIsDisplayed()
        rule.onNodeWithText(L.loginQrEnlarge).assertIsDisplayed()
        rule.onNodeWithText(L.loginUsePhone).assertIsDisplayed()
        assertEquals("the old paragraphs are gone on touch", 0, rule.onAllNodesWithText(L.loginQrBlurb).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText(L.loginQrNote).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText(L.loginQrRefresh).fetchSemanticsNodes().size)
    }

    @Test
    fun `Use my phone number goes to the number pane`() {
        pane()
        rule.onNodeWithText(L.loginUsePhone).performClick()
        assertEquals(1, phoneTaps)
    }

    @Test
    fun `a tap on the plate opens the code large and a tap anywhere closes it`() {
        pane()
        assertFalse(isOpen())
        open()
        rule.onNodeWithText(L.loginQrEnlargedCloseHint).performClick()
        awaitClosed()
    }

    @Test
    fun `Show the code larger opens it too`() {
        pane()
        rule.onNodeWithText(L.loginQrEnlarge).performClick()
        rule.waitUntil(5_000) { isOpen() }
    }

    @Test
    fun `Back closes it`() {
        pane()
        open()
        dialog().onBackPressed()
        awaitClosed()
    }

    @Test
    fun `a scan closes it and the plate shows the Scanned veil`() {
        pane()
        open()
        state.value = AuthState.Qr("tg://login?token=AAAA", scanned = true)
        awaitClosed()
        rule.onNodeWithText(L.loginQrScanned).assertIsDisplayed()
    }

    @Test
    fun `a renewed link redraws the enlarged code`() {
        pane()
        open()
        assertTrue(hash() != 0)
        val before = hash()
        state.value = AuthState.Qr("tg://login?token=BBBBBBBBBBBB")
        rule.waitUntil(5_000) { hash() != before }
    }

    private fun hash(): Int {
        val node = rule.onAllNodes(hasContentDescription(L.loginQrDescription)).fetchSemanticsNodes()
        if (node.isEmpty()) return 0
        val bitmap = rule.onAllNodes(hasContentDescription(L.loginQrDescription))[node.size - 1].captureToImage().asAndroidBitmap()
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return px.contentHashCode()
    }

    @Test
    fun `the window is at full brightness and keeps the screen on while open, and brightness is handed back after`() {
        pane()
        open()
        val shown = dialog()
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL, shown.window?.attributes?.screenBrightness)
        assertTrue(shown.window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)
        rule.onNodeWithText(L.loginQrEnlargedCloseHint).performClick()
        awaitClosed()
        rule.waitForIdle()
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, shown.window?.attributes?.screenBrightness)
        assertNotNull(shown.window)
    }

    @Test
    fun `dismissing with Back hands brightness and the screen-on flag back`() {
        pane()
        open()
        val shown = dialog()
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL, shown.window?.attributes?.screenBrightness)
        assertTrue((shown.window?.attributes?.flags ?: 0) and keepOn != 0)
        shown.onBackPressed()
        awaitClosed()
        rule.waitForIdle()
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, shown.window?.attributes?.screenBrightness)
        assertEquals("the screen may sleep again", 0, (shown.window?.attributes?.flags ?: 0) and keepOn)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television keeps its paragraphs and has no enlarge button`() {
        pane(tv = true, dark = true)
        rule.onNodeWithText(L.loginQrBlurb).assertIsDisplayed()
        rule.onNodeWithText(L.loginQrNote).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText(L.loginQrEnlarge).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText(L.loginQrPhoneTitle).fetchSemanticsNodes().size)
    }
}
