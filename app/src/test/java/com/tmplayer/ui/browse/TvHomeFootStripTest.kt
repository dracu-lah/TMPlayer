package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HintIds
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.ThemeChoice
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.TILE_OPTIONS_HINT_SHOWS
import com.tmplayer.ui.components.TileOptionsHint
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A television's Home says the options hint and a cut name in one pill at its foot, over a fade
 * that hides the cards behind it, never over what has focus and not past the safe area. Its rows
 * run to the screen's foot (no empty band under them, 2026-12-31).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = P1080)
class TvHomeFootStripTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val folder = TemporaryFolder()

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.reduced = false
        Translator.use(Languages.ENGLISH)
    }

    private val settings by lazy {
        SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
    }

    private val long = listOf(
        "അവിശ്വസനീയമായ സാഹസിക യാത്രയുടെ രണ്ടാം ഭാഗം മുഴുവൻ പതിപ്പ്",
        "المغامرات المذهلة للرحلة الطويلة الجزء الثاني النسخة الكاملة",
        "Up",
        "The Extraordinary Voyages of the Harbour Steamship Company and Everyone Who Ever Sailed Aboard It Through Winter",
    )

    private fun video(chat: Long, n: Int, title: String) = ShelfEntry.File(
        MediaItem(
            chatId = chat, messageId = n.toLong(), fileId = n, title = title, sizeBytes = 8_800_000, durationSec = 0,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "$title.mp4",
        ),
    )

    private fun home(font: Float, arabic: Boolean, rowCount: Int = 2, names: List<String> = long) {
        Translator.use(if (arabic) "ar" else Languages.ENGLISH)
        FormFactor.override(true)
        Motion.reduced = true
        val root = rule.activity.window.decorView.parent
        for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                root, method,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
            )
        }
        val rows = (0 until rowCount).map { row ->
            HomeRow.Chat(
                -5L - row, listOf("Weekend series", "Travel clips").getOrElse(row) { "Shelf $row" },
                names.mapIndexed { i, name -> video(-5L - row, row * 10 + i + 1, name) }, loaded = true,
            )
        }
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, font),
                LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        HomePane(
                            tileHint = TileOptionsHint(settings, L.browseHoldOrMenuHint),
                            rows = rows,
                            watch = SeriesWatch(point = { null }, finished = { false }),
                            art = emptyMap(),
                            chatTitle = { "A chat" },
                            start = 48.dp, end = 48.dp, bottom = 27.dp,
                            onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                            onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                            carouselOn = false,
                        )
                    }
                }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    private fun all(): List<SemanticsNode> = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()

    private fun strip(): SemanticsNode? = all().firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == TV_FOOT_STRIP }

    private fun SemanticsNode.inStrip(): Boolean = generateSequence(this) { it.parent }.any { it.config.getOrNull(SemanticsProperties.TestTag) == TV_FOOT_STRIP }

    private fun said(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }

    private fun overlaps(a: Rect, b: Rect) = a.right > b.left + 0.5f && b.right > a.left + 0.5f && a.bottom > b.top + 0.5f && b.bottom > a.top + 0.5f

    private fun checkFoot(step: String) {
        val nodes = all()
        val hints = nodes.filter { L.browseHoldOrMenuHint in said(it) }
        assertTrue("$step: the hint stands in the strip and nowhere else", hints.all { it.inStrip() })
        val strip = strip() ?: return
        val at = strip.boundsInRoot
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val (side, foot) = with(rule.density) { 48.dp.toPx() to 27.dp.toPx() }
        assertTrue("$step: strip $at inside the safe area of $screen", at.left >= side - 1 && at.right <= screen.right - side + 1 && at.bottom <= screen.bottom - foot + 1)
        // Nothing the remote is on lies under the pill; other cards may, behind the fade.
        for (node in nodes) {
            if (node.inStrip() || node.config.getOrNull(SemanticsProperties.Focused) != true) continue
            val box = node.boundsInRoot
            assertTrue("$step: strip $at lies over the focused ${said(node)} at $box", !overlaps(at, box))
        }
        // Beside the pill, down to the foot, there is only the page's ground: no card, no half name.
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val ground = pixels[2, pixels.height - 1]
        for (y in at.top.toInt() + 1 until pixels.height step 3) {
            for (x in 0 until pixels.width step 3) {
                if (x >= at.left - 1 && x <= at.right + 1 && y <= at.bottom + 1) continue
                assertEquals("$step: something shows beside the pill at $x,$y", ground, pixels[x, y])
            }
        }
    }

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/tv-foot-strip/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun travelTop() = rule.onAllNodes(hasText("Travel clips"), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.positionInRoot?.y

    private fun walk(name: String, font: Float, arabic: Boolean = false) {
        home(font, arabic)
        val forward = if (arabic) Key.DirectionLeft else Key.DirectionRight
        rule.waitUntil(5_000) { rule.waitForIdle(); all().any { L.browseHoldOrMenuHint in said(it) } }
        val second = travelTop()
        fun step(at: String) {
            checkFoot(at)
            shot("$name-$at")
        }
        step("0")
        press(forward)
        step("1")
        assertEquals("$name: the second row stays put as the strip changes", second, travelTop())
        press(Key.DirectionDown)
        step("2down")
        press(forward)
        step("3")
        press(forward)
        step("4")
        press(forward)
        step("5")
        press(Key.DirectionDown)
        step("6edit")
    }

    @Test fun `1080p`() = walk("1080-10-en", 1f)

    @Test fun `1080p large text`() = walk("1080-13-en", 1.3f)

    @Test fun `1080p Arabic`() = walk("1080-10-ar", 1f, arabic = true)

    @Test fun `1080p Arabic large text`() = walk("1080-13-ar", 1.3f, arabic = true)

    @Test @Config(qualifiers = P540) fun `540p`() = walk("540-10-en", 1f)

    @Test @Config(qualifiers = P540) fun `540p large text`() = walk("540-13-en", 1.3f)

    @Test @Config(qualifiers = P540) fun `540p Arabic`() = walk("540-10-ar", 1f, arabic = true)

    @Test @Config(qualifiers = P540) fun `540p Arabic large text`() = walk("540-13-ar", 1.3f, arabic = true)

    /** Silent strip, five rows: the rows run to the screen's foot, with no plain band under them. */
    private fun footReached() {
        runBlocking { repeat(TILE_OPTIONS_HINT_SHOWS) { settings.bumpHint(HintIds.TILE_OPTIONS) } }
        home(1f, arabic = false, rowCount = 5, names = listOf("Up", "Go", "On", "In"))
        press(Key.DirectionDown)
        assertEquals("nothing to say", null, strip())
        val image = rule.onRoot().captureToImage()
        val pixels = image.toPixelMap()
        val ground = pixels[2, image.height - 1]
        val x = with(rule.density) { 60.dp.roundToPx() }
        assertTrue("a plain band at the foot, under column $x", (1..8).any { pixels[x, image.height - it] != ground })
    }

    @Test fun `1080p rows reach the foot`() = footReached()

    @Test @Config(qualifiers = P540) fun `540p rows reach the foot`() = footReached()

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-notnight-xhdpi")
    fun `the pill's words are light on a light page`() {
        val app = SettingsStore(rule.activity)
        runBlocking { app.setThemeChoice(ThemeChoice.Light) }
        try {
            home(1f, arabic = false)
            val at = checkNotNull(strip()) { "no strip" }.boundsInRoot
            val image = rule.onRoot().captureToImage()
            val pixels = image.toPixelMap()
            assertTrue("a light page", pixels[2, image.height - 1].luminance() > 0.7f)
            val lightest = (at.top.toInt() + 4 until at.bottom.toInt() - 4).maxOf { y ->
                (at.left.toInt() + 4 until at.right.toInt() - 4).maxOf { x -> pixels[x, y].luminance() }
            }
            assertTrue("words readable on the black pill, lightest $lightest", lightest > 0.5f)
        } finally {
            runBlocking { app.setThemeChoice(ThemeChoice.Default) }
        }
    }

    @Test
    fun `the strip says a name only when the card had to cut it`() {
        runBlocking { repeat(TILE_OPTIONS_HINT_SHOWS) { settings.bumpHint(HintIds.TILE_OPTIONS) } }
        home(1f, arabic = false)
        val second = travelTop()
        fun named() = strip()?.let { node -> all().filter { it.inStrip() }.joinToString("") { said(it) } }.orEmpty()
        assertTrue("the long name in the strip", long[0] in named())
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        assertEquals("Up is whole on its card", null, strip())
        assertEquals(second, travelTop())
        press(Key.DirectionRight)
        assertEquals(long[3], named())
        assertEquals(second, travelTop())
    }
}

private const val P1080 = "w960dp-h540dp-land-television-night-xhdpi"
private const val P540 = "w960dp-h540dp-land-television-night-mdpi"
