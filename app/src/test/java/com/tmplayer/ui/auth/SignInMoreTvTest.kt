package com.tmplayer.ui.auth

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import com.tmplayer.data.AppLocales
import com.tmplayer.data.AuthState
import com.tmplayer.data.CodeDelivery
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.connect.ProxyScreenState
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * The television's sign in steps end in one quiet "More" instead of three footer buttons (owner,
 * 2026-12-08: too many buttons). More is reached by the D-pad from the step's last button, opens a
 * menu with Proxy settings, Your own API ID and Save logs, Down walks the lines, OK runs one, and
 * Back closes the menu with the remote back on More. The three old buttons are gone from the step
 * and from the footer, and every step's buttons share one height. Pictures of each step go to
 * design/tv-signin.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SignInMoreTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        ProxyScreenState.open = false
    }

    /** Read at each use: the language is set in [step], after this class is built. */
    private val more get() = L.commonMore

    /** The login screen with the footer under it, as MainActivity lays them out, in a television's window. */
    private fun step(state: AuthState, fontScale: Float = 1f) {
        FormFactor.override(true)
        // App picks the language on a background thread, so the one an earlier test left (Arabic)
        // could still be up here and change under the assertions. Pick this test's own now; App's
        // later call picks the same and changes nothing.
        Translator.select("", AppLocales.system(rule.activity))
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                TmMaterialTheme(dark = true) {
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Tone.background, contentColor = Tone.text) {
                        CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides Tone.text) {
                            Column(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    LoginScreen(state = state, onSubmitPassword = {}, submitError = null)
                                }
                                SignInFooter()
                            }
                        }
                    }
                }
            }
        }
        remoteWindow(rule.activity.window.decorView.parent)
        rule.waitForIdle()
        // The first frame of the window can still be on its way when the rule reports idle (seen as
        // count(More) 0 in long, loaded runs only). Step the test clock frame by frame, bounded; the
        // tests still assert.
        var frames = 0
        while (count(more) == 0 && frames++ < 200) {
            rule.mainClock.advanceTimeByFrame()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10) // a slow CI runner gets real time too, not only test-clock frames
        }
        rule.waitForIdle()
    }

    private fun remoteWindow(viewRoot: Any) {
        ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun windowRoots(): List<Any> {
        val global = ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.view.WindowManagerGlobal"), "getInstance")
        return ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
    }

    private fun press(key: Key, on: SemanticsNodeInteraction = rule.onAllNodes(isRoot())[0]) {
        on.performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    /** Back on the menu's window, which is what the remote's Back button reaches in a dialog. */
    private fun back() {
        (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed()
        rule.waitForIdle()
    }

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun focusedText(): String =
        rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
            ?.config?.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

    /** Presses arrows (a fixed walk, both directions, so RTL and wrapped rows are covered) until More has focus. */
    private fun walkToMore(): List<String> {
        val trail = mutableListOf(focusedText())
        val d = Key.DirectionDown
        val r = Key.DirectionRight
        val l = Key.DirectionLeft
        val walk = listOf(d, d, d, r, r, r, r, r, l, l, l, l, l, l, l, l, l)
        for (key in walk) {
            if (trail.last() == more) break
            press(key)
            trail += focusedText()
        }
        return trail
    }

    private fun assertMoreReached() {
        val trail = walkToMore()
        assertEquals("the remote reaches More, focus walked: $trail", more, trail.last())
    }

    /** OK on More: the menu opens in its own window, which is put in remote mode like the activity's. */
    private fun openMore() {
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(Key.DirectionCenter) }
        var frames = 0
        while (windowRoots().size < 2 && frames++ < 20) {
            rule.mainClock.advanceTimeByFrame()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        val main = rule.activity.window.decorView.parent
        windowRoots().filter { it !== main }.forEach(::remoteWindow)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    private fun shot(name: String, dialog: Boolean = false) {
        val roots = rule.onAllNodes(isRoot())
        val node = if (dialog) rule.onNode(isDialog()) else roots[0]
        val bitmap = node.captureToImage().asAndroidBitmap()
        val file = File("../design/tv-signin/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun assertOldButtonsGone() {
        for (gone in listOf(L.loginProxySettings, L.apiidTitle, L.logsSave)) {
            assertEquals("$gone is no longer a button on the step", 0, count(gone))
        }
    }

    @Test
    fun `the QR step has one More after Get a new code and none of the three old buttons`() {
        step(AuthState.Qr("tg://login?token=AAAA"))
        assertOldButtonsGone()
        assertEquals(1, count(more))
        rule.onNodeWithText(more).assertIsDisplayed()
        shot("qr-1080p")
        // Same height and the same pill for the three buttons of the step.
        val heights = listOf(L.loginUsePhone, L.loginQrRefresh, more).map { label ->
            rule.onNode(hasText(label) and hasClickAction(), useUnmergedTree = false).fetchSemanticsNode().boundsInRoot.height
        }
        assertTrue("one height for all three buttons: $heights", heights.all { kotlin.math.abs(it - heights.first()) <= 1f })
    }

    @Test
    fun `the QR step's remote walks to More by Right from Get a new code`() {
        step(AuthState.Qr("tg://login?token=AAAA"))
        rule.onNodeWithText(L.loginUsePhone).assertIsFocused()
        press(Key.DirectionRight)
        assertEquals(L.loginQrRefresh, focusedText())
        press(Key.DirectionRight)
        assertEquals(more, focusedText())
    }

    @Test
    fun `OK on More opens the three lines, Down walks them and Back returns to More`() {
        step(AuthState.Qr("tg://login?token=AAAA"))
        assertMoreReached()
        openMore()
        val dialog = rule.onNode(isDialog())
        for (line in listOf(L.loginProxySettings, L.apiidTitle, L.logsSave)) {
            rule.onNode(hasText(line) and hasClickAction()).assertIsDisplayed()
        }
        shot("qr-more-menu-1080p", dialog = true)
        rule.onNode(hasText(L.loginProxySettings) and hasClickAction()).assertIsFocused()
        press(Key.DirectionDown, dialog)
        rule.onNode(hasText(L.apiidTitle) and hasClickAction()).assertIsFocused()
        press(Key.DirectionDown, dialog)
        rule.onNode(hasText(L.logsSave) and hasClickAction()).assertIsFocused()
        press(Key.DirectionUp, dialog)
        rule.onNode(hasText(L.apiidTitle) and hasClickAction()).assertIsFocused()
        back()
        assertEquals("the menu is closed", 0, rule.onAllNodes(isDialog()).fetchSemanticsNodes().size)
        rule.onNodeWithText(more).assertIsFocused()
    }

    @Test
    fun `OK on a line runs it and closes the menu`() {
        step(AuthState.Qr("tg://login?token=AAAA"))
        assertMoreReached()
        openMore()
        assertFalse(ProxyScreenState.open)
        press(Key.DirectionCenter, rule.onNode(isDialog()))
        assertTrue("Proxy settings opened the proxy screen", ProxyScreenState.open)
        assertEquals("the menu is closed", 0, rule.onAllNodes(isDialog()).fetchSemanticsNodes().size)
    }

    @Test
    fun `the number step reaches More by the remote and has none of the old buttons`() {
        step(AuthState.Phone())
        assertOldButtonsGone()
        assertEquals(1, count(more))
        shot("phone-number-1080p")
        assertMoreReached()
    }

    @Test
    fun `the code step reaches More by the remote and has none of the old buttons`() {
        step(AuthState.Code("+919812345678", delivery = CodeDelivery.TelegramApp, next = CodeDelivery.Sms, canResend = true, timeout = 20))
        assertOldButtonsGone()
        assertEquals(1, count(more))
        shot("code-1080p")
        assertMoreReached()
    }

    @Test
    fun `the password step reaches More by the remote and has none of the old buttons`() {
        step(AuthState.Password(hint = "first pet", recoveryEmail = "a***@x.com"))
        assertOldButtonsGone()
        assertEquals(1, count(more))
        shot("password-1080p")
        assertMoreReached()
    }

    /** A 720p television is 960 x 540 dp at 1.33x (tvdpi), the same layout as 1080p with fewer pixels. */
    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-tvdpi")
    fun `at 720p the QR step shows More inside the window`() {
        step(AuthState.Qr("tg://login?token=AAAA"))
        shot("qr-720p")
        rule.onNodeWithText(more).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-tvdpi")
    fun `at 720p the number step shows More inside the window`() {
        step(AuthState.Phone())
        shot("phone-number-720p")
        rule.onNodeWithText(more).assertIsDisplayed()
    }

    @Test
    fun `at a large font the QR step wraps More onto a second row and keeps it reachable`() {
        step(AuthState.Qr("tg://login?token=AAAA"), fontScale = 1.5f)
        // The words outgrow the screen at this size, so the column scrolls and the remote's focus
        // brings the buttons into view.
        assertMoreReached()
        shot("qr-1080p-large-font")
        rule.onNodeWithText(more).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "ar-w960dp-h540dp-land-television-night-xhdpi")
    fun `right to left keeps More on the step and reachable`() {
        step(AuthState.Qr("tg://login?token=AAAA"))
        // The screen is Arabic here, so More is found by position: the row runs right to left, and
        // Left from the first button walks Get a new code, then More.
        val walked = mutableListOf(focusedText())
        repeat(2) {
            press(Key.DirectionLeft)
            walked += focusedText()
        }
        assertEquals("three different buttons: $walked", 3, walked.toSet().size)
        shot("qr-1080p-rtl")
    }

    @Test
    fun `the footer on a television is the disclaimer alone`() {
        step(AuthState.Qr("tg://login?token=AAAA"))
        assertEquals(1, count(L.authUnofficial))
        assertEquals(0, count(L.connectGetHelp))
    }
}
