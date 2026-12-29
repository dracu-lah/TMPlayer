package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.nav.LocalBackStack
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The panel Settings and Downloads open as always has a way out of its own (group 3280 to 3285): with
 * the system's title bar a panel that filled the window had no X at all, and nothing led back to the bar.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class PanelWayOutTest {
    private val fx = ScreenAuditShotsTest()
    private val folder = Files.createTempDirectory("tm-panel").toFile()

    @After
    fun after() {
        Translator.use(Languages.ENGLISH)
        fx.reset()
        folder.deleteRecursively()
    }

    private enum class Bar { System, App, Tiling }

    private fun chrome(bar: Bar): WindowChrome? = when (bar) {
        Bar.System -> null
        Bar.App -> fx.chrome()
        Bar.Tiling -> WindowChrome(com.tmplayer.desktop.os.WindowChromeMode.Tiling, null, null, {}, {}, { false })
    }

    private fun settings() = fx.settingScreens().first { it.name == "settings-list" }
    private fun downloads() = AuditScreen("downloads", dest = Destination.Downloads, modal = true) { DownloadsPage(fx.shell, folder) }

    private fun ComposeUiTest.show(
        w: Int,
        h: Int,
        bar: Bar,
        scale: Float = 1f,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        fx.shell.go(Destination.Home)
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(scale),
                LocalWindowChrome provides chrome(bar),
                LocalBackStack provides fx.shell.backStack,
                LocalLayoutDirection provides direction,
            ) {
                TmMaterialTheme(dark = true) {
                    Surface(
                        // The window's keys and the mouse's Back button, as DesktopShell hears them.
                        Modifier.requiredSize((w / scale).dp, (h / scale).dp).testTag("window").onKeyEvent(fx.shell::onKey)
                            .onPointerEvent(PointerEventType.Press) { if (it.button == PointerButton.Back) fx.shell.backStack.handleBack() },
                        color = Tone.background,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            BackHandler(enabled = fx.shell.destination != Destination.Home) { fx.shell.backFromPage() }
                            NavFrame(fx.shell, null, fx.longAccount) {
                                Column {
                                    Button(onClick = {}) { Text("first") }
                                    Button(onClick = {}, modifier = Modifier.testTag("second")) { Text("second") }
                                }
                            }
                            ModalPageHost(fx.shell) {
                                if (fx.shell.destination == Destination.Downloads) downloads().content() else settings().content()
                            }
                            WindowControlsFallback(Modifier.align(Alignment.TopEnd))
                        }
                    }
                }
            }
        }
        mainClock.advanceTimeBy(1_000)
    }

    private fun ComposeUiTest.open(dest: Destination) {
        runOnUiThread { fx.shell.go(dest) }
        mainClock.advanceTimeBy(1_000)
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        for (child in children) yieldAll(child.walk())
    }

    /** What is on screen, can be pressed and is named Close. */
    private fun ComposeUiTest.closers(): List<SemanticsNode> =
        onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.walk().toList() }
            .filter { it.config.contains(SemanticsActions.OnClick) && it.boundsInRoot.height > 0f }
            .filter { L.windowClose in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }

    private fun ComposeUiTest.press(node: SemanticsNode) {
        runOnUiThread { node.config[SemanticsActions.OnClick].action!!() }
        mainClock.advanceTimeBy(1_000)
    }

    /**
     * The panel's one X, inside the window. Over a card the app's own window buttons stay at the
     * window's corner, outside the panel, so there it is the X within the panel that is counted.
     */
    private fun ComposeUiTest.panelClose(w: Int, h: Int, scale: Float = 1f): SemanticsNode {
        val size = modalSize((w / scale).dp, (h / scale).dp)
        val left = (w - size.width.value * scale) / 2f
        val top = (h - size.height.value * scale) / 2f
        val inside = closers().filter {
            val c = it.boundsInRoot.center
            c.x >= left && c.x <= w - left && c.y >= top && c.y <= h - top
        }
        assertEquals("one X in the panel at ${w}x$h: ${closers().map { it.boundsInRoot }}", 1, inside.size)
        return inside.single()
    }

    private fun everyWayOut(bar: Bar, scale: Float = 1f, direction: LayoutDirection = LayoutDirection.Ltr) {
        for ((w, h) in listOf(1000 to 650, 1366 to 697, 1400 to 900)) {
            for (dest in listOf(Destination.Settings, Destination.Downloads)) {
                runDesktopComposeUiTest(w, h) {
                    show(w, h, bar, scale, direction)
                    open(dest)
                    val x = panelClose(w, h, scale)
                    val middle = x.boundsInRoot.center.x
                    if (modalSize((w / scale).dp, (h / scale).dp).full) {
                        assertTrue("$direction $dest ${w}x$h: the X is at the page's end, ${x.boundsInRoot}", if (direction == LayoutDirection.Ltr) middle > w / 2 else middle < w / 2)
                    }
                    press(x)
                    assertFalse("$dest at ${w}x$h stays open", fx.shell.modalOpen)
                }
            }
        }
    }

    @Test
    fun `with the system's title bar every panel has one X that closes it`() = everyWayOut(Bar.System)

    @Test
    fun `with the app's own buttons every panel has one X that closes it`() = everyWayOut(Bar.App)

    @Test
    fun `under a tiling window manager every panel has one X that closes it`() = everyWayOut(Bar.Tiling)

    @Test
    fun `the X stays at a larger interface size and right to left`() {
        everyWayOut(Bar.System, scale = 1.5f)
        // The theme takes the direction from the language.
        Translator.use(Languages.all.first { it.rtl }.tag)
        everyWayOut(Bar.System, direction = LayoutDirection.Rtl)
    }

    @Test
    fun `the X stays when a narrow panel is scrolled to its end`() {
        for (bar in listOf(Bar.System, Bar.App)) {
            runDesktopComposeUiTest(900, 650) {
                show(900, 650, bar)
                open(Destination.Settings)
                repeat(3) {
                    for (scroller in onAllNodes(hasScrollAction(), useUnmergedTree = true).fetchSemanticsNodes()) {
                        val by = scroller.config.getOrNull(SemanticsActions.ScrollBy)?.action ?: continue
                        runOnUiThread { by(0f, 1_000_000f) }
                    }
                    mainClock.advanceTimeBy(1_000)
                }
                press(panelClose(900, 650))
                assertFalse("$bar", fx.shell.modalOpen)
            }
        }
    }

    @Test
    fun `Escape and the mouse's Back button close the panel`() {
        for (dest in listOf(Destination.Settings, Destination.Downloads)) {
            runDesktopComposeUiTest(1000, 650) {
                show(1000, 650, Bar.System)
                open(dest)
                onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
                mainClock.advanceTimeBy(1_000)
                assertFalse("Escape, $dest", fx.shell.modalOpen)
                open(dest)
                val back = androidx.compose.ui.test.MouseButton(PointerButton.Back.index)
                onNodeWithTag("window").performMouseInput {
                    moveTo(Offset(width / 2f, height / 2f))
                    press(back)
                    release(back)
                }
                mainClock.advanceTimeBy(1_000)
                assertFalse("mouse Back, $dest", fx.shell.modalOpen)
            }
        }
    }

    /** Pictures for a person, only when TMPLAYER_PANEL_SHOTS names a folder. */
    @Test
    fun `pictures of the panel`() {
        val out = System.getenv("TMPLAYER_PANEL_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        out.mkdirs()
        val kinds = listOf(
            Triple("system", Bar.System, LayoutDirection.Ltr),
            Triple("app", Bar.App, LayoutDirection.Ltr),
            Triple("rtl", Bar.System, LayoutDirection.Rtl),
        )
        for ((name, bar, direction) in kinds) {
            for ((w, h) in listOf(1000 to 650, 1400 to 900)) {
                runDesktopComposeUiTest(w, h) {
                    Translator.use(if (direction == LayoutDirection.Rtl) Languages.all.first { it.rtl }.tag else Languages.ENGLISH)
                    show(w, h, bar, direction = direction)
                    open(Destination.Settings)
                    ImageIO.write(onNodeWithTag("window").captureToImage().toAwtImage(), "png", File(out, "$name-${w}x$h.png"))
                }
            }
        }
    }
}
