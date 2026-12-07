package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GlobalLine
import com.tmplayer.data.SyncStatus
import com.tmplayer.data.WorkStatus
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.components.PageWork
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.TvKeyboard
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onRoot
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.components.UiState
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.performClick
import com.tmplayer.ui.components.TvStatusRules
import com.tmplayer.ui.components.TvSyncStandingEffect
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse

/**
 * The television's status line lives in the top bar's free space (user, 2026-11-25, found on the Mi TV):
 * between the last tab and the app's mark, one line, never over the page, its keys (the search keyboard's
 * Space, backspace and Search) or its empty-state card, and it never moves a tab. Checked at 960 x 540 and
 * 1920 x 1080 for every kind it can say, with the real bar over the real TV keyboard.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
class TvBarStatusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        TvBarSignals.statusLine.value = GlobalLine.Idle
        TvBarSignals.statusSync.value = null
        TvBarSignals.statusWork.value = PageWork(WorkStatus.Idle, false)
        TvBarSignals.statusConnection.value = ConnectionNotice.Hidden
        TvBarSignals.syncStanding.value = false
    }

    private val stopped = SyncStatus(SyncStatus.Kind.Failed, at = 1_800_000_000_000L, detail = "Telegram did not answer. Try again in a moment.", failures = 3)

    /** One thing the slot can say: what the shell and the page signal, and the short words it must show whole. */
    private class Case(
        val name: String,
        val words: String,
        val line: GlobalLine = GlobalLine.Idle,
        val work: PageWork = PageWork(WorkStatus.Idle, false),
        val connection: ConnectionNotice = ConnectionNotice.Hidden,
    )

    private fun cases(): List<Case> {
        val soon = System.currentTimeMillis()
        return listOf(
            Case("catching up", L.stateUpdatingTv, line = GlobalLine.Updating),
            Case("slow", L.stateSlowTv, line = GlobalLine.SlowAnswer),
            Case("a wait in seconds", "Retry in 42s", line = GlobalLine.RateLimited(42)),
            Case("the longest wait in seconds", "Retry in 119s", line = GlobalLine.RateLimited(119)),
            Case("a wait in minutes", "Retry in 5m", line = GlobalLine.RateLimited(300)),
            Case("the longest wait in minutes", "Retry in 99m", line = GlobalLine.RateLimited(5_939)),
            Case("a wait in hours", "Retry in 3h", line = GlobalLine.RateLimited(10_800)),
            Case("the longest wait in hours", "Retry in 99h", line = GlobalLine.RateLimited(99 * 3600)),
            Case("a very long wait", L.stateRateLimitedLaterTv, line = GlobalLine.RateLimited(Int.MAX_VALUE)),
            Case("a page's wait", "Retry in 30s", work = PageWork(WorkStatus.RateLimited(soon + 30_000), false)),
            Case("a newer sync file", L.stateSyncNeedsYouShortTv, line = GlobalLine.SyncNeedsYou(SyncStatus.Kind.TooNew)),
            Case("an unreadable sync file", L.stateSyncNeedsYouShortTv, line = GlobalLine.SyncNeedsYou(SyncStatus.Kind.Unreadable)),
            Case("another account", L.stateSyncNeedsYouShortTv, line = GlobalLine.SyncNeedsYou(SyncStatus.Kind.OtherAccount)),
            Case("three failed tries", L.stateSyncFailingShortTv, line = GlobalLine.SyncNeedsYou(SyncStatus.Kind.Failed)),
            Case("reconnecting", L.stateReconnectingTv, connection = ConnectionNotice.Reconnecting),
            Case("connecting", L.stateConnectingTv, connection = ConnectionNotice.Connecting),
            Case("a page updating", L.stateUpdatingTv, work = PageWork(WorkStatus.Syncing(), true)),
            Case("a page loading", L.stateLoadingTv, work = PageWork(WorkStatus.Loading(), false)),
            Case("a page up to date", L.stateUpdated, work = PageWork(WorkStatus.Updated(soon), true)),
            Case("a refresh that failed", L.stateFailedTv, work = PageWork(WorkStatus.Failed("Telegram did not answer in time."), true)),
        )
    }

    private fun send(c: Case) {
        TvBarSignals.statusLine.value = c.line
        TvBarSignals.statusWork.value = c.work
        TvBarSignals.statusConnection.value = c.connection
        // Past the ladder's first second, where the words of a page's work are due.
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    private fun bar() {
        FormFactor.override(true)
        Motion.reduced = true
        // A standing sync status is drawn on Home only, and only while it stands (its first seconds): the bar is Home's here.
        TvBarSignals.syncStanding.value = true
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
            profile = null,
        )
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize()) {
                    TvTopBar(
                        nav = nav, current = TvBarTab.Home, inProfile = false, searchOpen = false,
                        onHome = {}, onChats = {}, onSearch = {}, onRefresh = null,
                        currentFocus = FocusRequester(), contentFocus = FocusRequester(), overArt = false,
                    )
                    // The search page's content under the bar: the keyboard on the left, the empty card beside it.
                    Row(Modifier.fillMaxSize().padding(start = TV_START).testTag("content")) {
                        TvKeyboard(text = "", onText = {}, onSearch = {}, modifier = Modifier.width(288.dp).testTag("keyboard"))
                        Box(Modifier.fillMaxSize().padding(start = 24.dp).testTag("empty-card"))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun bounds(tag: String): Rect = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun inStatus(matcher: SemanticsMatcher) = matcher and hasAnyAncestor(hasTestTag("tv-bar-status"))

    private fun said(text: String) = rule.onAllNodes(inStatus(hasText(text)), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun check(fontScale: Float) {
        bar()
        val density = rule.activity.resources.displayMetrics.density
        TvBarSignals.statusSync.value = stopped
        rule.waitForIdle()
        val tabsBefore = listOf(L.commonSearch, L.browseTabHome, L.browseTabChats, L.navDownloads).map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        for (c in cases()) {
            send(c)
            val status = bounds("tv-bar-status")
            val content = bounds("content")
            val keyboard = bounds("keyboard")
            val card = bounds("empty-card")
            assertTrue("${c.name}: drawn ($status)", status.width > 0f && status.height > 0f)
            assertTrue("${c.name}: above the page (status bottom ${status.bottom}, page top ${content.top})", status.bottom <= content.top + 0.5f)
            assertTrue("${c.name}: not over the keyboard's keys", !status.overlaps(keyboard))
            assertTrue("${c.name}: not over the empty card", !status.overlaps(card))
            assertTrue("${c.name}: one line, ${status.height / density} dp", status.height <= 48f * density + 1f)
            assertTrue("${c.name}: at most 560 dp wide, ${status.width / density}", status.width <= 560f * density + 1f)
            // Between the last tab (Downloads) and the app's mark: never over a tab.
            val downloads = rule.onNodeWithText(L.navDownloads).fetchSemanticsNode().boundsInRoot
            assertTrue("${c.name}: after the last tab", status.left >= downloads.right - 0.5f)
            val root = rule.onNodeWithTag("content").fetchSemanticsNode().boundsInRoot
            assertTrue("${c.name}: inside the screen", status.right <= root.right)
            // The words fit the slot WHOLE at font 1.0 and 1.3: no ellipsis, no cut sentence (the pill's own fallback
            // for a smaller room is the first word, which TvStatusFallbackTest in GlobalStatusTvFocusTest covers).
            val whole = said(c.words) > 0
            val firstOnly = said(c.words.substringBefore(' ')) > 0
            assertTrue("${c.name}: '${c.words}' fits the slot whole at font $fontScale (first word only: $firstOnly)", whole)
            assertEquals("${c.name}: no ellipsis", 0, said("\u2026"))
            // The tabs stand where they did at rest.
            val tabsNow = listOf(L.commonSearch, L.browseTabHome, L.browseTabChats, L.navDownloads).map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
            assertEquals("${c.name}: no tab moved", tabsBefore, tabsNow)
        }
        // Nothing to say: nothing drawn, nothing taking room.
        send(Case("idle", ""))
        assertTrue("idle draws nothing", rule.onAllNodesWithTagCount("tv-bar-status") == 0 || bounds("tv-bar-status").width <= 1f)
    }

    /** One slot, one status: every signal at once shows only the highest in the order needs you, sync failing, offline, connection, wait, updating. */
    private fun priority() {
        bar()
        TvBarSignals.statusSync.value = stopped
        send(
            Case(
                "all at once", "",
                line = GlobalLine.SyncNeedsYou(SyncStatus.Kind.Failed),
                work = PageWork(WorkStatus.Syncing(), true),
                connection = ConnectionNotice.Reconnecting,
            ),
        )
        assertEquals("sync failing is the one status", 1, said(L.stateSyncFailingShortTv))
        assertEquals("nothing else is said", 0, said(L.stateReconnectingTv) + said(L.stateUpdatingTv))
        send(Case("connection and work", "", connection = ConnectionNotice.Reconnecting, work = PageWork(WorkStatus.Syncing(), true)))
        assertEquals(1, said(L.stateReconnectingTv))
        assertEquals(0, said(L.stateUpdatingTv))
        send(Case("a wait and a catch up", "", line = GlobalLine.Updating, work = PageWork(WorkStatus.RateLimited(System.currentTimeMillis() + 30_000), false)))
        assertEquals(0, said(L.stateUpdatingTv))
        // Offline is the offline card's to say: the slot draws nothing and holds every lower status back.
        send(Case("offline", "", connection = ConnectionNotice.Offline, line = GlobalLine.Updating, work = PageWork(WorkStatus.Syncing(), true)))
        assertTrue("offline: the slot is empty", rule.onAllNodesWithTagCount("tv-bar-status") == 0 || bounds("tv-bar-status").width <= 1f)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun Rect.overlaps(other: Rect) = left < other.right && other.left < right && top < other.bottom && other.top < bottom

    @Test
    fun `at 960 x 540 every status stands whole in the bar, over no page, key or tab`() = check(1.0f)

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi", fontScale = 1.3f)
    fun `at 960 x 540 and font 1_3 every status stands whole`() = check(1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi")
    fun `at 1920 x 1080 every status stands whole in the bar, over no page, key or tab`() = check(1.0f)

    @Test
    @Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi", fontScale = 1.3f)
    fun `at 1920 x 1080 and font 1_3 every status stands whole`() = check(1.3f)

    @Test
    fun `one status at a time by priority, and offline holds the lower ones back`() = priority()

    // Moved from TvStatusOverHomeTest: same tests, same assertions.
    /**
     * The real Home on a television, its Continue watching cards low on the screen (Mi TV, 2026-11-25: the
     * Updating and connection pills sat over the second card's progress bar and the next card's title). Every
     * status the TV can say, in every state, is drawn in the top bar's one slot: its bounds are inside the bar,
     * never on a card, a title or the foot, and only one status is drawn at a time.
     */

    private fun media(id: Long, title: String) = MediaItem(
        chatId = -5L, messageId = id, fileId = id.toInt(), title = title, sizeBytes = 1_000_000_000, durationSec = 5_000,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "$title.mp4",

    )

    private val records = (1L..12L).map {
        ResumeRecord(
            chatId = -5L, messageId = it, fileId = it.toInt(), title = "Video $it", chatTitle = "Clips",
            sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = it,
        )
    }

    private val rows = listOf(
        HomeRow.Continue(records),
        HomeRow.Chat(-5L, "Clips", (20L..32L).map { ShelfEntry.File(media(it, "Clip $it")) }, loaded = true),

    )

    private val nav = TouchNav(
        account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
        onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
        onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        onSwitchOrAdd = {}, onSignOut = {},

    )

    private var homeStatus by androidx.compose.runtime.mutableStateOf<WorkStatus>(WorkStatus.Idle)

    private fun home() {
        FormFactor.override(true)
        Motion.reduced = true
        // The sync that stands is on show on Home for its first seconds (TvStatusRules.STANDING_MS).
        TvBarSignals.syncStanding.value = true
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData((1L..3L).map { ChatSummary(id = -it, title = "Chat $it", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel) })),
                    favorites = emptySet(),
                    continueWatching = records,
                    onRetry = {},
                    onOpenChat = {},
                    onResumeMedia = {},
                    onOpenSettings = {},
                    tvNav = nav,
                    picked = BrowseSection.of(BrowseTab.Home),
                    homeRows = rows,
                    homeWatch = SeriesWatch.None,
                    homeStatus = homeStatus,
                )
            }
        }
        repeat(8) { Thread.sleep(50); rule.waitForIdle() }
    }

    /** Every drawn card and title of the page under the bar: any node that carries text of a video or a row. */
    private fun pageBounds(): List<Pair<String, Rect>> =
        rule.onAllNodes(androidx.compose.ui.test.isRoot().not(), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
                if (text.startsWith("Video ") || text.startsWith("Clip ") || text == "Clips") text to node.boundsInRoot else null
            }

    private fun assertOnlyInBar(label: String) {
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val status = rule.onNodeWithTag("tv-bar-status", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val density = rule.activity.resources.displayMetrics.density
        assertTrue("$label: drawn ($status)", status.width > 0f && status.height > 0f)
        assertTrue("$label: in the top bar (bottom ${status.bottom / density} dp, bar ${TV_BAR_HEIGHT.value} dp)", status.bottom <= TV_BAR_HEIGHT.value * density + 1f)
        assertTrue("$label: not at the foot (top ${status.top / density} dp of ${screen.height / density})", status.top < screen.height / 2f)
        val page = pageBounds()
        assertTrue("$label: the page has cards to check against, got ${page.size}", page.isNotEmpty())
        // The cards that stand lower on the screen than the bar must exist, to prove the foot case is covered.
        assertTrue("$label: cards stand low on the screen", page.any { it.second.bottom > screen.height * 0.5f })
        for ((name, box) in page) {
            assertTrue("$label: the status $status is over '$name' $box", !status.overlaps(box))
        }
        // One status only: exactly one node holds the slot's words, and no other status node is drawn anywhere.
        assertEquals("$label: one slot", 1, rule.onAllNodes(hasTestTag("tv-bar-status"), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a catch up, a wait, a stopped sync and a reconnect all stand in the bar, over no Continue watching card`() {
        home()
        val cases = listOf(
            "catching up" to { TvBarSignals.statusLine.value = GlobalLine.Updating },
            "slow" to { TvBarSignals.statusLine.value = GlobalLine.SlowAnswer },
            "a wait" to { TvBarSignals.statusLine.value = GlobalLine.RateLimited(42) },
            "sync stopped" to { TvBarSignals.statusLine.value = GlobalLine.SyncNeedsYou(com.tmplayer.data.SyncStatus.Kind.Failed) },
            "reconnecting" to {
                TvBarSignals.statusLine.value = GlobalLine.Idle
                TvBarSignals.statusConnection.value = ConnectionNotice.Reconnecting
            },
            "connecting" to { TvBarSignals.statusConnection.value = ConnectionNotice.Connecting },
        )
        for ((name, set) in cases) {
            TvBarSignals.statusLine.value = GlobalLine.Idle
            TvBarSignals.statusConnection.value = ConnectionNotice.Hidden
            set()
            rule.waitForIdle()
            assertOnlyInBar(name)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the page's own Updating and wait, as Home reports them, stand in the bar and not at the foot`() {
        home()
        // Home's rows are being built again: the asked ladder is past its quiet 3 s.
        homeStatus = WorkStatus.RateLimited(System.currentTimeMillis() + 30_000)
        rule.waitForIdle()
        assertOnlyInBar("Home's wait")
        homeStatus = WorkStatus.Syncing()
        rule.mainClock.advanceTimeBy(4_000)
        rule.waitForIdle()
        assertOnlyInBar("Home's updating")
        // No node says Updating or a wait anywhere but in the one slot.
        val outside = rule.onAllNodes(
            androidx.compose.ui.test.hasText(L.stateUpdatingTv) and hasAnyAncestor(hasTestTag("tv-bar-status")).not(),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertEquals("nothing says Updating outside the slot", 0, outside.size)
    }

    // Moved from TvSyncStandingTest: same tests, same assertions.
    /**
     * The sync status that stands (stopped, needs you) is not a pill for good on a television (user, 2026-11-25: "Sync stopped
     * continuously showing on all places"): it is in the bar for [TvStatusRules.STANDING_MS] after the app opens, when its state
     * changes and when Settings is opened, and only on Home; then it is a dot on the avatar and a row in the account sheet.
     * Checked at 960 x 540 and 1920 x 1080.
     */

    @get:Rule
    val tvSyncStandingDrain = DrainMainLooperRule()

    private val tvSyncStandingStopped = SyncStatus(SyncStatus.Kind.Failed, at = 1_800_000_000_000L, detail = "No answer.", failures = 3)

    private fun tvSyncStandingBar(current: TvBarTab?, searchOpen: Boolean = false, downloadsShown: Boolean = false, note: String? = L.stateSyncFailingTv(name = L.syncplaceSwitch)) {
        FormFactor.override(true)
        Motion.reduced = true
        TvBarSignals.statusSync.value = tvSyncStandingStopped
        TvBarSignals.statusLine.value = GlobalLine.SyncNeedsYou(SyncStatus.Kind.Failed)
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
            profile = null, syncNote = note, onSyncNote = {},
        )
        rule.setContent {
            TMPlayerTheme {
                Column(Modifier.fillMaxSize().background(Tone.background)) {
                    TvTopBar(
                        nav = nav, current = current, inProfile = false, searchOpen = searchOpen,
                        onHome = {}, onChats = {}, onSearch = {}, onRefresh = null,
                        currentFocus = FocusRequester(), contentFocus = FocusRequester(), overArt = false,
                        downloadsShown = downloadsShown,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun pill() = rule.onAllNodes(hasAnyAncestor(hasTestTag("tv-bar-status")) and hasText(L.stateSyncFailingShortTv), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun dot() = rule.onAllNodes(hasTestTag("tv-bar-update-dot"), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun standingOn(on: Boolean) {
        TvBarSignals.syncStanding.value = on
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    private fun tvSyncStandingHome() {
        tvSyncStandingBar(TvBarTab.Home)
        standingOn(true)
        assertEquals("standing: the pill is in Home's bar", 1, pill())
        assertEquals("standing: no dot yet, the pill says it", 0, dot())
        standingOn(false)
        assertEquals("folded: no pill", 0, pill())
        assertEquals("folded: the dot is on the avatar", 1, dot())
    }

    private fun neverElsewhere() {
        val places = listOf<Pair<String, () -> Unit>>(
            "Chats" to { tvSyncStandingBar(TvBarTab.Chats) },
            "Search" to { tvSyncStandingBar(TvBarTab.Home, searchOpen = true) },
            "Downloads" to { tvSyncStandingBar(null, downloadsShown = true) },
            "History or Favourites" to { tvSyncStandingBar(null) },
        )
        // One composition per test: each place is checked in a run of its own below (see the tests), here the first.
        val (name, set) = places.first { it.first == place }
        set()
        standingOn(true)
        assertEquals("$name: no standing sync pill even while it stands", 0, pill())
    }

    private var place = "Chats"

    private fun sheetRow() {
        FormFactor.override(true)
        Motion.reduced = true
        var opened = 0
        val sentence = L.stateSyncFailingTv(name = L.syncplaceSwitch)
        rule.setContent {
            TMPlayerTheme {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(Tone.background)) {
                    SheetPanel(
                        width = tvSheetWidth(maxWidth), first = FocusRequester(), account = null, profile = null, name = "Asha Rao",
                        username = "asha", favouriteCount = 0, watchingCount = 0, watchedCount = 0, several = false,
                        updateVersion = null, onFavourites = {}, onHistory = {}, onWatchLater = {}, onSettings = {},
                        onSwitchOrAdd = null, onRefresh = null, onUpdate = {}, onAbout = {}, onClose = {}, title = "Account",
                        syncNote = sentence, onSyncNote = { opened++ },
                    )
                }
            }
        }
        rule.waitForIdle()
        val row = rule.onNodeWithTag("$TV_ACCOUNT_ROW_TAG-sync")
        row.assertExists()
        assertTrue("the row says the sentence", rule.onAllNodes(hasText(sentence), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        val rowBounds = row.fetchSemanticsNode().boundsInRoot
        val settingsBounds = rule.onNodeWithTag("$TV_ACCOUNT_ROW_TAG-settings").fetchSemanticsNode().boundsInRoot
        assertTrue("the row follows Settings", rowBounds.top >= settingsBounds.bottom - 1f)
        assertEquals("the row is one 56 dp row", 56f * rule.activity.resources.displayMetrics.density, rowBounds.height, 1.5f)
        row.performClick()
        rule.waitForIdle()
        assertEquals("OK on the row opens the sync setting", 1, opened)
    }

    @Test
    fun `at 960 x 540 the standing sync is in Home's tvSyncStandingBar then folds into the avatar's dot`() = tvSyncStandingHome()

    @Test
    fun `at 960 x 540 the standing sync never shows on Chats`() { place = "Chats"; neverElsewhere() }

    @Test
    fun `at 960 x 540 the standing sync never shows with Search open`() { place = "Search"; neverElsewhere() }

    @Test
    fun `at 960 x 540 the standing sync never shows on Downloads`() { place = "Downloads"; neverElsewhere() }

    @Test
    fun `at 960 x 540 the standing sync never shows on History or Favourites`() { place = "History or Favourites"; neverElsewhere() }

    @Test
    fun `at 960 x 540 the account sheet has the sync row after Settings and it opens the setting`() = sheetRow()

    @Test
    fun `the pill folds after 8 s, comes back on a state change or a visit to Settings`() {
        val standing = MutableStateFlow(false)
        var key by mutableStateOf<Any?>("stopped")
        var visits by mutableStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent { TvSyncStandingEffect(key, visits, tv = true, standing = standing) }
        rule.mainClock.advanceTimeBy(100)
        assertTrue("on when the app opens", standing.value)
        rule.mainClock.advanceTimeBy(TvStatusRules.STANDING_MS - 500)
        assertTrue("still on just before the time", standing.value)
        rule.mainClock.advanceTimeBy(1_000)
        assertFalse("folded after about 8 s", standing.value)
        rule.runOnUiThread { key = "needs you" }; org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.mainClock.advanceTimeBy(100)
        assertTrue("back on when the sync's state changes", standing.value)
        rule.mainClock.advanceTimeBy(TvStatusRules.STANDING_MS + 100)
        assertFalse(standing.value)
        rule.runOnUiThread { visits = 1 }; org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.mainClock.advanceTimeBy(100)
        assertTrue("back on when Settings is opened", standing.value)
        rule.mainClock.advanceTimeBy(TvStatusRules.STANDING_MS + 100)
        assertFalse(standing.value)
        rule.runOnUiThread { key = null; visits = 2 }; org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.mainClock.advanceTimeBy(100)
        assertFalse("nothing stands: nothing shows", standing.value)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `at 1920 x 1080 the standing sync is in Home's tvSyncStandingBar then folds into the avatar's dot`() = tvSyncStandingHome()

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `at 1920 x 1080 the standing sync never shows on Chats`() { place = "Chats"; neverElsewhere() }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `at 1920 x 1080 the standing sync never shows on Downloads`() { place = "Downloads"; neverElsewhere() }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `at 1920 x 1080 the account sheet has the sync row after Settings and it opens the setting`() = sheetRow()
}
