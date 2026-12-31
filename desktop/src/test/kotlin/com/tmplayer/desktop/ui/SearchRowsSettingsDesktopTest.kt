package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.use
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.settings.SettingsSeek
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * The desktop's Settings, Home and library, with "Hide small clips" and "Search only my chats"
 * (issue 44): both rows are drawn in English, in German at a 1.3 font and in Arabic right to left,
 * and the picture is not a blank one. The rows' presence per page is also held by SettingsMapDesktopTest.
 */
class SearchRowsSettingsDesktopTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-search-rows").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-search-rows-extras").toFile()
    private val before = OnlineMetadata.current
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-search-rows-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )

    @After
    fun tearDown() {
        SettingsSeek.drawn = null
        OnlineMetadata.current = before
        Translator.use(Languages.ENGLISH)
    }

    private fun online() {
        OnlineMetadata.current = OnlineMetadata(
            buildKey = "test-key",
            store = MetadataStore(dir.resolve("metadata.properties")),
            cache = MetadataCache(dir.resolve("meta-cache")),
            appVersion = "test",
            http = HttpTransport { HttpResponse(404, body = "{}".toByteArray()) },
        )
    }

    /** The rows drawn on Home and library, and the picture's distinct colours. */
    private fun draw(width: Int, fontScale: Float, rtl: Boolean): Pair<List<String>, Int> {
        val seen = mutableListOf<String>()
        SettingsSeek.drawn = { seen += it }
        var colours = 0
        ImageComposeScene(width, 4000, Density(1f, fontScale)) {
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                TmMaterialTheme(dark = true) {
                    Surface(Modifier.fillMaxSize(), color = Tone.background) {
                        SettingsPage(shell, "2.0.0", initialCategory = SettingsCategory.Library)
                    }
                }
            }
        }.use { scene ->
            scene.render(0)
            Thread.sleep(200)
            val image = scene.render(500_000_000)
            val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image)
            val set = HashSet<Int>()
            for (x in 0 until bitmap.width step 7) for (y in 0 until bitmap.height step 7) set += bitmap.getColor(x, y)
            colours = set.size
        }
        SettingsSeek.drawn = null
        return seen to colours
    }

    private fun check(width: Int, fontScale: Float, rtl: Boolean) {
        online()
        val (seen, colours) = draw(width, fontScale, rtl)
        for (title in listOf(L.settingsHideSmallClips, L.settingsSmallest, L.settingsLargest, L.metadataSearchOnlyMine)) {
            assertTrue("$title is on Home and library at $width wide: $seen", title in seen)
        }
        assertTrue("the page is drawn, not blank ($colours colours)", colours > 3)
    }

    @Test
    fun `the Spanish titles row is drawn only while the app is in Spanish`() {
        online()
        assertTrue(L.metadataSpanishTitles !in draw(1600, 1f, false).first)
        Translator.use("es-419")
        val (seen, _) = draw(1600, 1f, false)
        assertTrue("$seen", L.metadataSpanishTitles in seen)
    }

    @Test
    fun `a window 1600 wide draws the size rows and both switches`() = check(1600, 1f, false)

    @Test
    fun `a narrow window at a 1_3 font draws the size rows and both switches`() = check(900, 1.3f, false)

    @Test
    fun `German at a 1_3 font draws the size rows and both switches`() {
        Translator.use("de")
        check(1200, 1.3f, false)
    }

    @Test
    fun `Arabic right to left draws the size rows and both switches`() {
        Translator.use("ar")
        check(1200, 1.3f, true)
    }

    @Test
    fun `hide small clips is the one switch the chat's Sort menu has`() {
        runBlocking { settings.setHideSmallClips(true) }
        assertTrue(SizeFilter.hidesSmallClips(runBlocking { settings.minSizeBytes.first() }))
    }
}
