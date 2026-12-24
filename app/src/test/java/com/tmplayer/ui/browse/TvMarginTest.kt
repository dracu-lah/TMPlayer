package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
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

    private fun show(tab: BrowseTab) {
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
                    continueWatching = listOf(record),
                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                    tvNav = TouchNav(
                        account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
                        onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
                        onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
                    ),
                    picked = BrowseSection.of(tab),
                )
            }
        }
        rule.waitForIdle()
    }

    /** The end of the last pressable thing below the top bar, and the start of the first, in dp. */
    private fun ends(): Pair<Float, Float> {
        val density = rule.density.density
        val bounds = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
            .fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.top / density > 90f }
        assertTrue(rule.onRoot(true).printToString(), bounds.isNotEmpty())
        return bounds.minOf { it.left } / density to bounds.maxOf { it.right } / density
    }

    @Test
    fun `History's controls stand at the safe area on both sides`() {
        show(BrowseTab.History)
        val (start, end) = ends()
        assertEquals("start", 48f, start, 1f)
        assertEquals("end", 912f, end, 1f)
    }

    @Test
    fun `the chat list's search and rows stand at the safe area on both sides`() {
        show(BrowseTab.Chats)
        val (start, end) = ends()
        assertEquals("start", 48f, start, 1f)
        assertEquals("end", 912f, end, 1f)
    }
}
