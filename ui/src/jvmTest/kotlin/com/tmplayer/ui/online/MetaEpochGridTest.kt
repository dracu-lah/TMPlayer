package com.tmplayer.ui.online

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files
import java.util.Collections

/**
 * A new network or a recovered host asks again only for the tiles on screen whose answer is
 * unknown (2026-12-07): on a 20,000-video grid that is the few dozen it has composed, never the
 * grid, and a tile with an answer (a match or "nothing matched") asks nothing at all. Over a fake
 * network ([Gate]) that blocks TMDB, then lets it through.
 */
class MetaEpochGridTest {

    @get:Rule
    val compose = createComposeRule()

    private val before = OnlineMetadata.current

    @After
    fun restore() {
        OnlineMetadata.current = before
    }

    /** The fake network: TMDB's film search, blocked or answering "no results"; records each title asked. */
    private class Gate : HttpTransport {
        @Volatile
        var blocked = false

        /** Every call answers 429, as TMDB or the route over its allowance. */
        @Volatile
        var busy = false

        @Volatile
        var calls = 0
        val asked: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

        override suspend fun send(request: HttpRequest): HttpResponse {
            synchronized(this) { calls++ }
            val query = request.url.substringAfter("query=", "").substringBefore('&')
            if (query.isNotEmpty()) asked += URLDecoder.decode(query, "UTF-8").lowercase()
            if (busy) return HttpResponse(429, mapOf("retry-after" to "1"), "{}".toByteArray())
            if (blocked) throw java.io.IOException("blocked by this network")
            return HttpResponse(200, body = """{"results":[]}""".toByteArray())
        }
    }

    /** Twenty thousand made-up film names with a year, so each tile is a film lookup of its own. */
    private fun title(i: Int): String {
        var n = i
        val letters = StringBuilder()
        repeat(4) {
            letters.append('a' + n % 26)
            n /= 26
        }
        return "clip $letters"
    }

    private fun file(i: Int) = "${title(i)} (2001).mkv"

    @Test
    fun aNetworkChangeReasksOnlyTheUnknownTilesOnScreen() {
        val gate = Gate()
        val dir = Files.createTempDirectory("tm-epoch-grid").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        val online = OnlineMetadata("grid-key", store, MetadataCache(File(dir, "cache")), "test", gate, sleep = { })
        OnlineMetadata.current = online
        // The first few titles were seen before: their "nothing matched" is kept.
        val known = (0 until 4).map { title(it) }.toSet()
        runBlocking { (0 until 4).forEach { online.lookup(MetaQuery.of(file(it))!!) } }
        gate.asked.clear()
        gate.blocked = true

        val composed: MutableSet<String> = Collections.synchronizedSet(HashSet())
        compose.setContent {
            LazyVerticalGrid(GridCells.Fixed(6), Modifier.size(600.dp, 400.dp)) {
                items(20_000) { i ->
                    rememberMeta(file(i), null)
                    DisposableEffect(i) {
                        composed += title(i)
                        onDispose { composed -= title(i) }
                    }
                    Box(Modifier.size(100.dp))
                }
            }
        }
        compose.waitForIdle()
        val onScreen = composed.toSet()
        val unknown = onScreen - known
        assertTrue("a screenful, not the grid: ${onScreen.size}", onScreen.size in 24..60)
        compose.waitUntil(10_000) { gate.asked.containsAll(unknown) }
        assertEquals("blocked: each tile on screen asked once, the known ones not at all", unknown, gate.asked.toSet())

        // The network changes, still blocked: the same unknown tiles ask again, and only they.
        gate.asked.clear()
        online.networkChanged()
        compose.waitUntil(10_000) { gate.asked.containsAll(unknown) }
        Thread.sleep(200)
        compose.waitForIdle()
        assertEquals(unknown, gate.asked.toSet())

        // TMDB gets through: one more change, and every tile on screen has its answer.
        gate.asked.clear()
        gate.blocked = false
        online.networkChanged()
        compose.waitUntil(10_000) { gate.asked.containsAll(unknown) }
        Thread.sleep(200)
        compose.waitForIdle()
        assertEquals(unknown, gate.asked.toSet())

        // Every answer known now: a change asks nothing.
        gate.asked.clear()
        online.networkChanged()
        Thread.sleep(300)
        compose.waitForIdle()
        assertTrue("asked again: ${gate.asked}", gate.asked.isEmpty())
    }

    @Test
    fun aPauseThatEndsFillsTheTilesWithoutAScroll() {
        val gate = Gate().apply { busy = true }
        val dir = Files.createTempDirectory("tm-epoch-busy").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        // The pause is timed by the test's own clock, so seconds of it pass at once.
        val online = OnlineMetadata(
            "grid-key", store, MetadataCache(File(dir, "cache")), "test", gate,
            now = { 1_800_000_000_000L + compose.mainClock.currentTime }, elapsed = { compose.mainClock.currentTime }, sleep = { },
        )
        OnlineMetadata.current = online
        val composed: MutableSet<String> = Collections.synchronizedSet(HashSet())
        compose.setContent {
            LazyVerticalGrid(GridCells.Fixed(6), Modifier.size(600.dp, 400.dp)) {
                items(20_000) { i ->
                    rememberMeta(file(i), null)
                    DisposableEffect(i) {
                        composed += title(i)
                        onDispose { composed -= title(i) }
                    }
                    Box(Modifier.size(100.dp))
                }
            }
        }
        compose.waitForIdle()
        val onScreen = composed.toSet()
        // The first pause over, still refused: a call or so more, never one per tile. The wait is a
        // real one (the effects' timer), while the pause is measured on the test's clock.
        compose.waitUntil(30_000) { online.epoch.value.value >= 1 && gate.calls >= 2 }
        Thread.sleep(200)
        assertTrue("a storm: ${gate.calls} calls for ${onScreen.size} tiles", gate.calls in 2..8)

        gate.asked.clear()
        gate.busy = false
        compose.waitUntil(30_000) { gate.asked.containsAll(onScreen) }
        assertEquals("the tiles on screen, not the grid", onScreen, gate.asked.toSet())
    }
}
