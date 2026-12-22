package com.tmplayer.ui.components

import android.graphics.Bitmap
import android.os.Looper
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The TV notice (N1): Up from a top node goes into the card on its action pill, Right reaches
 * Dismiss, OK on Dismiss closes it and the remote is back on the top node, Back inside closes it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvNoticeTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private lateinit var activity: ComponentActivity
    private var focused: String? = null
    private var shown by mutableStateOf(true)
    private var undone = 0
    private val top = FocusRequester()

    private fun compose() {
        FormFactor.override(true)
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background).tvReachRoot()) {
                    Box(
                        Modifier
                            .size(160.dp, 48.dp)
                            .focusRequester(top)
                            .tvReturnPoint(top)
                            .onFocusChanged { if (it.isFocused) focused = "top" else if (focused == "top") focused = null }
                            .focusable(),
                    )
                    if (shown) {
                        TvNoticeCard(
                            kind = ToastKind.Success,
                            message = "Removed from your list.",
                            actions = listOf(TvNoticeAction("Undo") { undone++ }),
                            onDismiss = { shown = false },
                            modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Toast),
                        )
                    }
                }
            }
        }
        idle()
        val viewRoot = activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        top.requestFocus()
        idle()
        assertEquals("top", focused)
    }

    private fun key(code: Int) {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        idle()
    }

    private fun idle() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)) }

    @Test
    fun cardNeverTakesTheRemoteOnItsOwn() {
        compose()
        assertEquals("top", focused)
        assertTrue(TvReach.shown(TvReach.Edge.Top))
    }

    @Test
    fun upEntersOnTheActionRightReachesDismissAndOkClosesIt() {
        compose()
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("remote left the top node", focused != "top")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("Dismiss is reachable and the card still stands", shown)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse("OK on Dismiss closes the card", shown)
        assertEquals(0, undone)
        assertEquals("remote is back on the top node", "top", focused)
    }

    @Test
    fun okOnTheActionRunsItThenCloses() {
        compose()
        key(KeyEvent.KEYCODE_DPAD_UP)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, undone)
        assertFalse(shown)
        assertEquals("top", focused)
    }

    @Test
    fun backInsideClosesAndGivesTheRemoteBack() {
        compose()
        key(KeyEvent.KEYCODE_DPAD_UP)
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertFalse(shown)
        assertEquals("top", focused)
    }

    @Test
    fun textIsSixteenSpOrMore() {
        assertTrue(ToastLayout.TvText.value >= 16f)
    }

    @Test
    fun stackPutsEachNoticeUnderTheHigherOnes() {
        val h = mapOf(TvNoticeStack.Priority.Connection to 100, TvNoticeStack.Priority.Question to 0, TvNoticeStack.Priority.Toast to 80)
        fun top(p: TvNoticeStack.Priority, edge: Int) = TvNoticeStack.topPx(p, edge, safeTop = 27, gap = 12) { h.getValue(it) }
        assertEquals(27, top(TvNoticeStack.Priority.Connection, 0))
        assertEquals(27 + 100 + 12, top(TvNoticeStack.Priority.Toast, 0))
        assertEquals(60 + 12, top(TvNoticeStack.Priority.Connection, 60))
        assertEquals(60 + 12 + 100 + 12, top(TvNoticeStack.Priority.Toast, 60))
    }
}

/**
 * Two notices stacked, Connection over Toast, at the TV sizes: no overlap, inside the 5 per cent
 * margin, and the picture saved to `design/tv-notices-2026-12-21/` for the owner.
 */
@OptIn(ExperimentalTestApi::class)
abstract class TvNoticeLayoutShots(
    private val prefix: String,
    private val fontScale: Float = 1f,
    private val rtl: Boolean = false,
) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    @Test
    fun connectionOverToastWithoutOverlapInsideTheMargin() {
        FormFactor.override(true)
        Motion.reduced = true
        var connection = Rect.Zero
        var toast = Rect.Zero
        var window = Rect.Zero
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background).onGloballyPositioned { window = it.boundsInWindow() }) {
                        TvNoticeCard(
                            kind = ToastKind.Warning,
                            message = "Offline. Showing what is saved on this device.",
                            actions = listOf(TvNoticeAction("Retry") {}),
                            onDismiss = {},
                            animateIcon = false,
                            modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Connection).onGloballyPositioned { connection = it.boundsInWindow() },
                        )
                        TvNoticeCard(
                            kind = ToastKind.Success,
                            message = "Removed from your list.",
                            actions = listOf(TvNoticeAction("Undo") {}),
                            onDismiss = {},
                            animateIcon = false,
                            modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Toast).onGloballyPositioned { toast = it.boundsInWindow() },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.waitForIdle()
        val mx = window.width * 0.05f - 1f
        val my = window.height * 0.05f - 1f
        for ((name, r) in listOf("connection" to connection, "toast" to toast)) {
            assertTrue("$name placed: $r", r.width > 0f && r.height > 0f)
            assertTrue("$name inside the margin: $r in $window", r.left >= mx && r.top >= my && r.right <= window.width - mx && r.bottom <= window.height - my)
            assertTrue("$name at most 440 dp wide", r.width <= 440f * rule.activity.resources.displayMetrics.density + 1f)
        }
        assertTrue("toast under connection, no overlap: $connection / $toast", toast.top >= connection.bottom)
        assertEquals("both at the same side", rtl, connection.center.x < window.width / 2f)
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        val file = File("../design/tv-notices-2026-12-21/$prefix.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
class TvNotice960Shots : TvNoticeLayoutShots("tv-960x540")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvNotice1920Shots : TvNoticeLayoutShots("tv-1920x1080")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ar-ldrtl-w960dp-h540dp-land-television-night-xhdpi")
class TvNoticeRtlShots : TvNoticeLayoutShots("tv-rtl", rtl = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvNoticeFont13Shots : TvNoticeLayoutShots("tv-font-1.3", fontScale = 1.3f)
