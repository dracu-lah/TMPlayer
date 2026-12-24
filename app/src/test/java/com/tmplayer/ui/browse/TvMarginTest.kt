package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.L
import com.tmplayer.data.ResumeRecord
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.UiState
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

/** A television's pages keep the same margin at both ends: the first and last control stand at 48 dp. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvMarginTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun show(tab: BrowseTab, rows: List<HomeRow> = emptyList(), played: Boolean = true) {
        FormFactor.override(true)
        Motion.reduced = true
        val record = ResumeRecord(
            chatId = -1L, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Clips",
            sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 3,
        )
        val chats = (1..4).map {
            ChatSummary(id = -it.toLong(), title = "Chat $it", kind = ChatKind.Channel, miniThumbnail = null, photoFileId = 0)
        }
        rule.setContent {
            TMPlayerTheme {
                BrowseScreen(
                    state = UiState.Content(BrowseData(chats)),
                    favorites = emptySet(),
                    continueWatching = if (played) listOf(record) else emptyList(),
                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                    tvNav = TouchNav(
                        account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
                        onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
                        onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
                    ),
                    picked = BrowseSection.of(tab),
                    homeRows = rows,
                )
            }
        }
        rule.waitForIdle()
    }

    /** The pressable things below the top bar, as start and end in dp. */
    private fun controls(): List<Pair<Float, Float>> {
        val density = rule.density.density
        // Not what stands in a sideways row: its last chip runs past the margin by design, to be scrolled to.
        val sideways = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
        val bounds = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and sideways.not())
            .fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.top / density > 90f }
        assertTrue(rule.onRoot(true).printToString(), bounds.isNotEmpty())
        return bounds.map { it.left / density to it.right / density }
    }

    /** The end of the last pressable thing below the top bar, and the start of the first, in dp. */
    private fun ends(): Pair<Float, Float> = controls().let { all ->
        all.minOf { it.first } to all.maxOf { it.second }
    }

    @Test
    fun `History's controls stand at the safe area and its rows' pictures too`() {
        show(BrowseTab.History)
        val row = rule.onAllNodes(hasText("Harbour Notes", substring = true) and hasClickAction()).fetchSemanticsNodes().first().boundsInRoot
        val density = rule.density.density
        // The row's ground bleeds by its own padding, so what is in it stands on the margin.
        assertEquals("row ground, start", 36f, row.left / density, 1f)
        // The end has only the list's 8 dp of focus room to give, so the ground stops at 40.
        assertEquals("row ground, end", 920f, row.right / density, 1f)
        val others = controls().filterNot { it.first < 47f }
        assertEquals("end", 912f, others.maxOf { it.second }, 1f)
    }

    @Test
    fun `the chat list's search and rows stand at the safe area on both sides`() {
        show(BrowseTab.Chats)
        val (start, end) = ends()
        assertEquals("start", 48f, start, 1f)
        assertEquals("end", 912f, end, 1f)
    }

    @Test
    fun `the first video tip is not shown to an account whose chats have videos`() {
        show(BrowseTab.Chats, listOf(HomeRow.Recent(listOf(ShelfEntry.File(clip)), loaded = true)), played = false)
        // Given the time the tip takes to appear where it should.
        assertTrue(runCatching { rule.waitUntil(3_000) { tipNodes() > 0 } }.isFailure)
    }

    @Test
    fun `the first video tip is shown while no chat has a video`() {
        show(BrowseTab.Chats, played = false)
        rule.waitUntil(5_000) { tipNodes() > 0 }
    }

    private fun tipNodes() = rule.onAllNodesWithText(L.browseFirstVideoTip).fetchSemanticsNodes().size

    private val clip = MediaItem(
        chatId = -1L, messageId = 7, fileId = 7, title = "Clip", sizeBytes = 1_000_000, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "Clip.mp4",
    )
}
