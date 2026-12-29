package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.tmplayer.data.EpisodeGuide
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.WatchPoint
import com.tmplayer.online.MetaEpisode
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.tmplayer.data.Series
import com.tmplayer.online.OnlineMetadata
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The series page's episode list as a streaming app draws it: held episodes with the provider's
 * title, air date, running time and overview, the file size last, a watched tick and a progress
 * line; episodes the chat lacks as dimmed cards with a tag, never a control. Drawn to PNGs under
 * `build/device-test/review/` for the phone (both ways, a larger font), the television, a tablet
 * and an open foldable, and walked with a remote: Down and Up pass over the gaps.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeriesEpisodeRowsRenderTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    private var nextId = 1L

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun video(name: String, sizeBytes: Long = 2_700_000_000): MediaItem {
        val id = nextId++
        return MediaItem(
            chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = sizeBytes,
            durationSec = 2_580, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = (1000 - id).toInt(), fileName = name,
        )
    }

    private fun held(): List<SeriesEpisode> =
        SeriesShelf.arrange(listOf(1, 2, 5, 6).map { video("Blue.Box.S02E%02d.1080p.mkv".format(it)) })
            .filterIsInstance<ShelfEntry.Show>().single().series.episodes

    private fun guide(number: Int, name: String, airDate: String, overview: String = "") =
        MetaEpisode(season = 2, number = number, name = name, overview = overview, airDate = airDate, runtimeMin = 24)

    private fun gap(number: Int, name: String, airDate: String, state: EpisodeGuide.State, overview: String = "") =
        EpisodeGuide.Row.Gap(EpisodeGuide.Episode(2, number, null, guide(number, name, airDate, overview), state))

    /** E1 watched, E2 half way, E3 and E4 not in the chat (E4 not aired), E5 and E6 held. */
    private fun rows(): List<EpisodeGuide.Row> {
        val have = held()
        val words = "Taiki and Chinatsu wait for the bus, and the team heads to the regional meet."
        return listOf(
            EpisodeGuide.Row.Have(have[0], guide(1, "The Long Way Round", "2024-10-03", words)),
            EpisodeGuide.Row.Have(have[1], guide(2, "Second Wind", "2024-10-10", words)),
            gap(3, "A Rival Appears", "2024-10-17", EpisodeGuide.State.Missing, words),
            gap(4, "The Night Before", "2099-10-24", EpisodeGuide.State.Upcoming),
            EpisodeGuide.Row.Have(have[2], guide(5, "Open Court", "2024-10-31")),
            EpisodeGuide.Row.Have(have[3], null),
        )
    }

    private fun content(activity: ComponentActivity, large: Boolean) {
        val rows = rows()
        activity.setContent {
            TmMaterialTheme(dark = true) {
                LazyColumn(
                    Modifier.fillMaxSize().background(Tone.background).padding(horizontal = if (large) 48.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is EpisodeGuide.Row.Have -> EpisodeRow(
                                episode = row.episode,
                                point = if (row.episode.episode == 2 || row.episode.episode == 3) WatchPoint(900_000, 2_580_000) else null,
                                // Episode 3 is watched yet another copy kept a place: its bar is full.
                                finished = row.episode.episode == 1 || row.episode.episode == 3,
                                upNext = row.episode.episode == 2,
                                onClick = {},
                                guide = row.meta,
                                name = row.meta?.name,
                                showOverview = true,
                                large = large,
                            )
                            is EpisodeGuide.Row.Gap -> GapRow(row.episode, large = large)
                            is EpisodeGuide.Row.Pack -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun idle() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }

    private fun render(tv: Boolean, large: Boolean, out: String) {
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        content(activity, large)
        idle()
        val all = nodes(activity)
        // The gaps are read as one line each, and nothing in them takes the focus.
        val spoken = all.mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        assertTrue(spoken.toString(), "Episode 3, not in this chat" in spoken)
        // The rows are flat and slim now, so even a short screen (a television, a phone on its side) shows both gaps.
        assertTrue(spoken.toString(), spoken.any { it.startsWith("Episode 4, airs ") })
        val gaps = all.filter { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("Episode ") } == true }
        assertEquals(2, gaps.size)
        gaps.forEach { assertNull("a gap is not focusable", it.config.getOrNull(SemanticsProperties.Focused)) }
        // The held episodes carry the provider's title, and in the line of facts (after where it was left) the running time, the day
        // only where there is room for it (a television, a large window), and never the file's size.
        val texts = all.flatMap { words(it) }
        assertTrue(texts.toString(), texts.any { it.contains("43m") && it.contains("Oct 3, 2024") == (tv || large) })
        assertTrue(texts.toString(), texts.none { it.endsWith("GB") })
        // The code stands on the picture, once per held episode.
        assertTrue(texts.toString(), "S2 E1" in texts && "S2 E2" in texts)
        assertTrue(texts.toString(), "Not in this chat" in texts)

        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun phone() = render(tv = false, large = false, out = "episodes-phone.png")

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneLandscape() = render(tv = false, large = false, out = "episodes-phone-land.png")

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi", fontScale = 1.3f)
    fun phoneFontScale13() = render(tv = false, large = false, out = "episodes-phone-font13.png")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun television() = render(tv = true, large = false, out = "episodes-tv.png")

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tablet() = render(tv = false, large = true, out = "episodes-tablet.png")

    @Test
    @Config(sdk = [35], qualifiers = "w673dp-h841dp-port-night-xhdpi")
    fun foldableOpen() = render(tv = false, large = true, out = "episodes-foldable.png")

    /**
     * By remote alone: from the first episode, Down passes over the missing one and the unaired one
     * to the fifth, the sixth is next, and Up walks back the same way. A gap never holds the focus.
     */
    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun theRemotePassesOverTheGaps() {
        FormFactor.override(true)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.window.decorView.dispatchWindowFocusChanged(true)
        content(activity, large = false)
        idle()
        val _ = nodes(activity).first { "S2 E1" in words(it) }.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
        idle()
        assertTrue(here(activity), here(activity).contains("S2 E1"))
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Down from E1 reaches the second episode: ${here(activity)}", here(activity).contains("S2 E2"))
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Down passes over both gaps: ${here(activity)}", here(activity).contains("S2 E5"))
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(here(activity), here(activity).contains("S2 E6"))
        press(activity, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(here(activity), here(activity).contains("S2 E5"))
        press(activity, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("Up passes over both gaps: ${here(activity)}", here(activity).contains("S2 E2"))
    }

    private fun here(activity: ComponentActivity): String =
        nodes(activity).filter { it.config.getOrNull(SemanticsProperties.Focused) == true }.joinToString(";") { words(it).joinToString("/") }

    private fun press(activity: ComponentActivity, code: Int) {
        val now = SystemClock.uptimeMillis()
        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        idle()
        layOut(activity.window.decorView)
    }

    /** The layout pass a device's next frame does: idling alone leaves a scrolled row where it was. */
    private fun layOut(view: View) {
        if (view is ViewRootForTest) view.measureAndLayoutForTest()
        if (view is ViewGroup) for (i in 0 until view.childCount) layOut(view.getChildAt(i))
    }

    private fun nodes(activity: ComponentActivity): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walk(view: View) {
            if (view is ViewRootForTest) out += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(activity.window.decorView)
        return out
    }

    private fun words(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    // Moved from SeriesPhoneScrollTest: same tests, same assertions.
    /**
     * The same long show on a phone (the Die Bergretter report, 2026-11-07): 18 seasons, the last with
     * 31 episodes and a sixth in two halves. A finger scrolls the page to the end, the halves are two
     * cards with their own labels, and the season tabs row scrolls sideways.
     */

    private fun seriesPhoneScrollVideo(name: String): MediaItem {
        val id = nextId++
        return MediaItem(
            chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 400_000_000,
            durationSec = 2600, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = (1000 - id).toInt(), fileName = name,
        )
    }

    @Test
    @Config(sdk = [28], qualifiers = "w411dp-h891dp-port-notnight-xhdpi")
    fun `a finger reaches the last episode of a long season and the halves are two cards`() {
        FormFactor.override(false)
        val names = buildList {
            for (season in 1..17) for (ep in 1..3) add("Die Bergretter - S%02d E%02d.mp4".format(season, ep))
            for (ep in 1..30) {
                if (ep == 6) {
                    add("Die Bergretter - S18 E06b - Teil 2.mp4")
                    add("Die Bergretter - S18 E06a - Teil 1.mp4")
                } else {
                    add("Die Bergretter - S18 E%02d.mp4".format(ep))
                }
            }
        }
        val series = SeriesShelf.arrange(names.map(::seriesPhoneScrollVideo)).filterIsInstance<ShelfEntry.Show>().single().series
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val watch = SeriesWatch(point = { null }, finished = { false })
        activity.setContent {
            TmMaterialTheme(dark = true) {
                SeriesPanel(
                    series = series,
                    watch = watch,
                    onPlay = {},
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                )
            }
        }
        repeat(3) { Thread.sleep(250); idle() }

        // Down to the season tabs (the second item of the page's list).
        val _ = nodes(activity).first { it.config.getOrNull(SemanticsActions.ScrollToIndex) != null }
            .config[SemanticsActions.ScrollToIndex].action?.invoke(1)
        idle()
        // The tabs row scrolls sideways: 18 tabs are wider than the phone.
        val row = nodes(activity).first { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }
        assertTrue("the tab row has room to scroll", row.config[SemanticsProperties.HorizontalScrollAxisRange].maxValue() > 0f)

        // Pick the long season, then a finger flick to the end of the list.
        val _ = nodes(activity).first { words(it).contains("Season 18") && it.config.getOrNull(SemanticsActions.OnClick) != null }
            .config[SemanticsActions.OnClick].action?.invoke()
        idle()
        val list = nodes(activity).first { it.config.getOrNull(SemanticsActions.ScrollToIndex) != null }
        val _ = list.config[SemanticsActions.ScrollToIndex].action?.invoke(7)
        idle()
        val middle = nodes(activity).flatMap(::words)
        assertTrue("the halves are two cards with their own labels: $middle", middle.contains("S18 E6a") && middle.contains("S18 E6b"))
        val _ = list.config[SemanticsActions.ScrollToIndex].action?.invoke(32)
        idle()
        val end = nodes(activity).flatMap(::words)
        assertTrue("the last episode is reachable: $end", end.contains("S18 E30"))
    }

    // Moved from SeriesTvScrollTest: same tests, same assertions.

    private var metadata: OnlineMetadata? = null

    @After
    fun seriesTvScrollTearDown() {
        FormFactor.override(false)
        OnlineMetadata.current = metadata
    }

    private fun seriesTvScrollVideo(name: String): MediaItem {
        val id = nextId++
        return MediaItem(
            chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 400_000_000,
            durationSec = 2600, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = (1000 - id).toInt(), fileName = name,
        )
    }

    private fun bergretter(): Series {
        val names = buildList {
            for (season in 1..17) for (ep in 1..3) add("Die Bergretter - S%02d E%02d.mp4".format(season, ep))
            for (ep in 1..30) {
                if (ep == 6) {
                    add("Die Bergretter - S18 E06b - Teil 2.mp4")
                    add("Die Bergretter - S18 E06a - Teil 1.mp4")
                } else {
                    add("Die Bergretter - S18 E%02d.mp4".format(ep))
                }
            }
        }
        val entries = SeriesShelf.arrange(names.map(::seriesTvScrollVideo))
        return entries.filterIsInstance<ShelfEntry.Show>().single().series
    }

    /**
     * The Die Bergretter report (2026-11-07), by remote alone: 18 season tabs, then a season of 31
     * episodes whose sixth is posted in two halves (E06a, E06b, one season and episode number).
     * Right walks the tabs to the last, Down enters the episodes, and every one is focused in
     * turn, the halves apart, each inside the screen, to the last; Up comes back to the tabs.
     */
    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the remote reaches the last season tab and every episode of a long season, halves apart`() {
        val activity = open(bergretter())
        focusPlay(activity)
        // The one row of actions steps down to the seasons (DR-1), and they to the episodes.
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        seriesTvScrollHere(activity).let { assertTrue("Down from Play lands on the seasons: $it", it.startsWith("Season 1@") || it.startsWith("Season 1/")) }
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        seriesTvScrollHere(activity).let { assertTrue("Down again lands on the first episode: $it", it.contains("Episode 1")) }
        press(activity, KeyEvent.KEYCODE_DPAD_UP)
        seriesTvScrollHere(activity).let { assertTrue("Up from the episodes lands on the season shown: $it", it.startsWith("Season 1@") || it.startsWith("Season 1/")) }
        repeat(17) { press(activity, KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue("Right x17 reaches Season 18", seriesTvScrollHere(activity).let { it.startsWith("Season 18@") || it.startsWith("Season 18/") })
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("Right at the last tab stays on it", seriesTvScrollHere(activity).let { it.startsWith("Season 18@") || it.startsWith("Season 18/") })

        awaitShown(activity, "Season 18")
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        val stops = mutableListOf(seriesTvScrollHere(activity))
        repeat(30) {
            press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
            stops += seriesTvScrollHere(activity)
        }
        val labels = stops.map { stop -> Regex("S18 E\\d+[ab]?").find(stop)?.value }
        assertEquals("every episode in turn, never stuck: $labels", 31, labels.distinct().size)
        assertEquals("first stop ${stops.take(2)}", "S18 E1", labels.first())
        assertEquals("S18 E30", labels.last())
        assertTrue("the halves are told apart", labels.containsAll(listOf("S18 E6a", "S18 E6b")))
        stops.forEach { stop ->
            val bottom = Regex("@y(-?\\d+)-(\\d+)").find(stop)?.groupValues?.get(2)?.toInt() ?: Int.MAX_VALUE
            assertTrue("each focused card is on the 1080 px screen: $stop", bottom in 1..1080)
        }
        // One more Down at the last card keeps the remote in the page: on what is under the list
        // when there is something (a show's cast, with online metadata), else on the last card,
        // never on nothing. ("@y" is only written for a focused node.)
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        seriesTvScrollHere(activity).let { assertTrue("past the last episode the focus stays in the page: $it", it.contains("@y")) }
        var ups = 0
        while (!seriesTvScrollHere(activity).startsWith("Season") && ups++ < 80) press(activity, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("Up walks back to the season tabs: ${here(activity)}", seriesTvScrollHere(activity).let { it.startsWith("Season 18@") || it.startsWith("Season 18/") })
    }

    // The rest on a tab is a real-time delay here, so a Down right after Right usually comes before
    // it. A machine slow enough to rest first must land in the same place.
    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a Down pressed before the season tab's rest enters that season, not the one left`() {
        val activity = open(bergretter())
        focusPlay(activity)
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        press(activity, KeyEvent.KEYCODE_DPAD_RIGHT)
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        seriesTvScrollHere(activity).let { assertTrue("Down enters season 2: $it", it.contains("S2 E1")) }
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `a viewer at episode 7 is two presses from it, one Down to the seasons and one to the card`() {
        val series = SeriesShelf.arrange((1..10).map { seriesTvScrollVideo("Die Bergretter - S01 E%02d.mp4".format(it)) })
            .filterIsInstance<ShelfEntry.Show>().single().series
        val activity = open(series, finished = { it.fileName.substringBefore(".mp4").takeLast(2).toInt() <= 6 })
        focusPlay(activity, "Continue ")
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        seriesTvScrollHere(activity).let { assertTrue("Down from Play lands on the season: $it", it.startsWith("Season 1")) }
        press(activity, KeyEvent.KEYCODE_DPAD_DOWN)
        seriesTvScrollHere(activity).let { assertTrue("Down from the season lands on up next: $it", it.contains("Episode 7")) }
    }

    /** Waits for [season] to be the one shown: its tab is picked after a real-time delay that idling does not move on. */
    private fun awaitShown(activity: ComponentActivity, season: String) {
        val until = System.nanoTime() + 5_000_000_000L
        while (nodes(activity).none { season in words(it) && it.config.getOrNull(SemanticsProperties.Selected) == true }) {
            assertTrue("$season is shown", System.nanoTime() < until)
            Thread.sleep(20)
            idle()
        }
        // The season just shown is composed; lay it out and let what follows run.
        layOut(activity.window.decorView)
        idle()
    }

    /** The focused control's words, its box in the window with scrolling taken off, and the rows' scroll. */
    private fun seriesTvScrollHere(activity: ComponentActivity): String {
        val all = nodes(activity)
        val focused = all.filter { it.config.getOrNull(SemanticsProperties.Focused) == true }
        val scrolls = all.mapNotNull { n ->
            n.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.let { "h" + it.value().toInt() + "/" + it.maxValue().toInt() + "w" + n.size.width }
        }
        return focused.joinToString(";") {
            words(it).take(3).joinToString("/") + "@y" + it.boundsInRoot.top.toInt() + "-" + it.boundsInRoot.bottom.toInt() + " x=" + it.positionInRoot.x.toInt() + "+" + it.size.width
        } + " " + scrolls
    }

    private fun focusPlay(activity: ComponentActivity, word: String = "Play ") {
        val _ = nodes(activity).first { words(it).any { w -> w.startsWith(word) } }
            .config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
        idle()
    }

    private fun open(series: Series, finished: (MediaItem) -> Boolean = { false }): ComponentActivity {
        FormFactor.override(true)
        // The page as the chats alone draw it. The test application turns online metadata on with
        // the build's TMDB key, so a build with one fetched the show's real seasons over the
        // network: the tabs gained the guide's dot and lost their episode count, and what the
        // remote found depended on TMDB's answer.
        metadata = OnlineMetadata.current
        OnlineMetadata.current = null
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.window.decorView.dispatchWindowFocusChanged(true)
        val watch = SeriesWatch(point = { null }, finished = finished)
        activity.setContent {
            TmMaterialTheme(dark = true) {
                SeriesPanel(
                    series = series,
                    watch = watch,
                    onPlay = {},
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 48.dp, end = 48.dp, bottom = 27.dp),
                )
            }
        }
        // The first paint's hold is a real-time delay: wait it out, then let the frames run.
        repeat(3) { Thread.sleep(250); idle() }
        return activity
    }

    // Moved from EpisodeCardsLayoutTest: same tests, same assertions.
    /**
     * The episode card at each width (W15, 2026-11-25): its 16:9 picture is about 40 percent of a phone
     * card (136 to 220 dp), 264 dp on a television and 256 dp in a large window; every card of a list
     * has the same picture width and the same left edge for its words; the file's size is not on it;
     * and a season of 500 episodes composes only the rows near the screen and shows its first rows well
     * inside three seconds, scrolled to its end as much as at its start.
     *
     * Frames are written to `build/device-test/episodes/` for the review page.
     */

    private fun episodeCardsLayoutVideo(name: String): MediaItem {
        val id = nextId++
        return MediaItem(
            chatId = 7, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 2_700_000_000,
            durationSec = 2_580, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
            date = (1_000_000 - id).toInt(), fileName = name,
        )
    }

    private fun season(count: Int): List<SeriesEpisode> =
        SeriesShelf.arrange((1..count).map { episodeCardsLayoutVideo("Blue.Box.S01E%03d.1080p.mkv".format(it)) })
            .filterIsInstance<ShelfEntry.Show>().single().series.episodes

    private fun episodeCardsLayoutContent(activity: ComponentActivity, episodes: List<SeriesEpisode>, large: Boolean, tv: Boolean, scrollTo: Int? = null) {
        activity.setContent {
            TmMaterialTheme(dark = true) {
                val list = rememberLazyListState()
                val scope = rememberCoroutineScope()
                if (scrollTo != null) scope.launch { list.scrollToItem(scrollTo) }
                LazyColumn(
                    Modifier.fillMaxSize().background(Tone.background).padding(horizontal = if (large) 48.dp else 12.dp),
                    state = list,
                    verticalArrangement = Arrangement.spacedBy(if (tv) 8.dp else 6.dp),
                ) {
                    items(episodes, key = { it.item.id }) { episode ->
                        EpisodeRow(
                            episode = episode,
                            point = if (episode.episode == 2) WatchPoint(900_000, 2_580_000) else null,
                            finished = episode.episode == 1,
                            upNext = episode.episode == 2,
                            onClick = {},
                            name = "Episode name ${episode.episode}",
                            large = large,
                        )
                    }
                }
            }
        }
    }

    /** The unmerged tree: a card's picture is tagged inside a clickable that merges its words. */
    private fun episodeCardsLayoutNodes(activity: ComponentActivity): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walk(view: View) {
            if (view is ViewRootForTest) out += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(activity.window.decorView)
        return out
    }

    private fun arts(activity: ComponentActivity) =
        episodeCardsLayoutNodes(activity).filter { it.config.getOrNull(SemanticsProperties.TestTag) == EPISODE_ART_TAG }

    private fun titles(activity: ComponentActivity) = episodeCardsLayoutNodes(activity).filter { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("Episode name") } == true
    }

    private fun save(activity: ComponentActivity, name: String) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/episodes/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Every card of the list: 16:9 within a pixel, one width, one left edge for the picture and for the words. */
    private fun check(tv: Boolean, large: Boolean, minDp: Float, maxDp: Float, out: String) {
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        episodeCardsLayoutContent(activity, season(8), large, tv)
        idle()
        val density = activity.resources.displayMetrics.density
        val art = arts(activity)
        assertTrue("pictures drawn", art.size >= 3)
        art.forEach { node ->
            // The layout size, not the bounds in the root: the last card is cut by the screen's edge.
            val w = node.size.width.toFloat()
            val h = node.size.height.toFloat()
            assertTrue("16:9, got $w x $h", abs(w * 9f / 16f - h) <= 1.5f)
            assertTrue("width ${w / density} dp within $minDp..$maxDp", w / density >= minDp - 0.5f && w / density <= maxDp + 0.5f)
        }
        assertEquals("one picture width", 1, art.map { it.size.width }.toSet().size)
        assertEquals("one left edge for the pictures", 1, art.map { Math.round(it.positionInRoot.x) }.toSet().size)
        val words = titles(activity)
        assertTrue("titles drawn", words.size >= 3)
        assertEquals("one left edge for the words", 1, words.map { Math.round(it.positionInRoot.x) }.toSet().size)
        assertEquals("one title size", 1, words.map { it.size.height }.toSet().size)
        // The words start after the picture, and the pictures are not squeezed to a sliver of a phone's card.
        assertTrue(words.first().positionInRoot.x > art.first().positionInRoot.x + art.first().size.width)
        val texts = episodeCardsLayoutNodes(activity).flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }
        assertTrue(texts.toString(), texts.none { it.endsWith("GB") || it.contains(".mkv") })
        save(activity, out)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-night-xhdpi")
    fun phone360() = check(tv = false, large = false, minDp = 116f, maxDp = 124f, out = "cards-phone-360.png")

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun phone411() = check(tv = false, large = false, minDp = 116f, maxDp = 124f, out = "cards-phone-411.png")

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    fun tablet800() = check(tv = false, large = false, minDp = 116f, maxDp = 124f, out = "cards-tablet-800.png")

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun desktopWide() = check(tv = false, large = true, minDp = 256f, maxDp = 256f, out = "cards-large-1280.png")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun television960() = check(tv = true, large = false, minDp = 264f, maxDp = 264f, out = "cards-tv-960.png")

    @Test
    @Config(sdk = [35], qualifiers = "w1920dp-h1080dp-land-television-night-mdpi")
    fun television1920() = check(tv = true, large = false, minDp = 264f, maxDp = 264f, out = "cards-tv-1920.png")

    /**
     * A season of 500 episodes: the first cards stand within three seconds, only the rows near the
     * screen are composed (not 500 pictures), and scrolled to the end it is the same handful.
     */
    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun fiveHundredEpisodesComposeOnlyWhatIsNear() {
        val episodes = season(500)
        assertEquals(500, episodes.size)
        FormFactor.override(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val started = System.nanoTime()
        episodeCardsLayoutContent(activity, episodes, large = false, tv = false)
        idle()
        val firstMs = (System.nanoTime() - started) / 1_000_000
        val atStart = arts(activity).size
        assertTrue("first cards drawn", atStart >= 3)
        assertTrue("first content in $firstMs ms, under 3000", firstMs < 3_000)
        assertTrue("composed $atStart pictures for 500 episodes", atStart <= 16)

        val far = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        episodeCardsLayoutContent(far, episodes, large = false, tv = false, scrollTo = 499)
        idle()
        val atEnd = arts(far).size
        assertTrue("the end of the season is drawn", atEnd >= 3)
        assertTrue("composed $atEnd pictures at the end", atEnd <= 16)
    }
}
