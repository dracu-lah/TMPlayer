package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.ui.components.EqualWidthRow
import com.tmplayer.ui.components.FloatingBarIcon
import com.tmplayer.ui.components.FloatingChrome
import com.tmplayer.ui.components.PopoverAnchor
import com.tmplayer.ui.components.ToastFloor
import com.tmplayer.ui.components.rememberPopoverAnchor
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * A chat's floating chrome on the desktop, measured, not just looked at (user, 2026-12-06: the
 * search, star and sort buttons looked misaligned). The bar's three captioned buttons are one
 * width, one height and one centre line, with one gap between them, the bar's pill is centred in
 * the window with the same margin each side and its icons' centre line is the pill's; the top
 * chrome's Back, name pill and Info stand on one centre line, one height, 16 dp from the start
 * edge and the top. At the windows the desktop has (800 to 2560 dp wide), at density 1, 1.5 and 2,
 * font 1 and 1.3, left to right and right to left, searching or not, and with a chat title far
 * too long.
 *
 * Pictures: set TMPLAYER_SHOTS to a folder and every case is saved there.
 */
@OptIn(ExperimentalTestApi::class)
class ChatChromeAlignTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-chrome").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-chrome-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-chrome-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    private class Case(
        val widthDp: Int,
        val density: Float,
        val fontScale: Float,
        val rtl: Boolean,
        val searching: Boolean = false,
        val title: String = "Film Club",
        val favourite: Boolean = false,
        val filtered: Boolean = false,
    ) {
        val name get() = "${widthDp}dp-x$density-font$fontScale-${if (rtl) "rtl" else "ltr"}${if (searching) "-search" else ""}${if (title.length > 20) "-longtitle" else ""}${if (favourite) "-star" else ""}"
    }

    private fun chat(title: String) = ChatSummary(
        id = 2, title = title, miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, unreadCount = 0, isPinned = false,
    )

    private fun run(case: Case, check: ComposeUiTest.(Messages) -> Unit) {
        val heightDp = 600
        runDesktopComposeUiTest((case.widthDp * case.density).toInt(), (heightDp * case.density).toInt()) {
            var strings: Messages? = null
            setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(case.density, case.fontScale),
                ) {
                    TmMaterialTheme(dark = true) {
                      // Inside the theme: it provides the language's own layout direction.
                      CompositionLocalProvider(LocalLayoutDirection provides if (case.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        strings = LocalStrings.current
                        Surface(Modifier.fillMaxSize(), color = Tone.background) {
                            Box(Modifier.fillMaxSize()) {
                                ChatTopChrome(shell, chat(case.title))
                                Box(Modifier.align(Alignment.BottomCenter)) {
                                    val anchor: PopoverAnchor = rememberPopoverAnchor()
                                    ChatBar(
                                        state = shell,
                                        searching = case.searching,
                                        query = "",
                                        onQuery = {},
                                        onOpenSearch = {},
                                        onCloseSearch = {},
                                        onSearchDown = {},
                                        recent = emptyList(),
                                        onClearRecent = {},
                                        favourite = case.favourite,
                                        onToggleFavourite = {},
                                        onSort = {},
                                        sortAnchor = anchor,
                                        filtered = case.filtered,
                                    )
                                }
                            }
                        }
                      }
                    }
                }
            }
            waitForIdle()
            val shots = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() }
            if (shots != null) {
                File(shots).apply { mkdirs() }
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(shots, "chat-chrome-${case.name}.png"))
            }
            // TMPLAYER_SHOTS_ONLY: draw every case's picture and let a failed measure pass (before and after pictures).
            if (System.getenv("TMPLAYER_SHOTS_ONLY") != null) runCatching { check(strings!!) } else check(strings!!)
        }
    }

    private fun ComposeUiTest.bounds(matcher: androidx.compose.ui.test.SemanticsMatcher): Rect =
        onNode(matcher, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun same(what: String, tol: Float, values: List<Float>) {
        assertTrue("$what differ by ${values.max() - values.min()} px (> $tol): $values", values.max() - values.min() <= tol)
    }

    private fun ComposeUiTest.checkTop(case: Case, s: Messages) {
        val px = case.density
        val tol = if (case.density == 1.5f) 1f else 0.5f
        val window = Rect(0f, 0f, case.widthDp * px, 600 * px)
        val back = bounds(hasContentDescription(s.gridBackToChats))
        val info = bounds(hasContentDescription(s.chatsInfoAbout))
        val name = bounds(hasText(case.title))
        val who = "${case.name} top"
        same("$who: heights of Back and Info", tol, listOf(back.height, info.height))
        assertEquals("$who: Back is ${FloatingChrome.Button} dp", FloatingChrome.Button.value * px, back.height, tol)
        same("$who: centre lines of Back, name and Info", tol, listOf(back.center.y, name.center.y, info.center.y))
        // The start edge is the right one when mirrored, and the margin is the same 16 dp.
        val start = if (case.rtl) window.right - back.right else back.left
        assertEquals("$who: Back's distance from the start edge", 16f * px, start, tol)
        assertEquals("$who: Back's distance from the top", 16f * px, back.top, tol)
        // The name sits between Back and Info, in reading order, with the same gap each side.
        val (first, last) = if (case.rtl) info to back else back to info
        assertTrue("$who: Back, name and Info out of order: $back $name $info", if (case.rtl) back.left > name.left && name.left > info.left else back.right <= name.left && name.right <= info.left)
        val gapA = if (case.rtl) back.left - name.right else name.left - back.right
        val gapB = if (case.rtl) name.left - info.right else info.left - name.right
        assertTrue("$who: gaps $gapA and $gapB around the name pill (an ellipsis may fill it): ${first} ${last}", gapA >= 0 && gapB >= 0)
    }

    private fun ComposeUiTest.checkBar(case: Case, s: Messages) {
        val px = case.density
        val tol = if (case.density == 1.5f) 1f else 0.5f
        val window = Rect(0f, 0f, case.widthDp * px, 600 * px)
        val pill = bounds(hasTestTag(BAR_TAG))
        val who = "${case.name} bar"
        // The pill is centred, and 16 dp from the foot as the top chrome is from the top.
        assertEquals("$who: the pill's left margin against its right", pill.left, window.right - pill.right, tol * 2)
        assertEquals("$who: the pill's distance from the foot", 16f * px, window.bottom - pill.bottom, tol)
        assertEquals("$who: the pill's height", FloatingChrome.LabelledBar.value * px, pill.height, tol)
        assertTrue("$who: toasts stand above the pill (floor ${ToastFloor.px} px, pill ${pill.height} px)", ToastFloor.px >= pill.height.toInt())
        if (case.searching) return
        val search = bounds(hasContentDescription(s.gridSearchThisChat))
        val star = bounds(hasContentDescription(if (case.favourite) s.browseRemoveFavourite else s.browseAddFavourite))
        val sort = bounds(hasContentDescription(if (case.filtered) s.gridFilterOn else s.gridSort))
        val buttons = if (case.rtl) listOf(sort, star, search) else listOf(search, star, sort)
        same("$who: widths of Search, star and Sort", tol, buttons.map { it.width })
        same("$who: heights of Search, star and Sort", tol, buttons.map { it.height })
        same("$who: centre lines of Search, star and Sort", tol, buttons.map { it.center.y })
        assertEquals("$who: the buttons' centre line is the pill's", pill.center.y, search.center.y, tol)
        val gaps = buttons.zipWithNext { a, b -> b.left - a.right }
        same("$who: gaps between the buttons $gaps", tol, gaps)
        assertEquals("$who: a gap is ${FloatingChrome.DesktopBarGap}", FloatingChrome.DesktopBarGap.value * px, gaps.first(), tol)
        // The buttons sit as far from the pill's ends as from its top and bottom.
        val room = (FloatingChrome.LabelledBar - FloatingChrome.LabelledIcon).value / 2 * px
        assertEquals("$who: the first button's distance from the pill's end", room, buttons.first().left - pill.left, tol)
        assertEquals("$who: the last button's distance from the pill's end", room, pill.right - buttons.last().right, tol)
        // So the three centres (what the eye reads) are evenly spaced: the same step across the bar.
        val centres = buttons.map { it.center.x }
        same("$who: steps between the icons' centres ${centres.zipWithNext { a, b -> b - a }}", tol, centres.zipWithNext { a, b -> b - a })
    }

    private val cases = buildList {
        for (width in listOf(800, 1280, 1920, 2560)) for (density in listOf(1f, 1.5f, 2f)) for (rtl in listOf(false, true)) for (font in listOf(1f, 1.3f)) {
            add(Case(width, density, font, rtl))
        }
    }

    @Test
    fun `the bar's three buttons and the top chrome stand level and even at every window`() {
        for (case in cases) run(case) { s ->
            checkTop(case, s)
            checkBar(case, s)
        }
    }

    @Test
    fun `a starred chat and a filtered sort keep the same lines`() {
        for (rtl in listOf(false, true)) run(Case(1280, 1f, 1f, rtl, favourite = true, filtered = true)) { s ->
            checkTop(Case(1280, 1f, 1f, rtl, favourite = true, filtered = true), s)
            checkBar(Case(1280, 1f, 1f, rtl, favourite = true, filtered = true), s)
        }
    }

    @Test
    fun `a title far too long is cut, and the top chrome keeps its lines at the narrowest window`() {
        val long = "A chat with a name that is much too long to fit in any window the desktop has ever been opened at, truly"
        for (rtl in listOf(false, true)) for (font in listOf(1f, 1.3f)) {
            val case = Case(800, 1f, font, rtl, title = long)
            run(case) { s ->
                checkTop(case, s)
                checkBar(case, s)
                // Info never leaves the window, however long the name.
                val info = bounds(hasContentDescription(s.chatsInfoAbout))
                assertTrue("Info ${info} leaves the window", info.left >= 0f && info.right <= 800f)
            }
        }
    }

    @Test
    fun `searching, the field's pill is centred and keeps the foot's margin at the narrowest window`() {
        for (width in listOf(800, 1280)) for (rtl in listOf(false, true)) {
            val case = Case(width, 1f, 1f, rtl, searching = true)
            run(case) { s -> checkBar(case, s) }
        }
    }

    @Test
    fun `captions of any length and a large font still give three equal buttons with equal gaps`() {
        // The longest words the 22 languages have (Russian, French, a made-up long one), at font 2.
        val captions = listOf("В избранном", "Rechercher", "Sortierreihenfolge ändern")
        for (rtl in listOf(false, true)) for (font in listOf(1f, 1.3f, 2f)) {
            runDesktopComposeUiTest(900, 300) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                        TmMaterialTheme(dark = true) {
                            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                                Box(Modifier.fillMaxSize()) {
                                    Box(Modifier.align(Alignment.Center)) {
                                        EqualWidthRow(FloatingChrome.DesktopBarGap) {
                                            captions.forEachIndexed { at, caption ->
                                                FloatingBarIcon(TmIcons.Search, "button $at", onClick = {}, caption = caption, slotWidth = FloatingChrome.DesktopSlot)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                val boxes = captions.indices.map { bounds(hasContentDescription("button $it")) }
                val ordered = if (rtl) boxes.reversed() else boxes
                same("rtl=$rtl font=$font widths", 0.5f, boxes.map { it.width })
                same("rtl=$rtl font=$font centre lines", 0.5f, boxes.map { it.center.y })
                same("rtl=$rtl font=$font gaps", 0.5f, ordered.zipWithNext { a, b -> b.left - a.right })
                assertTrue("every button keeps at least the desktop slot", boxes.all { it.width >= FloatingChrome.DesktopSlot.value - 0.5f })
            }
        }
    }

    private companion object {
        const val BAR_TAG = "chat-bar"
    }
}
