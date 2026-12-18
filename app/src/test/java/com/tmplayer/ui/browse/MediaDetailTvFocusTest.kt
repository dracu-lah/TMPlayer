package com.tmplayer.ui.browse

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.DetailAction
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** TV detail page: no X to trap focus, and focus always lands (Play, else the first action). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class MediaDetailTvFocusTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        FormFactor.override(true)
        Motion.reduced = true
        OnlineMetadata.current = null
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun remoteMode() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot,
                "ensureTouchMode",
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot,
                "windowFocusChanged",
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onAllNodes(isFocused()).onFirst().performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun focusedTag(): String =
        rule.onAllNodes(isFocused()).onFirst().fetchSemanticsNode().config
            .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag).orEmpty()

    /** A key to the window opened last (a dialog over the page), as a remote's press would reach it. */
    private fun pressInNewestWindow(keyCode: Int) {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        val view = ReflectionHelpers.callInstanceMethod<View>(roots.last(), "getView")
        val now = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        rule.waitForIdle()
    }

    private fun backToNewestWindow() = pressInNewestWindow(KeyEvent.KEYCODE_BACK)

    private fun copy(id: Long, name: String, height: Int, sizeMb: Long): MediaItem = MediaItem(
        chatId = 5L,
        messageId = id,
        fileId = id.toInt(),
        title = name,
        sizeBytes = sizeMb * 1024L * 1024L,
        durationSec = 5_200,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_710_000_000 + id.toInt(),
        fileName = name,
        width = if (height >= 1080) 1920 else 1280,
        height = height,
    )

    private fun item() = MediaItem(
        chatId = 5L, messageId = 1L, fileId = 1, title = "Harbour.2024.1080p.mkv", sizeBytes = 2_000_000_000L,
        durationSec = 5_200, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_710_000_001, fileName = "Harbour.2024.1080p.mkv", width = 1920, height = 1080,
    )

    private fun show(rows: List<DetailRow>, withFirst: Boolean, caption: String = "") {
        rule.setContent {
            TmMaterialTheme(dark = true) {
                val first = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaDetailScreen(
                        item = item().copy(caption = caption),
                        chatTitle = "TV Vault",
                        watched = null,
                        finished = false,
                        rows = rows,
                        onClose = {},
                        firstAction = if (withFirst) first else null,
                    )
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    @Test
    fun `TV page draws no Close X`() {
        show(listOf(DetailRow(DetailAction.Play, L.commonPlay, TmIcons.Play, onSelect = {})), withFirst = true)
        assertTrue(rule.onAllNodes(hasContentDescription(L.commonClose)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a page with Play focuses Play`() {
        show(listOf(DetailRow(DetailAction.Play, L.commonPlay, TmIcons.Play, onSelect = {})), withFirst = true)
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
    }

    @Test
    fun `a page with no primary action still holds focus and D-pad Down and Right keep moving`() {
        show(
            listOf(DetailRow(DetailAction.MarkWatched, L.gridMarkWatched, TmIcons.Check, onSelect = {})),
            withFirst = false,
        )
        assertTrue(rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        assertTrue(rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `Play keeps first focus after the landing loop and OK on it plays`() {
        var played = 0
        show(listOf(DetailRow(DetailAction.Play, L.commonPlay, TmIcons.Play, onSelect = { played++ })), withFirst = true)
        rule.mainClock.advanceTimeBy(2_500)
        rule.waitForIdle()
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(1, played)
    }

    private val longCaption = List(40) { "A long line of the poster's own words about the video, number $it." }.joinToString(" ")

    private fun playAndDownload() = listOf(
        DetailRow(DetailAction.Play, L.commonPlay, TmIcons.Play, onSelect = {}),
        DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
    )

    @Test
    fun `a long description still opens on Play and Up and Down between More and Play reach Play`() {
        show(playAndDownload(), withFirst = true, caption = longCaption)
        rule.mainClock.advanceTimeBy(2_500)
        rule.waitForIdle()
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
        press(Key.DirectionUp)
        assertTrue("Up from Play lands on the description", focusedTag() != PLAY_PILL_TAG)
        press(Key.DirectionDown)
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
    }
}
