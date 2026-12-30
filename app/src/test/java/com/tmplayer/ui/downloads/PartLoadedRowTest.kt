package com.tmplayer.ui.downloads

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.text.TextLayoutResult
import com.tmplayer.data.FormFactor
import com.tmplayer.data.ResumeRecord
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A part loaded video's line on a phone says its state whole, not "Partly loade...". */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xhdpi")
class PartLoadedRowTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() = FormFactor.override(false)

    @Test
    fun `the state and the figures are not cut off`() {
        FormFactor.override(false)
        val row = DownloadRow(
            key = "a", title = "Harbour", bytes = 30_000_000, totalBytes = 1_200_000_000, complete = false,
            record = ResumeRecord(chatId = 1, messageId = 1, fileId = 1, title = "Harbour.mp4", chatTitle = "Club", sizeBytes = 0, durationSec = 0, positionMs = 0, durationMs = 0, updatedAt = 0),
            chatTitle = "Club", cached = true,
        )
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    DownloadCard(row = row, picking = false, checked = false, onPlay = {}, onShare = null, onDelete = {}, onToggle = {}, onHold = null)
                }
            }
        }
        rule.waitForIdle()
        val lines = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText("Partly loaded", substring = true), useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(lines)
        // The chat's name, last on the line, may still be cut; the state never.
        val drawn = lines.first()
        val words = drawn.layoutInput.text.text
        val state = words.indexOf("Partly loaded") + "Partly loaded".length
        val shown = drawn.getLineEnd(drawn.lineCount - 1, visibleEnd = true)
        assertTrue("cut: $words shows $shown of $state", shown >= state)
        assertTrue("one line", drawn.lineCount == 2)
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        java.io.File("build/part-loaded-row.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
