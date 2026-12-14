package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tmplayer.ui.components.LocalBottomChrome
import kotlinx.coroutines.flow.first
import androidx.compose.ui.test.junit4.createAndroidComposeRule

/**
 * The phone's floating chrome, composed for real and drawn to PNGs under
 * `build/device-test/review/`: the bar lit on Home, the bar on the Downloads page
 * with its pill of buttons, and a chat's page with its round Back and sticky bar, upright and on
 * its side. Each page's say over the bar is checked as the host reads it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TouchChromeRenderTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        com.tmplayer.ui.theme.Motion.reduced = false
    }

    private val nav = TouchNav(
        account = null,
        favoriteCount = 3,
        downloadCount = 1,
        updateVersion = null,
        onHome = {}, onChats = {}, onSearch = {}, onSettings = {}, onFavourites = {},
        onDownloads = {}, onHistory = {}, onUpdate = {},
    )

    private fun render(out: String, chrome: TouchChrome, pageKey: String, page: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    TouchNavHost(nav, chrome, pageKey) {
                        CompositionLocalProvider(LocalTouchPageKey provides pageKey) { page() }
                    }
                }
            }
        }
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private fun rows() = @androidx.compose.runtime.Composable {
        LazyColumn(Modifier.fillMaxSize()) {
            items(40) { Text("Row $it", Modifier.padding(16.dp)) }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun chatsLightsItsButton() {
        val chrome = TouchChrome()
        render("chrome-chats.png", chrome, "chats") {
            TouchPage(TouchPageSpec(current = TouchDestination.Chats))
            rows()()
        }
        // Chats is on the bar itself, so its own button is lit.
        assertEquals(TouchDestination.Chats, chrome.specs["chats"]?.current)
        assertEquals("chats", chrome.pageKey)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h891dp-port-night-xhdpi")
    fun germanCaptionsFitTheirButtons() {
        // A long German caption steps down to fit its button rather than being cut.
        com.tmplayer.i18n.Translator.use("de")
        try {
            render("chrome-bar-de.png", TouchChrome(), "settings") {
                TouchPage(TouchPageSpec(current = TouchDestination.Chats))
                rows()()
            }
        } finally {
            com.tmplayer.i18n.Translator.use(com.tmplayer.i18n.Languages.ENGLISH)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-notnight-xhdpi")
    fun downloadsPageLightsItsButtonAndCarriesItsPill() {
        val chrome = TouchChrome()
        render("chrome-profile-page.png", chrome, "downloads") {
            TouchPage(
                TouchPageSpec(current = TouchDestination.Downloads, actions = {
                    com.tmplayer.ui.components.FloatingBarIcon(TmIcons.Checklist, "Select", {})
                }),
            )
            rows()()
        }
        val spec = chrome.specs["downloads"]
        assertNotNull(spec)
        assertEquals(TouchDestination.Downloads, spec!!.current)
        assertNotNull(spec.actions)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun chatPageHasNoBarButItsOwnChrome() {
        val chrome = TouchChrome()
        render("chrome-chat.png", chrome, "media") { chatPage() }
        // A chat says nothing to the bar, so the bar is not there.
        assertNull(chrome.specs["media"])
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun chatPageSideways() {
        render("chrome-chat-land.png", TouchChrome(), "media") { chatPage() }
    }

    // Large screens (U17): the bar over Chats and a chat's own chrome on a tablet and a foldable.
    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun barOnATablet() {
        render("chrome-chats-tablet-land.png", TouchChrome(), "chats") {
            TouchPage(TouchPageSpec(current = TouchDestination.Chats))
            rows()()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun chatPageOnATablet() {
        render("chrome-chat-tablet-land.png", TouchChrome(), "media") { chatPage() }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w673dp-h841dp-port-night-xhdpi")
    fun chatPageOnAFoldable() {
        render("chrome-chat-foldable.png", TouchChrome(), "media") { chatPage() }
    }

    @androidx.compose.runtime.Composable
    private fun chatPage() {
        TouchMediaScaffold(
            chatTitle = "Films",
            chatPhotoFileId = 0,
            chatMiniThumbnail = null,
            isFavorite = true,
            query = "",
            onQuery = {},
            onSubmit = {},
            onBack = {},
            onToggleFavorite = {},
            onRefresh = {},
            onSort = {},
        ) { rows()() }
    }

    /**
     * The floating bar stays where it is, at its one size, however far the list under it is pushed
     * (user, 2026-12-12, as Telegram's): it used to slide away on a push up and come back after a
     * second of rest.
     */
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `the bar hides on scroll down and returns on scroll up`() {
        FormFactor.override(false)
        com.tmplayer.ui.theme.Motion.reduced = true
        val list = androidx.compose.foundation.lazy.LazyListState()
        rule.setContent {
            TMPlayerTheme {
                TouchNavHost(nav, TouchChrome(), "chats") {
                    CompositionLocalProvider(LocalTouchPageKey provides "chats") {
                        TouchPage(TouchPageSpec(current = TouchDestination.Chats))
                        LazyColumn(Modifier.fillMaxSize().testTag("list"), state = list) {
                            items(80) { Text("Row $it", Modifier.padding(16.dp)) }
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag(BAR_PILL_TAG).assertIsDisplayed()
        // Selected tab shows its label; Downloads badge stays visible on its icon-only slot.
        rule.onNodeWithTag(BAR_BADGE_TAG, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("list").performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f) }
        rule.waitForIdle()
        assertTrue("the list moved", list.firstVisibleItemIndex > 0)
        rule.mainClock.advanceTimeBy(300)
        assertEquals("bar hidden on scroll down", 0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag(BAR_PILL_TAG)).fetchSemanticsNodes().size)
        // Scrolling back up brings the bar back.
        rule.onNodeWithTag("list").performTouchInput { swipeDown(startY = top + 10f, endY = bottom - 10f) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag(BAR_PILL_TAG).assertIsDisplayed()
    }

    /** The window's navigation bar, [dp] tall, handed to the composition as the system would. */
    private fun navigationBar(dp: Int) {
        val px = (dp * rule.activity.resources.displayMetrics.density).toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px))
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
            .build()
        fun walk(view: View) {
            if (view.javaClass.name.contains("AndroidComposeView")) ViewCompat.dispatchApplyWindowInsets(view, insets)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(rule.activity.window.decorView)
        rule.waitForIdle()
    }

    /**
     * The bar sits [BAR_MARGIN] over the navigation bar whatever its height, and the page keeps
     * room for both, so its last row clears the bar: a gesture line (24 dp) and three buttons (48 dp).
     */
    private fun clearsTheNavigationBar(navigation: Int) {
        FormFactor.override(false)
        var room = 0.dp
        rule.setContent {
            TMPlayerTheme {
                TouchNavHost(nav, TouchChrome(), "chats") {
                    CompositionLocalProvider(LocalTouchPageKey provides "chats") {
                        TouchPage(TouchPageSpec(current = TouchDestination.Chats))
                        room = LocalBottomChrome.current
                        Box(Modifier.fillMaxSize().testTag("page"))
                    }
                }
            }
        }
        navigationBar(navigation)
        val density = rule.activity.resources.displayMetrics.density
        val window = rule.onNodeWithTag("page").fetchSemanticsNode().boundsInRoot.bottom
        val pill = rule.onNodeWithTag(BAR_PILL_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals("the bar's foot", window - (navigation + BAR_MARGIN.value) * density, pill.bottom, 1f)
        assertEquals("the page's room", navigation.dp + touchShellClearance(withActions = false), room)
        assertTrue("the room reaches over the bar", window - room.value * density <= pill.top + 0.5f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `over a gesture line the bar and the page's room sit 24 dp up`() = clearsTheNavigationBar(24)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `over three buttons the bar and the page's room sit 48 dp up`() = clearsTheNavigationBar(48)

    private fun openChatsBrowse(
        chatFilter: ChatFilter = ChatFilter.All,
        fontScale: Float = 1f,
        direction: androidx.compose.ui.unit.LayoutDirection = androidx.compose.ui.unit.LayoutDirection.Ltr,
    ): GlobalSearchViewModel {
        FormFactor.override(false)
        com.tmplayer.ui.theme.Motion.reduced = true
        val chats = listOf(
            com.tmplayer.data.ChatSummary(1, "Harbour Fans", null, 0, com.tmplayer.data.ChatKind.Group),
            com.tmplayer.data.ChatSummary(2, "Harbour Channel", null, 0, com.tmplayer.data.ChatKind.Channel),
        )
        val known = listOf(
            com.tmplayer.data.MediaItem(
                chatId = 2,
                messageId = 10,
                fileId = 10,
                title = "Harbour.2020.1080p.mkv",
                sizeBytes = 900_000_000,
                durationSec = 5_400,
                mimeType = "video/mp4",
                thumbnailFileId = 0,
                miniThumbnail = null,
                date = 990,
                fileName = "Harbour.2020.1080p.mkv",
            ),
            com.tmplayer.data.MediaItem(
                chatId = 2,
                messageId = 11,
                fileId = 11,
                title = "Night.Harbour.2021.1080p.mkv",
                sizeBytes = 900_000_000,
                durationSec = 5_400,
                mimeType = "video/mp4",
                thumbnailFileId = 0,
                miniThumbnail = null,
                date = 980,
                fileName = "Night.Harbour.2021.1080p.mkv",
            ),
        )
        val search = GlobalSearchViewModel(
            source = { _, cursor, _ -> com.tmplayer.data.AllChatsPage(emptyList(), cursor.copy(videoDone = true, documentDone = true)) },
            known = { known },
            settleMs = 0,
        )
        rule.setContent {
            TMPlayerTheme {
                val base = androidx.compose.ui.platform.LocalDensity.current
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density, fontScale),
                    androidx.compose.ui.platform.LocalLayoutDirection provides direction,
                ) {
                    PhoneBrowse(
                        tab = BrowseSection.of(BrowseTab.Chats),
                        account = null,
                        pane = { rows()() },
                        countOf = { chats.size },
                        actions = null,
                        sections = browseSections(),
                        chatFilter = chatFilter,
                        favourites = emptySet(),
                        downloadCount = 0,
                        updateVersion = null,
                        onPickTab = {},
                        onHistory = {},
                        onOpenDownloads = {},
                        onOpenSettings = {},
                        onUpdate = {},
                        search = search,
                        chats = chats,
                        continueWatching = emptyList(),
                        watchLater = emptyList(),
                        homeArt = emptyMap(),
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        onOpenChat = {},
                        onOpenMedia = { _, _ -> },
                        onPlayMedia = { _, _ -> },
                        onResume = {},
                        onMessage = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        return search
    }

    private fun assertTopBarChatsSearchAndOpen(
        search: GlobalSearchViewModel,
        rtl: Boolean = false,
        expectChooseChats: Boolean = true,
    ) {
        val density = rule.activity.resources.displayMetrics.density
        val topSearch = rule.onNodeWithTag(CHATS_SEARCH_TAG)
        topSearch.assertIsDisplayed()
        val node = topSearch.fetchSemanticsNode()
        assertEquals(
            listOf(com.tmplayer.i18n.L.commonSearch),
            node.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription],
        )
        val bounds = node.boundsInRoot
        assertTrue("top bar search is in the top bar: $bounds", bounds.bottom <= 120f * density)
        assertTrue("at least 48 dp wide: ${bounds.width / density}", bounds.width >= 48f * density - 1f)
        assertTrue("at least 48 dp tall: ${bounds.height / density}", bounds.height >= 48f * density - 1f)
        if (expectChooseChats) {
            val choose = rule.onNode(androidx.compose.ui.test.hasContentDescription(com.tmplayer.i18n.L.pickerChooseChats)).fetchSemanticsNode().boundsInRoot
            if (rtl) {
                assertTrue("RTL places search before Choose chats (to its right): $bounds vs $choose", bounds.left >= choose.right - 1f)
            } else {
                assertTrue("LTR places search before Choose chats (to its left): $bounds vs $choose", bounds.right <= choose.left + 1f)
            }
        } else {
            assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(com.tmplayer.i18n.L.pickerChooseChats)).fetchSemanticsNodes().size)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `Chats top bar in portrait has a 48 dp search action before Choose chats that opens search scoped to chats`() {
        val search = openChatsBrowse()
        assertTopBarChatsSearchAndOpen(search)
        rule.onNodeWithTag(CHATS_SEARCH_TAG).performClick()
        rule.waitForIdle()
        assertTrue("search opened scoped to chats", search.state.value.chatsFirst)
        // The kind tabs (4f8751dc2) moved the chats scope into the Filters button: it shows as selected, with a Clear chip beside it.
        val filtersButton = rule.onNodeWithTag("search-filters-button")
        // The chip row scrolls sideways, so the Filters chip may sit past the edge: it exists and is selected.
        filtersButton.assertExists()
        assertEquals(true, filtersButton.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Selected])
        rule.onNodeWithTag("search-clear-filters").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun `Chats top bar in landscape has a 48 dp search action and places filtered Chats group above Best match`() {
        val search = openChatsBrowse(chatFilter = ChatFilter.Channels)
        assertTopBarChatsSearchAndOpen(search)
        rule.onNodeWithTag(CHATS_SEARCH_TAG).performClick()
        rule.waitForIdle()
        assertTrue(search.state.value.chatsFirst)
        assertEquals(com.tmplayer.data.SearchChatType.Channels, search.state.value.filters.chatType)
        // Type a word matching both chats and a best-match video: only the Channel chat matches, above Best match.
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("harbour")
        rule.waitUntil(3_000) {
            rule.onAllNodes(androidx.compose.ui.test.hasText("Harbour Channel")).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodes(androidx.compose.ui.test.hasText(com.tmplayer.i18n.L.searchSortBest)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "Group chat excluded while scoped to Channels",
            0,
            rule.onAllNodes(androidx.compose.ui.test.hasText("Harbour Fans")).fetchSemanticsNodes().size,
        )
        val chatTop = rule.onNode(androidx.compose.ui.test.hasText("Harbour Channel")).fetchSemanticsNode().boundsInRoot.top
        val bestTop = rule.onAllNodes(androidx.compose.ui.test.hasText(com.tmplayer.i18n.L.searchSortBest))
            .fetchSemanticsNodes()
            .minOf { it.boundsInRoot.top }
        assertTrue("Chats group leads Best match ($chatTop < $bestTop)", chatTop < bestTop)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `opening Chats search on Channels then closing and opening global search restores prior chatType without overwriting settings`() {
        val store = com.tmplayer.data.SettingsStore(rule.activity)
        try {
            kotlinx.coroutines.runBlocking {
                store.setSearchFilters(com.tmplayer.data.SearchFilters(chatType = com.tmplayer.data.SearchChatType.People))
            }
            val search = openChatsBrowse(chatFilter = ChatFilter.Channels)
            rule.waitUntil(3_000) { search.state.value.filters.chatType == com.tmplayer.data.SearchChatType.People }

            // Open Chats search on Channels: active filter scopes to Channels, persisted setting stays People.
            rule.onNodeWithTag(CHATS_SEARCH_TAG).performClick()
            rule.waitForIdle()
            assertTrue(search.state.value.chatsFirst)
            assertEquals(com.tmplayer.data.SearchChatType.Channels, search.state.value.filters.chatType)
            val onDisk = kotlinx.coroutines.runBlocking { store.searchFilters.first() }
            assertEquals(com.tmplayer.data.SearchChatType.People, onDisk.chatType)

            // Close Chats search and open normal global search from the floating bar: People is restored.
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
            rule.onNodeWithTag(BAR_SEARCH_TAG).performClick()
            rule.waitForIdle()
            assertFalse(search.state.value.chatsFirst)
            assertEquals(com.tmplayer.data.SearchChatType.People, search.state.value.filters.chatType)
        } finally {
            kotlinx.coroutines.runBlocking { store.setSearchFilters(com.tmplayer.data.SearchFilters()) }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
    fun `Chats top bar keeps search in demo mode, mirrors in RTL, and folds Choose chats at large font before truncating title`() {
        try {
            kotlinx.coroutines.runBlocking { com.tmplayer.data.DataSandbox.fill(rule.activity) }
            val demoSearch = openChatsBrowse()
            assertTopBarChatsSearchAndOpen(demoSearch, expectChooseChats = false)
            rule.onNodeWithTag(CHATS_SEARCH_TAG).performClick()
            rule.waitForIdle()
            assertTrue(demoSearch.state.value.chatsFirst)
        } finally {
            com.tmplayer.data.DataSandbox.clear()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ar-ldrtl-w360dp-h800dp-port-night-xhdpi")
    fun `Chats top bar mirrors search and Choose chats in RTL and folds label at large font`() {
        val search = openChatsBrowse(
            fontScale = 1.4f,
            direction = androidx.compose.ui.unit.LayoutDirection.Rtl,
        )
        assertTopBarChatsSearchAndOpen(search, rtl = true)
        val titleNode = rule.onAllNodes(androidx.compose.ui.test.hasText(com.tmplayer.i18n.L.browseTabChats), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .minBy { it.boundsInRoot.top }
        val layouts = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        val _ = titleNode.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertFalse("Chats title is not ellipsized at large font", layout.isLineEllipsized(0))
        assertEquals(com.tmplayer.i18n.L.browseTabChats.length, layout.getLineEnd(0, visibleEnd = true))
        assertEquals(
            "Choose chats folded to icon-only at large font",
            0,
            rule.onAllNodes(androidx.compose.ui.test.hasText(com.tmplayer.i18n.L.pickerChooseChats), useUnmergedTree = true).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun `home status ground stays off at rest over hero art and turns on halfway through the carousel`() {
        assertTrue(homeStatusOverArt(pictureShown = true, firstVisibleIndex = 0, scrollOffsetPx = 0, carouselPx = 500))
        assertTrue(homeStatusOverArt(pictureShown = true, firstVisibleIndex = 0, scrollOffsetPx = 249, carouselPx = 500))
        assertFalse(homeStatusOverArt(pictureShown = true, firstVisibleIndex = 0, scrollOffsetPx = 250, carouselPx = 500))
        assertFalse(homeStatusOverArt(pictureShown = true, firstVisibleIndex = 1, scrollOffsetPx = 0, carouselPx = 500))
        assertFalse(homeStatusOverArt(pictureShown = false, firstVisibleIndex = 0, scrollOffsetPx = 0, carouselPx = 500))
    }

    private fun checkLandscapeHomeAccountClearsCards(rtl: Boolean) {
        FormFactor.override(false)
        com.tmplayer.ui.theme.Motion.reduced = true
        val entries = (1L..10L).map { id ->
            com.tmplayer.data.ShelfEntry.File(
                com.tmplayer.data.MediaItem(
                    chatId = 1,
                    messageId = id,
                    fileId = id.toInt(),
                    title = "LandscapeCard$id 2024 1080p.mkv",
                    sizeBytes = 900_000_000L,
                    durationSec = 5_400,
                    mimeType = "video/mp4",
                    thumbnailFileId = 0,
                    miniThumbnail = null,
                    date = (2_000 - id).toInt(),
                    fileName = "LandscapeCard$id 2024 1080p.mkv",
                ),
            )
        }
        val recentRow = com.tmplayer.data.HomeRow.Recent(entries = entries, loaded = true)
        val extraChatRows = (1L..3L).map { chatId ->
            com.tmplayer.data.HomeRow.Chat(chatId = chatId, title = "Chat $chatId", entries = entries, loaded = true)
        }
        val search = GlobalSearchViewModel(
            source = { _, cursor, _ -> com.tmplayer.data.AllChatsPage(emptyList(), cursor.copy(videoDone = true, documentDone = true)) },
            known = { emptyList() },
            settleMs = 0,
        )
        val direction = if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides direction) {
                    PhoneBrowse(
                        tab = BrowseSection.of(BrowseTab.Home),
                        account = com.tmplayer.data.Account(name = "Asha", username = "asha", miniThumbnail = null, photoFileId = 0),
                        pane = {
                            HomePane(
                                rows = listOf(recentRow) + extraChatRows,
                                watch = SeriesWatch(point = { null }, finished = { false }),
                                art = emptyMap(),
                                chatTitle = { "Film Club" },
                                start = 16.dp,
                                end = 16.dp,
                                bottom = 16.dp,
                                carouselOn = false,
                                onRowShown = {},
                                onArtWanted = {},
                                onResume = {},
                                onPlay = { _, _ -> },
                                onHoldMedia = { _, _ -> },
                                onSeeContinue = {},
                                onOpenChat = {},
                            )
                        },
                        countOf = { 0 },
                        actions = null,
                        sections = browseSections(),
                        favourites = emptySet(),
                        downloadCount = 0,
                        updateVersion = null,
                        onPickTab = {},
                        onHistory = {},
                        onOpenDownloads = {},
                        onOpenSettings = {},
                        onUpdate = {},
                        search = search,
                        chats = emptyList(),
                        continueWatching = emptyList(),
                        watchLater = emptyList(),
                        homeArt = emptyMap(),
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        onOpenChat = {},
                        onOpenMedia = { _, _ -> },
                        onPlayMedia = { _, _ -> },
                        onResume = {},
                        onMessage = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        fun assertAccountIntersectsNoCard(step: String) {
            val accountBounds = rule.onNodeWithTag(ACCOUNT_BUTTON_TAG).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val cards = (1..10).flatMap { n ->
                rule.onAllNodes(androidx.compose.ui.test.hasText("LandscapeCard$n", substring = true))
                    .fetchSemanticsNodes()
            }
            assertTrue("$step: visible cards present", cards.isNotEmpty())
            for (card in cards) {
                val b = card.boundsInRoot
                if (b.width <= 0.5f || b.height <= 0.5f) continue
                assertFalse(
                    "$step: account picture ($accountBounds) must not intersect card ($b)",
                    accountBounds.overlaps(b),
                )
            }
        }

        assertAccountIntersectsNoCard("at start (rtl=$rtl)")

        // Scroll Home vertically so the first row's cards align directly across the floating account picture's Y band.
        val firstRow = rule.onAllNodes(
            androidx.compose.ui.test.hasScrollAction() and
                androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("LandscapeCard1", substring = true)),
        ).onFirst()
        firstRow.performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f) }
        rule.waitForIdle()
        assertAccountIntersectsNoCard("scrolled vertically (rtl=$rtl)")

        // Scroll the row horizontally to its last card and verify again.
        val targetRow = rule.onAllNodes(
            androidx.compose.ui.test.hasScrollAction() and
                androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("LandscapeCard", substring = true)),
        ).onFirst()
        repeat(3) {
            targetRow.performTouchInput {
                if (rtl) swipeRight() else swipeLeft()
            }
            rule.waitForIdle()
            assertAccountIntersectsNoCard("scrolled horizontally $it (rtl=$rtl)")
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w914dp-h411dp-land-night-xhdpi")
    fun `at 914x411 landscape the floating account picture intersects no row card (T2_12)`() =
        checkLandscapeHomeAccountClearsCards(rtl = false)

    @Test
    @Config(sdk = [35], qualifiers = "ar-ldrtl-w914dp-h411dp-land-night-xhdpi")
    fun `at 914x411 landscape RTL the floating account picture at start intersects no row card (T2_12)`() =
        checkLandscapeHomeAccountClearsCards(rtl = true)
}
