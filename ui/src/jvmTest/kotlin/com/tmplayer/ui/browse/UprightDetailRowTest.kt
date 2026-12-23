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
import androidx.compose.ui.test.onNodeWithTag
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

/** The upright page's one row: Play, then Download, Watch later, Watched and More (PD-1). */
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
    }

    private val item = MediaItem(
        chatId = 7L, messageId = 90L, fileId = 90, title = "Harbour.Notes.2024.1080p.mkv", sizeBytes = 1_100_000_000L,
        durationSec = 5_000, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_700_000_000, fileName = "Harbour.Notes.2024.1080p.mkv",
    )
    private val half = WatchPoint(positionMs = 39 * 60_000L, durationMs = 70 * 60_000L)

    private fun rows(s: Messages, resumed: Boolean, finished: Boolean = false): List<DetailRow> = buildList {
        fun row(action: DetailAction, label: String) = add(DetailRow(action, label, TmIcons.Play, onSelect = {}))
        row(if (resumed) DetailAction.Resume else DetailAction.Play, if (resumed) s.commonResume else if (finished) s.browsePlayAgain else s.commonPlay)
        row(DetailAction.Download, s.gridDownload)
        row(DetailAction.AddWatchLater, s.detailWatchLaterAdd)
        row(DetailAction.MarkWatched, s.gridMarkWatched)
        row(DetailAction.Share, s.commonShare)
        row(DetailAction.AddToList, s.listsAddTo)
    }

    private fun tag(key: Any) = PRIORITY_ACTION_TAG_PREFIX + key
    private val roundKeys = listOf<Any>(DetailAction.Download, DetailAction.AddWatchLater, DetailAction.MarkWatched, "more-overflow")

    private data class Case(val width: Int, val scale: Float, val tag: String = "en", val rtl: Boolean = false, val resumed: Boolean = true, val finished: Boolean = false)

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
                    LocalStrings provides s,
                    LocalUprightRowOverride provides true,
                ) {
                    TmMaterialTheme(dark = true) {
                        // Inside the theme, which sets the direction of the app's own language.
                        val direction = if (case.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                        CompositionLocalProvider(LocalLayoutDirection provides direction) { Box(Modifier.size(case.width.dp, 800.dp)) {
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
                                    rows = rows(s, case.resumed, case.finished),
                                    onClose = {},
                                )
                            }
                        } }
                    }
                }
            }
        }
    }

    @Test
    fun `the phone's row keeps round buttons without words, as before the television got its own`() {
        show()
        compose.waitForIdle()
        val play = bounds(PLAY_PILL_TAG)!!
        roundKeys.mapNotNull { bounds(tag(it)) }.forEach { assertEquals(play.height, it.width, 1f) }
    }

    private fun bounds(tag: String): Rect? = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().singleOrNull()?.boundsInRoot

    /** Holds the row to its rules and returns which round buttons stand in it. */
    private fun check(what: String = case.toString()): List<Any> {
        compose.waitForIdle()
        val play = bounds(PLAY_PILL_TAG)!!
        val rounds = roundKeys.mapNotNull { k -> bounds(tag(k))?.let { k to it } }
        val all = (listOf(play) + rounds.map { it.second }).sortedBy { it.left }
        if (case.rtl) assertEquals("$what Play on the right", all.last(), play) else assertEquals("$what Play first", all.first(), play)
        val order = rounds.sortedBy { if (case.rtl) -it.second.left else it.second.left }.map { it.first }
        assertEquals("$what order", rounds.map { it.first }, order)
        all.forEach {
            assertEquals("$what height", play.height, it.height, 1f)
            assertEquals("$what top", play.top, it.top, 1f)
            assertTrue("$what touch size", it.width >= 48f && it.height >= 48f)
        }
        assertEquals("$what left margin", 16f, all.first().left, 1f)
        assertEquals("$what right margin", case.width - 16f, all.last().right, 1f)
        // 8 dp, closing to 4 before anything leaves the row (DR-1).
        val gaps = all.zipWithNext().map { (a, b) -> b.left - a.right }
        gaps.forEach {
            assertEquals("$what equal gaps $gaps", gaps.first(), it, 1f)
            assertTrue("$what gap $gaps", it in 3f..9f)
        }
        val layouts = mutableListOf<TextLayoutResult>()
        val words = compose.onAllNodes(
            androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(PLAY_PILL_TAG)) and
                androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().single()
        words.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val text = layouts.single()
        assertTrue("$what Play's label whole: ${text.layoutInput.text}", !text.isLineEllipsized(0) && !text.didOverflowWidth)
        return rounds.map { it.first }
    }

    @Test
    fun `one row of equal height and edges, mirrored in RTL`() {
        show()
        assertEquals(roundKeys, check())
        case = Case(393, 1f, rtl = true)
        assertEquals(roundKeys, check())
        case = Case(360, 1f, resumed = false)
        assertEquals(roundKeys, check())
    }

    @Test
    fun `no language wraps or cuts at 360 dp and large fonts`() {
        show()
        for (tag in LANGUAGES) for (scale in listOf(1f, 1.3f, 2f)) for (state in 0..2) {
            case = Case(360, scale, tag, rtl = tag == "ar" || tag == "fa", resumed = state == 0, finished = state == 1)
            val shown = check()
            assertTrue("$case keeps Download and More: $shown", DetailAction.Download in shown && "more-overflow" in shown)
            assertTrue("$case drops Watched before Watch later", DetailAction.MarkWatched !in shown || DetailAction.AddWatchLater in shown)
        }
    }

    @Test
    fun `a narrow page drops Watched, then Watch later, into More`() {
        case = Case(300, 1.3f)
        show()
        val shown = check()
        assertEquals(listOf(DetailAction.Download, "more-overflow"), shown)
        compose.onNodeWithTag(tag("more-overflow")).performClick()
        compose.waitForIdle()
        listOf(L.detailWatchLaterAdd, L.gridMarkWatched, L.commonShare, L.listsAddTo).forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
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
    fun `the series page has the same row`() {
        show(series = true)
        assertEquals(listOf(DetailAction.AddWatchLater, DetailAction.MarkWatched, "more-overflow").size, check().size)
        for (tag in LANGUAGES) for (scale in listOf(1f, 2f)) {
            case = Case(360, scale, tag, rtl = tag == "ar" || tag == "fa")
            check()
        }
        case = Case(300, 1.3f)
        check()
        compose.onNodeWithTag(tag("more-overflow")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(L.gridMarkWatched).assertIsDisplayed()
    }

    private companion object {
        val LANGUAGES = listOf("en", "ar", "bn", "cs", "de", "es-419", "fa", "fr", "hi", "id", "it", "ja", "ko", "ml", "pl", "pt-BR", "ru", "tr", "uk", "vi", "zh-CN", "zh-TW")
    }
}
