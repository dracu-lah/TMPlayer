package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.Thumbnails
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.online.HeroLogoLog
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.ByteArrayOutputStream

/** A turned or refilled page never wears the logo of the page before (TH-1). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroPageTurnTest {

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

    /** Two films; only the first has a logo. */
    private class TwoFilms : HttpTransport {
        private val png = ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }.compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()

        private fun film(id: Int, title: String) =
            """{"results":[{"id":$id,"title":"$title","original_title":"$title","release_date":"2019-05-01","overview":"About $title."}]}"""

        var gone = false

        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = request.url
            val body = when {
                "search/movie" in url && "Night" in url -> film(77, "Night Train")
                "search/movie" in url && "Paper" in url -> film(78, "Paper Moons")
                "movie/77/images" in url ->
                    """{"logos":[{"file_path":"/turn-logo.png","iso_639_1":"en","width":200,"height":80,"aspect_ratio":2.5,"vote_average":5.0,"vote_count":3}]}"""
                "/turn-logo.png" in url && gone -> return HttpResponse(404, body = ByteArray(0))
                "/turn-logo.png" in url -> return HttpResponse(200, body = png)
                else -> """{"results":[]}"""
            }
            return HttpResponse(200, body = body.toByteArray())
        }
    }

    private fun pick(id: Int, name: String): FeaturedPick {
        val file = "$name.2019.1080p.mkv"
        return FeaturedPick(
            ShelfEntry.File(
                MediaItem(
                    chatId = 7, messageId = id.toLong(), fileId = id, title = file, sizeBytes = 900_000_000L + id, durationSec = 7_200,
                    mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000 - id, fileName = file,
                ),
            ),
        )
    }

    private val night = pick(1, "Night.Train")
    private val paper = pick(2, "Paper.Moons")
    private var picks by mutableStateOf(listOf(night, paper))

    private val films = TwoFilms()
    private lateinit var online: OnlineMetadata

    private fun open() {
        val store = MetadataStore(dir.newFile()).apply { update { it.copy(enabled = true) } }
        online = OnlineMetadata("turn-key", store, MetadataCache(dir.newFolder()), "test", films, sleep = {})
        OnlineMetadata.current = online
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                TvFeaturedCarousel(
                    picks = picks,
                    height = tvFeaturedHeight(540.dp),
                    start = 48.dp,
                    end = 48.dp,
                    watch = SeriesWatch(point = { null }, finished = { false }),
                    chatTitle = { "Weekend" },
                    active = false,
                    onPlay = { _, _ -> },
                    onDetails = {},
                )
            }
        }
        // A remote's window: out of touch mode, with the window's focus.
        val viewRoot = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "ensureTouchMode", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "windowFocusChanged", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag(HERO_LOGO_TAG)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun showsSecondWithoutALogo() {
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("About Paper Moons.")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasTestTag(HERO_LOGO_TAG)).assertDoesNotExist()
    }

    @Test
    fun `the page before keeps its logo when the picture cache drops it, and is counted`() {
        val lines = mutableListOf<String>()
        HeroLogoLog.sink = { lines.add(it) }
        try {
            open()
            rule.onNodeWithText("Details").requestFocus()
            rule.onNodeWithText("Details").performKeyInput { pressKey(Key.DirectionRight) }
            showsSecondWithoutALogo()
            rule.waitForIdle()
            // Gone from the picture cache and from the disk, and not to be fetched again.
            films.gone = true
            online.purgeImages()
            Thumbnails.trim(true)
            rule.onNodeWithText("Details").performKeyInput { pressKey(Key.DirectionLeft) }
            rule.onNodeWithText("Play").performKeyInput { pressKey(Key.DirectionLeft) }
            rule.waitUntil(10_000) { rule.onAllNodes(hasText("About Night Train.")).fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
            rule.onNode(hasTestTag(HERO_LOGO_TAG)).assertExists()
        } finally {
            HeroLogoLog.sink = null
        }
        assertTrue("$lines", lines.any { it.startsWith("heroLogo result=shown source=tmdb ms=") })
        assertTrue("$lines", lines.any { it.startsWith("heroLogo result=unsettled source=none ms=") })
        assertTrue("$lines", lines.size <= 5 && lines.none { "Night" in it || "Weekend" in it })
    }

    @Test
    fun `a turn leaves the logo behind`() {
        open()
        rule.onNodeWithText("Details").requestFocus()
        rule.onNodeWithText("Details").performKeyInput { pressKey(Key.DirectionRight) }
        showsSecondWithoutALogo()
    }

    @Test
    fun `a refill that replaces the page leaves the logo behind`() {
        open()
        picks = listOf(paper)
        showsSecondWithoutALogo()
    }
}
