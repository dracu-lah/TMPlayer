package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.CopyHandoff
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.VersionChoices
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.Cover
import com.tmplayer.ui.online.MetaState
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import org.jetbrains.skia.EncodedImageFormat
import org.junit.After
import org.junit.Test

/** The television's versions page and detail card at 960 x 540 dp, written to `build/tv-version-shots/` for a look. */
class TvVersionsShots {

    private val out = File("build/tv-version-shots").apply { mkdirs() }
    private val before = OnlineMetadata.current

    @After
    fun reset() {
        Motion.television = false
        Motion.reduced = false
        OnlineMetadata.current = before
    }

    private fun file(id: Long, name: String, mb: Long, chat: Long, caption: String = "") = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = mb * 1_000_000, durationSec = 10_680,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = (1_760_000_000L + id * 90_000L).toInt(),
        fileName = name, caption = caption,
    )

    private val cut = SplitPieces.joined(
        listOf(
            file(1, "Harbour.Notes.2026.1080p.WEB-DL.HEVC.DDP5.1.Hindi.Tamil.Telugu.Kannada.ESub.mkv.001", 4_000, 11),
            file(2, "Harbour.Notes.2026.1080p.WEB-DL.HEVC.DDP5.1.Hindi.Tamil.Telugu.Kannada.ESub.mkv.002", 4_100, 11),
        ),
    )
    private val copies = listOf(cut, file(3, "Harbour.Notes.2026.720p.HDRip.AAC.mkv", 4_000, 12), file(4, "", 700, 13, caption = "Harbour Notes, small copy\nsecond line"))

    private fun logoOnline() {
        val png = ByteArrayOutputStream().also { stream ->
            val image = BufferedImage(300, 100, BufferedImage.TYPE_INT_ARGB)
            val g = image.createGraphics()
            g.color = Color(240, 195, 70)
            g.font = java.awt.Font("Serif", java.awt.Font.BOLD, 56)
            g.drawString("HARBOUR", 4, 72)
            g.dispose()
            ImageIO.write(image, "png", stream)
        }.toByteArray()
        val transport = object : HttpTransport {
            override suspend fun send(request: HttpRequest): HttpResponse = if ("/images" in request.url) {
                HttpResponse(200, body = """{"logos":[{"file_path":"/h.png","iso_639_1":"en","width":300,"height":100,"aspect_ratio":3.0,"vote_average":5.0,"vote_count":3}]}""".toByteArray())
            } else {
                HttpResponse(200, body = png)
            }
        }
        val dir = Files.createTempDirectory("tm-versions-shots").toFile()
        val store = MetadataStore(File(dir, "metadata.properties")).apply { update { it.copy(enabled = true) } }
        OnlineMetadata.current = OnlineMetadata("shot-key", store, MetadataCache(File(dir, "cache")), "test", transport, sleep = {})
    }

    private fun shot(name: String, scale: Float = 1f, rtl: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) {
        Motion.television = true
        Motion.reduced = true
        val scene = ImageComposeScene(1920, 1080, Density(2f, scale)) {
            CompositionLocalProvider(
                LocalFocusStyle provides FocusStyle.tv(highContrast = false),
                LocalTvRowOverride provides true,
            ) {
                TmMaterialTheme(dark = true) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        Box(Modifier.fillMaxSize().background(Tone.background)) { content() }
                    }
                }
            }
        }
        var at = 0L
        repeat(60) {
            scene.render(at)
            at += 50_000_000L
            Thread.sleep(10)
        }
        File(out, name).writeBytes(scene.render(at).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }

    private fun page(name: String, scale: Float = 1f, rtl: Boolean = false) {
        CopyHandoff.offer(copies, mapOf(11L to "Film Club", 12L to "Weekend Videos"))
        val item = cut.copy(versions = copies)
        val choices = VersionChoices.of(copies, currentId = cut.id, allowed = null)
        val meta = MetaInfo(provider = MetaProvider.Tmdb, id = "77", kind = MetaKind.Film, title = "Harbour Notes")
        val focus = FocusRequester()
        shot(name, scale, rtl) {
            TvCopiesPage(
                source = BackdropSource(null, 0, Cover("Harbour Notes", null, 0)),
                title = "Harbour Notes",
                meta = MetaState(meta, settled = true),
                subtitle = "${choices.rows.size} versions  \u00b7  in 3 chats",
                onClose = {},
                list = { chosen ->
                    CopyChooser(
                        header = false, item = item, choices = choices, chatTitle = "Film Club",
                        started = { false }, chosenFocus = chosen, tv = true, onChoose = {},
                    )
                },
            )
        }
    }

    @Test
    fun versionsPage() {
        logoOnline()
        page("versions-page.png")
        page("versions-page-large.png", scale = 1.3f)
    }

    /** The cards alone, right to left at a larger font: a window of its own would not take the direction. */
    @Test
    fun cardsRightToLeft() {
        CopyHandoff.offer(copies, mapOf(11L to "Film Club", 12L to "Weekend Videos"))
        val choices = VersionChoices.of(copies, currentId = cut.id, allowed = null)
        shot("cards-rtl-large.png", scale = 1.3f, rtl = true) {
            CopyChooser(header = false, item = cut.copy(versions = copies), choices = choices, chatTitle = "Film Club", started = { false }, tv = true, onChoose = {})
        }
    }

    @Test
    fun detailCard() {
        OnlineMetadata.current = null
        shot("detail-card.png") {
            MediaDetailScreen(item = cut.copy(versions = copies), chatTitle = "Film Club", watched = null, finished = false, rows = emptyList(), onClose = {}, onOpenItem = {})
        }
    }
}
