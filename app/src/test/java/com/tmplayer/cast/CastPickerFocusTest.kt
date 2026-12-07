package com.tmplayer.cast

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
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
 * The Cast picker by keys alone (FQ8): a phone or tablet driven with a D-pad or a keyboard's arrows,
 * and the television's panel the same picker draws there. From the first TV, Down walks the merged
 * list (a Google Cast TV, then a DLNA one) to Close; OK on the DLNA TV connects to exactly that one,
 * and once it is up the picker closes and the keys are back on the button it was opened from.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CastPickerFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private class Fake : CastSupport {
        override val available = true
        val connects = ArrayList<String>()
        override val devices: StateFlow<List<CastDeviceInfo>> = MutableStateFlow(
            MergedCastSupport.mergeDevices(
                listOf(CastDeviceInfo("r1", "Bedroom", "Chromecast")),
                listOf(CastDeviceInfo("udn:a", "Living room TV", "Samsung", kind = CastKind.Dlna)),
            ),
        )
        val state = MutableStateFlow<CastSessionState>(CastSessionState.Idle)
        override val session: StateFlow<CastSessionState> get() = state
        override val remote: StateFlow<RemoteStatus> = MutableStateFlow(RemoteStatus())
        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connect(id: String) {
            connects += id
            state.value = CastSessionState.Connected("Living room TV", "Samsung", null, CastKind.Dlna)
        }
        override fun endSession() = Unit
        override fun load(request: CastLoadRequest, onResult: (Boolean) -> Unit) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seek(positionMs: Long) = Unit
        override fun stopMedia() = Unit
        override fun setVolume(level: Double) = Unit
        override fun setMuted(muted: Boolean) = Unit
        override fun setActiveTracks(ids: List<Long>) = Unit
        override fun setRate(rate: Double) = Unit
    }

    private val support = Fake()

    private fun open(tv: Boolean) {
        FormFactor.override(tv)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                var picking by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    Box(Modifier.padding(24.dp).clickable { picking = true }) { Text(OPENER) }
                }
                if (picking) CastPickerSheet(support, onDismiss = { picking = false })
            }
        }
        remoteMode()
    }

    /** Every window out of touch mode, the newest one holding focus, as under a remote. */
    private fun remoteMode() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
        rule.waitForIdle()
    }

    private fun focused(label: String): Boolean =
        rule.onAllNodes(isFocused() and hasText(label, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun press(key: Key) {
        rule.onAllNodes(isFocused() and hasClickAction() and !hasText(OPENER)).onFirst().performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun walk(key: Key, label: String, limit: Int = 12) {
        repeat(limit) {
            if (focused(label)) return
            press(key)
        }
        throw AssertionError("$label never took the keys")
    }

    private fun byKeys() {
        rule.onNodeWithText(OPENER).requestFocus()
        rule.onNodeWithText(OPENER).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        remoteMode()
        rule.onNodeWithText("Bedroom").requestFocus()
        rule.onNodeWithText("Bedroom").assertIsFocused()
        walk(Key.DirectionDown, "Living room TV")
        walk(Key.DirectionDown, L.commonClose)
        walk(Key.DirectionUp, "Living room TV")
        press(Key.DirectionCenter)
        assertEquals(listOf("dlna:udn:a"), support.connects)
        assertTrue("the picker closed once the TV was up", rule.onAllNodes(hasText("Bedroom")).fetchSemanticsNodes().isEmpty())
        remoteMode()
        rule.onNodeWithText(OPENER).assertIsFocused()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `a phone with a D-pad walks the merged list and connects`() {
        open(tv = false)
        byKeys()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the remote walks the television panel and connects`() {
        open(tv = true)
        byKeys()
    }

    private companion object {
        const val OPENER = "Open the picker"
    }

    // Merged in from CastPickerRenderTest (tests moved unchanged).
    // The Cast picker with a Google Cast TV and a DLNA one in the same list, and with no network to
    // find a TV on, drawn to `build/device-test/review/cast-picker-*.png` for a look. A phone upright
    // and sideways; a television has no casting.

    /** A state write left on the looper must not silence Compose for the next test (HX92). */

    @After
    fun tearDownCastPicker() {
        FormFactor.override(false)
    }

    private class FakeCastPicker(rows: List<CastDeviceInfo>, off: Boolean = false) : CastSupport {
        override val available = true
        val list = MutableStateFlow(rows)
        override val devices: StateFlow<List<CastDeviceInfo>> get() = list
        override val session: StateFlow<CastSessionState> = MutableStateFlow(CastSessionState.Idle)
        override val remote: StateFlow<RemoteStatus> = MutableStateFlow(RemoteStatus())
        override val offLan: StateFlow<Boolean> = MutableStateFlow(off)
        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connect(id: String) = Unit
        override fun endSession() = Unit
        override fun load(request: CastLoadRequest, onResult: (Boolean) -> Unit) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seek(positionMs: Long) = Unit
        override fun stopMedia() = Unit
        override fun setVolume(level: Double) = Unit
        override fun setMuted(muted: Boolean) = Unit
        override fun setActiveTracks(ids: List<Long>) = Unit
        override fun setRate(rate: Double) = Unit
    }

    private fun idle(ms: Long = 1000) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        var left = ms
        while (left > 0) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            left -= 20
        }
    }

    private fun shot(support: CastSupport, name: String) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF203040))) {
                    CastPickerSheet(support, onDismiss = {})
                }
            }
        }
        idle()
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        root.draw(canvas)
        val window = requireNotNull(ShadowDialog.getLatestDialog()?.window) { "no dialog up" }
        canvas.drawColor(0x99000000.toInt())
        window.decorView.draw(canvas)
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private val rows = listOf(
        CastDeviceInfo("gc:r1", "Bedroom", "Chromecast"),
        CastDeviceInfo("dlna:udn:a", "Living room TV", "Samsung UE55", kind = CastKind.Dlna),
        CastDeviceInfo("dlna:udn:b", "Den", "", kind = CastKind.Dlna),
    )

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun phoneUpright() = shot(FakeCastPicker(rows), "cast-picker-phone.png")

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneSideways() = shot(FakeCastPicker(rows), "cast-picker-phone-land.png")

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun noNetwork() = shot(FakeCastPicker(emptyList(), off = true), "cast-picker-offline.png")

    @Test
    fun theDetailLineMarksDlnaAndKeepsACastModelPlain() {
        assertEquals("Chromecast", deviceDetail(rows[0], "DLNA"))
        assertEquals("Samsung UE55 · DLNA", deviceDetail(rows[1], "DLNA"))
        assertEquals("DLNA", deviceDetail(rows[2], "DLNA"))
        assertNull(deviceDetail(CastDeviceInfo("x", "TV", ""), "DLNA"))
    }

    // Merged in from CastButtonFocusTest (tests moved unchanged).
    // FQ8: the player's Cast button that goes while it holds the focus hands it to its neighbour.

    private fun row(): Triple<ComponentActivity, View, View> {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val cast = View(activity).apply { isFocusable = true; isFocusableInTouchMode = true }
        val more = View(activity).apply { isFocusable = true; isFocusableInTouchMode = true }
        val layout = LinearLayout(activity).apply {
            addView(cast, 48, 48)
            addView(more, 48, 48)
        }
        activity.setContentView(layout)
        return Triple(activity, cast, more)
    }

    @Test
    fun `a focused button that goes hands the focus to its neighbour`() {
        val (_, cast, more) = row()
        assertTrue(cast.requestFocus())
        showCastButton(cast, shown = false, neighbour = more)
        assertEquals(View.GONE, cast.visibility)
        assertTrue(more.isFocused)
    }

    @Test
    fun `the button goes and comes back`() {
        val (_, cast, more) = row()
        showCastButton(cast, shown = false, neighbour = more)
        assertEquals(View.GONE, cast.visibility)
        showCastButton(cast, shown = true, neighbour = more)
        assertEquals(View.VISIBLE, cast.visibility)
    }
}
