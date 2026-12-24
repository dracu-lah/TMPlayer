package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.input.TextFieldValue
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchedStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ConnectionNotice
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** UX-A outside the plain grid: search results, lists and History, Back, a scroll, a turn of the phone and the kids lock. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xhdpi")
class SelectManyElsewhereTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val chatId = -7_202L
    private val dir = Files.createTempDirectory("tm-select").toFile()
    private var closed = 0

    @After
    fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        ChatGate.set(null)
        FormFactor.override(false)
        Motion.reduced = false
        dir.deleteRecursively()
    }

    private fun video(index: Int): MediaItem {
        val word = "Harbour" + index.toString(26).map { 'a' + (it.digitToInt(26)) }.joinToString("")
        return MediaItem(
            chatId = chatId, messageId = (10_000 - index).toLong() * 16, fileId = index + 1, title = word, sizeBytes = 900L * 1024 * 1024,
            durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = 1_700_000_000 - index, fileName = "$word.mp4",
        )
    }

    private fun content(body: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(false)
        Motion.reduced = true
        rule.setContent { TMPlayerTheme { Box(Modifier.fillMaxSize().background(Tone.background)) { body() } } }
    }

    private fun count(matcher: androidx.compose.ui.test.SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(text: String) =
        rule.waitUntil(30_000) { count(hasText(text, substring = true)) > 0 }

    private fun hold(name: String) {
        waitFor(name)
        rule.onAllNodes(hasText(name, substring = true)).onFirst().performTouchInput { longClick() }
        rule.waitForIdle()
    }

    private fun back() {
        rule.runOnUiThread {
            val dialog = ShadowDialog.getLatestDialog() as? ComponentDialog
            (dialog?.takeIf { it.isShowing }?.onBackPressedDispatcher ?: rule.activity.onBackPressedDispatcher).onBackPressed()
        }
        rule.waitForIdle()
    }

    private val bar get() = hasText(L.gridSelectedCount(1))

    @Test
    fun `a hold on a search result ticks it, and Back leaves choosing before the search`() {
        val item = video(0)
        content {
            PhoneSearchScreen(
                state = GlobalSearchState(endReached = true, groups = listOf(ResultGroup("g", listOf(item))), query = GlobalSearch.parse("harbour")),
                text = TextFieldValue("harbour"), onText = {}, onSubmit = {}, onClose = { closed++ }, fieldModifier = Modifier,
                chats = emptyList(), favourites = emptySet(), recentSearches = emptyList(), continueWatching = emptyList(),
                continueArt = { it.toMediaItem() }, progress = { null }, onOpenChat = {}, onOpenGroup = {}, onResume = {},
                onFilters = {}, onSort = {}, onLoadMore = {}, onRetry = {}, onRemoveRecent = {}, onClearRecent = { emptyList() },
                onRestoreRecent = {}, onVoice = {}, listState = rememberLazyListState(),
            )
        }
        hold(SeriesShelf.tileTitle(item))
        assertEquals(1, count(bar))
        back()
        assertEquals(0, count(bar))
        assertEquals("the search stays", 0, closed)
    }

    @Test
    fun `a hold in an own list ticks, and Back leaves choosing before the list`() {
        val store = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME))).lists
        val record = WatchLaterRecord(
            chatId = chatId, messageId = 16, fileId = 7, title = "Harbour clip", fileName = "Harbour clip.mp4", chatTitle = "Chat",
            sizeBytes = 1_000, durationSec = 60, mimeType = "video/mp4", addedAt = 0,
        )
        val (id, lists) = runBlocking {
            val info = store.create("Weekend")!!
            store.add(info.id, record)
            info.id to store.visible.first()
        }
        content {
            ListPage(
                initial = id, lists = lists, store = store, art = emptyMap(), onArtWanted = {}, onOpen = {}, onDetails = {},
                onMessage = {}, onDismiss = { closed++ },
            )
        }
        hold("Harbour")
        assertEquals(1, count(hasText(L.gridSelectedCount(1))))
        back()
        assertEquals(0, count(hasText(L.gridSelectedCount(1))))
        assertEquals("the list stays", 0, closed)
    }

    @Test
    fun `a hold in History ticks, and Back leaves choosing`() {
        val records = (0 until 3).map {
            val item = video(it)
            ResumeRecord(
                chatId = chatId, messageId = item.messageId, fileId = item.fileId, title = item.title, chatTitle = "Chat",
                sizeBytes = item.sizeBytes, durationSec = item.durationSec, positionMs = 1_000_000, durationMs = 5_000_000, updatedAt = 10L - it,
            )
        }
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {}, onFavourites = {}, onDownloads = {},
            onHistory = {}, onUpdate = {}, onSwitchOrAdd = {}, onSignOut = {},
        )
        content {
            BrowseScreen(
                state = UiState.Content(BrowseData(emptyList())), favorites = emptySet(), continueWatching = records,
                onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {}, tvNav = nav,
                picked = BrowseSection.of(BrowseTab.History),
            )
        }
        hold(SeriesShelf.tileTitle(records[0].toMediaItem()))
        assertEquals(1, count(hasText(L.browseSelectedCount(1))))
        back()
        assertEquals(0, count(hasText(L.browseSelectedCount(1))))
    }

    private fun grid(around: @androidx.compose.runtime.Composable (@androidx.compose.runtime.Composable () -> Unit) -> Unit = { it() }) {
        PageQueries.cache.put(QueryKey.ChatMedia(chatId), ChatGrid(items = (0 until 60).map(::video), cursors = MediaCursors(), endReached = true))
        content {
            around { MediaGridScreen(
                chatId = chatId, chatTitle = "Harbour", chatPhotoFileId = 0, chatMiniThumbnail = null, isFavorite = false,
                minSizeBytes = 0L, maxSizeBytes = Long.MAX_VALUE, watchProgress = emptyMap(), onToggleFavorite = {}, onPlay = {},
                telegramConnected = true, offline = false, onOfflineAction = {}, connectionNotice = ConnectionNotice.Hidden,
            ) }
        }
    }

    @Test
    fun `a scroll and a turn of the phone keep the choice`() {
        // The app takes a turn of the phone without a new activity: the same page, a new size.
        var turned by androidx.compose.runtime.mutableStateOf(false)
        grid { page ->
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(if (turned) DpSize(851.dp, 393.dp) else DpSize(393.dp, 851.dp))) { page() }
        }
        hold(SeriesShelf.tileTitle(video(0)))
        val list = rule.onAllNodes(hasScrollToIndexAction()).onFirst()
        list.performScrollToIndex(50)
        list.performScrollToIndex(0)
        rule.waitForIdle()
        assertEquals(1, count(bar))
        turned = true
        rule.waitForIdle()
        assertEquals(1, count(bar))
    }

    @Test
    fun `under the kids lock the bar offers what it offers without it`() {
        ChatGate.set(setOf(chatId))
        grid()
        hold(SeriesShelf.tileTitle(video(0)))
        assertEquals(1, count(hasText(L.gridDownloadSelected) or hasContentDescription(L.gridDownloadSelected)))
        assertEquals(1, count(hasContentDescription(L.commonMoreOptions)))
    }
}
