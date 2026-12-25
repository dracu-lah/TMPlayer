package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.browse.PickCard
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * "Pick one for me" under a television remote: the button the remote is on wears the focus fill and
 * no other does, so no button looks focused at rest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvPickCardFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val tags = listOf("pick-play", "pick-another", "pick-close")

    private val item = MediaItem(
        chatId = 1, messageId = 16, fileId = 1, title = "Harbour", sizeBytes = 900L * 1024 * 1024,
        durationSec = 5_000, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000,
    )

    @Test
    fun `exactly the focused button of the pick card wears the focus fill`() {
        FormFactor.override(true)
        Motion.reduced = true
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        var fill = Color.Unspecified
        rule.setContent {
            TMPlayerTheme {
                fill = Tone.focusFill
                PickCard(item = item, title = "Harbour", facts = "2026", chatName = "Chat", onPlay = {}, onAnother = {}, onClose = {})
            }
        }
        rule.waitForIdle()
        val viewRoot = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "ensureTouchMode", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "windowFocusChanged", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        rule.waitForIdle()

        /** Just inside the button's start edge, half way down: its fill, clear of the words. */
        fun paint(tag: String): Color {
            val picture = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
            return picture[12, picture.height / 2]
        }
        for (focused in tags) {
            rule.onNodeWithTag(focused).requestFocus()
            rule.waitForIdle()
            rule.onNodeWithTag(focused).assertIsFocused()
            val painted = tags.associateWith { paint(it) }
            assertEquals("remote on $focused, fill $fill, painted $painted", listOf(focused), tags.filter { close(painted.getValue(it), fill) })
        }
    }

    private fun close(a: Color, b: Color) =
        kotlin.math.abs(a.red - b.red) + kotlin.math.abs(a.green - b.green) + kotlin.math.abs(a.blue - b.blue) < 0.08f
}
