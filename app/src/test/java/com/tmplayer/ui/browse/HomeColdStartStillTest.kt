package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeCache
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.HomeOrder
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.SizeFilter
import com.tmplayer.i18n.L
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A second start of the app draws Home from the last run's rows ([HomeCache]) before Telegram has
 * answered. The first frame with rows has to be the layout Home settles on: the carousel's pages when
 * the last run had them, and no carousel at all when it had none. Seen on a television, 2026-12-24:
 * the rows were drawn under a stand-in for the carousel and moved up by its whole height once there
 * turned out to be nothing to feature.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class HomeColdStartStillTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val dir = TemporaryFolder()

    private val before = OnlineMetadata.current
    private val models = mutableListOf<HomeViewModel>()
    private var run by mutableStateOf(0)
    private var television = true
    /** What Settings holds; this start draws before it has been read, on the saved one. */
    private var layout = HomeLayout()

    /** A lookup service that knows the two films, or nothing at all. */
    private class Films(private val known: Boolean, private val more: List<String> = emptyList()) : HttpTransport {
        private fun film(id: Int, title: String) =
            """{"results":[{"id":$id,"title":"$title","original_title":"$title","release_date":"2019-05-01",""" +
                """"backdrop_path":"/b$id.jpg","poster_path":"/p$id.jpg","overview":"About $title."}]}"""

        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = request.url
            val other = more.indexOfFirst { "search/movie" in url && it in url }
            val body = when {
                other >= 0 -> film(90 + other, more[other])
                known && "search/movie" in url && "Night" in url -> film(77, "Night Train")
                known && "search/movie" in url && "Paper" in url -> film(78, "Paper Moons")
                url.endsWith(".jpg") -> return HttpResponse(404, body = ByteArray(0))
                else -> """{"results":[]}"""
            }
            return HttpResponse(200, body = body.toByteArray())
        }
    }

    private val chat = ChatSummary(id = 7, title = "Weekend", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    private val videos = listOf("Night.Train", "Paper.Moons").mapIndexed { i, name ->
        val file = "$name.2019.1080p.mkv"
        MediaItem(
            chatId = 7, messageId = i + 1L, fileId = i + 1, title = file, sizeBytes = 900_000_000L + i, durationSec = 7_200,
            mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000 - i, fileName = file,
        )
    }

    private val answering = object : HomeSource {
        override suspend fun chatMedia(chatId: Long) = videos
        override suspend fun recentMedia() = videos
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
    }

    private val silent = object : HomeSource {
        override suspend fun chatMedia(chatId: Long): List<MediaItem> = awaitCancellation()
        override suspend fun recentMedia(): List<MediaItem> = awaitCancellation()
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = awaitCancellation()
    }

    private val late = object : HomeSource {
        override suspend fun chatMedia(chatId: Long): List<MediaItem> = videos.also { library.await() }
        override suspend fun recentMedia(): List<MediaItem> = videos.also { library.await() }
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
    }

    /** The TDLib of the start under test: silent, or one that answers only once [library] is in. */
    private var start: HomeSource = silent
    private val library = CompletableDeferred<Unit>()
    private val online = MutableStateFlow(false)

    @Before
    fun setUp() {
        HomeCache.file = File(dir.newFolder(), "home-cache.json")
        HomeCache.clear()
        ChatGate.set(null)
        AddedChats.set(AddedChoice())
    }

    @After
    fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        OnlineMetadata.current = before
        HomeCache.file = null
        FormFactor.override(false)
        Motion.reduced = false
        HomeFocusMemory.forget()
    }

    private fun lookups(known: Boolean) {
        val store = MetadataStore(dir.newFile()).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata("still-key", store, MetadataCache(dir.newFolder()), "test", Films(known), sleep = {})
    }

    private fun model(source: HomeSource) =
        HomeViewModel(
            source, sizeLimits = { 0L to SizeFilter.CEILING }, cached = true,
            connected = if (source === late) online else MutableStateFlow(source === answering),
            signedIn = { source === answering || (source === late && online.value) },
        )
            .also(models::add)

    /** Home as the shell draws it. [run] 1 is the last run, with Telegram; 2 is this start, without. */
    private fun home() {
        FormFactor.override(television)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    if (run > 0) key(run) {
                        val model = remember { model(if (run == 1) answering else start) }
                        val chats = if (run == 1) listOf(chat) else emptyList()
                        val rows = rememberHomeRows(model, chats, emptySet(), emptyList(), recentMinStarred = 1, layout = layout.takeIf { run == 1 })
                        val savedHero by model.savedHero.collectAsState()
                        val savedLayout by model.savedLayout.collectAsState()
                        val drawn = layout.takeIf { run == 1 } ?: savedLayout ?: HomeLayout()
                        HomePane(
                            savedHero = savedHero, onHero = model::noteHero,
                            layout = drawn, carouselOn = drawn.carousel,
                            rows = rows, watch = SeriesWatch(point = { null }, finished = { false }), art = emptyMap(),
                            chatTitle = { "Weekend" }, start = 48.dp, end = 48.dp, bottom = 0.dp, onRowShown = {}, onArtWanted = {},
                            onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                            fromSaved = model.restored,
                            rowsReady = model.rowsSettled, noNetwork = MutableStateFlow(false),
                        )
                    }
                }
            }
        }
    }

    private fun rowTop(): Float? =
        rule.onAllNodes(hasText(L.homeRowRecent) or hasText(L.homeRowRecentAll)).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top

    private fun pageUp(): Boolean = rule.onAllNodes(hasText(L.commonPlay) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()

    /** One frame, with real time beside it for what is read off the main thread. */
    private fun frame() {
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(5)
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
    }

    /** The last run, until its carousel is decided and its Home is on the disk; then a new process. */
    private fun lastRun(featured: Boolean) {
        rule.mainClock.autoAdvance = false
        home()
        run = 1
        var top: Float? = null
        var still = 0
        for (turn in 0 until 1_500) {
            frame()
            val now = rowTop()
            still = if (now != null && now == top) still + 1 else 0
            top = now
            if (still >= 60 && pageUp() == featured && (featured || now!! < HERO_AT_LEAST)) break
        }
        assertTrue("the last run settled, row at $top, a page up ${pageUp()}", still >= 60)
        for (turn in 0 until 400) {
            ShadowLooper.idleMainLooper(HomeViewModel.PERSIST_AFTER_TV_MS / 10, TimeUnit.MILLISECONDS)
            frame()
            if (HomeCache.load()?.rows?.isNotEmpty() == true) break
        }
        assertTrue("the last run's Home is on the disk", HomeCache.load()?.rows?.isNotEmpty() == true)
        models.forEach { it.viewModelScope.cancel() }
        run = 0
        repeat(3) { frame() }
        HomeCache.clearMemoryForTest()
        HomeFocusMemory.forget()
    }

    /** What stood on screen in each of this start's frames that had rows: the first row's top and whether a page was up. */
    private fun thisStart(): List<Pair<Float, Boolean>> {
        run = 2
        val seen = mutableListOf<Pair<Float, Boolean>>()
        repeat(if (start === late) 400 else 150) { turn ->
            if (start === late && turn == 40) {
                online.value = true
                library.complete(Unit)
            }
            frame()
            rowTop()?.let { seen += it to pageUp() }
        }
        assertTrue("the saved rows are drawn", seen.isNotEmpty())
        return seen
    }

    private fun assertStill(featured: Boolean) {
        lookups(known = featured)
        lastRun(featured)
        val seen = thisStart()
        assertEquals("this start ends as the last run did, a page up: $featured", featured, seen.last().second)
        assertEquals("the first frame with rows is the settled Home, got ${seen.distinct()}", listOf(seen.last()), seen.distinct())
    }

    @Test
    fun `TV - with nothing to feature the rows open where they stay`() = assertStill(featured = false)

    @Test
    fun `TV - with pages to feature the first frame has them`() = assertStill(featured = true)

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun `phone - with nothing to feature the rows open where they stay`() {
        television = false
        assertStill(featured = false)
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun `phone - with pages to feature the first frame has them`() {
        television = false
        assertStill(featured = true)
    }

    @Test
    fun `TV - a carousel moved below a row is there from the first frame`() {
        layout = HomeLayout(order = listOf(HomeOrder.RECENT, HomeOrder.CAROUSEL))
        lookups(known = true)
        lastRun(featured = true)
        val seen = thisStart()
        assertEquals("the first frame with rows is the settled Home, got ${seen.distinct()}", listOf(seen.last()), seen.distinct())
    }

    @Test
    fun `TV - a carousel switched off leaves no room from the first frame`() {
        layout = HomeLayout(carousel = false)
        lookups(known = true)
        lastRun(featured = false)
        val seen = thisStart()
        assertEquals("the first frame with rows is the settled Home, got ${seen.distinct()}", listOf(seen.last()), seen.distinct())
    }

    /** The copy an older version wrote: the same rows, with no word on the carousel. */
    private fun forgetDecision() {
        HomeCache.save(HomeCache.load()!!.copy(heroKeys = null))
        HomeCache.clearMemoryForTest()
        assertEquals(null, HomeCache.load()?.heroKeys)
        HomeCache.clearMemoryForTest()
    }

    private fun assertStillWithoutDecision(featured: Boolean, source: HomeSource) {
        start = source
        lookups(known = featured)
        lastRun(featured)
        forgetDecision()
        val seen = thisStart()
        assertEquals("rows never move and no carousel comes, got ${seen.distinct()}", listOf(seen.last()), seen.distinct())
        assertEquals("no page in this visit", false, seen.last().second)
    }

    @Test
    fun `TV - first start after an update, nothing to feature, the rows stay where they open`() =
        assertStillWithoutDecision(featured = false, source = silent)

    @Test
    fun `TV - first start after an update, pages to feature wait for the next visit`() =
        assertStillWithoutDecision(featured = true, source = silent)

    @Test
    fun `TV - a library arriving late moves nothing, with a decision of nothing`() {
        start = late
        assertStill(featured = false)
    }

    @Test
    fun `TV - a library arriving late moves nothing, with pages decided`() {
        start = late
        assertStill(featured = true)
    }

    @Test
    fun `TV - a library arriving late moves nothing, with no decision and nothing to feature`() =
        assertStillWithoutDecision(featured = false, source = late)

    @Test
    fun `TV - saved pages still up are not noted as nothing`() {
        lookups(known = false)
        val entries = videos.map { ShelfEntry.File(it) }
        val saved = entries.map { FeaturedPick(it).key }
        val noted = mutableListOf<List<String>>()
        FormFactor.override(true)
        Motion.reduced = true
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                HomePane(
                    rows = listOf(HomeRow.Recent(entries, loaded = true)), watch = SeriesWatch(point = { null }, finished = { false }),
                    art = emptyMap(), chatTitle = { "Weekend" }, start = 48.dp, end = 48.dp, bottom = 0.dp, onRowShown = {},
                    onArtWanted = {}, onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> }, onSeeContinue = {},
                    onOpenChat = {}, rowsReady = true, noNetwork = MutableStateFlow(false),
                    savedHero = saved, onHero = { noted += it },
                )
            }
        }
        repeat(300) { frame() }
        assertTrue("the saved pages are up", pageUp())
        assertEquals("nothing noted over them", emptyList<List<String>>(), noted.filter { it.isEmpty() })
    }

    @Test
    fun `TV - a newer video replaces a saved page at the next start`() {
        val names = listOf("Amber", "Birch", "Cedar", "Dune", "Ember", "Fjord")
        val store = MetadataStore(dir.newFile()).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata("still-key", store, MetadataCache(dir.newFolder()), "test", Films(true, names), sleep = {})
        // Fjord, the last and newest, was posted since the run that saved the other five.
        val entries = names.mapIndexed { i, name ->
            val file = "$name.2019.1080p.mkv"
            ShelfEntry.File(videos[0].copy(messageId = 10L + i, fileId = 10 + i, title = file, fileName = file, date = 2_000 + i))
        }
        val saved = HomeFeatured.pick(entries.dropLast(1)).map { it.key }
        val newest = FeaturedPick(entries.last()).key
        assertEquals(HomeFeatured.LIMIT, saved.size)
        var decided = emptyList<String>()
        FormFactor.override(true)
        Motion.reduced = true
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                HomePane(
                    rows = listOf(HomeRow.Recent(entries, loaded = true)), watch = SeriesWatch(point = { null }, finished = { false }),
                    art = emptyMap(), chatTitle = { "Weekend" }, start = 48.dp, end = 48.dp, bottom = 0.dp, onRowShown = {},
                    onArtWanted = {}, onResume = {}, onPlay = { _, _ -> }, onHoldMedia = { _, _ -> }, onSeeContinue = {},
                    onOpenChat = {}, rowsReady = true, noNetwork = MutableStateFlow(false),
                    savedHero = saved, onHero = { decided = it },
                )
            }
        }
        for (turn in 0 until 600) {
            frame()
            if (newest in decided) break
        }
        assertEquals("this run's own pages are what is saved", newest, decided.firstOrNull())
        assertEquals(newest, HomeFeatured.saved(decided, entries, emptyList())?.firstOrNull()?.key)
    }

    private companion object {
        /** Lower than this and a carousel, or its stand-in, still stands over the first row (px at xhdpi). */
        const val HERO_AT_LEAST = 300f
    }
}
