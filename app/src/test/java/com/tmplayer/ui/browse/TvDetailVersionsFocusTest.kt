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

/**
 * T3.42 TV D-pad focus test: Play takes focus first on television, Down walks into the version
 * chips row, OK switches the active quality chip, and opening the TV versions page then pressing
 * Back closes it without losing focus on the detail page.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvDetailVersionsFocusTest {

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

    private fun backToNewestWindow() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        val view = ReflectionHelpers.callInstanceMethod<View>(roots.last(), "getView")
        val now = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        rule.waitForIdle()
    }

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

    @Test
    fun `Play focuses first, Down reaches version chips and versions row, and Back from TV versions page returns cleanly`() {
        val c1080 = copy(1, "Harbour.2024.1080p.English.WEB-DL.mkv", 1080, 2_400)
        val c720 = copy(2, "Harbour.2024.720p.Hindi.WEB-DL.mkv", 720, 1_100)
        val all = listOf(c1080, c720)
        var active by mutableStateOf(c1080.copy(versions = all))

        rule.setContent {
            TmMaterialTheme(dark = true) {
                val first = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaDetailScreen(
                        item = active,
                        chatTitle = "TV Vault",
                        watched = null,
                        finished = false,
                        rows = listOf(
                            DetailRow(DetailAction.Play, L.commonPlay, TmIcons.Play, onSelect = {}),
                            DetailRow(DetailAction.MarkWatched, L.gridMarkWatched, TmIcons.Check, onSelect = {}),
                        ),
                        onClose = {},
                        firstAction = first,
                        onPickCopy = { next -> active = next.copy(versions = all) },
                    )
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()

        // Play starts focused on TV.
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()

        // Down walks to the version chips row; Right reaches 720p and Center switches copy.
        press(Key.DirectionDown)
        // Down lands on the chip nearest the key; Right (or Left) then walks to 720p.
        val chip1080 = rule.onNodeWithTag("${DETAIL_VERSION_CHIP_PREFIX}1080p")
        chip1080.assertIsSelected()
        if (rule.onAllNodes(hasTestTag("${DETAIL_VERSION_CHIP_PREFIX}1080p") and isFocused()).fetchSemanticsNodes().isNotEmpty()) {
            press(Key.DirectionRight)
        }
        rule.onNodeWithTag("${DETAIL_VERSION_CHIP_PREFIX}720p").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(c720.id, active.id)

        // A copy switch turns the page and puts focus back on Play. Down walks the chips to the
        // compact versions row; Center opens TvCopiesPage; Back closes it and Up returns to Play.
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNodeWithTag(DETAIL_VERSIONS_ROW_TAG).assertIsFocused()
        press(Key.DirectionCenter)
        remoteMode()
        assertTrue(rule.onAllNodes(hasContentDescription("720p", substring = true)).fetchSemanticsNodes().isNotEmpty())

        backToNewestWindow()
        remoteMode()
        // Back lands on the row; Up walks the chips to the round actions beside Play, and Left reaches Play.
        var ups = 0
        while (rule.onAllNodes(hasTestTag(PLAY_PILL_TAG) and isFocused()).fetchSemanticsNodes().isEmpty() && ups++ < 2) {
            press(Key.DirectionUp)
        }
        if (rule.onAllNodes(hasTestTag(PLAY_PILL_TAG) and isFocused()).fetchSemanticsNodes().isEmpty()) press(Key.DirectionLeft)
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()
    }
}
