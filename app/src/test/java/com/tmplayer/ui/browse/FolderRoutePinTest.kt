package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedMode
import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaPage
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The folder page's own buttons: "Add folder" is gated, "Choose chats" leaves the pad to the picker. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class FolderRoutePinTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }
    private var chosen = 0

    private val book = FolderBook(listOf(BookFolder(ChatFolderSummary(5, "Recipes", ""), listOf(1L))))

    private val source = object : FolderSource {
        override val book = MutableStateFlow(this@FolderRoutePinTest.book)
        override val gate = MutableStateFlow<Set<Long>?>(null)
        override val sizes: Flow<Pair<Long, Long>> = MutableStateFlow(0L to Long.MAX_VALUE)
        override suspend fun page(chatId: Long, cursors: MediaCursors) =
            MediaPage(emptyList(), MediaCursors(videoDone = true, documentDone = true, animationDone = true), true)

        override suspend fun names(ids: List<Long>) = ids.associateWith { "Sample kitchen" }
    }

    @Before
    fun pin() {
        // Through the store, whose first reading would otherwise take over what is set by hand.
        runBlocking {
            settings.setPin("1234")
            settings.setAddedChoice(AddedChoice(AddedMode.Picked, listOf(AddedChat(9L, "Other"))))
        }
        FolderBooks.update(Accounts.stamp) { book }
    }

    @After
    fun tearDown() {
        runBlocking {
            settings.removePin()
            settings.setAddedChoice(AddedChoice())
        }
        FolderBooks.clear()
        AddedChats.set(AddedChoice())
    }

    private fun open() {
        // Held in the store before the page asks for it, so no Telegram session is needed.
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = FolderViewModel(5, source) as T
        }
        val _ = ViewModelProvider(owner, factory)["folder-5-${Accounts.stamp}", FolderViewModel::class.java]
        rule.setContent {
            TMPlayerTheme {
                FolderRoute(
                    folderId = 5, viewModels = owner, chatsViewModel = ChatListViewModel(settings), settings = settings,
                    watch = SeriesWatch.None, continuing = emptyList(), continueArt = emptyMap(), onArtWanted = {},
                    offline = false, onBack = {}, onPlay = { _, _ -> }, onResume = {}, onSetWatched = { _, _, _ -> },
                    onOpenChat = {}, onOpenChats = {}, onChooseChats = { chosen++ }, onSearch = {}, onMessage = {},
                )
            }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithText(L.browseAddFolder).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `Add folder asks for the PIN`() {
        open()
        rule.onNodeWithText(L.browseAddFolder).performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText(L.lockEnterPin).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `one pad, not two`() {
        open()
        rule.onNodeWithText(L.pickerChooseChats).performClick()
        rule.waitForIdle()
        assertEquals(1, chosen)
        rule.onNodeWithText(L.lockEnterPin).assertDoesNotExist()
        rule.onNodeWithText(L.lockEnterForSettings).assertDoesNotExist()
    }
}
