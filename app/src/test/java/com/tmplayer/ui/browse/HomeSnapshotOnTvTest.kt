package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeCache
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.hasContent
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/**
 * The last run's Home on the disk ([HomeCache], UX2), drawn on a television while Telegram has not
 * answered yet. Mi TV stick, 2026-12-07: "home rows from cache (7 chats)" in the log at 2.5 s, yet
 * only the placeholders with Still loading and Retry until Telegram's first answer at 25 s. With
 * added chats, Recently added (the carousel and its row, all of Home but Continue watching) waited
 * for the search across chats, and an empty search is not written to the disk any more, so a
 * cached Home drew a loading row over seven chats' videos.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HomeSnapshotOnTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private lateinit var dir: File
    private val models = mutableListOf<HomeViewModel>()

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("tm-home-tv").toFile()
        HomeCache.file = File(dir, "home-cache.json")
        HomeCache.clear()
        ChatGate.set(null)
    }

    @After
    fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        HomeCache.file = null
        dir.deleteRecursively()
        FormFactor.override(false)
        Motion.reduced = false
        AddedChats.set(AddedChoice())
        HomeFocusMemory.forget()
    }

    private fun video(chat: Long, id: Long) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = "Clip $chat $id", sizeBytes = 600L * 1024 * 1024,
        durationSec = 600, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = (1_000 + id).toInt(),
        fileName = "Clip $chat $id.mp4",
    )

    private fun chat(id: Long) = ChatSummary(id = id, title = "Chat $id", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    /** Telegram that never answers: Home has only the disk. */
    private val silent = object : HomeSource {
        override suspend fun chatMedia(chatId: Long): List<MediaItem> = awaitCancellation()
        override suspend fun recentMedia(): List<MediaItem> = awaitCancellation()
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = awaitCancellation()
    }

    private val own = (1L..7L).map(::chat)

    private fun saveSnapshot(recent: List<MediaItem>?) {
        val loaded = own.associate { c -> c.id to listOf(video(c.id, c.id * 10 + 1), video(c.id, c.id * 10 + 2)) }
        HomeCache.save(HomeCache.Snapshot(loaded, recent, emptySet(), emptyMap(), savedAt = System.currentTimeMillis() - 10 * 60_000, chats = own))
    }

    /** Home as the shell draws it ([rememberHomeRows] into [HomePane]), with [chats] as the chat list so far. */
    private fun showHome(favourites: Set<Long>, chats: MutableState<List<ChatSummary>> = mutableStateOf(emptyList())): Pair<HomeViewModel, () -> List<HomeRow>> {
        FormFactor.override(true)
        Motion.reduced = true
        val model = HomeViewModel(
            silent,
            sizeLimits = { 0L to SizeFilter.CEILING },
            cached = true,
            connected = MutableStateFlow(false),
            signedIn = { false },
        ).also(models::add)
        val shown = mutableStateOf(emptyList<HomeRow>(), referentialEqualityPolicy())
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    val rows = rememberHomeRows(model, chats.value, favourites, emptyList(), recentMinStarred = 1, layout = HomeLayout())
                    shown.value = rows
                    HomePane(
                        rows = rows, watch = SeriesWatch(point = { null }, finished = { false }), art = emptyMap(),
                        chatTitle = { "Chat $it" }, start = 48.dp, end = 48.dp, bottom = 0.dp, onRowShown = {}, onArtWanted = {},
                        onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                        rowsReady = model.rowsSettled, noNetwork = MutableStateFlow(false),
                    )
                }
            }
        }
        return model to { shown.value }
    }

    private fun assertDrawn(rows: () -> List<HomeRow>) {
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertTrue("the cached videos are on screen at once, got ${rows()}", rows().any { it.hasContent() })
        rule.onAllNodesWithText(L.homeLoadingRows, useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithText(L.commonStillLoading, useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithText(L.homeNothingPickedTitle, useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithText(L.homeFirstTitle, useUnmergedTree = true).assertCountEquals(0)
    }

    private fun addAll() = AddedChats.set(AddedChoice(AddedMode.Picked, own.map { AddedChat(it.id, it.title) }))

    @Test
    fun `added chats - the cached rows are drawn at once though the search across chats found none`() {
        addAll()
        // The search across chats, kept to the added chats, found none last run: not written.
        saveSnapshot(recent = emptyList())
        assertNull(HomeCache.load()?.recent)
        val (_, rows) = showHome(favourites = emptySet())
        assertDrawn(rows)
        val recent = rows().filterIsInstance<HomeRow.Recent>().single()
        assertTrue("the carousel is drawn from the added chats' videos", recent.loaded && recent.entries.isNotEmpty())
    }

    @Test
    fun `added chats - a chat list on its way keeps every cached row on screen`() {
        addAll()
        saveSnapshot(recent = emptyList())
        val list = mutableStateOf(emptyList<ChatSummary>(), referentialEqualityPolicy())
        val (model, rows) = showHome(favourites = emptySet(), chats = list)
        assertDrawn(rows)
        // TDLib's first page of a slow TV: one of the seven chats, and one that is not added.
        rule.runOnIdle { list.value = listOf(chat(90), chat(1)) }
        assertDrawn(rows)
        assertEquals(own.map { it.id }.toSet(), model.loaded.value.keys)
        assertEquals(own.map { it.id }, rows().filterIsInstance<HomeRow.Recent>().single().chatIds)
    }

    @Test
    fun `starred chats - the cached rows are drawn at once`() {
        saveSnapshot(recent = emptyList())
        val (_, rows) = showHome(favourites = own.map { it.id }.toSet())
        assertDrawn(rows)
    }

    @Test
    fun `Home's own pick - the cached rows are drawn at once`() {
        saveSnapshot(recent = own.map { video(it.id, it.id * 10 + 1) })
        val (_, rows) = showHome(favourites = emptySet())
        assertDrawn(rows)
    }
}
