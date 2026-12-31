package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.tmplayer.data.Account
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchSort
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.assumeShots
import com.tmplayer.desktop.player.MenuAt
import com.tmplayer.desktop.player.MenuPage
import com.tmplayer.desktop.player.PlaybackStatus
import com.tmplayer.desktop.player.PlayerMenu
import com.tmplayer.desktop.player.PlayerTheme
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.i18n.L
import com.tmplayer.player.Stereo3d
import com.tmplayer.ui.browse.SearchFilterChips
import com.tmplayer.ui.connect.SignInHelpLink
import com.tmplayer.ui.i18n.ProvideStrings
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The desktop's menus drawn for a look (batch 18, X4): the player menu and its 3D page, a video's
 * right click menu at the window's corner, the account menu and the shared dropdowns, at 800 and
 * 1280 wide and at scale 1.5. The frames land in build/expressive-menus.
 */
@OptIn(ExperimentalTestApi::class)
class ExpressiveMenuShotsTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-menus").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-menus-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-menus-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    private val item = MediaItem(
        chatId = 1, messageId = 1, fileId = 0, title = "Coast walk, day 2", sizeBytes = 400_000_000, durationSec = 2600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "Coast walk.mkv",
    )

    private val sizes = listOf(Triple("800", 800, 600) to 1f, Triple("1280", 1280, 720) to 1f, Triple("1280-x1.5", 1280, 720) to 1.5f)

    @Test
    fun shots() {
        assumeShots()
        for ((size, density) in sizes) {
            val (name, width, height) = size
            for (page in listOf(MenuPage.Main, MenuPage.Stereo)) {
                shot("player-${page.name.lowercase()}-$name", width, height, density) {
                    PlayerTheme {
                        Box(Modifier.fillMaxSize().background(Color(0xFF203040))) {
                            Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Menu(page) }
                        }
                    }
                }
            }
            for (dark in listOf(true, false)) {
                val theme = if (dark) "dark" else "light"
                shot("rightclick-$name-$theme", width, height, density) {
                    TmMaterialTheme(dark = dark) {
                        Surface(Modifier.fillMaxSize(), color = Tone.background) {
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                                    TileMenu(shell, item, "Weekend Clips", expanded = true, onDismiss = {}, extra = null, watchedToggle = false, onDetails = {})
                                }
                            }
                        }
                    }
                }
                shell.profileOpen = true
                shot("account-$name-$theme", width, height, density) {
                    TmMaterialTheme(dark = dark) {
                        Surface(Modifier.fillMaxSize(), color = Tone.background) {
                            NavFrame(shell, null, Account(name = "Asha Rao", username = "asha", miniThumbnail = null, photoFileId = 0)) {}
                        }
                    }
                }
                shell.profileOpen = false
            }
        }
        for (dark in listOf(true, false)) {
            val theme = if (dark) "dark" else "light"
            menu("search-filters-$theme", dark, { onNodeWithTag("search-filters-button").performClick() }) {
                SearchFilterChips(SearchFilters(), SearchSort.BestMatch, {}, {})
            }
            menu("search-folder-$theme", dark, { onNodeWithTag("search-folder").performClick() }) {
                SearchFilterChips(
                    SearchFilters(), SearchSort.BestMatch, {}, {},
                    folders = listOf(ChatFolderSummary(1, "Friends"), ChatFolderSummary(2, "Recipes")),
                )
            }
            menu("sign-in-help-$theme", dark, { onNodeWithText(L.connectGetHelp).performClick() }) {
                SignInHelpLink(onProxy = {}, onSendLogs = {}, sendLogsLabel = "Send logs")
            }
        }
    }

    @Composable
    private fun Menu(page: MenuPage) {
        PlayerMenu(
            menu = MenuAt(page, MenuAt.Anchor.Subtitles),
            status = PlaybackStatus(opened = true, durationMs = 2_634_000, positionMs = 1_260_000, playing = true, stereo = Stereo3d(Stereo3d.Layout.SideBySide)),
            tracks = emptyList(), fullscreen = false, ignoreClicks = true, miniPlayerAvailable = true, alwaysOnTopAvailable = true,
            fromTelegram = true, savable = true, watchedLabel = L.playerMarkWatched, sleepTimer = null,
            onOpenMenu = {}, onClose = {}, onAction = {},
        )
    }

    private fun shot(name: String, width: Int, height: Int, density: Float, content: @Composable () -> Unit) {
        ImageComposeScene(width, height, Density(density)) { ProvideStrings { content() } }.use { scene ->
            scene.render(0)
            Thread.sleep(300)
            scene.render(500_000_000)
            Thread.sleep(200)
            save(name, scene.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    /** The open dropdown alone, after [open] pressed its button. */
    private fun menu(name: String, dark: Boolean, open: androidx.compose.ui.test.ComposeUiTest.() -> Unit, content: @Composable () -> Unit) = runComposeUiTest {
        setContent { ProvideStrings { TmMaterialTheme(dark = dark) { Surface { Column(Modifier.padding(8.dp)) { content() } } } } }
        open()
        waitForIdle()
        val roots = onAllNodes(isRoot())
        val last = roots.fetchSemanticsNodes().lastIndex
        val bitmap = roots[last].captureToImage().asSkiaBitmap()
        save(name, Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    private fun save(name: String, png: ByteArray) {
        File("build/expressive-menus").apply { mkdirs() }.resolve("$name.png").writeBytes(png)
    }
}
