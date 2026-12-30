package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchKind
import com.tmplayer.data.SearchSort
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ClearButton
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.isDialog
import com.tmplayer.i18n.L
import com.tmplayer.online.PosterChoice
import com.tmplayer.online.WatchOffers
import com.tmplayer.online.WhereToWatch
import java.io.File

/**
 * The phone's search page: Back clears the words first (with the filters and the sort) and closes
 * only on an empty field, there is no separate close button, and the clear button is a cross in a
 * soft round disc, not a bare Close glyph.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class PhoneSearchTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var closed = 0
    private var filtersSet: SearchFilters? = null
    private var sortSet: SearchSort? = null
    private var words = ""

    @After
    fun tearDown() {
        Motion.reduced = false
        IdleRows.forget()
    }

    /** The soft keyboard as the page asks for it: how often it was raised and how often put away. */
    private class FakeKeyboard : androidx.compose.ui.platform.SoftwareKeyboardController {
        var shown = 0
        var hidden = 0
        override fun show() { shown++ }
        override fun hide() { hidden++ }
    }

    private val keyboard = FakeKeyboard()

    private fun open(
        start: String,
        continuing: List<com.tmplayer.data.ResumeRecord> = emptyList(),
        found: GlobalSearchState? = null,
        held: MutableList<Any> = mutableListOf(),
        up: androidx.compose.runtime.State<Boolean> = mutableStateOf(true),
    ) {
        Motion.reduced = true
        words = start
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalSoftwareKeyboardController provides keyboard) {
            TMPlayerTheme {
                var text by remember { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
                // The words as the page reads them, so the test can see what Back did to the field.
                androidx.compose.runtime.SideEffect { words = text.text }
                if (up.value) PhoneSearchScreen(
                    state = (found ?: GlobalSearchState()).copy(query = GlobalSearch.parse(text.text)),
                    text = text,
                    onText = { text = it },
                    onSubmit = {},
                    onClose = { closed++ },
                    fieldModifier = Modifier,
                    chats = emptyList(),
                    favourites = emptySet(),
                    recentSearches = listOf("harbour lights"),
                    continueWatching = continuing,
                    continueArt = { it.toMediaItem() },
                    progress = { null },
                    onOpenChat = {},
                    onOpenGroup = {},
                    onResume = {},
                    onHoldVideo = { held += it },
                    onHoldShow = { held += it },
                    onFilters = { filtersSet = it },
                    onSort = { sortSet = it },
                    onLoadMore = {},
                    onRetry = {},
                    onRemoveRecent = {},
                    onClearRecent = { emptyList() },
                    onRestoreRecent = {},
                    onVoice = {},
                    listState = rememberLazyListState(),
                )
            }
            }
        }
        rule.waitForIdle()
    }

    private fun video(id: Long, name: String, chat: Long = 1) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 5_400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = (1000 - id).toInt(), fileName = name,
    )

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w873dp-h393dp-land-night-xxhdpi")
    fun `on its side with the keyboard up no half of the idle list stands over the field`() {
        open("")
        rule.onNodeWithTag("phone-search-empty").assertExists()
        rule.keyboardUp(250)
        rule.onNodeWithTag("phone-search-empty").assertDoesNotExist()
    }

    @Test
    fun `Back clears the words first, with the sort, keeps the filters (remembered per device), and closes on an empty field`() {
        open("harbour")
        rule.onNodeWithContentDescription("Clear search").assertIsDisplayed()
        back()
        // The words are gone, the sort is back to default, the filters are left as they were (SRCH), and the page is still open.
        assertEquals("the filters are this device's and stay", null, filtersSet)
        assertEquals(SearchSort.BestMatch, sortSet)
        assertEquals(0, closed)
        // Back with the recent searches showing: the clear button is gone, and a second Back closes.
        rule.onNodeWithContentDescription("Clear search").assertDoesNotExist()
        rule.onNodeWithText("harbour lights").assertIsDisplayed()
        back()
        assertEquals(1, closed)
    }

    @Test
    fun `Back that clears the words does not raise the keyboard again, the cross does`() {
        open("harbour")
        val before = keyboard.shown
        back()
        assertEquals("", words)
        assertEquals("Back leaves the keyboard down: it was already closed when Back reached the page", before, keyboard.shown)
        // Two Backs in all: one clears, one closes. No third, no keyboard to put away in between.
        back()
        assertEquals(1, closed)
    }

    @Test
    fun `the cross keeps the keyboard up`() {
        open("night")
        val shownBefore = keyboard.shown
        rule.onNodeWithContentDescription("Clear search").performClickOn()
        assertEquals("the cross is a tap in the field, which keeps the keyboard up", shownBefore + 1, keyboard.shown)
    }

    @Test
    fun `Continue watching on the idle search names a video as Home does, not by its file name`() {
        val record = com.tmplayer.data.ResumeRecord(
            chatId = 1, messageId = 2, fileId = 3,
            title = "The.Mongoose.@ArcheMovie.2026.mp4", chatTitle = "Archive",
            sizeBytes = 100_000_000, durationSec = 5_000, positionMs = 1_000_000, durationMs = 5_000_000, updatedAt = 1,
        )
        open("", continuing = listOf(record))
        // The tile's name, with its year as Home's tiles read it, and not the file's.
        val name = com.tmplayer.data.SeriesShelf.tileTitle(record.toMediaItem())
        assertTrue("no dots, handle or extension in $name", '@' !in name && !name.endsWith(".mp4") && "The Mongoose" in name)
        rule.onNodeWithText(name).assertIsDisplayed()
        rule.onNodeWithText("The.Mongoose.@ArcheMovie.2026.mp4").assertDoesNotExist()
    }

    @Test
    fun `holding a Continue watching line asks for its menu, and a screen reader can too`() {
        val record = com.tmplayer.data.ResumeRecord(
            chatId = 1, messageId = 2, fileId = 3,
            title = "Harbour.2020.mp4", chatTitle = "Archive",
            sizeBytes = 100_000_000, durationSec = 5_000, positionMs = 1_000_000, durationMs = 5_000_000, updatedAt = 1,
        )
        val held = mutableListOf<Any>()
        open("", continuing = listOf(record), held = held)
        val row = rule.onNodeWithText(com.tmplayer.data.SeriesShelf.tileTitle(record.toMediaItem()))
        row.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        row.performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(listOf(record.toMediaItem()), held)
    }

    @Test
    fun `holding a card of the idle rows asks for its menu`() {
        com.tmplayer.online.KnownMedia.clear()
        try {
            val film = video(1, "Harbour.2020.1080p.mkv")
            com.tmplayer.online.KnownMedia.note(listOf(film))
            val held = mutableListOf<Any>()
            open("", held = held)
            awaitIdleRows()
            val card = rule.onAllNodes(
                androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("search-browse-recent"))
                    .and(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)),
            )[0]
            card.performTouchInput { longClick() }
            rule.waitForIdle()
            assertEquals(listOf<Any>(film), held)
        } finally {
            com.tmplayer.online.KnownMedia.clear()
        }
    }

    @Test
    fun `the idle rows fill in when videos are listed after the search opened`() {
        com.tmplayer.online.KnownMedia.clear()
        try {
            open("")
            rule.onNodeWithTag("search-browse-recent").assertDoesNotExist()
            // Home's rows load after the page opened (T3.52): the same page shows them, no reopening.
            rule.runOnUiThread { com.tmplayer.online.KnownMedia.note(listOf(video(1, "Harbour.2020.1080p.mkv"))) }
            awaitIdleRows()
            rule.onNodeWithTag("search-browse-recent").assertExists()
        } finally {
            com.tmplayer.online.KnownMedia.clear()
        }
    }

    private fun awaitIdleRows() = rule.waitUntil(10_000) {
        rule.onAllNodes(androidx.compose.ui.test.hasTestTag("search-browse-recent")).fetchSemanticsNodes().isNotEmpty()
    }

    /** Holds the rows' reading back until [run]. */
    private class Held : kotlinx.coroutines.CoroutineDispatcher() {
        private val queue = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
            queue.add(block)
        }
        fun run() {
            while (true) (queue.poll() ?: return).run()
        }
    }

    private fun release(held: Held) {
        rule.waitForIdle()
        rule.runOnUiThread { held.run() }
        rule.waitForIdle()
    }

    private fun withIdleRows(test: (Held) -> Unit) {
        val held = Held()
        com.tmplayer.online.KnownMedia.clear()
        IdleRows.forget()
        IdleRows.dispatcher = held
        try {
            com.tmplayer.online.KnownMedia.note(listOf(video(1, "Harbour.2020.1080p.mkv")))
            test(held)
        } finally {
            com.tmplayer.data.ChatGate.set(null)
            com.tmplayer.online.KnownMedia.clear()
        }
    }

    @Test
    fun `the page is up before the idle rows are read`() = withIdleRows { held ->
        open("")
        rule.onNodeWithText("harbour lights").assertIsDisplayed()
        rule.onNodeWithTag("search-browse-recent").assertDoesNotExist()
        release(held)
        rule.onNodeWithTag("search-browse-recent").assertExists()
    }

    @Test
    fun `a second opening with the same videos shows the kept rows and reads nothing`() = withIdleRows { held ->
        val up = mutableStateOf(true)
        open("", up = up)
        release(held)
        assertEquals(1, IdleRows.reads)
        up.value = false
        rule.waitForIdle()
        up.value = true
        rule.waitForIdle()
        rule.onNodeWithTag("search-browse-recent").assertExists()
        release(held)
        assertEquals(1, IdleRows.reads)
    }

    @Test
    fun `the kids lock drops the kept rows before the new ones are read`() = withIdleRows { held ->
        val up = mutableStateOf(true)
        open("", up = up)
        release(held)
        rule.onNodeWithTag("search-browse-recent").assertExists()
        rule.runOnUiThread { com.tmplayer.data.ChatGate.set(setOf(99L)) }
        rule.waitForIdle()
        rule.onNodeWithTag("search-browse-recent").assertDoesNotExist()
        up.value = false
        rule.waitForIdle()
        up.value = true
        rule.waitForIdle()
        rule.onNodeWithTag("search-browse-recent").assertDoesNotExist()
        release(held)
        rule.onNodeWithTag("search-browse-recent").assertDoesNotExist()
    }

    @Test
    fun `the clear button empties the field at once and the page has no Close button of its own`() {
        open("night")
        // The page's own close button is gone: Back, or the gesture, is the way out.
        rule.onNode(hasContentDescription("Close search")).assertDoesNotExist()
        rule.onNodeWithContentDescription("Clear search").performClickOn()
        assertEquals("", words)
        assertEquals(0, closed)
    }

    @Test
    fun `a pasted post link shows Open this post and no empty Nothing found beside it`() {
        open("https://t.me/c/2055810877/67302")
        rule.onNodeWithText("Open this post").assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.hasText("No video in your chats matches", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `opened from Chats the field says it searches chats and videos, and the videos stand by themselves`() {
        val groups = listOf(ResultGroup("g", listOf(video(1, "Night.Train.2019.mkv"))))
        open("", found = GlobalSearchState(chatsFirst = true, endReached = true, groups = groups))
        rule.onNodeWithText(com.tmplayer.i18n.L.searchAllChats).assertExists()
        shot("phone-chats-search-field.png")
    }

    @Test
    fun `opened from Chats with words, the videos are there with no chat found`() {
        val groups = listOf(ResultGroup("g", listOf(video(1, "Night.Train.2019.mkv"))))
        open("night train", found = GlobalSearchState(chatsFirst = true, endReached = true, groups = groups))
        shot("phone-chats-search.png")
    }

    @Test
    fun `words that find nothing still say so`() {
        open("zebra")
        rule.onNodeWithText("No video in your chats matches “zebra”").assertIsDisplayed()
    }

    /** Moved from SearchUxShots (a picture generator now behind -Pshots=true): the parts of the results page. */
    @Test
    fun `results show the best match, the group with its count, the suggestions and Clear filters`() {
        val chats = listOf(
            ChatSummary(1, "Harbour Lights fans", null, 0, ChatKind.Group),
            ChatSummary(2, "Weekend Club", null, 0, ChatKind.Channel),
            ChatSummary(3, "Harbour photos", null, 0, ChatKind.Channel),
        )
        open(
            "harbour",
            found = GlobalSearchState(
                groups = listOf(
                    ResultGroup("video:1", listOf(video(1, "Harbour.2020.1080p.mkv"), video(11, "Harbour.2020.720p.mkv", 3))),
                    ResultGroup("video:3", listOf(video(3, "Night Harbour 2021 1080p.mkv", 2))),
                    ResultGroup("video:4", listOf(video(4, "Harbour at Dawn 2019 2160p.mkv", 2))),
                    ResultGroup("video:5", listOf(video(5, "Harbour Notes 2018 720p.mkv", 3))),
                ),
                chats = chats.associate { it.id to ChatBrief.of(it) },
                endReached = true,
                suggestions = listOf("Harbour Lights", "Harbour at Dawn", "Night Harbour"),
                filters = SearchFilters(kind = SearchKind.Videos),
            ),
        )
        // The group heading over the top card (T3.49); the order moved into the Filters menu (T3.51).
        rule.onAllNodesWithText("Best match").assertCountEquals(1)
        rule.onNodeWithTag("search-top-result").assertExists()
        rule.onNodeWithTag("search-top-play").assertExists()
        rule.onNodeWithTag("search-filters-button").assertExists()
        rule.onNodeWithText("Videos in your chats (3)").assertExists()
        rule.onNodeWithTag("search-clear-filters").assertExists()
        rule.onNodeWithText("Harbour Lights").assertExists()
    }

    @Test
    @Config(qualifiers = "w873dp-h393dp-land-night-xxhdpi")
    fun `on its side the best match stands whole above the field, facts and Play beside the picture`() {
        open(
            "harbour",
            found = GlobalSearchState(
                groups = listOf(
                    ResultGroup("video:1", listOf(video(1, "Harbour.2020.1080p.mkv"), video(11, "Harbour.2020.720p.mkv", 3))),
                    ResultGroup("video:3", listOf(video(3, "Night Harbour 2021 1080p.mkv", 2))),
                    ResultGroup("video:4", listOf(video(4, "Harbour at Dawn 2019 2160p.mkv", 2))),
                    ResultGroup("video:5", listOf(video(5, "Harbour Notes 2018 720p.mkv", 3))),
                ),
                chats = mapOf(1L to ChatBrief.of(ChatSummary(1, "Weekend Club", null, 0, ChatKind.Channel))),
                endReached = true,
            ),
        )
        rule.waitForIdle()
        shot("search-best-sideways.png")
        val card = rule.onNodeWithTag("search-top-result")
        val whole = card.getUnclippedBoundsInRoot()
        val field = rule.onNodeWithTag("search-filters-button").getUnclippedBoundsInRoot()
        assertTrue("card foot ${whole.bottom} runs under the field at ${field.top}", whole.bottom <= field.top)
        val play = rule.onNodeWithTag("search-top-play", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Play is not beside the picture: ${play.left}", play.left > whole.left + (whole.right - whole.left) / 3)
        rule.onNodeWithTag("search-top-play").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performClickOn() {
        performClick()
        rule.waitForIdle()
    }

    // Moved from SearchTitlesPhoneTest: same tests, same assertions.
    /**
     * HX41 on the phone: titles over the videos, a title with copies saying how many and opening the
     * best card, one "Not in your chats" with Where to watch, and the sheet listing the services with
     * the one-off search of the other chats. Pictures into build/device-test/review for a look.
     */

    private fun searchTitlesPhoneVideo(id: Long, name: String, chat: Long) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 5_400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = (1000 - id).toInt(), fileName = name,

    )

    private val nightTrain = PosterChoice(7, false, "Night Train", 2019, "en", "", null)

    private val harbour = PosterChoice(8, false, "Night Train Home", 2001, "en", "", null)

    private fun state(watching: Pair<PosterChoice, WhereToWatch?>? = null): GlobalSearchState {
        val groups = listOf(
            ResultGroup("g1", listOf(searchTitlesPhoneVideo(1, "Night.Train.2019.1080p.mkv", 1), searchTitlesPhoneVideo(2, "Night.Train.2019.720p.mkv", 2))),
        )
        return GlobalSearchState(
            query = GlobalSearch.parse("night train"), groups = groups, titles = listOf(nightTrain, harbour),
            titleLookup = TitleLookup.Found, addedOnly = true, endReached = true, watching = watching,
        )
    }

    private var current by mutableStateOf(state())

    private val opened = mutableListOf<ResultGroup>()

    private val watched = mutableListOf<PosterChoice>()

    private var others = 0

    private fun searchTitlesPhoneOpen() {
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                PhoneSearchScreen(
                    state = current,
                    text = TextFieldValue("night train", TextRange(11)),
                    onText = {},
                    onSubmit = {},
                    onClose = {},
                    fieldModifier = Modifier,
                    chats = emptyList(),
                    favourites = emptySet(),
                    recentSearches = emptyList(),
                    continueWatching = emptyList(),
                    continueArt = { it.toMediaItem() },
                    progress = { null },
                    onOpenChat = {},
                    onOpenGroup = { opened += it },
                    onResume = {},
                    onFilters = {},
                    onSort = {},
                    onLoadMore = {},
                    onRetry = {},
                    onSearchOthers = { others++ },
                    onWhereToWatch = { watched += it },
                    onCloseWhereToWatch = { current = current.copy(watching = null) },
                    onRemoveRecent = {},
                    onClearRecent = { emptyList() },
                    onRestoreRecent = {},
                    onVoice = null,
                    listState = rememberLazyListState(),
                )
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    @Test
    fun `a title with copies says how many and opens its best card, one not in the chats offers Where to watch`() {
        searchTitlesPhoneOpen()
        rule.onNodeWithText(L.searchTitlesHeading, substring = true).assertIsDisplayed()
        rule.onNodeWithText(L.searchTitleCopies(2, 2)).assertIsDisplayed()
        rule.onNodeWithText(L.searchNotInAddedChats).assertIsDisplayed()
        shot("phone-search-titles.png")
        rule.onNodeWithTag("title-tmdb:film:7").performClick()
        rule.waitForIdle()
        assertEquals(listOf("g1"), opened.map { it.key })
        // In the sideways row (T3.50) the card not in the chats is itself the Where to watch action,
        // named so for a screen reader; the one with copies is not.
        val notIn = rule.onNodeWithTag("title-${harbour.onlineKey}")
        notIn.assert(hasClickLabel(L.searchWhereToWatch))
        rule.onNodeWithTag("title-tmdb:film:7").assert(hasClickLabel(null))
        notIn.performClick()
        rule.waitForIdle()
        assertEquals(listOf(harbour), watched)
    }

    private fun hasClickLabel(label: String?) = SemanticsMatcher("OnClick label is $label") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

    @Test
    fun `the sheet lists the services by kind, names JustWatch, and searches the other chats`() {
        current = state(watching = harbour to WhereToWatch.Found(WatchOffers("GB", stream = listOf("Stream One", "Stream Two"), rent = listOf("Rent Shop"))))
        searchTitlesPhoneOpen()
        rule.onNode(isDialog()).assertIsDisplayed()
        rule.onNodeWithText("Stream One, Stream Two").assertIsDisplayed()
        rule.onNodeWithText(L.searchWatchSource).assertIsDisplayed()
        shot("phone-where-to-watch.png")
        rule.onNodeWithTag("where-to-watch-search-others").performClick()
        rule.waitForIdle()
        assertEquals(1, others)
        assertTrue(rule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a region with nothing listed and an unreachable TMDB say so`() {
        current = state(watching = harbour to WhereToWatch.NoneHere("GB"))
        searchTitlesPhoneOpen()
        rule.onNodeWithText(L.searchWatchNoneHere(regionName("GB"))).assertIsDisplayed()
        current = current.copy(watching = harbour to WhereToWatch.Unavailable)
        rule.waitForIdle()
        rule.onNodeWithText(L.searchWatchUnavailable).assertIsDisplayed()
        rule.onNodeWithText(L.commonTryAgain).performClick()
        rule.waitForIdle()
        assertEquals(listOf(harbour), watched)
    }

    @Test
    fun `a huge answer of titles and copies draws`() {
        val many = (1..10).map { PosterChoice(it, it % 2 == 0, "Night Train ${"x".repeat(it * 30)}", 1990 + it, "en", "y".repeat(140), null) }
        val groups = (1L..300L).map { ResultGroup("g$it", listOf(searchTitlesPhoneVideo(it, "Night.Train.$it.2019.mkv", it))) }
        current = GlobalSearchState(query = GlobalSearch.parse("night train"), groups = groups, titles = many, titleLookup = TitleLookup.Found)
        searchTitlesPhoneOpen()
        rule.onNodeWithText(L.searchTitlesHeading, substring = true).assertIsDisplayed()
        assertTrue(current.titleHits.size <= GlobalSearch.TITLES_SHOWN)
    }

    private fun assertNoVisibleItemsOrTextsIntersect(step: String) {
        val listNodes = rule.onAllNodes(androidx.compose.ui.test.hasTestTag("phone-search-results"), useUnmergedTree = true)
            .fetchSemanticsNodes()
        if (listNodes.isNotEmpty()) {
            val children = listNodes.single().children.filter { it.boundsInRoot.width > 0.5f && it.boundsInRoot.height > 0.5f }
            for (i in children.indices) {
                for (j in i + 1 until children.size) {
                    val a = children[i].boundsInRoot
                    val b = children[j].boundsInRoot
                    val overlapX = minOf(a.right, b.right) - maxOf(a.left, b.left)
                    val overlapY = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                    assertTrue(
                        "$step: list items intersect ($a vs $b)",
                        overlapX <= 0.5f || overlapY <= 0.5f,
                    )
                }
            }
        }
        val texts = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode().let { root ->
            val all = mutableListOf<androidx.compose.ui.semantics.SemanticsNode>()
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
                if (androidx.compose.ui.semantics.SemanticsProperties.Text in n.config &&
                    n.boundsInRoot.width > 0.5f && n.boundsInRoot.height > 0.5f
                ) {
                    all += n
                }
                n.children.forEach(::walk)
            }
            walk(root)
            all
        }
        for (i in texts.indices) {
            for (j in i + 1 until texts.size) {
                val a = texts[i].boundsInRoot
                val b = texts[j].boundsInRoot
                val overlapX = minOf(a.right, b.right) - maxOf(a.left, b.left)
                val overlapY = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                val textA = texts[i].config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }
                val textB = texts[j].config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }
                assertTrue(
                    "$step: text '$textA' ($a) intersects '$textB' ($b)",
                    overlapX <= 0.5f || overlapY <= 0.5f,
                )
            }
        }
    }

    private fun checkTypingSwapsWithoutOverlap(reduced: Boolean) {
        Motion.reduced = reduced
        val chats = listOf(
            ChatSummary(1, "Saved Messages", null, 0, ChatKind.Saved),
            ChatSummary(2, "TMPlayer Chat", null, 0, ChatKind.Group),
            ChatSummary(3, "LATENT BACKUP", null, 0, ChatKind.Channel),
            ChatSummary(4, "IMDb REVIEWS", null, 0, ChatKind.Group),
        )
        val resume = com.tmplayer.data.ResumeRecord(
            chatId = 3, messageId = 10, fileId = 10,
            title = "Indias.Got.Latent.S02E09.1080p.mkv", chatTitle = "LATENT BACKUP",
            sizeBytes = 900_000_000, durationSec = 2_220, positionMs = 720_000, durationMs = 2_220_000, updatedAt = 1,
        )
        val latentGroup = ResultGroup(
            "latent",
            listOf(
                video(10, "Indias Got Latent 1080p.mkv", 3),
                video(11, "Indias Got Latent 720p.mkv", 2),
            ),
        )
        val topicHit = com.tmplayer.data.TopicHit(
            chatId = 4,
            chatTitle = "IMDb REVIEWS",
            topic = com.tmplayer.data.ForumTopicSummary(id = 99, name = "Latest Trailers", hasVideos = true),
            score = 1,
        )
        var searchState by mutableStateOf(GlobalSearchState())
        var textValue by mutableStateOf(TextFieldValue(""))
        rule.setContent {
            TMPlayerTheme {
                PhoneSearchScreen(
                    state = searchState,
                    text = textValue,
                    onText = {
                        textValue = it
                        val q = GlobalSearch.parse(it.text)
                        searchState = if (q.isEmpty) {
                            GlobalSearchState()
                        } else {
                            GlobalSearchState(
                                query = q,
                                groups = listOf(latentGroup),
                                chats = chats.associate { c -> c.id to ChatBrief.of(c) },
                                settling = true,
                                fromRecent = setOf(latentGroup.lead.id, latentGroup.copies.last().id),
                                suggestions = listOf("latent", "Indias Got Latent"),
                            )
                        }
                    },
                    onSubmit = {},
                    onClose = {},
                    fieldModifier = Modifier.testTag("search-input-box"),
                    chats = chats,
                    favourites = setOf(1L),
                    recentSearches = listOf("latent", "john", "pelicula"),
                    continueWatching = listOf(resume),
                    continueArt = { it.toMediaItem() },
                    progress = { if (it.messageId == 10L) 0.35f else null },
                    onOpenChat = {},
                    onOpenGroup = {},
                    onResume = {},
                    onFilters = {},
                    onSort = {},
                    onLoadMore = {},
                    onRetry = {},
                    onRemoveRecent = {},
                    onClearRecent = { emptyList() },
                    onRestoreRecent = {},
                    onVoice = {},
                    listState = rememberLazyListState(),
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Saved Messages").assertIsDisplayed()

        rule.mainClock.autoAdvance = false
        try {
            // Result arrives before the keyboard / typing settles, then topics and Still searching insert above it.
            rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("lat")
            rule.mainClock.advanceTimeBy(100)
            assertNoVisibleItemsOrTextsIntersect("reduced=$reduced at 100ms")

            // At 250 ms typing settles: Topics and "Still searching..." arrive above the video card.
            searchState = searchState.copy(
                settling = false,
                stillSearching = true,
                topics = listOf(topicHit),
            )
            rule.mainClock.advanceTimeBy(150)
            assertNoVisibleItemsOrTextsIntersect("reduced=$reduced at 250ms")

            // Advance to 400 ms of typing (I15 tm-typing-lat-0_4s.png): no card sits over Recent chats or Still searching.
            rule.mainClock.advanceTimeBy(150)
            assertNoVisibleItemsOrTextsIntersect("reduced=$reduced at 400ms")
            assertEquals(0, rule.onAllNodesWithText(L.browseRecentSearches).fetchSemanticsNodes().size)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `typing a query swaps the empty page and streams sections without overlapping bounds at 400 ms`() =
        checkTypingSwapsWithoutOverlap(reduced = false)

    @Test
    fun `typing a query under reduce motion swaps without overlapping bounds at 400 ms`() =
        checkTypingSwapsWithoutOverlap(reduced = true)

    @Test
    fun `matching chats obey chatType and includeArchived filters`() {
        Motion.reduced = true
        val chats = listOf(
            ChatSummary(1, "Harbour Channel", null, 0, ChatKind.Channel),
            ChatSummary(2, "Harbour Archived", null, 0, ChatKind.Channel, isArchived = true),
            ChatSummary(3, "Harbour Group", null, 0, ChatKind.Group),
            ChatSummary(4, "Harbour Friend", null, 0, ChatKind.Direct),
        )
        var filters by mutableStateOf(SearchFilters(chatType = com.tmplayer.data.SearchChatType.Channels, includeArchived = false))
        rule.setContent {
            TMPlayerTheme {
                PhoneSearchScreen(
                    state = GlobalSearchState(query = GlobalSearch.parse("harbour"), filters = filters, chatsFirst = true),
                    text = TextFieldValue("harbour", TextRange(7)),
                    onText = {},
                    onSubmit = {},
                    onClose = {},
                    fieldModifier = Modifier,
                    chats = chats,
                    favourites = emptySet(),
                    recentSearches = emptyList(),
                    continueWatching = emptyList(),
                    continueArt = { it.toMediaItem() },
                    progress = { null },
                    onOpenChat = {},
                    onOpenGroup = {},
                    onResume = {},
                    onFilters = { filters = it },
                    onSort = {},
                    onLoadMore = {},
                    onRetry = {},
                    onRemoveRecent = {},
                    onClearRecent = { emptyList() },
                    onRestoreRecent = {},
                    onVoice = null,
                    listState = rememberLazyListState(),
                )
            }
        }
        rule.waitUntil(3_000) { rule.onAllNodesWithText("Harbour Channel").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Harbour Channel").assertIsDisplayed()
        rule.onNodeWithText("Harbour Archived").assertDoesNotExist()
        rule.onNodeWithText("Harbour Group").assertDoesNotExist()
        rule.onNodeWithText("Harbour Friend").assertDoesNotExist()

        filters = filters.copy(includeArchived = true)
        rule.waitUntil(3_000) { rule.onAllNodesWithText("Harbour Archived").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Harbour Archived").assertIsDisplayed()
        rule.onNodeWithText("Harbour Group").assertDoesNotExist()
    }
}

/** The clear button's look, read off the pixels: a soft disc about 28 dp wide round the cross, nothing in the corners of its 48 dp target. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class ClearButtonLookTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @Composable
    private fun Stage() {
        TMPlayerTheme {
            Box(Modifier.size(48.dp).background(Color.Black).testTag("stage"), contentAlignment = Alignment.Center) {
                ClearButton("Clear search", onClick = {})
            }
        }
    }

    @Test
    fun `the clear button is a cross in a soft round disc`() {
        rule.setContent { Stage() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Clear search").assertIsDisplayed()
        val image = rule.onNodeWithTag("stage").captureToImage()
        val density = rule.activity.resources.displayMetrics.density
        fun at(dx: Float, dy: Float): Int {
            val x = (image.width / 2f + dx * density).toInt().coerceIn(0, image.width - 1)
            val y = (image.height / 2f + dy * density).toInt().coerceIn(0, image.height - 1)
            val pixels = IntArray(1)
            image.readPixels(pixels, x, y, 1, 1)
            return pixels[0]
        }
        fun lift(argb: Int) = (argb shr 16) and 0xFF
        val background = lift(at(-23f, -23f))
        // Inside the disc, off the cross (the cross is within 4 dp of the centre's lines): lighter than the stage.
        val inDisc = lift(at(10f, 6f))
        // Outside the 28 dp disc but inside the 48 dp target: the stage again.
        val outside = lift(at(19f, 6f))
        assertTrue("the disc is lighter than the stage ($inDisc vs $background)", inDisc > background + 8)
        assertEquals("nothing is drawn outside the disc", background, outside)
        // The disc is centred: the same on the other side.
        assertEquals(inDisc, lift(at(-10f, -6f)))
    }
}
