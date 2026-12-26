package com.tmplayer.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.browse.SearchBrowseCard
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.net.URLDecoder
import java.nio.file.Files
import java.util.Collections

/** The idle search's cards draw the title's match, as other cards do, not only the video's frame. */
class SearchBrowseCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val before = OnlineMetadata.current

    @After
    fun restore() {
        OnlineMetadata.current = before
    }

    @Test
    fun theCardLooksTheTitleUp() {
        val asked: MutableSet<String> = Collections.synchronizedSet(HashSet())
        val network = object : HttpTransport {
            override suspend fun send(request: HttpRequest): HttpResponse {
                val query = request.url.substringAfter("query=", "").substringBefore('&')
                if (query.isNotEmpty()) asked += URLDecoder.decode(query, "UTF-8").lowercase()
                return HttpResponse(200, body = """{"results":[]}""".toByteArray())
            }
        }
        val dir = Files.createTempDirectory("tm-search-card").toFile()
        val store = MetadataStore(dir.resolve("metadata.properties")).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata("card-key", store, MetadataCache(dir.resolve("cache")), "test", network, sleep = { })
        val name = "Harbour Notes (2001).mkv"
        val item = MediaItem(
            chatId = 1, messageId = 1, fileId = 1, title = name, sizeBytes = 1, durationSec = 1, mimeType = "video/mp4",
            thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = name,
        )

        compose.setContent {
            TmMaterialTheme(dark = true) { SearchBrowseCard(item, "Harbour Notes", onClick = {}, width = 200.dp) }
        }

        compose.waitUntil(10_000) { "harbour notes" in asked }
    }
}
