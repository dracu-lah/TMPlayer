package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderGlyph
import com.tmplayer.data.FolderHue
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarks
import com.tmplayer.ui.browse.FolderIconPicker
import com.tmplayer.ui.browse.HomeFolderTile
import com.tmplayer.ui.components.FolderMarkTile
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import org.junit.Test
import org.junit.Assert.assertTrue

/** Folder marks in a window: Home's tiles, the small marks of the chips, and Change icon. */
class FolderMarkRenderTest {

    private val folders = listOf("Work", "Family", "Study", "Clips", "Travel", "Movie", "Movies", "movies ", "My movies", "Zq")
        .mapIndexed { i, name -> ChatFolderSummary(i + 2, name) }

    private fun shot(name: String, dark: Boolean) {
        val marks = FolderMarks.of(folders)
        val png = ImageComposeScene(1366, 900, Density(1f)) {
            TmMaterialTheme(dark = dark) {
                Box(Modifier.fillMaxSize().background(Tone.background).padding(24.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        folders.chunked(5).forEach { line ->
                            Row { line.forEach { HomeFolderTile(it, marks.getValue(it.id), 128.dp) } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            marks.values.forEach { FolderMarkTile(it, 20.dp) }
                        }
                        FolderIconPicker("Work", FolderMark(FolderGlyph.WORK, FolderHue.BLUE), {}, {}, {}, {})
                    }
                }
            }
        }.use { scene ->
            scene.render(0)
            scene.render(600_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
        }
        assertTrue(png.size > 500)
        val out = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        File(out).apply { mkdirs() }.resolve("$name.png").writeBytes(png)
    }

    @Test
    fun `folder marks, dark`() = shot("desktop-folder-marks-dark", dark = true)

    @Test
    fun `folder marks, light`() = shot("desktop-folder-marks-light", dark = false)
}
