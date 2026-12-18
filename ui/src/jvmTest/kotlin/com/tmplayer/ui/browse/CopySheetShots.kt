package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.CopyHandoff
import com.tmplayer.data.MediaItem
import com.tmplayer.data.VersionChoices
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.TmMaterialTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.After
import org.junit.Test

/**
 * The versions sheet at a phone's size (412 x 915 dp) and a television's (1920 x 1080), written to
 * `build/version-sheet-shots/` for a look: five copies of one video across three chats.
 */
class CopySheetShots {

    private val out = File("build/version-sheet-shots").apply { mkdirs() }

    @After
    fun reset() {
        Motion.television = false
    }

    private var id = 1L

    private fun copy(name: String, mb: Long, chat: Long, downloaded: Boolean = false, sub: Int = 0) = MediaItem(
        chatId = chat, messageId = id++, fileId = 0, title = name, sizeBytes = mb * 1_000_000, durationSec = 7260,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = (1_760_000_000L + id * 90_000L).toInt(),
        fileName = name,
        locality = if (downloaded) MediaItem.Locality.Downloaded else MediaItem.Locality.Remote,
    )

    private val copies = listOf(
        copy("Harbour.Notes.2021.2160p.WEB-DL.HEVC.HDR10.DDP5.1.Atmos.Malayalam.Tamil.mkv", 18_400, 11),
        copy("Harbour.Notes.2021.1080p.BluRay.x265.DDP5.1.Malayalam.mkv", 6_200, 12, downloaded = true),
        copy("Harbour.Notes.2021.1080p.WEB-DL.H264.AAC.Hindi.mkv", 3_100, 11),
        copy("Harbour.Notes.2021.720p.HDRip.AAC.Malayalam.mkv", 1_400, 13),
        copy("Harbour_Notes_x.avi", 700, 13),
    )
    private val chats = mapOf(11L to "Film Club", 12L to "Weekend Movies", 13L to "Archive")

    private fun scene(widthDp: Int, heightDp: Int, density: Float, tv: Boolean, file: String) {
        Motion.television = tv
        CopyHandoff.offer(copies, chats)
        val playing = copies[1]
        val item = playing.copy(versions = copies)
        val choices = VersionChoices.of(copies, currentId = playing.id, allowed = null)
        val focus = FocusRequester()
        val scene = ImageComposeScene((widthDp * density).toInt(), (heightDp * density).toInt(), Density(density)) {
            CompositionLocalProvider(LocalFocusStyle provides (if (tv) FocusStyle.tv(highContrast = false) else LocalFocusStyle.current)) {
                TmMaterialTheme(dark = true) {
                    Column(Modifier.fillMaxSize().background(FloatingTone.sheet).padding(horizontal = if (tv) 48.dp else 8.dp, vertical = if (tv) 27.dp else 12.dp)) {
                        Text("Harbour Notes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = Tone.text, modifier = Modifier.padding(horizontal = 12.dp))
                        Text("5 versions  ·  in 3 chats", style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                        Box(Modifier.widthIn(max = 1280.dp)) {
                            CopyChooser(
                                header = false, item = item, choices = choices, chatTitle = "Weekend Movies",
                                started = { false }, chosenFocus = focus, tv = tv, onChoose = {},
                            )
                        }
                    }
                    LaunchedEffect(Unit) { if (tv) runCatching { focus.requestFocus() } }
                }
            }
        }
        repeat(6) { scene.render(it * 50_000_000L) }
        val png = scene.render(400_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
        File(out, file).writeBytes(png)
        scene.close()
    }

    @Test
    fun phone() = scene(412, 915, 2.625f, tv = false, file = "phone.png")

    @Test
    fun tv() = scene(1920, 1080, 1f, tv = true, file = "tv.png")

    /** The player's sheet: the count and chat as its heading, then the same card list [CopyChooser] draws. */
    private fun playerScene(widthDp: Int, heightDp: Int, density: Float, tv: Boolean, file: String) {
        Motion.television = tv
        val playing = copies[1]
        val choices = VersionChoices.of(copies, currentId = playing.id, allowed = null)
        val focus = FocusRequester()
        val scene = ImageComposeScene((widthDp * density).toInt(), (heightDp * density).toInt(), Density(density)) {
            CompositionLocalProvider(LocalFocusStyle provides (if (tv) FocusStyle.tv(highContrast = false) else LocalFocusStyle.current)) {
                TmMaterialTheme(dark = true) {
                    val s = com.tmplayer.ui.i18n.LocalStrings.current
                    val leads = choices.rows.map { it.lead }
                    val models = remember {
                        val built = choices.rows.map { row -> copyCardModel(row, leads, choices.datesDiffer, chats[row.lead.chatId], started = false, watched = false, s = s) }
                        choices.rows.map { it.lead.id }.zip(withoutShared(built)).toMap()
                    }
                    Column(Modifier.fillMaxSize().background(FloatingTone.sheet).padding(horizontal = if (tv) 48.dp else 8.dp, vertical = if (tv) 27.dp else 12.dp)) {
                        Text("5 versions  \u00b7  in 3 chats", style = MaterialTheme.typography.headlineSmall, color = Tone.text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        Box(Modifier.widthIn(max = 920.dp)) {
                            CopyCardList(
                                rows = choices.rows, models = models, playingId = playing.id, tv = tv,
                                selected = { row -> row.same.any { it.id == playing.id } },
                                onChoose = {}, focusRequester = focus,
                            )
                        }
                    }
                    LaunchedEffect(Unit) { if (tv) runCatching { focus.requestFocus() } }
                }
            }
        }
        repeat(6) { scene.render(it * 50_000_000L) }
        val png = scene.render(400_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
        File(out, file).writeBytes(png)
        scene.close()
    }

    @Test
    fun playerPhone() = playerScene(412, 915, 2.625f, tv = false, file = "player-phone.png")

    @Test
    fun playerTv() = playerScene(1920, 1080, 1f, tv = true, file = "player-tv.png")
}
