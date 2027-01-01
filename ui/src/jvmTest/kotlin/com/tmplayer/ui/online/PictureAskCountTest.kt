package com.tmplayer.ui.online

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.Turns
import com.tmplayer.ui.components.RaceMeter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO

/** What a screen of posters asks the picture server for, on screen and ahead of it. */
class PictureAskCountTest {

    @get:Rule
    val compose = createComposeRule()

    private val before = OnlineMetadata.current

    @After
    fun restore() {
        Turns.racing(this, false)
        OnlineMetadata.current = before
    }

    private class Pictures : HttpTransport {
        /** Copy on write: fetches add from other threads while a test walks it. */
        val asked: MutableList<String> = CopyOnWriteArrayList()
        val open = CompletableDeferred<Unit>()

        private val red = ByteArrayOutputStream().also { out ->
            ImageIO.write(BufferedImage(32, 48, BufferedImage.TYPE_INT_RGB), "png", out)
        }.toByteArray()

        override suspend fun send(request: HttpRequest): HttpResponse {
            asked += request.url
            open.await()
            return HttpResponse(200, mapOf("content-type" to "image/png"), red)
        }
    }

    private fun online(pictures: Pictures): OnlineMetadata {
        val dir = Files.createTempDirectory("tm-picture-count").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        return OnlineMetadata("count-key", store, MetadataCache(File(dir, "cache")), "test", pictures, sleep = { })
            .also { OnlineMetadata.current = it }
    }

    /** Its own names per test: the decoded pictures of one are still in memory for the next. */
    private val run = System.nanoTime()

    private fun url(card: Int) = "https://image.tmdb.org/t/p/w342/count-$run-$card.png"

    /**
     * Twelve cards in sight and twelve composed past the edge: the window is 768 high, and whether
     * a card is on screen is asked of the window, not of a scrolled box inside it.
     */
    private fun cards() = compose.setContent {
        Column(Modifier.width(100.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            repeat(24) { MetaPicture(url(it), Modifier.size(100.dp, 64.dp), maxWidth = 342) }
        }
    }

    @Test
    fun aCardOffScreenAsksForTheSharpCopyOnly() {
        val pictures = Pictures().apply { open.complete(Unit) }
        online(pictures)
        cards()
        compose.waitUntil(20_000) { pictures.asked.count { "/w342/" in it } == 24 }
        compose.waitForIdle()
        val small = pictures.asked.filter { "/w92/" in it }.map { it.substringAfterLast('/') }
        assertTrue("asked for a card off screen: $small", small.all { it.substringAfterLast('-').removeSuffix(".png").toInt() < 12 })
        assertEquals("each asked once", pictures.asked.size, pictures.asked.toSet().size)
    }

    @Test
    fun aListFlungPastAsksNothing() {
        val pictures = Pictures().apply { open.complete(Unit) }
        online(pictures)
        Turns.racing(this, true)
        cards()
        compose.waitForIdle()
        Thread.sleep(500)
        assertEquals(emptyList<String>(), pictures.asked.toList())
        Turns.racing(this, false)
        compose.waitUntil(20_000) { pictures.asked.count { "/w342/" in it } == 24 }
    }

    @Test
    fun aPictureAlreadyComingIsKeptWhenItsCardLeaves() {
        val pictures = Pictures()
        val online = online(pictures)
        var there by mutableStateOf(true)
        compose.setContent {
            if (there) MetaPicture(url(0), Modifier.size(100.dp, 150.dp), maxWidth = 342)
        }
        compose.waitUntil(20_000) { url(0) in pictures.asked }
        there = false
        compose.waitForIdle()
        pictures.open.complete(Unit)
        compose.waitUntil(20_000) { online.hasImage(url(0)) }
        assertEquals(1, pictures.asked.count { it == url(0) })
    }

    /** Fetches run on other threads and keep adding while a test's wait counts the list. */
    @Test
    fun whatWasAskedCanBeReadWhileMoreIsAsked() {
        val pictures = Pictures().apply { open.complete(Unit) }
        runBlocking { repeat(2) { pictures.send(HttpRequest("GET", url(it))) } }
        val seen = pictures.asked.count {
            runBlocking { pictures.send(HttpRequest("GET", url(2))) }
            true
        }
        assertEquals(2, seen)
    }

    @Test
    fun racingIsAScreenfulWithinTheWindow() {
        val meter = RaceMeter()
        assertFalse(meter.moved(first = 0, screen = 12, now = 0))
        assertFalse(meter.moved(first = 3, screen = 12, now = 100))
        assertTrue(meter.moved(first = 15, screen = 12, now = 200))
        assertFalse("slowed", meter.moved(first = 18, screen = 12, now = 900))
    }
}
