package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Messages
import com.tmplayer.i18n.Translator
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The upright phone's rows: Play and Download's icon, then Watch later, Watched and More under them (PD-1, B8-2). */
class UprightDetailRowTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        Motion.reduced = true
        OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = null
        Translator.use(Languages.ENGLISH)
    }

    private val item = MediaItem(
        chatId = 7L, messageId = 90L, fileId = 90, title = "Harbour.Notes.2024.1080p.mkv", sizeBytes = 1_100_000_000L,
        durationSec = 5_000, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_700_000_000, fileName = "Harbour.Notes.2024.1080p.mkv",
    )
    private val half = WatchPoint(positionMs = 39 * 60_000L, durationMs = 70 * 60_000L)

    private fun rows(s: Messages, resumed: Boolean, finished: Boolean = false, saveable: Boolean = true): List<DetailRow> = buildList {
        fun row(action: DetailAction, label: String) {
            val icon = when (action) {
                DetailAction.Download -> TmIcons.Download
                DetailAction.AddWatchLater -> TmIcons.Clock
                DetailAction.MarkWatched -> TmIcons.Check
                else -> TmIcons.Play
            }
            add(DetailRow(action, label, icon, onSelect = {}))
        }
        row(if (resumed) DetailAction.Resume else DetailAction.Play, if (resumed) s.commonResume else if (finished) s.browsePlayAgain else s.commonPlay)
        if (saveable) row(DetailAction.Download, s.gridDownload)
        row(DetailAction.AddWatchLater, s.detailWatchLaterAdd)
        row(DetailAction.MarkWatched, s.gridMarkWatched)
        row(DetailAction.Share, s.commonShare)
        row(DetailAction.AddToList, s.listsAddTo)
    }

    private fun tag(key: Any) = PRIORITY_ACTION_TAG_PREFIX + key
    private val roundKeys = listOf<Any>(DetailAction.AddWatchLater, DetailAction.MarkWatched, "more-overflow")

    private data class Case(val width: Int, val scale: Float, val tag: String = "en", val rtl: Boolean = false, val resumed: Boolean = true, val finished: Boolean = false, val saveable: Boolean = true)

    private var case by mutableStateOf(Case(393, 1f))

    private fun show(series: Boolean = false) {
        val episodes = (1..3).map { item.copy(messageId = 300L + it, fileId = 300 + it, title = "Harbour.Notes.S01E0$it.mkv", fileName = "Harbour.Notes.S01E0$it.mkv") }
        val show = SeriesShelf.arrange(episodes).filterIsInstance<ShelfEntry.Show>().single().series
        compose.setContent {
            key(case) {
                val s = Translator.load(case.tag)
                CompositionLocalProvider(
                    LocalDensity provides Density(1f, case.scale),
                    LocalFloatingChromeOverride provides true,
                    LocalUprightRowOverride provides true,
                ) {
                    TmMaterialTheme(dark = true) {
                        // Inside the theme, which sets the app's own language and direction.
                        val direction = if (case.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        CompositionLocalProvider(LocalStrings provides s, LocalLayoutDirection provides direction) { Box(Modifier.size(case.width.dp, 800.dp)) {
                            if (series) {
                                SeriesPanel(
                                    series = show,
                                    watch = SeriesWatch(point = { half.takeIf { case.resumed } }, finished = { false }),
                                    onPlay = {},
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                                    showActions = ShowActions(chatTitle = "Archive", watchLater = false, onWatchLater = {}, onMark = {}),
                                )
                            } else {
                                MediaDetailScreen(
                                    item = item,
                                    chatTitle = "Archive",
                                    watched = half.takeIf { case.resumed },
                                    finished = case.finished,
                                    rows = rows(s, case.resumed, case.finished, case.saveable),
                                    onClose = {},
                                )
                            }
                        } }
                    }
                }
            }
        }
    }

    private fun bounds(tag: String): Rect? = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().singleOrNull()?.boundsInRoot

    private fun download() = bounds(tag(DetailAction.Download))

    /** Holds both rows to their rules and returns which round buttons stand in the second one. */
    private fun check(what: String = case.toString()): List<Any> {
        compose.waitForIdle()
        val play = bounds(PLAY_PILL_TAG)!!
        val download = download()
        val left = 16f
        val right = case.width - 16f
        if (download == null) {
            assertEquals("$what Play centred", case.width / 2f, play.center.x, 1f)
        } else {
            val (first, second) = if (case.rtl) download to play else play to download
            assertEquals("$what first row centred", case.width / 2f, (first.left + second.right) / 2, 1f)
            assertEquals("$what gap", 8f, second.left - first.right, 1f)
            assertEquals("$what one row", play.top, download.top, 1f)
            assertEquals("$what round", 48f, download.width, 1f)
            assertEquals("$what round", 48f, download.height, 1f)
            assertEquals("$what equal height", play.height, download.height, 1f)
        }
        val bottom = play.bottom
        val rounds = roundKeys.mapNotNull { k -> bounds(tag(k))?.let { k to it } }
        val order = rounds.sortedBy { if (case.rtl) -it.second.left else it.second.left }.map { it.first }
        assertEquals("$what order", rounds.map { it.first }, order)
        rounds.forEach {
            assertEquals("$what second row", bottom + 8f, it.second.top, 1f)
            assertEquals("$what round", 48f, it.second.width, 1f)
            assertEquals("$what round", 48f, it.second.height, 1f)
        }
        val sorted = rounds.map { it.second }.sortedBy { it.left }
        sorted.zipWithNext().forEach { (a, b) -> assertTrue("$what gaps", b.left - a.right in 3f..9f) }
        assertEquals("$what centred", case.width / 2f, (sorted.first().left + sorted.last().right) / 2f, 1f)
        assertTrue("$what touch size", listOfNotNull(play, download).all { it.width >= 48f && it.height >= 48f })
        val layouts = mutableListOf<TextLayoutResult>()
        val words = compose.onAllNodes(
            androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(PLAY_PILL_TAG)) and
                androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().single()
        words.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val text = layouts.single()
        assertTrue("$what Play's label whole: ${text.layoutInput.text}", !text.isLineEllipsized(0) && !text.didOverflowWidth)
        // Longer words or larger text may ask for more than the small pill, never more than they need: a
        // show's "Resume S01E03" does in a wider font than this machine's.
        val needs = text.size.width + HERO_COMPACT_SIDE_PAD.value * 2 + PLAY_ICON_AND_GAP
        if (case.tag == "en" && case.scale == 1f) assertTrue("$what Play small: $play", play.width <= maxOf((right - left) * 0.6f, needs))
        return rounds.map { it.first }
    }

    @Test
    fun `Play and Download's icon first, the rest under them, mirrored in RTL`() {
        show()
        assertEquals(roundKeys, check())
        compose.onNodeWithContentDescription(L.gridDownload, substring = true).assertIsDisplayed()
        compose.onNodeWithText(L.detailRoundDownload).assertDoesNotExist()
        case = Case(393, 1f, rtl = true)
        assertEquals(roundKeys, check())
        case = Case(360, 1f, resumed = false)
        assertEquals(roundKeys, check())
    }

    @Test
    fun `a video that may not be saved has no Download and Play stands alone, small`() {
        case = Case(393, 1f, saveable = false)
        show()
        assertEquals(roundKeys, check())
        assertEquals(null, download())
    }

    @Test
    fun `no language cuts a word at 320 and 360 dp and large fonts`() {
        show()
        for (tag in LANGUAGES) for (width in listOf(320, 360)) for (scale in listOf(1f, 1.3f, 2f)) for (state in 0..2) {
            case = Case(width, scale, tag, rtl = tag == "ar" || tag == "fa", resumed = state == 0, finished = state == 1)
            assertEquals("$case keeps every button", roundKeys, check())
            assertTrue("$case keeps Download", download() != null)
        }
    }

    @Test
    fun `a very narrow page keeps Download beside Play, and drops Watched, then Watch later, into More`() {
        case = Case(120, 1.3f)
        show()
        compose.waitForIdle()
        assertEquals(bounds(PLAY_PILL_TAG)!!.top, download()!!.top, 1f)
        assertEquals(null, bounds(tag(DetailAction.MarkWatched)))
        compose.onNodeWithTag(tag("more-overflow")).performClick()
        compose.waitForIdle()
        listOf(L.gridMarkWatched, L.commonShare, L.listsAddTo).forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun pictures() {
        show()
        val dir = java.io.File("../design/play-row-2026-12-29").also { it.mkdirs() }
        for (width in listOf(360, 393)) for (scale in listOf(1f, 1.3f)) for (lang in listOf("en", "de")) {
            case = Case(width, scale, lang)
            compose.waitForIdle()
            val bitmap = compose.onRoot().captureToImage().asSkiaBitmap()
            val data = Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!
            java.io.File(dir, "phone-$width-font$scale-$lang.png").writeBytes(data.bytes)
        }
    }

    @Test
    fun `Share sits in More on a phone`() {
        show()
        check()
        compose.onNodeWithTag(tag("more-overflow")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(L.commonShare).assertIsDisplayed()
    }

    @Test
    fun `the series page has the same rows`() {
        show(series = true)
        assertEquals(roundKeys, check())
        for (tag in LANGUAGES) for (width in listOf(320, 360)) for (scale in listOf(1f, 1.3f, 2f)) {
            // The show's Play label comes from [L], not from the page's strings.
            Translator.use(tag)
            case = Case(width, scale, tag, rtl = tag == "ar" || tag == "fa")
            check()
        }
    }

    private companion object {
        /** The play triangle, the gap after it and the pixel the row's measure spares. */
        const val PLAY_ICON_AND_GAP = 29f
        val LANGUAGES = listOf("en", "ar", "bn", "cs", "de", "es-419", "fa", "fr", "hi", "id", "it", "ja", "ko", "ml", "pl", "pt-BR", "ru", "tr", "uk", "vi", "zh-CN", "zh-TW")
    }
}
