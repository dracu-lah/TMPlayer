package com.tmplayer.ui.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ThemeChoice
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.TvChoiceRow
import com.tmplayer.ui.theme.FocusContrast
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.contrastRatio
import com.tmplayer.ui.theme.floatingSurface
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.tv.material3.Text as TvText
import com.tmplayer.data.Profile
import com.tmplayer.ui.components.TmButton
import kotlin.math.abs
import com.tmplayer.ui.browse.TouchNav
import com.tmplayer.ui.browse.TvTopBar
import com.tmplayer.ui.browse.TvBarTab
import com.tmplayer.ui.browse.VideoTile

/**
 * The television's Appearance page with the remote on a row, in Light, Dark and Pure black, with and
 * without High contrast focus: the frames in `build/device-test/review/`, and (WP-06) a pixel read
 * of the focused row's top edge: ONE indicator (user, 2026-11-25), the fill alone
 * ([com.tmplayer.ui.theme.Tone.focusFill]) and with High contrast focus the fill and the ring in
 * [com.tmplayer.ui.theme.focusRingColor]; a row the remote is not on has neither. The rows draw the shared
 * [com.tmplayer.ui.theme.focusRingOnTv] (the Row role of `FocusRole`); the picker line is read back
 * through in [TvFocusRenderTest]. Its own class: a Settings page left in the process throws the
 * focus requests of the next test off.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvFocusSettingsRenderTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private enum class Page(val choice: ThemeChoice, val black: Boolean) {
        Light(ThemeChoice.Light, false),
        Dark(ThemeChoice.Dark, false),
        Black(ThemeChoice.Dark, true),
    }

    /** The ring's colour as the theme on screen draws it, read from inside the composition. */
    private var ringColour: Color = Color.Unspecified
    private var fillColour: Color = Color.Unspecified

    /**
     * The television's Appearance page with the remote on a row (its landing row, then one down):
     * the frame, and the ring read back from its pixels.
     */
    private fun shoot(page: Page, high: Boolean) {
        FormFactor.override(true)
        runBlocking {
            settings.setThemeChoice(page.choice)
            settings.setPureBlack(page.black)
            settings.setHighContrastFocus(high)
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
                val ring = com.tmplayer.ui.theme.focusRingColor()
                val fill = Tone.focusFill
                androidx.compose.runtime.SideEffect { ringColour = ring; fillColour = fill }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    com.tmplayer.ui.settings.SettingsScreen(
                        chats = emptyList(),
                        onLoggedOut = {},
                        initialPage = com.tmplayer.ui.settings.SettingsPage.Appearance,
                        accountFolders = emptyList(),
                    )
                }
            }
        }
        idle(1_000)
        // Set once the page is up, as AppearanceRenderTest does: set before, the page's own start-up
        // read the defaults.
        runBlocking {
            settings.setThemeChoice(page.choice)
            settings.setPureBlack(page.black)
            settings.setHighContrastFocus(high)
        }
        repeat(10) { Thread.sleep(100); idle(200) }
        // Moved from AppearanceRenderTest: the accent swatches are named for a screen reader.
        val described = descriptionsOf(activity)
        assertTrue("the swatches are named for a screen reader", described.containsAll(listOf("Telegram blue", "Monochrome")))
        windowForRemote(activity)
        for (n in 1..2) {
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
            idle(500)
        }
        // On to a whole row when the two presses landed on a swatch or a chip: the ring is read on a row.
        var presses = 0
        while (rowsOf(activity).none { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true } && presses++ < 6) {
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
            idle(500)
        }
        val frame = capture(activity)
        save("focus-tv-${page.name.lowercase()}-${if (high) "high" else "standard"}-settings.png", frame)
        assertRing(activity, frame, "${page.name} ${if (high) "high contrast" else "standard"}", high)
    }

    /** Every semantics node under [node], the node itself first. */
    private fun walk(node: androidx.compose.ui.semantics.SemanticsNode, out: MutableList<androidx.compose.ui.semantics.SemanticsNode>) {
        out += node
        node.children.forEach { walk(it, out) }
    }

    /** Every content description on the page, from the semantics of the activity's compositions. */
    private fun descriptionsOf(activity: ComponentActivity): List<String> {
        val roots = mutableListOf<androidx.compose.ui.platform.ViewRootForTest>()
        fun find(v: android.view.View) {
            if (v is androidx.compose.ui.platform.ViewRootForTest) roots += v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))
        }
        find(activity.window.decorView)
        val all = mutableListOf<androidx.compose.ui.semantics.SemanticsNode>()
        roots.forEach { walk(it.semanticsOwner.unmergedRootSemanticsNode, all) }
        return all.mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) }.flatten()
    }

    private fun rowsOf(activity: ComponentActivity): List<androidx.compose.ui.semantics.SemanticsNode> {
        val roots = mutableListOf<androidx.compose.ui.platform.ViewRootForTest>()
        fun find(v: android.view.View) {
            if (v is androidx.compose.ui.platform.ViewRootForTest) roots += v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))
        }
        find(activity.window.decorView)
        val all = mutableListOf<androidx.compose.ui.semantics.SemanticsNode>()
        roots.forEach { walk(it.semanticsOwner.rootSemanticsNode, all) }
        // Whole rows: wide enough to be a row, tall enough to be one and not a swatch or a chip.
        return all.filter { n ->
            n.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused) &&
                n.boundsInWindow.width > 400f && n.boundsInWindow.height > 80f
        }
    }

    /** [colour] on the row's top edge: a pixel of it in the first 14 px of the middle column. */
    private fun colourOnTopEdge(frame: Bitmap, bounds: androidx.compose.ui.geometry.Rect, colour: Color): Boolean {
        val x = bounds.center.x.toInt().coerceIn(0, frame.width - 1)
        return (0 until 14).any { dy ->
            val y = (bounds.top.toInt() + dy).coerceIn(0, frame.height - 1)
            val c = Color(frame.getPixel(x, y))
            kotlin.math.abs(c.red - colour.red) < 0.02f && kotlin.math.abs(c.green - colour.green) < 0.02f && kotlin.math.abs(c.blue - colour.blue) < 0.02f
        }
    }

    private fun assertRing(activity: ComponentActivity, frame: Bitmap, what: String, high: Boolean) {
        val rows = rowsOf(activity)
        val focused = rows.filter { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        val others = rows.filter { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) != true }
        assertTrue("$what: one row has the remote", focused.isNotEmpty())
        assertTrue("$what: the focused row is filled ($fillColour)", focused.any { colourOnTopEdge(frame, it.boundsInWindow, fillColour) })
        // The ring is drawn only when the viewer asked for High contrast focus; in daylight the ring colour is the fill's own.
        if (high) {
            assertTrue("$what: the focused row draws the ring ($ringColour)", focused.any { colourOnTopEdge(frame, it.boundsInWindow, ringColour) })
        } else if (ringColour != fillColour) {
            assertTrue("$what: the focused row is the fill alone, no ring ($ringColour)", focused.none { colourOnTopEdge(frame, it.boundsInWindow, ringColour) })
        }
        assertTrue("$what: a row the remote is not on has no ring or fill", others.isNotEmpty() && others.none { colourOnTopEdge(frame, it.boundsInWindow, ringColour) || colourOnTopEdge(frame, it.boundsInWindow, fillColour) })
    }

    /** A window the remote works in: out of touch mode and holding focus, as on a television. */
    private fun windowForRemote(activity: ComponentActivity) {
        val viewRoot = activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        idle(300)
    }

    private fun capture(activity: ComponentActivity): Bitmap {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        return bitmap
    }

    private fun idle(ms: Long) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        var left = ms
        while (left > 0) {
            val step = minOf(left, 20L)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(step))
            left -= step
        }
    }

    private fun save(name: String, bitmap: Bitmap) {
        val dirs = listOfNotNull(
            File("../build/device-test/review").absoluteFile,
            System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File),
        )
        for (dir in dirs) {
            val file = dir.apply { mkdirs() }.resolve(name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(file.length() > 0)
        }
    }

    @Test
    fun lightStandard() = shoot(Page.Light, high = false)

    @Test
    fun lightHigh() = shoot(Page.Light, high = true)

    @Test
    fun darkStandard() = shoot(Page.Dark, high = false)

    @Test
    fun darkHigh() = shoot(Page.Dark, high = true)

    @Test
    fun blackStandard() = shoot(Page.Black, high = false)

    @Test
    fun blackHigh() = shoot(Page.Black, high = true)

    // Moved from TvOneIndicatorRenderTest: same tests, same assertions.
    /**
     * One focus indicator per control on a television (user, 2026-11-25: a filled pill with a second
     * thin ring a few pixels outside it, and thick borders everywhere). For the top bar's Home tab, a
     * choice row, a button and a tile, in the Dark and the Light theme, at 960 x 540 px (mdpi) and at
     * 1080p (xhdpi), the frame is read down a vertical line through the control's top edge at rest and
     * focused: the focus adds exactly one band of colour (a fill for a pill, a row or a button; a ring
     * of 2 dp at most for a tile that has no fill), never a fill and a ring, and never a gap ring.
     * With High contrast focus on, the viewer asked for the loud look and more than one band is right.
     *
     * Frames are written to `build/device-test/review/tv-focus-<label>-<scene>-<width>.png`; the label is the
     * `TVFOCUS_LABEL` environment variable (default "after"), so the same test run on an older tree writes
     * the "before" pictures (`design/tv-focus/`).
     */

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val density get() = rule.activity.resources.displayMetrics.density

    private val rects = mutableMapOf<String, Rect>()

    private val requesters = mapOf(
        "park" to FocusRequester(),
        "tab" to FocusRequester(),
        "row" to FocusRequester(),
        "button" to FocusRequester(),
        "tile" to FocusRequester(),

    )

    private fun Modifier.target(tag: String) =
        onGloballyPositioned { rects[tag] = it.boundsInRoot() }.focusRequester(requesters.getValue(tag))

    private fun scene(choice: ThemeChoice, high: Boolean) {
        FormFactor.override(true)
        Motion.reduced = true
        runBlocking { settings.setThemeChoice(choice); settings.setHighContrastFocus(high) }
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
            profile = Profile(id = "a", folder = null, name = "Maya Lee"),
        )
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background)) {
                    TvTopBar(
                        nav = nav, current = TvBarTab.Home, inProfile = false, searchOpen = false,
                        onHome = {}, onChats = {}, onSearch = {}, onRefresh = null,
                        currentFocus = requesters.getValue("tab"), contentFocus = FocusRequester(), overArt = false,
                                    )
                    Row(Modifier.padding(horizontal = 48.dp, vertical = 24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Column(Modifier.width(360.dp).floatingSurface().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TvChoiceRow("English", selected = true, onClick = {})
                            TvChoiceRow("French", selected = false, modifier = Modifier.target("row"), onClick = {})
                            TmButton(onClick = {}, modifier = Modifier.target("button")) { TvText("Save") }
                        }
                        VideoTile(
                            title = "A tile",
                            onClick = {},
                            modifier = Modifier.width(220.dp).target("tile"),
                        ) { Box(Modifier.fillMaxSize().background(Color(0xFF10141F))) }
                        Box(Modifier.size(24.dp).target("park").focusable())
                    }
                }
            }
        }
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
        // The Home tab's own rect (the bar gives it no tag): the merged node named Home.
        rects["tab"] = rule.onNode(hasText("Home") and hasClickAction()).fetchSemanticsNode().boundsInRoot
    }

    private fun frame(): Bitmap {
        rule.waitForIdle()
        return rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun tvOneIndicatorRenderSave(bitmap: Bitmap, scene: String) {
        val label = System.getenv("TVFOCUS_LABEL") ?: "after"
        val width = rule.activity.resources.displayMetrics.widthPixels
        val file = File("../build/device-test/review/tv-focus-$label-$scene-$width.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun close(a: Int, b: Int, tolerance: Int = 12): Boolean =
        abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)) <= tolerance &&
            abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) <= tolerance &&
            abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)) <= tolerance

    /** The bands of colour down a vertical line: runs of at least 2 px (an anti-aliased pixel is not a band). */
    private fun bands(bitmap: Bitmap, x: Int, y0: Int, y1: Int, minRun: Int = 2): List<Pair<Int, Int>> {
        val runs = mutableListOf<Pair<Int, Int>>() // colour to length
        for (y in y0.coerceAtLeast(0)..y1.coerceAtMost(bitmap.height - 1)) {
            val c = bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), y)
            val last = runs.lastOrNull()
            if (last != null && close(last.first, c)) runs[runs.lastIndex] = last.first to last.second + 1 else runs += c to 1
        }
        return runs.filter { it.second >= minRun }.fold(mutableListOf()) { acc, r ->
            if (acc.isNotEmpty() && close(acc.last().first, r.first)) acc[acc.lastIndex] = acc.last().first to acc.last().second + r.second else acc += r
            acc
        }
    }

    /**
     * What focus on [tag] adds, as the bands down [dx] dp in from the control's left edge over the
     * band from 10 dp above its top edge to 14 dp below it: the focused frame's bands against the
     * rest frame's.
     */
    private fun added(tag: String, dx: Float, above: Float, scene: String, fromRight: Boolean = false): Pair<Int, List<Pair<Int, Int>>> {
        requesters.getValue("park").requestFocus()
        val rest = frame()
        requesters.getValue(tag).requestFocus()
        val focused = frame()
        tvOneIndicatorRenderSave(focused, "$scene-$tag")
        val r = rects.getValue(tag)
        val x = (if (fromRight) r.right - dx * density else r.left + dx * density).toInt()
        val y0 = (r.top - above * density).toInt()
        val y1 = (r.top + 14 * density).toInt()
        // At mdpi a 2 dp ring is 2 px, and where it lands between two pixel rows it is two blended
        // pixels: a run of one is a band there. A gap ring would still add whole bands.
        val minRun = if (density < 1.5f && tag == "tile") 1 else 2
        val before = bands(rest, x, y0, y1, minRun)
        val after = bands(focused, x, y0, y1, minRun)
        assertTrue("$tag: the focus draws something ($scene)", after != before)
        return (after.size - before.size) to after
    }

    private fun check(choice: ThemeChoice, high: Boolean, label: String) {
        scene(choice, high)
        tvOneIndicatorRenderSave(frame(), "$label-rest")
        // From a few dp over the control's edge inwards: a pill, a row and a button are the page and
        // then the fill (2 bands, a ring on top of the fill would be a third); a tile has no fill, so
        // it is the page, one ring, then the art (3 bands). High contrast focus is the loud look the
        // viewer asked for: it only has to draw something more than the plain look.
        val spots = listOf(
            Spot("tab", 9f, 2f, false, 2),
            Spot("row", 20f, 3f, true, 2),
            Spot("button", 14f, 3f, false, 2),
            Spot("tile", 30f, 8f, false, 3),
        )
        for (spot in spots) {
            val (extra, after) = added(spot.tag, spot.dx, spot.above, label, spot.fromRight)
            if (high) {
                assertTrue("${spot.tag} $label: High contrast draws its focus: $after", after.size >= spot.bands && extra >= 0)
            } else {
                assertTrue("${spot.tag} $label: one indicator, wanted ${spot.bands} bands from the page in, got ${after.size}: $after", after.size in spot.bands..(spot.bands + if (density < 1.5f && spot.tag == "tile") 2 else 0))
            }
        }
        if (!high) {
            // A tile's ring is 2 dp: its band is no thicker than 2 dp and a pixel or two of anti-aliasing.
            val (_, after) = added("tile", 30f, 8f, label)
            val ring = after.drop(1).dropLast(1).sumOf { it.second }
            assertTrue("the tile's ring is thin: $after at density $density", ring <= (2 * density).toInt() + 2)
        }
    }

    private class Spot(val tag: String, val dx: Float, val above: Float, val fromRight: Boolean, val bands: Int)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun darkAt1080p() = check(ThemeChoice.Dark, high = false, label = "dark")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-notnight-xhdpi")
    fun lightAt1080p() = check(ThemeChoice.Light, high = false, label = "light")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun darkAt960x540() = check(ThemeChoice.Dark, high = false, label = "dark")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun highContrastAddsItsBands() = check(ThemeChoice.Dark, high = true, label = "high")
}
