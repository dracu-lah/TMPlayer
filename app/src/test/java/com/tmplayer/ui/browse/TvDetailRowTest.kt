package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.DetailAction
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WP-14: every hold-only video action is one OK away on the television's details page: the round
 * Download beside Play, the bar under it (Watch later, Watched, Trailer or Share, More) and the
 * rest in the More dialog. The check is that the remote reaches each and that OK runs its action.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvDetailRowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val clip = MediaItem(
        chatId = 2, messageId = 500, fileId = 0, title = "Clip.2020.mkv", sizeBytes = 100L * 1024 * 1024,
        durationSec = 120, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_790_000_000,
        fileName = "Clip.2020.mkv", width = 1920, height = 1080,
    )

    private val ran = mutableListOf<DetailAction>()

    private fun row(action: DetailAction, label: String) =
        DetailRow(action, label, com.tmplayer.ui.icons.TmIcons.Check, onSelect = { ran += action })

    private fun named(label: String) = hasClickAction() and (hasText(label) or hasContentDescription(label))

    private fun focusedAny(): String = rule.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes()
        .filter { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        .joinToString { "${it.boundsInRoot} ${it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)}" }

    private fun focusedLabel(): String? = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        .firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        ?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { it.text }

    private fun focusedTag(): String? = rule.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes()
        .firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        ?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)

    private fun focusedDescription(): String? = rule.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes()
        .firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }
        ?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull()

    /** A key to the window opened last (the More dialog over the page), as a remote's press would reach it. */
    private fun pressInNewestWindow(keyCode: Int) {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        val view = org.robolectric.util.ReflectionHelpers.callInstanceMethod<android.view.View>(roots.last(), "getView")
        val now = android.os.SystemClock.uptimeMillis()
        view.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, keyCode, 0))
        view.dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, keyCode, 0))
        rule.waitForIdle()
    }

    /** Remote mode and window focus for the newest window (the dialog), as a remote leaves them. */
    private fun remoteMode() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onAllNodes(isRoot())[0].performKeyInput { pressKey(key) }
        rule.waitForIdle()
        // Focus can land a frame after the key (a focus request queued behind the key's own
        // recomposition); virtual time lets it settle the same on a loaded machine as on a quiet one.
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
    }

    @Test
    fun `Right from Play reaches Download, Down reaches the bar, and More reaches Add to a list, OK running each`() {
        FormFactor.override(true)
        Motion.reduced = true
        val rows = listOf(
            row(DetailAction.Play, "Play"),
            row(DetailAction.MarkWatched, "Watched"),
            row(DetailAction.AddToList, "List"),
            row(DetailAction.Download, "Download"),
        )
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalSeriesWatch provides SeriesWatch.None) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        MediaDetailScreen(clip, "Clips", null, false, rows, onClose = {})
                    }
                }
            }
        }
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
        // The page holds its first frame up to 200 ms for the caches (rememberFirstPaint): past it the actions are there.
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()

        rule.onNode(named("Play")).requestFocus()
        rule.onNode(named("Play")).assertIsFocused()
        // Right from Play reaches the round Download beside it (and stays in the row, never the top bar).
        press(Key.DirectionRight)
        assertEquals("Download", focusedDescription())
        press(Key.DirectionCenter)
        assertEquals(DetailAction.Download, ran.last())
        press(Key.DirectionLeft)
        rule.onNode(named("Play")).assertIsFocused()
        // Down reaches the bar under Play: Watched in the middle, More at its end.
        press(Key.DirectionDown)
        // Which of the two the search picks first depends on the label widths (a runner's fonts
        // differ), so Down must land in the bar and Left from More must reach Watched.
        assertTrue(focusedTag().orEmpty().startsWith(PRIORITY_ACTION_TAG_PREFIX))
        if (focusedTag() == PRIORITY_ACTION_TAG_PREFIX + "more-overflow") press(Key.DirectionLeft)
        assertEquals(PRIORITY_ACTION_TAG_PREFIX + "MarkWatched", focusedTag())
        press(Key.DirectionCenter)
        assertEquals(DetailAction.MarkWatched, ran.last())
        press(Key.DirectionRight)
        assertEquals(PRIORITY_ACTION_TAG_PREFIX + "more-overflow", focusedTag())
        // OK opens More on its first line (Add to list), and OK there runs it.
        press(Key.DirectionCenter)
        remoteMode()
        pressInNewestWindow(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(DetailAction.AddToList, ran.last())
        assertEquals(listOf(DetailAction.Download, DetailAction.MarkWatched, DetailAction.AddToList), ran.toList())
    }

    private fun enterRemoteMode() {
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
    }

    @Test
    fun `Right from the round Download stays on it and never jumps down to the bar`() {
        FormFactor.override(true)
        Motion.reduced = true
        val rows = listOf(
            row(DetailAction.Play, "Play"),
            row(DetailAction.MarkWatched, "Watched"),
            row(DetailAction.AddToList, "List"),
            row(DetailAction.Download, "Download"),
        )
        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalSeriesWatch provides SeriesWatch.None) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        MediaDetailScreen(clip, "Clips", null, false, rows, onClose = {})
                    }
                }
            }
        }
        enterRemoteMode()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNode(named("Play")).requestFocus()
        press(Key.DirectionRight)
        assertEquals("Download", focusedDescription())
        press(Key.DirectionRight)
        assertEquals("Download", focusedDescription())
    }

    @Test
    fun `Left from the first cast face stays in the cast row`() {
        FormFactor.override(true)
        Motion.reduced = true
        val cast = listOf(
            com.tmplayer.online.MetaPerson("Ann Lee", "Role A"),
            com.tmplayer.online.MetaPerson("Bo Kim", "Role B"),
        )
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.material3.Text("Above", Modifier.focusable())
                        com.tmplayer.ui.online.MetaCastRow(cast)
                    }
                }
            }
        }
        enterRemoteMode()
        rule.onNode(hasText("Ann Lee") and hasClickAction()).requestFocus()
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        rule.onNode(hasText("Ann Lee") and hasClickAction()).assertIsFocused()
        press(Key.DirectionLeft)
        rule.onNode(hasText("Ann Lee") and hasClickAction()).assertIsFocused()
    }

}
