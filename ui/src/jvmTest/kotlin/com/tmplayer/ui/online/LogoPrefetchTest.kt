package com.tmplayer.ui.online

import com.tmplayer.data.MediaItem
import com.tmplayer.data.PosterPick
import com.tmplayer.data.VideoCorrection
import com.tmplayer.online.ChatLanguageHints
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LogoPrefetchTest {

    private fun video(name: String, chatId: Long = 7) = MediaItem(
        chatId = chatId, messageId = 1, fileId = 1, title = name, sizeBytes = 900_000_000, durationSec = 7_200,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000, fileName = name,
    )

    @Test
    fun `what is fetched ahead asks the page's own question, the chat's language included`() {
        ChatLanguageHints.note(-4242, "Hindi videos")
        val item = video("Night.Train.2019.1080p.mkv", chatId = -4242)
        assertNotNull(item.metaQuery)
        assertNotEquals(MetaQuery.of(item.nameForParsing, item.caption), item.metaQuery)
        assertEquals(item.metaQuery, askedQuery(item, null, showOnly = false))
        assertEquals(item.metaQuery?.showOnly(), askedQuery(item, null, showOnly = true))
    }

    @Test
    fun `a rename is what is asked, and a chosen poster is still forced`() {
        val item = video("IMG_3936.MOV")
        assertNull(askedQuery(item, null, showOnly = false))
        assertEquals(MetaQuery.of("Paper Moons", null), askedQuery(item, VideoCorrection(title = "Paper Moons"), showOnly = false))
        assertEquals(78, askedQuery(item, VideoCorrection(pick = PosterPick(78)), showOnly = false)?.tmdbId)
    }

    @Test
    fun `a camera's made up name is never sent to a provider ahead of its page`() {
        val sent = CopyOnWriteArrayList<String>()
        val transport = object : HttpTransport {
            override suspend fun send(request: HttpRequest): HttpResponse {
                sent += request.url
                return HttpResponse(200, body = """{"results":[]}""".toByteArray())
            }
        }
        val dir = Files.createTempDirectory("tm-logo-ahead").toFile()
        val before = OnlineMetadata.current
        try {
            val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
            OnlineMetadata.current = OnlineMetadata("ahead-key", store, MetadataCache(File(dir, "cache")), "test", transport, sleep = {})
            runBlocking { prefetchTitleLogo(video("IMG_3936.MOV"), showOnly = false) }
            assertEquals(emptyList<String>(), sent.toList())
        } finally {
            OnlineMetadata.current = before
            dir.deleteRecursively()
        }
    }

    @Test
    fun thePageShownThenItsNeighboursThenTheRest() {
        assertEquals(listOf(2, 3, 1, 4, 0), prefetchOrder(5, 2))
        assertEquals(listOf(0, 1, 4, 2, 3), prefetchOrder(5, 0))
        assertEquals(listOf(0, 1), prefetchOrder(2, 0))
        assertEquals(listOf(0), prefetchOrder(1, 7))
        assertEquals(emptyList<Int>(), prefetchOrder(0, 0))
    }

    @Test
    fun aSlowFirstTitleHoldsOneOfTwoPlacesForEightSecondsAtMost() = runTest {
        val started = mutableListOf<Pair<Int, Long>>()
        prefetchInTurns(listOf(0, 1, 2, 3)) { page ->
            started += page to currentTime
            delay(if (page == 0) 60_000L else 1_000L)
        }
        assertEquals(listOf(0 to 0L, 1 to 0L, 2 to 1_000L, 3 to 2_000L), started)
        assertEquals(8_000L, currentTime)
    }

    @Test
    fun anAnswerNobodyHasYetIsAskedAgainThreeTimesThenGivenUp() = runTest {
        val asked = mutableListOf<Long>()
        assertEquals(null, retried<String> { asked += currentTime; null })
        assertEquals(listOf(0L, 5_000L, 25_000L, 85_000L), asked)
        var left = 1
        assertEquals("logo", retried { if (left-- > 0) null else "logo" })
    }
}
