package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.DetailAction
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.Translator
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.URLDecoder

/** Pictures of the television's one row (DR-1), video and series, for review: `-Pshots=true`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvDetailRowShots {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val dir = TemporaryFolder()

    private val before = OnlineMetadata.current

    @After
    fun tearDown() {
        OnlineMetadata.current = before
        FormFactor.override(false)
        Motion.reduced = false
    }

    private data class Case(
        val name: String,
        val series: Boolean = false,
        val trailer: Boolean = true,
        val language: String = "en",
        val rtl: Boolean = false,
        val begun: Boolean = false,
        /** The button given the remote before the picture, by its key. */
        val focus: Any? = null,
    )

    private fun video(name: String, id: Long = 500) = MediaItem(
        chatId = 2, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 885L * 1024 * 1024,
        durationSec = 5_400, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_790_000_000,
        fileName = name, width = 1920, height = 1080,
    )

    private var trailerKnown = true

    private val canned = HttpTransport { request ->
        val url = URLDecoder.decode(request.url, "UTF-8")
        val videos = if (trailerKnown) {
            """[{"site":"YouTube","key":"YE7VzlLtp-4","type":"Trailer","official":true,"iso_639_1":"en","published_at":"2008-05-20"}]"""
        } else {
            "[]"
        }
        val story = "A rabbit's quiet morning is broken by three rodents, and the meadow is not the same after he answers them."
        val rest = """"genres":[{"name":"Animation"},{"name":"Comedy"}],"vote_average":6.5,"vote_count":200,"credits":{"cast":[],"crew":[]},"videos":{"results":$videos},"recommendations":{"results":[]},"similar":{"results":[]}"""
        val body = when {
            "search/movie" in url && "Meadow" in url ->
                """{"results":[{"id":1,"title":"Meadow Morning","original_title":"Meadow Morning","release_date":"2008-04-10","overview":"$story","poster_path":null,"backdrop_path":null}]}"""
            "/movie/1?" in url -> """{"id":1,"overview":"$story","runtime":90,$rest,"release_dates":{"results":[]}}"""
            "search/tv" in url && "Harbour" in url ->
                """{"results":[{"id":2,"name":"Harbour Notes","original_name":"Harbour Notes","first_air_date":"2020-01-01","overview":"$story","poster_path":null,"backdrop_path":null}]}"""
            "/tv/2?" in url -> """{"id":2,"overview":"$story","number_of_seasons":1,$rest,"content_ratings":{"results":[]},"seasons":[]}"""
            else -> return@HttpTransport HttpResponse(404, body = "{}".toByteArray())
        }
        HttpResponse(200, body = body.toByteArray())
    }

    private var case by mutableStateOf<Case?>(null)

    private fun shoot(suffix: String, cases: List<Case>) {
        FormFactor.override(true)
        Motion.reduced = true
        val episodes = (1..4).map { video("Harbour.Notes.S01E0$it.mkv", 600L + it) }
        val show = SeriesShelf.arrange(episodes).filterIsInstance<ShelfEntry.Show>().single().series
        val half = WatchPoint(positionMs = 39 * 60_000L, durationMs = 90 * 60_000L)
        rule.setContent {
            val c = case ?: return@setContent
            key(c) {
                val s = Translator.load(c.language)
                CompositionLocalProvider(LocalSeriesWatch provides SeriesWatch.None) {
                    TMPlayerTheme {
                        // Inside the theme, which sets the app's own language and direction.
                        CompositionLocalProvider(
                            LocalStrings provides s,
                            LocalLayoutDirection provides if (c.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                        ) {
                            Box(Modifier.fillMaxSize().background(Tone.background)) {
                                if (c.series) {
                                    SeriesPanel(
                                        series = show,
                                        watch = SeriesWatch(point = { half.takeIf { c.begun } }, finished = { false }),
                                        onPlay = {},
                                        onDownload = {},
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(start = Tv.SafeH, end = Tv.SafeH, bottom = Tv.SafeV),
                                        showActions = ShowActions(chatTitle = "Film Club", watchLater = false, onWatchLater = {}, onMark = {}),
                                    )
                                } else {
                                    fun row(action: DetailAction, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) =
                                        DetailRow(action, label, icon, onSelect = {})
                                    MediaDetailScreen(
                                        video("Meadow.Morning.2008.1080p.mkv"), "Film Club", half.takeIf { c.begun }, false,
                                        listOf(
                                            row(DetailAction.Play, if (c.begun) s.commonResume else s.commonPlay, TmIcons.Play),
                                            row(DetailAction.Download, s.gridDownload, TmIcons.Download),
                                            row(DetailAction.AddWatchLater, s.detailWatchLaterAdd, TmIcons.Clock),
                                            row(DetailAction.MarkWatched, s.gridMarkWatched, TmIcons.Check),
                                            row(DetailAction.AddToList, s.listsAddTo, TmIcons.List),
                                        ),
                                        onClose = {},
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        val window = rule.activity.window.decorView
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            window.parent, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            window.parent, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        val out = File("../design/tv-detail-row-2026-12-23").apply { mkdirs() }
        cases.forEach { c ->
            trailerKnown = c.trailer
            OnlineMetadata.current = OnlineMetadata(
                buildKey = "test-key",
                store = MetadataStore(dir.newFile()),
                cache = MetadataCache(dir.newFolder()),
                appVersion = "test",
                http = canned,
            )
            case = c
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(600)
            runCatching { rule.waitUntil(8_000) { rule.onAllNodesWithTag(PRIORITY_ACTION_TAG_PREFIX + "trailer").fetchSemanticsNodes().isNotEmpty() == c.trailer } }
            // Pictures come from worker threads: a few turns of the clock and the looper let them land.
            repeat(8) {
                Thread.sleep(150)
                rule.mainClock.advanceTimeBy(1_500)
                rule.waitForIdle()
            }
            c.focus?.let {
                rule.onNodeWithTag(PRIORITY_ACTION_TAG_PREFIX + it).requestFocus()
                rule.mainClock.advanceTimeBy(500)
                rule.waitForIdle()
            }
            rule.runOnUiThread {
                val bitmap = Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888)
                window.draw(Canvas(bitmap))
                File(out, "${c.name}-$suffix.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    private val all = listOf(
        Case("video"),
        Case("video-no-trailer", trailer = false),
        Case("video-begun-de", language = "de", begun = true),
        Case("video-ar", language = "ar", rtl = true),
        Case("series", series = true),
        Case("series-no-trailer", series = true, trailer = false),
        Case("series-begun-de", series = true, language = "de", begun = true),
        Case("series-ar", series = true, language = "ar", rtl = true),
    )

    @Test
    fun `1080p`() = shoot("1080p", all)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun `540p`() = shoot("540p", all)

    @Test
    fun `font 1_3`() {
        RuntimeEnvironment.setFontScale(1.3f)
        shoot("font13", all + Case("video-begun-de-focus-watched", language = "de", begun = true, focus = DetailAction.MarkWatched))
    }
}
