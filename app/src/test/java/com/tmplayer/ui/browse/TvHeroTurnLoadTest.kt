package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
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
import com.tmplayer.ui.components.SensitiveGate
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A television fetches and decodes nothing for another page while a turn runs (tv-carousel B1):
 * the next page's picture and logo come a second after it. Counted at the transport, where every
 * picture and logo not yet on the device is asked for.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroTurnLoadTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val dir = TemporaryFolder()

    private val before = OnlineMetadata.current

    @After
    fun tearDown() {
        rule.mainClock.autoAdvance = true
        OnlineMetadata.current = before
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val names = listOf("Alder", "Birch", "Cedar", "Damson", "Elm", "Fir")

    /** Every name is a film with a backdrop and a logo; [asked] holds the picture files fetched. */
    private inner class Films : HttpTransport {
        val asked = CopyOnWriteArrayList<String>()
        val urls = CopyOnWriteArrayList<String>()

        // The picture cache outlives a test, so every test has file names of its own.
        private val run = System.nanoTime()

        private fun png(width: Int, height: Int) = ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }.compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()

        private val wide = png(1280, 720)
        private val logo = png(200, 80)

        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = request.url
            urls += url
            names.forEachIndexed { i, name ->
                if ("$run-bd-$name" in url) {
                    asked += "picture $name"
                    return HttpResponse(200, body = wide)
                }
                if ("$run-logo-$name" in url) {
                    asked += "logo $name"
                    return HttpResponse(200, body = logo)
                }
                if ("search/movie" in url && name in url) {
                    val film = """{"id":${70 + i},"title":"$name","original_title":"$name","release_date":"2019-05-01",""" +
                        """"overview":"About $name.","backdrop_path":"/$run-bd-$name.png"}"""
                    return HttpResponse(200, body = """{"results":[$film]}""".toByteArray())
                }
                if ("movie/${70 + i}/images" in url) {
                    val body = """{"logos":[{"file_path":"/$run-logo-$name.png","iso_639_1":"en","width":200,"height":80,""" +
                        """"aspect_ratio":2.5,"vote_average":5.0,"vote_count":3}]}"""
                    return HttpResponse(200, body = body.toByteArray())
                }
            }
            return HttpResponse(200, body = """{"results":[]}""".toByteArray())
        }

        /** The pages fetched for, among [of]. */
        fun pages(of: List<String> = asked) = of.map { it.substringAfter(' ') }.toSet()
    }

    private fun pick(i: Int, sensitive: Boolean = false): FeaturedPick {
        val file = "${names[i]}.2019.1080p.mkv"
        return FeaturedPick(
            ShelfEntry.File(
                MediaItem(
                    chatId = 7, messageId = i + 1L, fileId = i + 1, title = file, sizeBytes = 900_000_000L + i, durationSec = 7_200,
                    mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000 - i, fileName = file,
                    sensitive = sensitive,
                ),
            ),
        )
    }

    private val films = Films()

    /** The pages and whether the carousel is in sight, once [open] has drawn it. */
    private var shownPicks by mutableStateOf<List<FeaturedPick>>(emptyList())
    private var inView by mutableStateOf(true)

    private fun open(picks: List<FeaturedPick> = names.indices.map { pick(it) }, reduced: Boolean = false) {
        val store = MetadataStore(dir.newFile()).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata("load-key", store, MetadataCache(dir.newFolder()), "test", films, sleep = {})
        Thumbnails.trim(true)
        FormFactor.override(true)
        Motion.reduced = reduced
        // By hand from the first frame: left to run, the clock is seconds into the page's rest before a test starts.
        rule.mainClock.autoAdvance = false
        shownPicks = picks
        rule.setContent {
            TMPlayerTheme {
                TvFeaturedCarousel(
                    picks = shownPicks,
                    inView = inView,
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
        val viewRoot = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "ensureTouchMode", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "windowFocusChanged", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Details").requestFocus()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    /** Lets the fetches in flight on their own threads land, without moving the clock on. */
    private fun settle() = repeat(30) {
        rule.waitForIdle()
        Thread.sleep(10)
    }

    /** [ms] of the screen's clock, in slices, so a fetch started part way through is answered in time. */
    private fun pass(ms: Long) {
        var left = ms
        while (left > 0) {
            rule.mainClock.advanceTimeBy(minOf(left, 100))
            rule.waitForIdle()
            Thread.sleep(10)
            left -= 100
        }
        settle()
    }

    private fun right() = rule.onNode(isRoot()).performKeyInput {
        keyDown(Key.DirectionRight)
        keyUp(Key.DirectionRight)
    }

    @Test
    fun `scrolled out of sight the carousel fetches nothing, and catches up once back`() {
        open(picks = listOf(pick(0), pick(1)))
        pass(1_500)
        val rested = films.asked.size
        // Home keeps it composed while the remote is down the rows, where its pages can still be refilled.
        inView = false
        rule.mainClock.advanceTimeByFrame()
        shownPicks = listOf(pick(2), pick(3))
        pass(2_500)
        assertEquals("out of sight", emptyList<String>(), films.asked.drop(rested))
        inView = true
        pass(1_500)
        assertTrue("back in sight: ${films.asked}", "picture Cedar" in films.asked)
    }

    private fun turnsWithoutFetching(reduced: Boolean) {
        open(reduced = reduced)
        // At rest on the first page its neighbours are in.
        pass(1_500)
        assertTrue("${films.asked}", films.asked.containsAll(listOf("picture Birch", "logo Birch")))
        assertTrue("${films.asked}", films.pages().none { it in listOf("Cedar", "Damson", "Elm") })
        val rested = films.asked.size
        right()
        pass(900)
        assertEquals("while the turn runs", emptySet<String>(), films.pages(films.asked.drop(rested)) - "Birch")
        pass(600)
        val after = films.asked.drop(rested)
        assertTrue("$after", after.containsAll(listOf("picture Cedar", "logo Cedar")))
    }

    @Test
    fun `the next page is fetched after the turn, not in it`() = turnsWithoutFetching(reduced = false)

    @Test
    fun `the same with reduced motion on`() = turnsWithoutFetching(reduced = true)

    @Test
    fun `no picture is fetched for a covered page`() {
        val covered = pick(1, sensitive = true)
        assertTrue("the second page is covered", SensitiveGate.hidden(covered.item))
        open(listOf(pick(0), covered, pick(2)))
        pass(3_000)
        assertTrue("${films.asked}", "picture Birch" !in films.asked)
    }

    @Test
    fun `a held key loads only the page it rests on`() {
        open()
        pass(1_500)
        val rested = films.asked.size
        repeat(3) {
            right()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(100)
            rule.waitForIdle()
        }
        pass(800)
        val held = films.pages(films.asked.drop(rested))
        assertEquals("only the page rested on", emptySet<String>(), held - setOf("Birch", "Damson"))
        assertTrue("${films.asked}", films.asked.containsAll(listOf("picture Damson", "logo Damson")))
    }

    /** A Right key of the remote itself: its repeat count and time are what the carousel reads. */
    private fun remote(action: Int, repeat: Int, downAt: Long) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(
                KeyEvent(downAt, rule.mainClock.currentTime, action, KeyEvent.KEYCODE_DPAD_RIGHT, repeat),
            )
        }
        rule.waitForIdle()
    }

    /** Right held: the first repeat after [delayMs], then one every 50 ms, [repeats] in all. */
    private fun hold(delayMs: Long, repeats: Int) {
        val downAt = rule.mainClock.currentTime
        remote(KeyEvent.ACTION_DOWN, 0, downAt)
        for (repeat in 1..repeats) {
            rule.mainClock.advanceTimeBy(if (repeat == 1) delayMs else 50)
            rule.waitForIdle()
            Thread.sleep(10)
            remote(KeyEvent.ACTION_DOWN, repeat, downAt)
        }
        remote(KeyEvent.ACTION_UP, 0, downAt)
    }

    private fun holdLoadsOnlyTheLast(delayMs: Long) {
        open()
        pass(1_500)
        val rested = films.asked.size
        hold(delayMs, 3)
        pass(800)
        val after = films.asked.drop(rested)
        assertEquals("only the page rested on: $after", emptySet<String>(), films.pages(after) - setOf("Birch", "Elm"))
        assertTrue("$after", after.containsAll(listOf("picture Elm", "logo Elm")))
    }

    @Test
    fun `a remote's hold with its first repeat at 500 ms loads only the page rested on`() = holdLoadsOnlyTheLast(500)

    @Test
    fun `a remote's hold with its first repeat at 400 ms loads only the page rested on`() = holdLoadsOnlyTheLast(400)

    @Test
    fun `single presses 700 ms apart each load their page at once`() {
        open()
        pass(1_500)
        for (name in listOf("Birch", "Cedar", "Damson")) {
            val downAt = rule.mainClock.currentTime
            remote(KeyEvent.ACTION_DOWN, 0, downAt)
            remote(KeyEvent.ACTION_UP, 0, downAt)
            pass(700)
            assertTrue("$name: ${films.asked}", films.asked.containsAll(listOf("picture $name", "logo $name")))
        }
    }

    /** The logo at the address the carousel would draw [name]'s from, decoded or not. */
    private fun decoded(name: String): Boolean {
        val file = films.urls.first { "-logo-$name" in it }
        return Thumbnails.peekOnline(file.replace("/original/", "/w500/"), 900, full = true) != null
    }

    @Test
    fun `far logos are fetched at rest and not decoded`() {
        open()
        val far = listOf("Cedar", "Damson", "Elm")
        pass(1_500)
        assertTrue("${films.asked}", films.pages().none { it in far })
        pass(2_500)
        assertTrue("${films.asked}", films.asked.containsAll(far.map { "logo $it" }))
        assertTrue("${films.asked}", far.none { "picture $it" in films.asked })
        assertTrue("a neighbour's logo is decoded", decoded("Birch"))
        assertTrue("a far logo is not", far.none { decoded(it) })
    }

    @Test
    fun `nothing is fetched while a key is held`() {
        open()
        pass(1_500)
        val rested = films.asked.size
        // Three seconds of holding, past the wait for the far logos.
        val downAt = rule.mainClock.currentTime
        remote(KeyEvent.ACTION_DOWN, 0, downAt)
        rule.mainClock.advanceTimeBy(400)
        for (repeat in 1..52) {
            remote(KeyEvent.ACTION_DOWN, repeat, downAt)
            rule.mainClock.advanceTimeBy(50)
            rule.waitForIdle()
            Thread.sleep(10)
        }
        assertEquals(emptyList<String>(), films.asked.drop(rested))
        remote(KeyEvent.ACTION_UP, 0, downAt)
    }

    private fun heldBoxes() = rule.onAllNodes(androidx.compose.ui.test.hasTestTag(HERO_HELD_TAG)).fetchSemanticsNodes().size

    private fun logoOf(name: String) =
        rule.onAllNodes(androidx.compose.ui.test.hasTestTag(HERO_LOGO_TAG) and androidx.compose.ui.test.hasContentDescription(name)).fetchSemanticsNodes().size

    /** Right pressed [times], as one `input keyevent` sends them: single presses, close together. */
    private fun burst(times: Int) = repeat(times) {
        val downAt = rule.mainClock.currentTime
        remote(KeyEvent.ACTION_DOWN, 0, downAt)
        remote(KeyEvent.ACTION_UP, 0, downAt)
        rule.mainClock.advanceTimeBy(80)
        rule.waitForIdle()
    }

    @Test
    fun `a page landed on by a burst has its logo at once, though its decoded copy was dropped`() {
        open()
        pass(5_000)
        Thumbnails.trim(true)
        burst(3)
        // Two frames: less than the key's rest, so nothing has been loaded for the page.
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertEquals("no empty box", 0, heldBoxes())
        assertEquals("the logo of the page landed on", 1, logoOf("Damson"))
    }

    @Test
    fun `a page passed to before its logo is known shows the name, not an empty box`() {
        open()
        pass(1_500)
        burst(3)
        assertEquals("no empty box", 0, heldBoxes())
        rule.onNodeWithText("Damson").assertExists()
        pass(1_500)
        assertEquals("then the logo", 1, logoOf("Damson"))
    }
}
