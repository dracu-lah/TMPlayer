package com.tmplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AccountSensitive
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.SensitiveGate
import com.tmplayer.ui.components.SensitiveShield
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * An 18+ video's picture on every form factor (LG7), before and after the viewer reveals it, light
 * and dark. The "sharp" picture is a one pixel stripe field: a blurred picture has no hard step
 * between neighbours, a revealed one has the stripes. The renders are written to
 * `build/sensitive-shots/` for a look.
 */
class SensitiveBlurShots {

    @get:Rule
    val compose = createComposeRule()

    private val out = File("build/sensitive-shots").apply { mkdirs() }

    private class Form(val name: String, val width: Dp, val height: Dp, val tv: Boolean)

    private val forms = listOf(
        Form("phone", 160.dp, 90.dp, tv = false),
        Form("tablet", 240.dp, 135.dp, tv = false),
        Form("tv", 320.dp, 180.dp, tv = true),
        Form("desktop", 200.dp, 300.dp, tv = false),
    )

    @Before
    fun setUp() {
        SensitiveGate.reset()
    }

    @After
    fun tearDown() {
        SensitiveGate.reset()
        Motion.television = false
        com.tmplayer.ui.theme.Frost.choice = com.tmplayer.data.BlurChoice.Automatic
    }

    @Test
    fun reduceBlurNeverTouchesTheEighteenPlusBlur() {
        com.tmplayer.ui.theme.Frost.choice = com.tmplayer.data.BlurChoice.On
        everyFormIsBlurredUntilRevealedThenSharp()
    }

    private fun mini(): ByteArray {
        val image = BufferedImage(40, 22, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 40) for (y in 0 until 22) image.setRGB(x, y, if ((x / 4) % 2 == 0) 0xC03030 else 0x3030C0)
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    private fun item(sensitive: Boolean) = MediaItem(
        chatId = 1L, messageId = if (sensitive) 7L else 8L, fileId = 1, title = "clip", sizeBytes = 1, durationSec = 1,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = mini(), date = 0, sensitive = sensitive,
    )

    @Composable
    private fun Stage(form: Form, dark: Boolean, item: MediaItem) {
        TmMaterialTheme(dark = dark) {
            Row(Modifier.background(if (dark) Color.Black else Color.White)) {
                Box(Modifier.size(form.width, form.height).testTag("stage")) {
                    SensitiveShield(item) {
                        // A one pixel stripe field: as sharp as a picture gets.
                        Box(Modifier.fillMaxSize().testTag("sharp").background(Color.White)) {
                            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                var x = 0f
                                while (x < size.width) {
                                    drawRect(Color.Black, topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = androidx.compose.ui.geometry.Size(1f, size.height))
                                    x += 2f
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** The largest luminance step between neighbours along a row near the foot, clear of the centred label. */
    private fun sharpestStep(map: PixelMap): Float {
        val y = (map.height * 0.9f).toInt().coerceIn(0, map.height - 1)
        var worst = 0f
        for (x in 0 until map.width - 1) worst = maxOf(worst, abs(luma(map[x, y]) - luma(map[x + 1, y])))
        return worst
    }

    private fun luma(c: Color) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

    private fun write(name: String, map: androidx.compose.ui.graphics.ImageBitmap) {
        ImageIO.write(map.toAwtImage(), "png", File(out, "$name.png"))
    }

    @Test
    fun everyFormIsBlurredUntilRevealedThenSharp() {
        for (form in forms) for (dark in listOf(false, true)) {
            SensitiveGate.reset()
            Motion.television = form.tv
            val sensitive = item(sensitive = true)
            compose.setContent { Stage(form, dark, sensitive) }
            compose.waitForIdle()
            Thread.sleep(400)
            compose.waitForIdle()
            val tag = "${form.name}-${if (dark) "dark" else "light"}"

            // Before: the sharp picture is not even composed, the label and the cover are there.
            compose.onNodeWithTag("sharp").assertDoesNotExist()
            compose.onNodeWithText("18+").assertIsDisplayed()
            val before = compose.onNodeWithTag("stage").captureToImage()
            write("$tag-before", before)
            assertTrue("$tag: blurred picture must have no hard step, got ${sharpestStep(before.toPixelMap())}", sharpestStep(before.toPixelMap()) < 0.3f)

            SensitiveGate.reveal(sensitive)
            compose.waitForIdle()
            compose.onNodeWithTag("sharp").assertIsDisplayed()
            val after = compose.onNodeWithTag("stage").captureToImage()
            write("$tag-after", after)
            assertTrue("$tag: revealed picture must be sharp, got ${sharpestStep(after.toPixelMap())}", sharpestStep(after.toPixelMap()) > 0.8f)
        }
    }

    @Test
    fun aVideoThatIsNotSensitiveIsNeverBlurred() {
        val plain = item(sensitive = false)
        compose.setContent { Stage(forms.first(), dark = false, item = plain) }
        compose.waitForIdle()
        compose.onNodeWithTag("sharp").assertIsDisplayed()
        compose.onNodeWithText("18+").assertDoesNotExist()
    }

    @Test
    fun theSettingAloneDoesNotUnblurWithoutTheAccount() {
        val sensitive = item(sensitive = true)
        SensitiveGate.set(show = true, account = AccountSensitive(ignores = false, canIgnore = false))
        compose.setContent { Stage(forms.first(), dark = false, item = sensitive) }
        compose.waitForIdle()
        compose.onNodeWithTag("sharp").assertDoesNotExist()

        // Both on: drawn as it is.
        SensitiveGate.set(show = true, account = AccountSensitive(ignores = true, canIgnore = true))
        compose.waitForIdle()
        compose.onNodeWithTag("sharp").assertIsDisplayed()
        assertEquals(false, SensitiveGate.hidden(sensitive))
    }

    @Test
    fun openOrRevealRevealsFirstThenOpens() {
        val sensitive = item(sensitive = true)
        var opened = 0
        SensitiveGate.openOrReveal(sensitive) { opened++ }
        assertEquals(0, opened)
        SensitiveGate.openOrReveal(sensitive) { opened++ }
        assertEquals(1, opened)
    }

    @Test
    fun aRevealInOneProfileIsNotARevealInAnother() = kotlinx.coroutines.test.runTest {
        val shows = kotlinx.coroutines.flow.MutableStateFlow(true)
        val accounts = kotlinx.coroutines.flow.MutableStateFlow(AccountSensitive(ignores = true, canIgnore = true))
        val folders = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch { SensitiveGate.follow(shows, accounts, folders) }
        val sensitive = item(sensitive = true)
        // Setting and account both on: not hidden. Turn the setting off to test reveals alone.
        shows.value = false
        assertTrue(SensitiveGate.hidden(sensitive))
        SensitiveGate.reveal(sensitive)
        assertEquals(false, SensitiveGate.hidden(sensitive))
        // Switch to profile B: the reveal is gone and the setting is closed until B answers.
        folders.value = "p4k2q9"
        assertTrue(SensitiveGate.hidden(sensitive))
        shows.value = true
        assertEquals(false, SensitiveGate.hidden(sensitive))
        shows.value = false
        assertTrue(SensitiveGate.hidden(sensitive))
        job.cancel()
    }
}
