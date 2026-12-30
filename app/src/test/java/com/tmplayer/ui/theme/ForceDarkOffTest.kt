package com.tmplayer.ui.theme

import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * No phone recolours the app: some makers' dark mode repaints apps on its own, and a button can lose its
 * label. The theme says no twice, for the window and, since `forceDarkAllowed` is a View attribute too,
 * for each view group built on it, so dialogs, menus and the player's own views say it as well.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 34, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ForceDarkOffTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun Context.flag(attr: Int, unset: Boolean): Boolean {
        val values = obtainStyledAttributes(intArrayOf(attr))
        return values.getBoolean(0, unset).also { values.recycle() }
    }

    private fun assertRefuses(name: String, themed: Context) {
        assertFalse("$name: forceDarkAllowed", themed.flag(android.R.attr.forceDarkAllowed, true))
        assertFalse("$name: isLightTheme", themed.flag(android.R.attr.isLightTheme, true))
    }

    private fun assertEveryThemeRefuses() {
        val styles = mapOf(
            "app" to R.style.Theme_TMPlayer,
            "splash" to R.style.Theme_TMPlayer_Starting,
            "player" to R.style.Theme_TMPlayer_Player,
        )
        styles.forEach { (name, style) -> assertRefuses(name, ContextThemeWrapper(context, style)) }
        // And whatever screen is added later: each of the app's own that shows a window.
        val drawnElsewhere = setOf(android.R.style.Theme_NoDisplay, android.R.style.Theme_Translucent_NoTitleBar)
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .filter { it.name.startsWith("com.tmplayer.") && !it.name.startsWith("com.tmplayer.dev.") }
            .filter { it.themeResource !in drawnElsewhere }
            .forEach { assertRefuses(it.name, ContextThemeWrapper(context, it.themeResource)) }
    }

    @Test
    fun `every theme refuses to be recoloured`() = assertEveryThemeRefuses()

    @Test
    @Config(qualifiers = "television")
    fun `every theme on a television refuses to be recoloured`() = assertEveryThemeRefuses()

    @Test
    fun `a compose root built on the theme refuses on its own`() {
        // The platform's own theme leaves it on, so the line below measures the app's theme.
        assertTrue(ComposeView(ContextThemeWrapper(context, android.R.style.Theme_Material_NoActionBar)).isForceDarkAllowed)
        assertFalse(ComposeView(ContextThemeWrapper(context, R.style.Theme_TMPlayer)).isForceDarkAllowed)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test(timeout = 120_000)
    fun `dialogs, menus and sheets refuse in their own windows`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        controller.get().setTheme(R.style.Theme_TMPlayer)
        val activity = controller.setup().get()
        activity.setContent {
            Box {
                Text("page")
                Dialog(onDismissRequest = {}) { Text("dialog") }
                Dialog(onDismissRequest = {}, properties = DialogProperties(decorFitsSystemWindows = false)) { Text("whole screen") }
                Popup { Text("popup") }
                DropdownMenu(expanded = true, onDismissRequest = {}) { Text("menu") }
                ModalBottomSheet(onDismissRequest = {}) { Text("sheet") }
            }
        }
        // Task by task: an open sheet keeps asking for frames, so waiting for an idle looper never ends.
        val looper = shadowOf(Looper.getMainLooper())
        for (task in 1..200) {
            if (WindowInspector.getGlobalWindowViews().size == 6) break
            looper.runOneTask()
        }
        val windows = WindowInspector.getGlobalWindowViews()
        assertEquals("windows: $windows", 6, windows.size)
        windows.forEach { assertFalse("$it", it.isForceDarkAllowed) }
    }

    @Test
    fun `the widget refuses in the launcher's window`() {
        val launcher = ContextThemeWrapper(context, android.R.style.Theme_Material_Light)
        listOf(R.layout.widget_continue_compact, R.layout.widget_continue_regular, R.layout.widget_preview).forEach { layout ->
            val root: View = LayoutInflater.from(launcher).inflate(layout, null)
            assertFalse(context.resources.getResourceEntryName(layout), root.isForceDarkAllowed)
        }
    }
}
