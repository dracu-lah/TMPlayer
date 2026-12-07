package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.PlayerEngine
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.TmMaterialTheme
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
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
 * The engine sheet (T9) by remote alone: it opens on the engine playing, Down walks every line (a
 * greyed one still takes the remote so its reason can be read, as every [com.tmplayer.ui.components.TvChoiceRow]
 * does, and OK there does nothing), OK on a line picks it with the switch's state, and the switch
 * under the lines is reached and flipped with OK while the sheet stays up.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class EngineSheetFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    /** The page drawn in place, as the More panel draws it, rather than in a window of its own. */
    @androidx.compose.runtime.Composable
    private fun Inline(content: @androidx.compose.runtime.Composable () -> Unit) {
        androidx.compose.runtime.CompositionLocalProvider(
            com.tmplayer.ui.components.LocalChoicePageHost provides { page -> Column { page.content(this) } },
            content = content,
        )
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

    private val facts = EngineSheetFacts(
        playing = EnginePick.Software,
        vlcInBuild = true,
        vlcOnDevice = true,
        mpvInBuild = false,
        mpvOnDevice = false,
        crashed = setOf(PlayerEngine.System),
    )

    @Test
    fun `the remote starts on the engine playing, walks the usable lines and reaches the switch`() {
        FormFactor.override(true)
        val picked = mutableListOf<Pair<EnginePick, Boolean>>()
        val forAllHeard = mutableListOf<Boolean>()
        var forAll by mutableStateOf(false)
        remoteMode()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    Inline {
                        EngineSheet(
                            options = EngineSwitch.options(facts),
                            forAll = forAll,
                            forAllOffered = true,
                            onForAll = { forAll = it; forAllHeard += it },
                            onPick = { picked += it to forAll },
                            onDismiss = {},
                            onClose = {},
                        )
                    }
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSwRow).assertIsFocused()

        // HW and SW sit under ExoPlayer's name, with its line; VLC and the system player each under their own name and line.
        rule.onNodeWithText(L.playerEngineGroupExo).assertExists()
        rule.onNodeWithText(L.playerEngineGroupExoDetail).assertExists()
        rule.onNodeWithText(L.playerEngineVlcLine).assertExists()
        rule.onNodeWithText(L.playerEngineVlcLineDetail).assertExists()
        rule.onNodeWithText(L.playerEngineSystem).assertExists()
        rule.onNodeWithText(L.playerEngineSystemDetail).assertExists()

        // mpv is not in this build of the app: no line for it at all, not a greyed one.
        rule.onNodeWithText(L.playerEngineMpv).assertDoesNotExist()
        rule.onNodeWithText(L.playerEngineBlockedBuild).assertDoesNotExist()
        // The system player stopped here before: said, still pickable.
        rule.onNodeWithText(L.playerEngineCrashedHere).assertExists()

        rule.onNodeWithText(L.playerEngineSwRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineVlcRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineVlcRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSystemRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineSystemRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineForAll).assertIsFocused()

        // OK on the switch flips it and the sheet stays.
        rule.onNodeWithText(L.playerEngineForAll).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(true), forAllHeard)
        rule.onNodeWithText(L.playerEngineForAll).assertIsFocused()

        // Up and OK on VLC picks it, for every video now.
        rule.onNodeWithText(L.playerEngineForAll).performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSystemRow).performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineVlcRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineVlcRow).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(listOf(EnginePick.Vlc to true), picked)
    }

    @Test
    fun `a video in pieces offers HW and SW only, and under the kids lock no switch`() {
        FormFactor.override(true)
        remoteMode()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    Inline {
                        EngineSheet(
                            options = EngineSwitch.options(facts.copy(playing = EnginePick.Hardware, exoOnly = true)),
                            forAll = false,
                            forAllOffered = false,
                            onForAll = {},
                            onPick = {},
                            onDismiss = {},
                            onClose = {},
                        )
                    }
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineHwRow).assertIsFocused()
        rule.onNodeWithText(L.playerEngineVlcRow).assertIsNotEnabled()
        rule.onNodeWithText(L.playerEngineSystemRow).assertIsNotEnabled()
        rule.onNodeWithText(L.playerEngineForAll).assertDoesNotExist()
        rule.onNodeWithText(L.playerEngineHwRow).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText(L.playerEngineSwRow).assertIsFocused()
    }

    // Merged in from EngineChipTest (tests moved unchanged).
    // The engine chip (T9) on each form factor: in the phone's top bar beside More, in the television's
    // top right corner reached with Up from the play disc (two presses from the scrub bar, never in
    // the skip pill's place) and left with Down, hidden for a cast. Then the engine sheet drawn on a
    // phone held upright, held sideways and on a television, to `build/device-test/review/engine-*.png`.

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
        controls.setEngineChip("EXO SW", "Player engine: ExoPlayer, software decoder") { pressed++ }
        val chip = root.findViewById<TextView>(R.id.control_engine_tv)
        val play = root.findViewById<View>(R.id.center_play_pause)
        val bar = root.findViewById<View>(R.id.controls_timebar)
        assertEquals(View.VISIBLE, chip.visibility)
        assertEquals("EXO SW", controls.engineChipLabel)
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

        // Back from the engine sheet puts the remote back on the chip (a television is never in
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
        controls.setEngineChip("EXO HW", "Player engine: ExoPlayer, hardware decoder") { pressed++ }
        val chip = root.findViewById<TextView>(R.id.control_engine)
        assertEquals(View.VISIBLE, chip.visibility)
        assertEquals(R.id.controls_topbar, (chip.parent as View).id)
        val bar = chip.parent as android.view.ViewGroup
        assertEquals("right before More", bar.indexOfChild(root.findViewById(R.id.control_more)) - 1, bar.indexOfChild(chip))
        assertEquals(View.GONE, root.findViewById<View>(R.id.control_engine_tv).visibility)
        chip.performClick()
        assertEquals(1, pressed)
        assertEquals("Player engine: ExoPlayer, hardware decoder", chip.contentDescription)
        // A 48 dp wide target at least.
        assertTrue(chip.minWidth >= (48 * chip.resources.displayMetrics.density).toInt() - 1)
    }

    /** The chip names the engine first ("EXO HW", "EXO SW", "VLC"), fits on one line and says the engine to TalkBack. */
    private fun chipReadsEngineFirst(tv: Boolean) {
        val (root, controls) = controls(tv)
        val chip = root.findViewById<TextView>(if (tv) R.id.control_engine_tv else R.id.control_engine)
        val expected = mapOf(EnginePick.Hardware to "EXO HW", EnginePick.Software to "EXO SW", EnginePick.Vlc to "VLC")
        for ((pick, label) in expected) {
            controls.setEngineChip(pick.chip, "Player engine: $label") {}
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

    // ---- the sheet, drawn per form factor ------------------------------------------------------

    private fun idle(ms: Long = 1000) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        var left = ms
        while (left > 0) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            left -= 20
        }
    }

    private fun sheetShot(tv: Boolean, name: String) {
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val facts = EngineSheetFacts(
            playing = EnginePick.Hardware, vlcInBuild = true, vlcOnDevice = true, mpvInBuild = false, mpvOnDevice = false,
            crashed = setOf(PlayerEngine.System),
        )
        activity.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF203040))) {
                    EngineSheet(
                        options = EngineSwitch.options(facts),
                        forAll = false,
                        forAllOffered = true,
                        onForAll = {},
                        onPick = {},
                        onDismiss = {},
                        onClose = {},
                    )
                }
            }
        }
        idle()
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        root.draw(canvas)
        val dialog = ShadowDialog.getLatestDialog()?.window
        if (dialog != null) {
            canvas.drawColor(0x99000000.toInt())
            dialog.decorView.draw(canvas)
        }
        // Something was drawn over the backdrop: the sheet's surface differs from the plain colour.
        val backdrop = bitmap.getPixel(2, 2)
        var differs = 0
        for (y in 0 until bitmap.height step 16) for (x in 0 until bitmap.width step 16) if (bitmap.getPixel(x, y) != backdrop) differs++
        assertTrue("$name: the sheet drew nothing", differs > 20)
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertNotEquals(0L, file.length())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun `the sheet on a phone held upright`() = sheetShot(tv = false, name = "engine-sheet-phone.png")

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun `the sheet on a phone held sideways`() = sheetShot(tv = false, name = "engine-sheet-phone-land.png")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the sheet on a television`() = sheetShot(tv = true, name = "engine-sheet-tv.png")
}
