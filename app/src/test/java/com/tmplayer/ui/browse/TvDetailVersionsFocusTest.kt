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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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

        // Down walks past the actions below Play to the one compact versions row, and Center opens
        // the versions page; Back closes it and leaves focus on the row, not on Play.
        press(Key.DirectionDown)
        assertEquals("detail-action-MarkWatched", focusedTag())
        press(Key.DirectionDown)
        assertEquals(DETAIL_VERSIONS_ROW_TAG, focusedTag())
        press(Key.DirectionCenter)
        remoteMode()
        assertTrue(rule.onAllNodes(hasContentDescription("720p", substring = true)).fetchSemanticsNodes().isNotEmpty())
        backToNewestWindow()
        remoteMode()
        assertEquals("Back from the page leaves focus on the versions row", DETAIL_VERSIONS_ROW_TAG, focusedTag())
        assertEquals("nothing was picked", c1080.id, active.id)
    }

    @Test
    fun `TV More opens on its first line, a Down reaches the next, and Back returns focus to More`() {
        val item = copy(1, "Harbour.2024.1080p.English.WEB-DL.mkv", 1080, 2_400)
        val picked = mutableListOf<DetailAction>()
        fun row(action: DetailAction, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) =
            DetailRow(action, label, icon, onSelect = { picked += action })
        rule.setContent {
            TmMaterialTheme(dark = true) {
                val first = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaDetailScreen(
                        item = item,
                        chatTitle = "TV Vault",
                        watched = null,
                        finished = false,
                        rows = listOf(
                            row(DetailAction.Play, L.commonPlay, TmIcons.Play),
                            row(DetailAction.AddWatchLater, L.detailWatchLaterAdd, TmIcons.Clock),
                            row(DetailAction.MarkWatched, L.gridMarkWatched, TmIcons.Check),
                            row(DetailAction.AddToList, L.listsAddTo, TmIcons.List),
                            row(DetailAction.FixVideo, L.fixTitle, TmIcons.Edit),
                        ),
                        onClose = {},
                        firstAction = first,
                    )
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithTag(PLAY_PILL_TAG).assertIsFocused()

        press(Key.DirectionDown)
        // Down lands on the action under Play's middle; Left reaches Watch later and Right reaches More.
        assertEquals("detail-action-MarkWatched", focusedTag())
        press(Key.DirectionLeft)
        assertEquals("detail-action-AddWatchLater", focusedTag())
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        assertEquals("detail-action-more-overflow", focusedTag())

        // OK opens the dialog on its first line: a second OK takes that line.
        press(Key.DirectionCenter)
        remoteMode()
        pressInNewestWindow(KeyEvent.KEYCODE_DPAD_CENTER)
        remoteMode()
        assertEquals(listOf(DetailAction.AddToList), picked)
        assertEquals("the dialog closed on a pick and More has focus again", "detail-action-more-overflow", focusedTag())

        // Open again: Down reaches the second line, and Back closes without picking and returns to More.
        press(Key.DirectionCenter)
        remoteMode()
        pressInNewestWindow(KeyEvent.KEYCODE_DPAD_DOWN)
        pressInNewestWindow(KeyEvent.KEYCODE_DPAD_CENTER)
        remoteMode()
        assertEquals(listOf(DetailAction.AddToList, DetailAction.FixVideo), picked)

        press(Key.DirectionCenter)
        remoteMode()
        backToNewestWindow()
        remoteMode()
        assertEquals(2, picked.size)
        assertEquals("Back from More returns focus to More", "detail-action-more-overflow", focusedTag())
    }

    @Test
    fun `TV More Details keeps visible focus on Back, Back key returns to the list, a second closes`() {
        val item = copy(1, "Harbour.2024.1080p.English.WEB-DL.mkv", 1080, 2_400)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                val first = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    MediaDetailScreen(
                        item = item,
                        chatTitle = "TV Vault",
                        watched = null,
                        finished = false,
                        rows = listOf(
                            DetailRow(DetailAction.Play, L.commonPlay, TmIcons.Play, onSelect = {}),
                            DetailRow(DetailAction.AddWatchLater, L.detailWatchLaterAdd, TmIcons.Clock, onSelect = {}),
                            DetailRow(DetailAction.MarkWatched, L.gridMarkWatched, TmIcons.Check, onSelect = {}),
                            DetailRow(DetailAction.AddToList, L.listsAddTo, TmIcons.List, onSelect = {}),
                        ),
                        onClose = {},
                        firstAction = first,
                    )
                }
            }
        }
        remoteMode()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        assertEquals("detail-action-more-overflow", focusedTag())
        press(Key.DirectionCenter)
        remoteMode()
        // The dialog is on its first line (Play); Down reaches Details, OK opens the facts.
        pressInNewestWindow(KeyEvent.KEYCODE_DPAD_DOWN)
        pressInNewestWindow(KeyEvent.KEYCODE_DPAD_CENTER)
        remoteMode()
        rule.onNodeWithText(L.commonBack).assertIsFocused()

        // Back inside the facts returns to the list on the Details line, the dialog still open.
        backToNewestWindow()
        remoteMode()
        rule.onNodeWithText(L.commonBack).assertDoesNotExist()
        rule.onNodeWithContentDescription(L.detailHeading).assertIsFocused()

        // A second Back closes the dialog onto More.
        backToNewestWindow()
        remoteMode()
        assertEquals("detail-action-more-overflow", focusedTag())
    }
}
