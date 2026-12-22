package com.tmplayer.ui.browse

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HistoryEdits
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchPoint
import com.tmplayer.data.WatchedStore
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** A television's hold menu: Remove or Mark as watched, then OK twice, takes the card away. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class RemoveFromContinueTvTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val settings by lazy { SettingsStore(rule.activity) }

    private val saved = ResumeRecord(
        chatId = 5L, messageId = 1L, fileId = 1, title = "Harbour.2024.1080p.mkv", chatTitle = "TV Vault",
        sizeBytes = 2_000_000_000L, durationSec = 5_200, positionMs = 1_000_000L, durationMs = 5_200_000L,
        updatedAt = 1_710_000_001_000L,
    )

    @Before
    fun setUp() {
        FormFactor.override(true)
        Motion.reduced = true
        OnlineMetadata.current = null
        runBlocking { settings.importSyncedResume(saved, 1, saved.title, saved.chatTitle) }
    }

    @After
    fun tearDown() {
        runBlocking { settings.clearWatchHistory() }
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun roots(): List<Any> {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        return ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
    }

    /** Out of touch mode, with the window opened last holding the focus, as under a remote. */
    private fun remoteMode() {
        rule.waitForIdle()
        val all = roots()
        for (root in all) {
            ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
            ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, all.last() === root))
        }
        rule.waitForIdle()
    }

    /** A key to the window opened last, as a remote's press would reach it. */
    private fun press(keyCode: Int) {
        remoteMode()
        val view = ReflectionHelpers.callInstanceMethod<View>(roots().last(), "getView")
        val now = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        remoteMode()
    }

    private fun focused(label: String) =
        rule.onAllNodes(isFocused().and(hasText(label, substring = true).or(hasAnyDescendant(hasText(label))))).fetchSemanticsNodes().isNotEmpty()

    /** The hold menu over the Continue watching card; [choose] takes it down to [label] and presses OK twice. */
    private fun chooseAndConfirm(label: String) {
        var open by mutableStateOf(true)
        var ask by mutableStateOf<MediaItem?>(null)
        val item = saved.toMediaItem()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                if (open) {
                    MediaDetailOpened(
                        item = item, chatTitle = saved.chatTitle, watched = WatchPoint(saved.positionMs, saved.durationMs), finished = false,
                        onPlay = {}, onSetWatched = { ask = item }, onDownload = {}, onDismiss = { open = false }, asMenu = true,
                    )
                }
                ask?.let {
                    MarkWatchedConfirm(
                        item = it,
                        onConfirm = {
                            ask = null
                            runBlocking { HistoryEdits.markWatched(settings, WatchedStore(rule.activity), it, saved.chatTitle) }
                        },
                        onDismiss = { ask = null },
                    )
                }
            }
        }
        rule.waitUntil(5_000) { remoteMode(); focusedSomething() }
        repeat(20) { if (!focused(label)) press(KeyEvent.KEYCODE_DPAD_DOWN) }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        rule.waitUntil(5_000) { runBlocking { settings.continueWatching.first() }.isEmpty() }
        assertEquals(emptyList<ResumeRecord>(), runBlocking { settings.continueWatching.first() })
    }

    private fun focusedSomething() = rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `remove, OK, OK takes the card away`() = chooseAndConfirm(L.browseRemoveFromHistory)

    @Test
    fun `mark as watched, OK, OK takes the card away`() = chooseAndConfirm(L.gridMarkWatched)
}
