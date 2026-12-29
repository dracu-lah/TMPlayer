package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AllChatsCursor
import com.tmplayer.data.AllChatsPage
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The cap on the next pages under the Chats page's search, where every page after the first adds nothing. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatsVideoRowsTest {

    @get:Rule val compose = createComposeRule()

    @Before fun main() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After fun reset() = Dispatchers.resetMain()

    private var asked = 0

    private fun video(id: Long, name: String) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_400, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = name,
    )

    private fun model() = GlobalSearchViewModel(
        VideoSearchSource { _, _, _ ->
            asked++
            AllChatsPage(listOf(video(1, "Night.Train.mkv"), video(2, "Night.Harbour.mkv")), AllChatsCursor())
        },
        known = { emptyList() },
        work = Dispatchers.Unconfined,
        settleMs = 0,
        topicSource = null,
        titleSource = null,
    )

    private var columns by mutableIntStateOf(1)
    private var shown by mutableStateOf<GlobalSearchViewModel?>(null)

    private fun screen() = compose.setContent {
        val model = shown ?: return@setContent
        TmMaterialTheme(dark = true) {
            key(model) {
                val state by model.state.collectAsState()
                val rows = chatsVideoRows("night", state, model, columns, Modifier, onFilters = {}, button = { _, _ -> }) { _, _ -> }
                Column(Modifier.fillMaxWidth()) { rows.forEach { it.content() } }
            }
        }
    }

    /** A new search, its two videos laid [perLine] to a line: the requests it makes by itself. */
    private fun search(perLine: Int): Int {
        columns = perLine
        asked = 0
        val model = model()
        shown = model
        model.type("night")
        compose.waitForIdle()
        assertEquals(2, model.state.value.groups.size)
        return asked
    }

    @Test
    fun `two lines at the foot count a page once, as one line does`() {
        screen()
        val oneLine = search(perLine = 2)
        assertTrue("asked $oneLine", oneLine > 1)
        assertEquals(oneLine, search(perLine = 1))
    }

    @Test
    fun `a page that pushes the foot off screen asks for no other until the new foot is reached`() {
        val words = listOf("Harbour", "Train", "Garden", "Bridge", "Forest", "Market", "Island", "Lantern", "Orchard", "Meadow", "Canyon", "Glacier")
        fun videos(page: Int) = words.mapIndexed { i, word -> video(page * 100L + i, "Night.$word.${'a' + page}ville.mkv") }
        val model = GlobalSearchViewModel(
            VideoSearchSource { _, _, _ ->
                val page = asked++
                AllChatsPage(if (page == 0) videos(0).take(2) else videos(page), AllChatsCursor())
            },
            known = { emptyList() },
            work = Dispatchers.Unconfined,
            settleMs = 0,
            topicSource = null,
            titleSource = null,
        )
        var lines = 0
        compose.setContent {
            TmMaterialTheme(dark = true) {
                val state by model.state.collectAsState()
                val rows = chatsVideoRows("night", state, model, 1, Modifier, onFilters = {}, button = { _, _ -> }) { _, _ ->
                    Box(Modifier.height(100.dp))
                }
                lines = rows.size
                LazyColumn(Modifier.height(500.dp).testTag("list"), rememberLazyListState()) {
                    items(rows, key = { it.key }) { it.content() }
                }
            }
        }
        model.type("night")
        compose.waitForIdle()
        fun toFoot() {
            compose.onNodeWithTag("list").performScrollToIndex(lines - 1)
            compose.waitForIdle()
        }
        assertEquals("the first foot is on screen, the next is not", 2, asked)
        toFoot()
        assertEquals("one page for one reach of the foot", 3, asked)
        toFoot()
        assertEquals("the new foot still asks", 4, asked)
    }

    @Test
    fun `a changed filter starts the count over`() {
        screen()
        val before = search(perLine = 2)
        val model = shown!!
        model.setFilters(model.state.value.filters.copy(hideSmall = true))
        compose.waitForIdle()
        assertTrue("asked $asked, was $before", asked > before)
    }
}
