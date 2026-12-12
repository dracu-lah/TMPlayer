package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.TmMaterialTheme
import java.io.File
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The engine chip's popover (2026-12-12, which replaced the engine sheet) by remote alone: three
 * lines, Auto, HW and SW, the focus on the one in force, Up and Down move, OK picks, Back closes.
 * Then the chip on each form factor, and the popover drawn on a phone held upright, held sideways
 * and on a television, to `build/device-test/review/engine-*.png`.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class EnginePopoverFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun remoteMode() {
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
    }

    private val threeLines = listOf(null, EnginePick.Hardware, EnginePick.Software)

    /** The popover's card drawn in place (no window of its own), with what a pick and Back did. */
    private fun popover(current: EnginePick?, picked: MutableList<EnginePick?>, closed: MutableList<Unit>) {
        // The player's window is already in remote mode when the chip opens the popover.
        remoteMode()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.fillMaxSize()) {
                    com.tmplayer.ui.components.ChoicePopover(
                        open = true,
                        anchor = com.tmplayer.ui.components.rememberPopoverAnchor(),
                        choices = threeLines.map { com.tmplayer.ui.components.PopoverChoice(it, engineLine(it, L.playerEngineAuto)) },
                        selected = current,
                        onPick = { picked += it },
                        onDismiss = { closed += Unit },
                        focusChosen = true,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    @Test
    fun `the remote starts on Auto, Down walks HW and SW, OK picks`() {
        FormFactor.override(true)
        val picked = mutableListOf<EnginePick?>()
        popover(current = null, picked = picked, closed = mutableListOf())
        rule.onNodeWithText(L.playerEngineAuto).assertIsFocused()
        // Three lines and no other engine, no notes.
        rule.onNodeWithText("HW").assertExists()
        rule.onNodeWithText("SW").assertExists()
        rule.onNodeWithText("VLC").assertDoesNotExist()

        rule.onNodeWithText(L.playerEngineAuto).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText("HW").assertIsFocused()
        rule.onNodeWithText("HW").performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText("SW").assertIsFocused()
        rule.onNodeWithText("SW").performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf<EnginePick?>(EnginePick.Software), picked)
    }

    @Test
    fun `the remote starts on the pick in force and Up goes back to Auto`() {
        FormFactor.override(true)
        val picked = mutableListOf<EnginePick?>()
        popover(current = EnginePick.Software, picked = picked, closed = mutableListOf())
        rule.onNodeWithText("SW").assertIsFocused()
        rule.onNodeWithText("SW").performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText("HW").performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineAuto).assertIsFocused()
        rule.onNodeWithText(L.playerEngineAuto).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        // Auto is no pick for the video.
        assertEquals(listOf<EnginePick?>(null), picked)
    }

    @Test
    fun `Back closes the popover without a pick`() {
        FormFactor.override(true)
        val picked = mutableListOf<EnginePick?>()
        val closed = mutableListOf<Unit>()
        popover(current = EnginePick.Hardware, picked = picked, closed = closed)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(1, closed.size)
        assertTrue(picked.isEmpty())
    }

    // The engine chip (T9) on each form factor: in the phone's top bar beside More, in the television's
    // top right corner reached with Up from the play disc (two presses from the scrub bar, never in
    // the skip pill's place) and left with Down, hidden for a cast.

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "isPlaying", "getPlayWhenReady" -> true
            else -> when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

    private fun controls(tv: Boolean): Pair<FrameLayout, PlayerControls> {
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { id = R.id.player_root }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val controls = PlayerControls(
            root = root, isTv = tv, player = { player }, onVisibility = {}, onTogglePlay = {}, onPickSubtitles = {},
            onPickAudio = {}, onPickSpeed = {}, onCycleOrientation = {}, onPlayEpisode = {},
        )
        controls.show()
        shadowOf(Looper.getMainLooper()).idle()
        return root to controls
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television's chip is two Ups from the scrub bar and Down leads back`() {
        val (root, controls) = controls(tv = true)
        var pressed = 0
        controls.setEngineChip("Auto SW", "Player engine: Auto, ExoPlayer, software decoder") { pressed++ }
        val chip = root.findViewById<TextView>(R.id.control_engine_tv)
        val play = root.findViewById<View>(R.id.center_play_pause)
        val bar = root.findViewById<View>(R.id.controls_timebar)
        assertEquals(View.VISIBLE, chip.visibility)
        assertEquals("Auto SW", controls.engineChipLabel)
        assertTrue(chip.isFocusable)
        // The phone's chip stays out of the television's way.
        assertEquals(View.GONE, root.findViewById<View>(R.id.control_engine).visibility)

        assertEquals(R.id.center_play_pause, bar.nextFocusUpId)
        assertEquals(R.id.control_engine_tv, play.nextFocusUpId)
        assertEquals(R.id.center_play_pause, chip.nextFocusDownId)
        // A skip pill takes the bar's Up; the chip stays behind the play disc.
        controls.reachSkipPill(R.id.player_root)
        assertEquals(R.id.control_engine_tv, play.nextFocusUpId)
        controls.reachSkipPill(null)

        // Back from the engine popover puts the remote back on the chip (a television is never in
        // touch mode; Robolectric starts in it).
        chip.isFocusableInTouchMode = true
        controls.focusEngineChip()
        assertTrue(chip.isFocused)
        chip.performClick()
        assertEquals(1, pressed)

        // Up from the play disc is the chip's, by the focus chain and by the activity's own check,
        // which an offer standing ("Back to") must not take first.
        play.isFocusableInTouchMode = true
        play.requestFocus()
        assertTrue(play.isFocused)
        assertTrue(controls.upReachesEngineChip())
        assertEquals(chip, play.focusSearch(View.FOCUS_UP))
        // From anywhere else (the scrub bar) Up is not the chip's.
        bar.isFocusableInTouchMode = true
        bar.requestFocus()
        assertTrue(!controls.upReachesEngineChip())
        play.requestFocus()

        // Hidden (a cast): gone, and Up from the play disc leads nowhere new.
        controls.setEngineChip(null, "") {}
        assertEquals(View.GONE, chip.visibility)
        assertNull(controls.engineChipLabel)
        assertEquals(View.NO_ID, play.nextFocusUpId)
        assertTrue(!controls.upReachesEngineChip())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `the phone's chip sits in the top bar beside More`() {
        val (root, controls) = controls(tv = false)
        var pressed = 0
        controls.setEngineChip("HW", "Player engine: ExoPlayer, hardware decoder") { pressed++ }
        val chip = root.findViewById<TextView>(R.id.control_engine)
        assertEquals(View.VISIBLE, chip.visibility)
        assertEquals(R.id.controls_top_group, (chip.parent as View).id)
        val bar = chip.parent as android.view.ViewGroup
        assertEquals("right before More", bar.indexOfChild(root.findViewById(R.id.control_more)) - 1, bar.indexOfChild(chip))
        assertEquals(View.GONE, root.findViewById<View>(R.id.control_engine_tv).visibility)
        chip.performClick()
        assertEquals(1, pressed)
        assertEquals("Player engine: ExoPlayer, hardware decoder", chip.contentDescription)
        // A 48 dp wide target at least.
        assertTrue(chip.minWidth >= (48 * chip.resources.displayMetrics.density).toInt() - 1)
    }

    /** The chip's words ("Auto HW", "Auto SW", "HW", "SW") fit on one line. */
    private fun chipReadsEngineFirst(tv: Boolean) {
        val (root, controls) = controls(tv)
        val chip = root.findViewById<TextView>(if (tv) R.id.control_engine_tv else R.id.control_engine)
        val labels = listOf(
            EngineChip.label(null, EnginePick.Hardware, L.playerEngineAuto),
            EngineChip.label(null, EnginePick.Software, L.playerEngineAuto),
            EngineChip.label(EnginePick.Hardware, EnginePick.Hardware, L.playerEngineAuto),
            EngineChip.label(EnginePick.Software, EnginePick.Hardware, L.playerEngineAuto),
        )
        assertEquals(listOf("Auto HW", "Auto SW", "HW", "SW"), labels)
        for (label in labels) {
            controls.setEngineChip(label, "Player engine: $label") {}
            assertEquals(label, controls.engineChipLabel)
            chip.measure(
                View.MeasureSpec.makeMeasureSpec(chip.resources.displayMetrics.widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(chip.resources.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            assertEquals("$label is one line", 1, chip.lineCount)
            assertEquals("$label is not cut", 0, chip.layout.getEllipsisCount(0))
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `the phone's chip reads the engine first and fits`() = chipReadsEngineFirst(tv = false)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television's chip reads the engine first and fits`() = chipReadsEngineFirst(tv = true)

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h568dp-port-xhdpi", fontScale = 2f)
    fun `the phone's chip still fits on a narrow screen with the largest font`() = chipReadsEngineFirst(tv = false)

    // ---- the popover, drawn per form factor -----------------------------------------------------

    private fun popoverShot(tv: Boolean, name: String) {
        FormFactor.override(tv)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF203040))) {
                    EnginePopover(
                        choices = threeLines,
                        current = null,
                        // The chip's corner: the phone's top bar, the television's top right.
                        chipOnScreen = androidx.compose.ui.geometry.Rect(600f, 40f, 760f, 120f),
                        onPick = {},
                        onDismiss = {},
                    )
                }
            }
        }
        // The card opens a frame after it is composed, then grows for a moment.
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        root.draw(canvas)
        val dialog = ShadowDialog.getLatestDialog()?.window
        if (dialog != null) {
            canvas.drawColor(0x99000000.toInt())
            dialog.decorView.draw(canvas)
        }
        // Something was drawn over the backdrop: the card differs from the plain colour.
        val backdrop = bitmap.getPixel(2, 2)
        var differs = 0
        for (y in 0 until bitmap.height step 16) for (x in 0 until bitmap.width step 16) if (bitmap.getPixel(x, y) != backdrop) differs++
        assertTrue("$name: the popover drew nothing", differs > 20)
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertNotEquals(0L, file.length())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `the popover on a phone held upright`() = popoverShot(tv = false, name = "engine-popover-phone.png")

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun `the popover on a phone held sideways`() = popoverShot(tv = false, name = "engine-popover-phone-land.png")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the popover on a television`() = popoverShot(tv = true, name = "engine-popover-tv.png")
}
