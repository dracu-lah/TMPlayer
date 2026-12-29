package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.online.TrailerIcon
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.displayFamily
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The one row of every page but a television's: Play, Download, Trailer, Watch later, Watched, More (DR-1). */
class OneActionRowTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        Motion.reduced = true
    }

    @After
    fun tearDown() {
        Motion.reduced = false
    }

    /** [width] is the row's own, a page less its margins. */
    private data class Case(
        val width: Int,
        val scale: Float,
        val lang: String = "en",
        val spread: Boolean = true,
        val trailer: Boolean? = true,
        val state: Int = 0,
        val large: Boolean = false,
        /** A paused download: Resume in Download's place, Cancel beside it. */
        val held: Boolean = false,
    ) {
        val rtl get() = lang == "ar" || lang == "fa"
    }

    private var case by mutableStateOf(Case(361, 1f))

    private fun show() {
        compose.setContent {
            key(case) {
                val s = Translator.load(case.lang)
                val c = case
                CompositionLocalProvider(LocalDensity provides Density(1f, c.scale)) {
                    TmMaterialTheme(dark = true) {
                        // Inside the theme, which sets the app's own language and direction.
                        CompositionLocalProvider(
                            LocalStrings provides s,
                            LocalLayoutDirection provides if (c.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                        ) {
                            OwnFont {
                                fun row(action: DetailAction, label: String) = DetailRow(action, label, TmIcons.Play, onSelect = {})
                                val label = listOf(s.commonResume, s.browsePlayAgain, s.commonPlay)[c.state]
                                val moreFocus = remember { FocusRequester() }
                                Box(Modifier.background(Tone.background).padding(8.dp).testTag("page")) {
                                    Box(Modifier.width(c.width.dp).testTag("row")) {
                                        OneActionRow(
                                            playLabel = label,
                                            playShort = if (c.state == 0) s.commonResume else s.commonPlay,
                                            download = if (c.held) {
                                                DetailRow(DetailAction.ResumeDownload, s.commonResume, TmIcons.Download, onSelect = {})
                                            } else {
                                                DetailRow(DetailAction.Download, s.gridDownload, TmIcons.Download, onSelect = {})
                                            },
                                            cancel = DetailRow(DetailAction.CancelDownload, s.gridCancelPaused, TmIcons.Close, onSelect = {}).takeIf { c.held },
                                            trailer = c.trailer?.let { there ->
                                                DetailRow(DetailAction.Play, s.metadataTrailer, TrailerIcon, onSelect = {}, placeholder = !there)
                                            },
                                            watchLater = row(DetailAction.AddWatchLater, s.detailWatchLaterAdd).copy(icon = TmIcons.Bookmark),
                                            watched = row(DetailAction.MarkWatched, s.gridMarkWatched).copy(icon = TmIcons.Check),
                                            moreAlways = true,
                                            moreFocus = moreFocus,
                                            onDropped = {},
                                            onMore = {},
                                            spread = c.spread,
                                            align = if (c.spread) Alignment.CenterHorizontally else Alignment.Start,
                                            height = if (c.large) HERO_LARGE_HEIGHT else HERO_COMPACT_HEIGHT,
                                        ) { modifier, words ->
                                            HeroPill(
                                                label = words,
                                                icon = TmIcons.Play,
                                                onClick = {},
                                                modifier = modifier.then(if (words.isEmpty()) Modifier.semantics { contentDescription = label } else Modifier),
                                                compact = !c.large,
                                                large = c.large,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** The app's bundled font for every word: the system's own is wider on some machines, and the row then drops a button. */
    @Composable
    private fun OwnFont(content: @Composable () -> Unit) {
        val own = displayFamily()
        val type = MaterialTheme.typography
        MaterialTheme(
            typography = type.copy(
                titleSmall = type.titleSmall.copy(fontFamily = own),
                labelLarge = type.labelLarge.copy(fontFamily = own),
            ),
            content = content,
        )
    }

    private val keys = listOf<Any>(DetailAction.Download, CANCEL_BESIDE, "trailer", DetailAction.AddWatchLater, DetailAction.MarkWatched, "more-overflow")

    /** The row of a video with nothing on the download queue. */
    private val six = keys - CANCEL_BESIDE

    private fun bounds(tag: String): Rect? = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().singleOrNull()?.boundsInRoot

    /** Holds the row to its rules and returns which buttons stand in it. */
    private fun check(): List<Any> {
        compose.waitForIdle()
        if (case.spread && case.width < PHONE_ROW_BELOW.value) return checkPhone()
        val what = case.toString()
        val row = bounds("row")!!
        val play = bounds(PLAY_PILL_TAG)!!
        val shown = keys.mapNotNull { k -> bounds(PRIORITY_ACTION_TAG_PREFIX + k)?.let { k to it } }
        val all = listOf(play) + shown.map { it.second }
        val read = if (case.rtl) all.sortedByDescending { it.left } else all.sortedBy { it.left }
        assertEquals("$what order", all, read)
        all.forEach {
            assertEquals("$what height", play.height, it.height, 1f)
            assertEquals("$what top", play.top, it.top, 1f)
            assertTrue("$what touch size $it", it.width >= 48f && it.height >= 48f)
            assertTrue("$what inside $it in $row", it.left >= row.left - 1f && it.right <= row.right + 1f)
        }
        val gaps = read.zipWithNext().map { (a, b) -> if (case.rtl) a.left - b.right else b.left - a.right }
        // A held place has no tag, so the gap across it is two gaps and the place.
        val step = gaps.minOrNull()!!
        val held = if (case.trailer == false) listOf(2 * step + play.height) else emptyList()
        assertEquals("$what equal gaps $gaps", held, gaps.filter { it > step + 1f }.map { it })
        checkPlayWords(what)
        return checkKept(what, shown.map { it.first })
    }

    /** A phone's rows: Play and Download with words, side by side or stacked, then the rest under them. */
    private fun checkPhone(): List<Any> {
        val what = case.toString()
        val row = bounds("row")!!
        val play = bounds(PLAY_PILL_TAG)!!
        val shown = keys.mapNotNull { k -> bounds(PRIORITY_ACTION_TAG_PREFIX + k)?.let { k to it } }
        val download = shown.first { it.first == DetailAction.Download }.second
        val beside = kotlin.math.abs(download.top - play.top) <= 1f
        if (beside) {
            assertEquals("$what equal halves", play.width, download.width, 1f)
            assertEquals("$what equal height", play.height, download.height, 1f)
            assertTrue("$what reading order", if (case.rtl) download.right < play.left else play.right < download.left)
        } else {
            assertEquals("$what Play full width", row.width, play.width, 1f)
            assertEquals("$what Download full width", row.width, download.width, 1f)
            assertTrue("$what Download under Play", download.top >= play.bottom)
        }
        (shown.map { it.second } + play).forEach {
            assertTrue("$what touch size $it", it.width >= 48f && it.height >= 48f)
            assertTrue("$what inside $it in $row", it.left >= row.left - 1f && it.right <= row.right + 1f)
        }
        val rounds = shown.filter { it.first != DetailAction.Download }.map { it.second }
        rounds.forEach {
            assertEquals("$what one second row", rounds.first().top, it.top, 1f)
            assertTrue("$what second row below", it.top >= maxOf(play.bottom, download.bottom))
        }
        assertEquals("$what order", rounds, rounds.sortedBy { if (case.rtl) -it.left else it.left })
        checkPlayWords(what)
        val words = compose.onAllNodes(
            hasAnyAncestor(hasTestTag(PRIORITY_ACTION_TAG_PREFIX + DetailAction.Download)) and
                androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().single()
        val layouts = mutableListOf<TextLayoutResult>()
        words.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val text = layouts.single()
        assertTrue("$what Download's word whole: ${text.layoutInput.text}", !text.isLineEllipsized(text.lineCount - 1) && (!beside || text.lineCount == 1))
        return checkKept(what, shown.map { it.first })
    }

    private fun checkPlayWords(what: String) {
        val words = compose.onAllNodes(
            hasAnyAncestor(hasTestTag(PLAY_PILL_TAG)) and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().single()
        val layouts = mutableListOf<TextLayoutResult>()
        words.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val text = layouts.single()
        assertTrue("$what Play's words whole: ${text.layoutInput.text}", text.layoutInput.text.isEmpty() || (!text.isLineEllipsized(0) && !text.didOverflowWidth))
    }

    private fun checkKept(what: String, kept: List<Any>): List<Any> {
        assertTrue("$what keeps Download and More: $kept", DetailAction.Download in kept && "more-overflow" in kept)
        if (case.trailer == true) assertTrue("$what keeps Trailer: $kept", "trailer" in kept)
        assertTrue("$what drops Watched first: $kept", DetailAction.MarkWatched !in kept || DetailAction.AddWatchLater in kept)
        return kept
    }

    @Test
    fun `all six stand in order where there is room, and no trailer leaves no gap`() {
        show()
        assertEquals(six, check())
        case = Case(361, 1f, trailer = null)
        assertEquals(six - "trailer", check())
        // A trailer on its way holds its place.
        case = Case(361, 1f, trailer = false)
        check()
        case = Case(800, 1f, spread = false)
        assertEquals(six, check())
        case = Case(700, 1f, spread = false, large = true)
        assertEquals(six, check())
    }

    @Test
    fun `every language keeps one row at 320, 360 and 393 dp and large fonts`() {
        show()
        for (lang in LANGUAGES) for (width in listOf(288, 328, 361)) for (scale in listOf(1f, 1.3f, 2f)) for (state in 0..2) {
            case = Case(width, scale, lang, state = state)
            check()
        }
    }

    @Test
    fun `every language keeps one row on a phone on its side and a wide window`() {
        show()
        for (lang in LANGUAGES) for (width in listOf(360, 520, 780)) for (scale in listOf(1f, 2f)) {
            case = Case(width, scale, lang, spread = false)
            check()
            case = Case(width, scale, lang, spread = false, large = true)
            check()
        }
    }

    @Test
    fun pictures() {
        show()
        val dir = java.io.File("../design/detail-row-2026-12-24").also { it.mkdirs() }
        val shots = listOf(
            "phone-393-en" to Case(361, 1f),
            "phone-360-font1.3-de" to Case(328, 1.3f, "de"),
            "phone-320-font2.0-ml" to Case(288, 2f, "ml"),
            "phone-320-en" to Case(288, 1f, state = 1),
            "phone-393-ar-rtl" to Case(361, 1f, "ar"),
            "phone-sideways-780-en" to Case(780, 1f, spread = false),
            "phone-sideways-780-font2.0-de" to Case(780, 2f, "de", spread = false),
            "desktop-700-en" to Case(700, 1f, spread = false, large = true),
            "desktop-520-fr" to Case(520, 1f, "fr", spread = false, large = true),
            "desktop-1000-de" to Case(1000, 1f, "de", spread = false, large = true),
            "desktop-1000-ar-rtl" to Case(1000, 1f, "ar", spread = false, large = true),
            "tablet-768-de" to Case(768, 1f, "de"),
            "tablet-768-font2.0-ar-rtl" to Case(768, 2f, "ar"),
        )
        for ((name, shot) in shots) {
            case = shot
            compose.waitForIdle()
            val bitmap = compose.onNodeWithTag("page").captureToImage().asSkiaBitmap()
            val data = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!
            java.io.File(dir, "$name.png").writeBytes(data.bytes)
        }
    }

    private companion object {
        val LANGUAGES = listOf("en", "ar", "bn", "cs", "de", "es-419", "fa", "fr", "hi", "id", "it", "ja", "ko", "ml", "pl", "pt-BR", "ru", "tr", "uk", "vi", "zh-CN", "zh-TW")
    }

    @Test
    fun `a paused download keeps Resume and Cancel in the row at every width, and nothing is cut`() {
        case = Case(361, 1f, held = true)
        show()
        for (lang in listOf("en", "de", "ar")) for (scale in listOf(1f, 1.3f, 2f)) {
            for (width in listOf(288, 361, 700, 1100)) {
                case = Case(width, scale, lang, spread = width < 600, held = true)
                val shown = check()
                assertTrue("$case has Resume: $shown", DetailAction.Download in shown)
                assertTrue("$case has Cancel: $shown", CANCEL_BESIDE in shown)
            }
        }
    }
}
