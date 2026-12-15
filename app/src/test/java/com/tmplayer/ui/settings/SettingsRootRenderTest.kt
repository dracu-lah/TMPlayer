package com.tmplayer.ui.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.Accent
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ThemeChoice
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * The Settings category list with the colour tiles and accent headers (UI refresh, UR-02): a phone
 * at 393 dp in light and dark at fonts 1, 1.3 and 2, mirrored, a tablet at 840 dp and a television.
 * A picture generator: it runs only with `-Pshots=true` and writes to
 * `design/ui-refresh-2026-12-15/settings/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsRootRenderTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        FormFactor.override(false)
        com.tmplayer.ui.theme.Motion.reduced = false
        runBlocking { settings.setThemeChoice(ThemeChoice.System) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun phoneLight() = shot("phone-light", tv = false, dark = false, font = 1f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun phoneDark() = shot("phone-dark", tv = false, dark = true, font = 1f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun phoneDarkFont13() = shot("phone-dark-font13", tv = false, dark = true, font = 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun phoneLightFont2() = shot("phone-light-font2", tv = false, dark = false, font = 2f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun phoneDarkRtl() = shot("phone-dark-rtl", tv = false, dark = true, font = 1f, rtl = true)

    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h1280dp-port-notnight-xhdpi")
    fun tabletLight() = shot("tablet-light", tv = false, dark = false, font = 1f)

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun tvDark() = shot("tv-dark", tv = true, dark = true, font = 1f)

    private fun shot(name: String, tv: Boolean, dark: Boolean, font: Float, rtl: Boolean = false) {
        com.tmplayer.ui.theme.Motion.reduced = true
        runBlocking {
            settings.setThemeChoice(if (dark) ThemeChoice.Dark else ThemeChoice.Light)
            // The test store starts on Monochrome; the shots show the app's own accent.
            settings.setAccent(Accent.Default)
        }
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            val base = LocalDensity.current
            TMPlayerTheme {
                // Inside the theme, which sets the direction itself.
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, font),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, accountFolders = emptyList())
                    }
                }
            }
        }
        idle(1_500)
        assertTrue("the list names Playback", texts(activity).contains("Playback"))
        val width = activity.window.decorView.width
        val title = bounds(activity) { it == "Account" }
        // Mirrored: the words of the first row start in the right half, else in the left third.
        if (rtl) assertTrue("RTL mirrors the rows (left=${title.left})", title.left > width * 0.4f)
        else assertTrue("LTR starts the words after the tile (left=${title.left})", title.left < width * 0.4f)
        if (!tv && font == 1f && !rtl) {
            // The section header starts at 32 dp: the card's 16 dp margin plus 16 dp.
            val header = bounds(activity) { it == "Library" }
            val expected = 32 * activity.resources.displayMetrics.density
            assertTrue("header starts at 32 dp (left=${header.left}, want $expected)", kotlin.math.abs(header.left - expected) <= 2f)
        }
        save(name, activity)
    }

    private fun idle(ms: Long) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        var left = ms
        while (left > 0) {
            val step = minOf(left, 20L)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            left -= step
        }
    }

    private fun texts(activity: ComponentActivity): List<String> {
        val view = findCompose(activity.window.decorView) ?: return emptyList()
        val owner = view.getChildAt(0) as androidx.compose.ui.node.RootForTest
        val out = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
            node.children.forEach(::walk)
        }
        walk(owner.semanticsOwner.unmergedRootSemanticsNode)
        return out
    }

    /** The bounds in the window of the first text node whose text satisfies [match]. */
    private fun bounds(activity: ComponentActivity, match: (String) -> Boolean): androidx.compose.ui.geometry.Rect {
        val view = checkNotNull(findCompose(activity.window.decorView))
        val owner = view.getChildAt(0) as androidx.compose.ui.node.RootForTest
        var found: androidx.compose.ui.geometry.Rect? = null
        fun walk(node: SemanticsNode) {
            if (found == null && node.config.getOrNull(SemanticsProperties.Text)?.any { match(it.text) } == true) found = node.boundsInRoot
            node.children.forEach(::walk)
        }
        walk(owner.semanticsOwner.unmergedRootSemanticsNode)
        return checkNotNull(found) { "no matching text" }
    }

    private fun findCompose(view: android.view.View): ComposeView? = when (view) {
        is ComposeView -> view
        is android.view.ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findCompose(view.getChildAt(it)) }
        else -> null
    }

    private fun save(name: String, activity: ComponentActivity) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("../design/ui-refresh-2026-12-15/settings").absoluteFile.apply { mkdirs() }
        val file = dir.resolve("root-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }
}
