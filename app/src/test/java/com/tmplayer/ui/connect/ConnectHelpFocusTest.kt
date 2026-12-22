package com.tmplayer.ui.connect

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.ui.components.TvNoticeAction
import com.tmplayer.ui.components.TvNoticeCard
import com.tmplayer.ui.components.TvNoticeStack
import com.tmplayer.ui.components.tvReachRoot
import com.tmplayer.ui.onboarding.QuietButton
import com.tmplayer.ui.components.tvNoticePlacement
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * The connecting help and the banner after Raju group F and FQ2 and FQ7: the lead is plain words
 * and Try again, and the proxy, the device's report and the logs wait behind More help. On a
 * television Try again has the remote, Right reaches More help, and what it opens is reached by
 * Down. At a font twice the size every button is still on screen.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConnectHelpFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var retried = 0
    private var proxies = 0

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    /** A remote has put the window out of touch mode, so a button can hold the focus. */
    private fun leaveTouchMode() {
        val root = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun showHelp(tv: Boolean) {
        FormFactor.override(tv)
        if (tv) leaveTouchMode()
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                ConnectingHelpView(
                    status = "Connecting",
                    stalled = true,
                    hint = L.connectHintBlockedPlain,
                    network = "This device reports: Wi-Fi",
                    proxyOn = false,
                    onRetry = { retried++ },
                    onOpenProxies = { proxies++ },
                    sendLogs = { Text("Save logs") },
                )
            }
        }
        rule.waitForIdle()
    }

    private fun showBanner(tv: Boolean) {
        FormFactor.override(tv)
        if (tv) leaveTouchMode()
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                ConnectBannerView(
                    text = L.connectHintBlockedPlain,
                    onRetry = { retried++ },
                    onOpenProxies = { proxies++ },
                )
            }
        }
        rule.waitForIdle()
    }

    private fun assertHidden(vararg words: String) {
        for (w in words) rule.onNodeWithText(w).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, the connecting help leads with Try again and keeps the jargon behind More help`() {
        showHelp(tv = true)
        rule.onNodeWithText(L.connectSlowPlain).assertIsDisplayed()
        rule.onNodeWithText(L.commonTryAgain).assertIsFocused()
        assertHidden(L.connectUseProxy, "Save logs", "This device reports: Wi-Fi")

        // Right reaches More help, the centre key opens it, Down reaches what it opened.
        rule.onNodeWithText(L.commonTryAgain).performKeyInput { pressKey(Key.DirectionRight) }
        rule.onNodeWithText(L.connectMoreHelp).assertIsFocused()
        rule.onNodeWithText(L.connectMoreHelp).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNodeWithText(L.connectLessHelp).assertIsFocused()
        rule.onNodeWithText(L.connectUseProxy).assertIsDisplayed()
        rule.onNodeWithText("Save logs").assertIsDisplayed()
        rule.onNodeWithText(L.connectLessHelp).performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithText(L.connectUseProxy).assertIsFocused()
        rule.onNodeWithText(L.connectUseProxy).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, proxies)
        assertEquals(0, retried)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, the centre key on the first focus presses Try again`() {
        showHelp(tv = true)
        rule.onNodeWithText(L.commonTryAgain).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, retried)
        assertEquals(0, proxies)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone, the banner leads with Try again and More help, and never says proxy`() {
        showBanner(tv = false)
        rule.onNodeWithText(L.connectBanner).assertIsDisplayed()
        rule.onNodeWithText(L.commonTryAgain).assertIsDisplayed()
        assertHidden(L.connectUseProxy, L.connectProxyOn)
        rule.onNodeWithText(L.commonTryAgain).performClick()
        assertEquals(1, retried)
        rule.onNodeWithText(L.connectMoreHelp).performClick()
        assertEquals(1, proxies)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, the banner's buttons are reached by Right and pressed by the centre key`() {
        showBanner(tv = true)
        rule.onNodeWithText(L.commonTryAgain).requestFocus()
        rule.onNodeWithText(L.commonTryAgain).assertIsFocused()
        rule.onNodeWithText(L.commonTryAgain).performKeyInput { pressKey(Key.DirectionRight) }
        rule.onNodeWithText(L.connectMoreHelp).assertIsFocused()
        rule.onNodeWithText(L.connectMoreHelp).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, proxies)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi", fontScale = 2.0f)
    fun `phone at twice the font, the banner keeps both buttons on screen`() {
        showBanner(tv = false)
        rule.onNodeWithText(L.commonTryAgain).assertIsDisplayed()
        rule.onNodeWithText(L.connectMoreHelp).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi", fontScale = 2.0f)
    fun `phone at twice the font, the connecting help keeps Try again and More help on screen`() {
        showHelp(tv = false)
        rule.onNodeWithText(L.connectSlowPlain).assertIsDisplayed()
        rule.onNodeWithText(L.commonTryAgain).assertIsDisplayed()
        rule.onNodeWithText(L.connectMoreHelp).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, the banner stands over a toast in the slot and both are reached by Up`() {
        FormFactor.override(true)
        leaveTouchMode()
        Motion.reduced = true
        var banner = Rect.Zero
        var toast = Rect.Zero
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    ConnectBannerView(
                        text = L.connectHintBlockedPlain,
                        onRetry = { retried++ },
                        onOpenProxies = { proxies++ },
                        modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Connection)
                            .onGloballyPositioned { banner = it.boundsInWindow() },
                    )
                    TvNoticeCard(
                        kind = ToastKind.Success,
                        message = "Removed from your list.",
                        actions = listOf(TvNoticeAction("Undo") {}),
                        onDismiss = {},
                        animateIcon = false,
                        modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Toast)
                            .onGloballyPositioned { toast = it.boundsInWindow() },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.waitForIdle()
        assertTrue("banner placed", banner.height > 0f && toast.height > 0f)
        assertTrue("toast under the banner: $banner / $toast", toast.top >= banner.bottom)
        rule.onNodeWithText(L.commonTryAgain).assertIsDisplayed()
        rule.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, Up from the page goes into a notice (the toast, the newest)`() {
        FormFactor.override(true)
        leaveTouchMode()
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().tvReachRoot()) {
                    ConnectBannerView(
                        text = L.connectHintBlockedPlain,
                        onRetry = { retried++ },
                        onOpenProxies = { proxies++ },
                        modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Connection),
                    )
                    TvNoticeCard(
                        kind = ToastKind.Success,
                        message = "Removed from your list.",
                        actions = listOf(TvNoticeAction("Undo") {}),
                        onDismiss = {},
                        animateIcon = false,
                        modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Toast),
                    )
                    QuietButton("Page", onClick = {}, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Page").requestFocus()
        rule.onNodeWithText("Page").assertIsFocused()
        rule.onNodeWithText("Page").performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        val first = listOf(L.commonTryAgain, "Undo").filter { runCatching { rule.onNodeWithText(it).assertIsFocused() }.isSuccess }
        assertEquals("Up from the page goes into one notice: $first", 1, first.size)
        assertEquals("the newest notice (the toast) takes the first Up", listOf("Undo"), first)
        rule.onNodeWithText("Undo").performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.commonTryAgain).assertIsFocused()
        rule.onNodeWithText(L.commonTryAgain).performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.commonTryAgain).assertIsFocused()
        rule.onNodeWithText(L.commonTryAgain).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText("Undo").assertIsFocused()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, the language card stands under the banner in the slot`() {
        FormFactor.override(true)
        leaveTouchMode()
        Motion.reduced = true
        var banner = Rect.Zero
        var card = Rect.Zero
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    ConnectBannerView(
                        text = L.connectHintBlockedPlain,
                        onRetry = {},
                        onOpenProxies = {},
                        modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Connection)
                            .onGloballyPositioned { banner = it.boundsInWindow() },
                    )
                    com.tmplayer.ui.settings.LanguageNoticeCard(
                        language = "es",
                        onKeep = {},
                        onChange = {},
                        modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Question)
                            .onGloballyPositioned { card = it.boundsInWindow() },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.waitForIdle()
        assertTrue("both placed: $banner / $card", banner.height > 0f && card.height > 0f)
        assertTrue("card under the banner: $banner / $card", card.top >= banner.bottom)
        assertTrue("card at the end side: $card", card.center.x > 480f)
    }
}
