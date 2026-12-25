package com.tmplayer.demo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.Effects
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.settings.DemoSettings
import com.tmplayer.ui.settings.SettingsPage
import com.tmplayer.ui.settings.SettingsRail
import com.tmplayer.ui.settings.SettingsScreen
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Filmstrips of the television's motion (AN-1b), drawn to `design/motion-2026-12-23/tv-focus/`: the
 * demo's Home and Settings, frames read left to right and top to bottom at 0, 32, 64, 96, 128, 192
 * and 400 ms after the key. For review; runs with `-Pshots=true`.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class DemoShellMotionShots {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val level = Motion.level
    private val television = Motion.television

    @Before
    fun setUp() {
        com.tmplayer.ui.browse.HomeFocusMemory.forget()
        SettingsRail.last = null
        FormFactor.override(true)
        Motion.television = true
        Motion.level = Effects.Full
        com.tmplayer.data.Thumbnails.softenMini = false
        DemoMetadata.install(rule.activity)
    }

    @After
    fun tearDown() {
        DemoMetadata.restore()
        FormFactor.override(false)
        SettingsRail.last = null
        Motion.level = level
        Motion.television = television
        com.tmplayer.data.Thumbnails.softenMini = true
    }

    /** Every window out of touch mode and holding focus, as on a television. */
    private fun remoteWindow() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val views = org.robolectric.util.ReflectionHelpers.getField<Any>(global, "mViews") as List<android.view.View>
        for (root in (views + rule.activity.window.decorView).distinct().mapNotNull { it.parent }) {
            for ((call, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                    root, call,
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
                )
            }
        }
    }

    private fun settle() {
        repeat(6) { Thread.sleep(100); rule.waitForIdle(); rule.mainClock.advanceTimeBy(300) }
        remoteWindow()
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        // To whatever has the remote, in whichever window that is.
        val focused = rule.onAllNodes(isFocused())
        val count = focused.fetchSemanticsNodes().size
        if (count > 0) focused[count - 1].performKeyInput { pressKey(key) }
    }

    private fun frame(): Bitmap {
        val roots = rule.onAllNodes(isRoot())
        val last = roots.fetchSemanticsNodes().size - 1
        var image = roots[last].captureToImage().asAndroidBitmap()
        // A page in its own window is not in that picture: draw its window over it.
        val page = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
        if (page != null) {
            image = image.copy(Bitmap.Config.ARGB_8888, true)
            rule.runOnUiThread { page.draw(Canvas(image)) }
        }
        return Bitmap.createScaledBitmap(image, image.width / 4, image.height / 4, true)
    }

    private fun film(name: String, key: () -> Unit) {
        rule.mainClock.autoAdvance = false
        val frames = mutableListOf(frame())
        key()
        var at = 0L
        for (ms in listOf(32L, 64L, 96L, 128L, 192L, 400L)) {
            rule.mainClock.advanceTimeBy(ms - at)
            // A page in a window of its own attaches through the looper, not the test's clock.
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            at = ms
            frames += frame()
        }
        rule.mainClock.autoAdvance = true
        val w = frames.maxOf { it.width }
        val h = frames.maxOf { it.height }
        val columns = 2
        val rows = (frames.size + 1) / columns
        val sheet = Bitmap.createBitmap(w * columns + 8, h * rows + 8 * (rows - 1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(android.graphics.Color.MAGENTA)
        frames.forEachIndexed { i, f -> canvas.drawBitmap(f, (i % columns * (w + 8)).toFloat(), (i / columns * (h + 8)).toFloat(), Paint()) }
        val file = File("../design/motion-2026-12-23/tv-focus/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.waitForIdle()
    }

    private fun walk(keys: List<Key>) {
        keys.forEach { press(it); rule.waitForIdle(); rule.mainClock.advanceTimeBy(500) }
    }

    @Test
    fun home() {
        val pictures = DemoPictures.reader(rule.activity)
        val library = DemoLibrary(pictures)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    DemoShell(library, pictures, DemoActions(play = {}, download = {}, leave = {}))
                }
            }
        }
        settle()
        // The remote down into the first row, then along it until the next step scrolls.
        walk(listOf(Key.DirectionDown, Key.DirectionRight, Key.DirectionRight, Key.DirectionRight))
        film("1-home-right") { press(Key.DirectionRight) }
        film("2-held-right") { repeat(3) { press(Key.DirectionRight) } }
        film("3-down") { press(Key.DirectionDown) }
        // Off the row's "See all" tile onto a video: OK opens its page.
        walk(listOf(Key.DirectionLeft, Key.DirectionLeft))
        settle()
        film("4-detail") { press(Key.DirectionCenter) }
        settle()
        film("5-back") {
            val page = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog
            rule.runOnUiThread { page.onBackPressedDispatcher.onBackPressed() }
        }
        settle()
        walk(List(6) { Key.DirectionUp })
        film("6-tab-switch") { press(Key.DirectionRight); press(Key.DirectionCenter) }
    }

    @Test
    fun settings() {
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(
                        chats = emptyList(),
                        onLoggedOut = {},
                        initialPage = SettingsPage.Accounts,
                        accountFolders = emptyList(),
                        demo = DemoSettings(onSignIn = {}, credits = ""),
                    )
                }
            }
        }
        settle()
        // To the rail, then down a category: the page on the right changes.
        walk(listOf(Key.DirectionLeft))
        film("7-settings") { press(Key.DirectionDown) }
    }
}
