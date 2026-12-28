package com.tmplayer.desktop.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.TmMaterialTheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Test
import java.io.File

/** The shared Fast mode card at a computer's size. The desktop app shows it once its own setting lands. */
@OptIn(ExperimentalTestApi::class)
class FastModeCardDesktopTest {

    @Test
    fun `the Fast mode card is drawn for the desktop`() = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = true) {
                Surface { com.tmplayer.ui.browse.FastModeCard(onKeep = {}, onTurnOff = {}, start = 48.dp, end = 48.dp) }
            }
        }
        onNode(hasText(L.gridMetaNoticeKeep)).assertExists()
        onNode(hasText(L.gridMetaNoticeTurnOff)).assertExists()
        File("../design/fast-mode-2026-12-28").apply { mkdirs() }.resolve("card-desktop.png").writeBytes(
            Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes,
        )
    }
}
