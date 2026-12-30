package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.use
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.FolderGlyph
import com.tmplayer.data.FolderHue
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarks
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.ui.browse.ChatFilter
import com.tmplayer.ui.browse.FolderOrder
import com.tmplayer.ui.browse.FolderPage
import com.tmplayer.ui.browse.SeriesWatch
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import java.nio.file.Files
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The desktop's folder page and side list, with made-up folders and videos. */
@OptIn(ExperimentalTestApi::class)
class FolderPageTest {

    private val shell = ShellState(
        SettingsStore(SettingsStore.openDataStore(Files.createTempDirectory("tm-folder").resolve(SettingsStore.FILE_NAME).toFile())),
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-folder-watched").resolve(WatchedStore.FILE_NAME).toFile())),
    )

    private val watch = SeriesWatch(point = { null }, finished = { it.messageId == 1L }, touchedAt = { null })

    private fun video(id: Long, title: String) = MediaItem(
        chatId = 10, messageId = id, fileId = id.toInt(), title = title,
        sizeBytes = 600L * 1024 * 1024, durationSec = 1500, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_700_000_000 - id.toInt(), fileName = title,
    )

    private val videos = listOf(video(1, "Harbour walk"), video(2, "Glazing a bowl"), video(3, "Sourdough, second try"))

    private fun page(name: String = "Recipes", list: List<MediaItem> = videos, loading: Boolean = false) = FolderPage(
        folder = ChatFolderSummary(5, name),
        chats = listOf(10L, 11L),
        names = mapOf(10L to "Kitchen notes", 11L to "Pottery"),
        videos = list,
        loading = loading,
    )

    private val mark = FolderMark(FolderGlyph.FOOD, FolderHue.GREEN)

    private var asked = ArrayList<String>()

    private val actions = FolderPageActions(
        back = { asked += "back" },
        more = {},
        order = { asked += "order $it" },
        unwatched = { asked += "unwatched $it" },
        chatShown = {},
        openChats = { asked += "chats" },
        chooseChats = {},
        changeIcon = {},
        setOnHome = { asked += "home $it" },
        addFolder = { asked += "add ${it.id}" },
    )

    @Composable
    private fun view(page: FolderPage, wide: Boolean = true, onHome: Boolean = false) =
        FolderView(shell, page, mark, watch, emptyList(), onHome, offline = false, actions = actions, wide = wide)

    @Test
    fun `the head names the folder and its actions ask for what they say`() = runComposeUiTest {
        setContent { TmMaterialTheme(dark = true) { view(page()) } }
        onNodeWithText("Recipes").assertIsDisplayed()
        onNodeWithText("Play newest").assertIsDisplayed()
        onNodeWithText("2 chats").performClick()
        onNodeWithText("Newest").performClick()
        onNodeWithText("Unwatched").performClick()
        onNodeWithText("Add to Home").performClick()
        assertEquals(listOf("chats", "order ${FolderOrder.ByChat}", "unwatched true", "home true"), asked)
    }

    @Test
    fun `the search field narrows the videos and offers every chat when none match`() = runComposeUiTest {
        setContent { TmMaterialTheme(dark = true) { view(page()) } }
        onNode(hasSetTextAction()).performTextInput("bowl")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Harbour walk", substring = true)).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("Glazing a bowl", substring = true).assertExists()
        onNodeWithText("Harbour walk", substring = true).assertDoesNotExist()
        onNode(hasSetTextAction()).performTextInput("zzz")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Search all chats")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Search all chats").performClick()
        assertTrue(shell.paletteOpen)
    }

    @Test
    fun `a show in a folder is one tile, as on a chat's page`() = runComposeUiTest {
        val episodes = (1L..3L).map { video(it, "Harbour.Notes.S01E0${4 - it}.mkv") }
        setContent { TmMaterialTheme(dark = true) { view(page(list = episodes)) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Harbour Notes", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("S01E02", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an empty folder says so and offers no play`() = runComposeUiTest {
        setContent { TmMaterialTheme(dark = true) { view(page(list = emptyList())) } }
        onNodeWithText("No videos yet").assertIsDisplayed()
        onNodeWithText("Play newest").assertDoesNotExist()
        onNodeWithText("2 chats").assertIsDisplayed()
    }

    @Test
    fun `a folder with no chat added says why and offers to add it`() = runComposeUiTest {
        com.tmplayer.data.AddedChats.set(com.tmplayer.data.AddedChoice(com.tmplayer.data.AddedMode.Picked, listOf(com.tmplayer.data.AddedChat(9L, "Other"))))
        com.tmplayer.data.FolderBooks.update(com.tmplayer.data.Accounts.stamp) {
            com.tmplayer.data.FolderBook(listOf(com.tmplayer.data.BookFolder(ChatFolderSummary(5, "Recipes"), listOf(10L, 11L))), 7)
        }
        try {
            setContent { TmMaterialTheme(dark = true) { view(page(list = emptyList()).copy(chats = emptyList())) } }
            onNodeWithText("No videos yet").assertDoesNotExist()
            onNodeWithText("Add folder").performClick()
            assertEquals(listOf("add 5"), asked)
        } finally {
            com.tmplayer.data.FolderBooks.clear()
            com.tmplayer.data.AddedChats.set(com.tmplayer.data.AddedChoice())
        }
    }

    @Test
    fun `a folder page lies over where it was opened and going elsewhere lets it go`() {
        openFolder(shell, 5)
        assertEquals(5, shell.folderPage)
        assertEquals(Destination.Home, shell.destination)
        shell.closeFolder()
        assertNull(shell.folderPage)
        openFolder(shell, 5)
        shell.showFolderChats(5)
        assertNull(shell.folderPage)
        assertEquals(Destination.Chats, shell.destination)
        assertEquals(5, shell.chatFolder)
        assertEquals(ChatFilter.All, shell.chatFilter)
    }

    @Test
    fun `the folder route stays for the visit, and a new shell starts on All chats and All`() {
        shell.showFolderChats(5)
        shell.chatFilter = ChatFilter.Unread
        shell.go(Destination.Home)
        shell.go(Destination.Chats)
        assertEquals(5, shell.chatFolder)
        assertEquals(ChatFilter.Unread, shell.chatFilter)
        com.tmplayer.ui.browse.ChatPageVisit.app.appLeft(nowMs = 1_000)
        com.tmplayer.ui.browse.ChatPageVisit.app.appBack(nowMs = 200_000)
        assertNull(shell.chatFolder)
        assertEquals(ChatFilter.All, shell.chatFilter)
    }

    @Test
    fun `the side list shows counts and picks a folder`() = runComposeUiTest {
        val folders = listOf(ChatFolderSummary(5, "Recipes"), ChatFolderSummary(6, "Woodwork"))
        var picked: Int? = null
        setContent {
            TmMaterialTheme(dark = true) { FolderSideList(folders, FolderMarks.of(folders), mapOf(5 to 14), selected = 5, onAll = {}, onFolder = { picked = it }) }
        }
        onNodeWithText("14").assertIsDisplayed()
        onNodeWithText("Woodwork").performClick()
        assertEquals(6, picked)
    }

    private fun shot(name: String, width: Int, dark: Boolean = true, rtl: Boolean = false, content: @Composable () -> Unit) {
        val png = ImageComposeScene(width, 720, Density(1f)) {
            TmMaterialTheme(dark = dark) {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Surface(Modifier.fillMaxSize(), color = Tone.background) { content() }
                }
            }
        }.use { scene ->
            scene.render(0)
            Thread.sleep(300)
            scene.render(500_000_000)
            scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
        }
        assertTrue(png.size > 500)
        val out = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        File(out).apply { mkdirs() }.resolve("$name.png").writeBytes(png)
    }

    private val long = "Recipes and kitchen experiments from everyone in the family, winter and summer"

    @Test
    fun `renders of the page and side list`() {
        shot("folder-wide-dark", 1280) { view(page()) }
        shot("folder-wide-light", 1280, dark = false) { view(page(), onHome = true) }
        shot("folder-wide-long", 1000) { view(page(name = long)) }
        shot("folder-narrow", 720) { view(page(), wide = false) }
        shot("folder-narrow-long-rtl", 720, rtl = true) { view(page(name = long), wide = false) }
        shot("folder-wide-rtl", 1280, rtl = true) { view(page()) }
        shot("folder-empty", 1280) { view(page(list = emptyList())) }
        shot("folder-loading", 1280) { view(page(list = emptyList(), loading = true)) }
        val folders = listOf(ChatFolderSummary(5, "Recipes"), ChatFolderSummary(6, long), ChatFolderSummary(7, "Woodwork"))
        for (rtl in listOf(false, true)) {
            shot("folder-side" + if (rtl) "-rtl" else "", 960, rtl = rtl) {
                Row {
                    FolderSideList(folders, FolderMarks.of(folders), mapOf(5 to 14, 6 to 300), selected = 5, onAll = {}, onFolder = {})
                    FolderVideosLine("Recipes", mark, {})
                }
            }
        }
    }
}
