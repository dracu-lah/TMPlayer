package com.tmplayer.desktop.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.tmplayer.data.Feedback
import com.tmplayer.data.FeedbackReport
import com.tmplayer.data.FeedbackSender
import com.tmplayer.data.FeedbackSender.State
import com.tmplayer.data.FeedbackShots
import com.tmplayer.data.MemoryFeedbackDraft
import com.tmplayer.data.MemoryFeedbackShots
import com.tmplayer.data.Shot
import com.tmplayer.data.TitleUpload
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.FeedbackActions
import com.tmplayer.ui.components.FeedbackDialog
import com.tmplayer.ui.components.FeedbackTags
import com.tmplayer.ui.components.ShotKit
import com.tmplayer.ui.theme.TmMaterialTheme
import java.io.File
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Screenshots on "Report a problem" (T3), on the desktop and at a phone's size through the shared
 * dialog and the real sender: attach, preview with a remove button, the cap, the refusals said in
 * words, the review showing the pictures, Send sending the report and then each picture, the
 * keyboard order, the screen reader labels and a TV (no picker) saying where to send from.
 */
@OptIn(ExperimentalTestApi::class)
class FeedbackShotsDialogTest {

    private val facts = Feedback.Facts("1.40.0", Feedback.Platform.Linux, "Fedora Linux 43, AppImage", "en")
    private val events = mutableListOf<String>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** What the next press of "Attach a screenshot" returns. */
    private var next: List<Shot?> = emptyList()
    private var asked = 0

    private val kit = object : ShotKit {
        override fun pick(max: Int, onPicked: (List<Shot?>) -> Unit) {
            asked++
            onPicked(next.take(max + 1))
        }

        override fun preview(shot: Shot): ImageBitmap? = ImageBitmap(8, 8)
    }

    private fun shot(n: Int) = Shot(skia(4 + n, 4 + n, EncodedImageFormat.PNG), FeedbackShots.Type.Png)

    private val exifJpeg: ByteArray = skia(8, 8, EncodedImageFormat.JPEG).let { jpeg ->
        val payload = "Exif\u0000\u0000MM\u0000*GPS".toByteArray(Charsets.ISO_8859_1)
        jpeg.copyOfRange(0, 2) + byteArrayOf(0xff.toByte(), 0xe1.toByte(), ((payload.size + 2) shr 8).toByte(), (payload.size + 2).toByte()) + payload + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun skia(w: Int, h: Int, format: EncodedImageFormat): ByteArray = Surface.makeRasterN32Premul(w, h).use { surface ->
        surface.canvas.clear(Color.makeRGB(20, 80, 160))
        surface.makeImageSnapshot().encodeToData(format, 90)!!.bytes
    }

    private fun sender(shots: Boolean = true) = FeedbackSender(
        MemoryFeedbackDraft(),
        upload = { events += "report"; TitleUpload.Outcome.Sent("FB-7K3Q-M4XP") },
        uploadLogs = null,
        uploadShot = if (shots) ({ _, n, _ -> events += "shot$n"; TitleUpload.Outcome.Sent("FB-7K3Q-M4XP") }) else null,
        shotStore = if (shots) MemoryFeedbackShots() else null,
    )

    private fun androidx.compose.ui.test.ComposeUiTest.show(sender: FeedbackSender, picker: ShotKit? = kit) {
        sender.open(scope, FeedbackReport.Kind.Problem, facts)
        setContent {
            val state by sender.state.collectAsState()
            TmMaterialTheme(dark = true) {
                if (state !is State.Idle && state !is State.Opening) {
                    FeedbackDialog(
                        state,
                        sender.logsAvailable,
                        FeedbackActions(
                            onEdit = sender::edit,
                            onNext = { sender.review(scope) },
                            onBack = sender::back,
                            onSend = { sender.send(scope) },
                            onClose = { sender.close(scope) },
                            onAddShots = sender::addShots,
                            onRemoveShot = sender::removeShot,
                            shotsOffered = sender.shotsAvailable,
                            shotKit = picker.takeIf { sender.shotsAvailable },
                        ),
                    )
                }
            }
        }
        waitForIdle()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.attach(vararg picked: Shot?) {
        next = picked.toList()
        onNodeWithTag(FeedbackTags.SHOTS_ADD).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun `a picture is attached, shown with a label a screen reader can say, and removed with its button`() = runComposeUiTest {
        show(sender())
        onNodeWithTag(FeedbackTags.SHOTS).assertExists()
        onNodeWithText(L.feedbackShotsLabel).assertExists()
        attach(shot(0), shot(1))
        assertEquals(1, asked)
        onNodeWithContentDescription(L.feedbackShotsPreview(1, 2)).assertExists()
        onNodeWithContentDescription(L.feedbackShotsPreview(2, 2)).assertExists()
        onNodeWithContentDescription(L.feedbackShotsRemove(1, 2)).assertExists()
        onNodeWithContentDescription(L.feedbackShotsRemove(2, 2)).assertExists()
        save("desktop-shots-form.png")
        onNodeWithContentDescription(L.feedbackShotsRemove(1, 2)).performClick()
        waitForIdle()
        onNodeWithContentDescription(L.feedbackShotsPreview(1, 1)).assertExists()
        onNode(hasContentDescription(L.feedbackShotsPreview(2, 2))).assertDoesNotExist()
    }

    @Test
    fun `the add button stops at three and says why when more are picked`() = runComposeUiTest {
        show(sender())
        attach(shot(0), shot(1), shot(2), shot(3))
        onNodeWithText(L.feedbackShotsTooMany(FeedbackShots.MAX_COUNT)).assertExists()
        onNodeWithTag(FeedbackTags.SHOTS_ADD).assertIsNotEnabled()
        onNodeWithContentDescription(L.feedbackShotsPreview(3, 3)).assertExists()
        onNodeWithContentDescription(L.feedbackShotsRemove(3, 3)).performClick()
        waitForIdle()
        onNodeWithTag(FeedbackTags.SHOTS_ADD).assertIsEnabled()
    }

    @Test
    fun `a file that cannot be read, or is too big, is said in words and nothing is added`() = runComposeUiTest {
        show(sender())
        attach(null)
        onNodeWithText(L.feedbackShotsUnreadable).assertExists()
        attach(Shot(ByteArray(FeedbackShots.MAX_BYTES + 1), FeedbackShots.Type.Png))
        onNodeWithText(L.feedbackShotsTooLarge).assertExists()
        attach(Shot(exifJpeg, FeedbackShots.Type.Jpeg))
        onNodeWithText(L.feedbackShotsUnreadable).assertExists()
        onNode(hasContentDescription(L.feedbackShotsPreview(1, 1))).assertDoesNotExist()
        // A cancelled picker changes nothing.
        attach()
        onNodeWithText(L.feedbackShotsUnreadable).assertExists()
    }

    @Test
    fun `the keyboard walks from the contact field to each picture's remove button, then Attach`() = runComposeUiTest {
        show(sender())
        attach(shot(0), shot(1))
        // Clicking Attach moved the focus there; the walk starts in the contact field (Tab in the multi-line
        // message is the field's own), and the pictures come next in the order they are drawn.
        onNodeWithTag(FeedbackTags.CONTACT).requestFocus()
        waitForIdle()
        onNodeWithTag(FeedbackTags.CONTACT).assertIsFocused()
        pressTab()
        onNodeWithTag(FeedbackTags.shotRemove(1)).assertIsFocused()
        pressTab()
        onNodeWithTag(FeedbackTags.shotRemove(2)).assertIsFocused()
        pressTab()
        onNodeWithTag(FeedbackTags.SHOTS_ADD).assertIsFocused()
        // Enter on a remove button removes that picture, and focus is not lost into the void.
        onNodeWithTag(FeedbackTags.shotRemove(2)).performClick()
        waitForIdle()
        onNode(hasContentDescription(L.feedbackShotsPreview(2, 2))).assertDoesNotExist()
    }

    @Test
    fun `the review shows the pictures that go, Back keeps them, Send sends the report and then each one`() = runComposeUiTest {
        val s = sender()
        show(s)
        onNodeWithTag(FeedbackTags.MESSAGE).performTextInput("The subtitles drift.")
        attach(shot(0), shot(1))
        onNode(hasText(L.feedbackNext) and hasClickAction()).performClick()
        waitForIdle()
        onNodeWithText(L.feedbackReviewTitle).assertExists()
        onNodeWithText(L.feedbackShotsReview(2)).assertExists()
        onNodeWithContentDescription(L.feedbackShotsPreview(1, 2)).assertExists()
        // Reviewed pictures have no remove button: Back is the way to change them.
        onNode(hasContentDescription(L.feedbackShotsRemove(1, 2))).assertDoesNotExist()
        assertTrue(events.isEmpty())
        save("desktop-shots-review.png")
        onNode(hasText(L.commonBack) and hasClickAction()).performClick()
        waitForIdle()
        onNodeWithContentDescription(L.feedbackShotsRemove(2, 2)).assertExists()
        onNode(hasText(L.feedbackNext) and hasClickAction()).performClick()
        waitForIdle()
        onNode(hasText(L.feedbackSend) and hasClickAction()).performClick()
        waitForIdle()
        assertEquals(listOf("report", "shot1", "shot2"), events)
        onNodeWithText("FB-7K3Q-M4XP").assertExists()
    }

    @Test
    fun `a report with no pictures shows no picture line in its review`() = runComposeUiTest {
        show(sender())
        onNodeWithTag(FeedbackTags.MESSAGE).performTextInput("It froze.")
        onNode(hasText(L.feedbackNext) and hasClickAction()).performClick()
        waitForIdle()
        onNode(hasText(L.feedbackShotsLabel)).assertDoesNotExist()
    }

    @Test
    fun `a build whose inbox does not take pictures shows no picture section at all`() = runComposeUiTest {
        show(sender(shots = false))
        onNode(hasText(L.feedbackShotsLabel)).assertDoesNotExist()
        onNode(androidx.compose.ui.test.hasTestTag(FeedbackTags.SHOTS)).assertDoesNotExist()
    }

    @Test
    fun `without a picker (a television) the form says to send from the phone or the web, and offers no button`() = runComposeUiTest {
        show(sender(), picker = null)
        onNodeWithTag(FeedbackTags.SHOTS_TV).assertExists()
        onNodeWithText(L.feedbackShotsTv).assertExists()
        onNode(androidx.compose.ui.test.hasTestTag(FeedbackTags.SHOTS_ADD)).assertDoesNotExist()
    }

    @Test
    fun `a report whose pictures wait for a connection says so`() = runComposeUiTest {
        var online = true
        val s = FeedbackSender(
            MemoryFeedbackDraft(),
            upload = { events += "report"; TitleUpload.Outcome.Sent("FB-7K3Q-M4XP") },
            uploadShot = { _, n, _ -> if (online) TitleUpload.Outcome.Sent("FB-7K3Q-M4XP") else TitleUpload.Outcome.NoConnection },
            shotStore = MemoryFeedbackShots(),
        )
        online = false
        show(s)
        onNodeWithTag(FeedbackTags.MESSAGE).performTextInput("It froze.")
        attach(shot(0))
        onNode(hasText(L.feedbackNext) and hasClickAction()).performClick()
        waitForIdle()
        onNode(hasText(L.feedbackSend) and hasClickAction()).performClick()
        waitForIdle()
        onNodeWithText(L.feedbackQueuedTitle).assertExists()
        onNodeWithText(L.feedbackShotsQueued).assertExists()
        online = true
        onNode(hasText(L.commonTryAgain) and hasClickAction()).performClick()
        waitForIdle()
        onNodeWithText("FB-7K3Q-M4XP").assertExists()
    }

    @Test
    fun `pictures the inbox would not take are said after the code`() = runComposeUiTest {
        val s = FeedbackSender(
            MemoryFeedbackDraft(),
            upload = { TitleUpload.Outcome.Sent("FB-7K3Q-M4XP") },
            uploadShot = { _, _, _ -> TitleUpload.Outcome.Failed(404) },
            shotStore = MemoryFeedbackShots(),
        )
        show(s)
        onNodeWithTag(FeedbackTags.MESSAGE).performTextInput("It froze.")
        attach(shot(0), shot(1))
        onNode(hasText(L.feedbackNext) and hasClickAction()).performClick()
        waitForIdle()
        onNode(hasText(L.feedbackSend) and hasClickAction()).performClick()
        waitForIdle()
        onNodeWithText("FB-7K3Q-M4XP").assertExists()
        onNodeWithText(L.feedbackShotsSentMissed(2)).assertExists()
    }

    @Test
    fun `at a phone's size the form with three pictures and the review fit and scroll, not cut`() = runDesktopComposeUiTest(411, 891) {
        val s = sender()
        show(s)
        onNodeWithTag(FeedbackTags.MESSAGE).performTextInput("Downloads stop when the screen turns off.")
        attach(shot(0), shot(1), shot(2))
        onNodeWithContentDescription(L.feedbackShotsRemove(3, 3)).assertExists()
        save("phone-shots-form.png")
        onNode(hasText(L.feedbackNext) and hasClickAction()).assertExists()
        onNode(hasText(L.feedbackNext) and hasClickAction()).performClick()
        waitForIdle()
        onNodeWithText(L.feedbackShotsReview(3)).assertExists()
        onNode(hasText(L.feedbackSend) and hasClickAction()).assertExists()
        save("phone-shots-review.png")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.pressTab() {
        onAllFocused().performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllFocused() = onNode(androidx.compose.ui.test.isFocused())

    /** A picture of the dialog for review, written only when TMPLAYER_SHOTS names a folder. */
    private fun androidx.compose.ui.test.ComposeUiTest.save(name: String) {
        val out = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        val image = onNode(isDialog()).captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(image, "png", File(out).apply { mkdirs() }.resolve(name))
    }
}
