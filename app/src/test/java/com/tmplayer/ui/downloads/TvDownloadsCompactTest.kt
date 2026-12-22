package com.tmplayer.ui.downloads

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.TV_BAR_HEIGHT
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.tvux.TvUxChecklist
import kotlinx.coroutines.runBlocking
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
import java.io.File

/**
 * The television's compact Downloads page (T-7): one storage line, three columns of small cards,
 * and the remote's way through them. Pictures go to the folder in `-Dshots.dir`, or
 * `build/device-test/tv-downloads/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvDownloadsCompactTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private lateinit var settings: SettingsStore
    private var opened = 0
    private val played = mutableListOf<Long>()

    @Before
    fun clean() {
        settings = SettingsStore(rule.activity.applicationContext)
        runBlocking { settings.downloadsNow().forEach { settings.forgetDownload(it.chatId, it.messageId) } }
    }

    @After
    fun tearDown() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val names = listOf(
        "A very long lecture recording about the history of printing presses and the people who ran them, part one of many 2024",
        "മലയാളം വളരെ നീണ്ട പേരുള്ള ഒരു വീഡിയോ ഫയൽ അതിന്റെ പേര് വരിയിൽ ഒതുങ്ങില്ല ഒരിക്കലും",
        "محاضرة طويلة جدا عن تاريخ الطباعة وأهلها والآلات القديمة التي ما زالت تعمل حتى اليوم في بعض المدن",
        "Harbour Lights",
        "Night market walk",
    )

    private fun item(id: Long, title: String) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = title, sizeBytes = 812L * 1024 * 1024, durationSec = 3_000,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    /** [count] finished downloads with a file each; the newest (the highest id) is listed first. */
    private fun keep(count: Int) = runBlocking {
        val dir = File(rule.activity.filesDir, "downloads").apply { mkdirs() }
        for (id in 1L..count) {
            // Sparse: the recorded size without the bytes.
            val file = File(dir, "v$id.mp4").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(812L * 1024 * 1024) } }
            settings.noteDownload(item(id, "${names[(id % names.size).toInt()]} $id"), "Weekend series", file.absolutePath)
            Thread.sleep(2)
        }
    }

    private fun queue(id: Long, stage: OfflineDownloads.Stage) = OfflineDownloads.note(
        OfflineDownloads.Progress(
            request = DownloadRequest.from(item(id, "Mountain railway $id"), "Travel clips"),
            downloadedBytes = 300L * 1024 * 1024, totalBytes = 812L * 1024 * 1024, stage = stage,
        ),
    )

    private fun show(fontScale: Float = 1f): TvUxChecklist {
        FormFactor.override(true)
        Motion.reduced = true
        val ux = TvUxChecklist(rule, "downloads")
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background).padding(top = TV_BAR_HEIGHT)) {
                        DownloadsScreen(
                            onPlay = { played += it.messageId },
                            onBack = {},
                            onBrowse = {},
                            onDownloadSeason = {},
                            onOpenStorage = { opened++ },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        ux.windowForRemote()
        settle(ux)
        return ux
    }

    /** The disk is measured off the main thread: a few rounds of real time and frames. */
    private fun settle(ux: TvUxChecklist, rounds: Int = 8) = repeat(rounds) { Thread.sleep(80); ux.settle(300) }

    private fun nodes(tagPrefix: String): List<SemanticsNode> = rule.onAllNodes(
        SemanticsMatcher("tag starts with $tagPrefix") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(tagPrefix) == true },
    ).fetchSemanticsNodes()

    private fun focusedTag(): String {
        val node = rule.onAllNodes(SemanticsMatcher("focused") { it.config.getOrNull(SemanticsProperties.Focused) == true })
            .fetchSemanticsNodes().firstOrNull() ?: return ""
        var at: SemanticsNode? = node
        while (at != null) {
            val tag = at.config.getOrNull(SemanticsProperties.TestTag)
            if (tag != null) return tag
            at = at.parent
        }
        return ""
    }

    private fun focusedName(ux: TvUxChecklist) = ux.focused().firstOrNull()?.let { ux.nameOf(it) }.orEmpty()

    private fun card(id: Long) = "${TV_CARD_TAG}kept_7_$id"

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = System.getenv("TV_SHOTS_DIR") ?: "../build/device-test/tv-downloads"
        val file = File(dir, "$name.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun assertWhole(count: Int) {
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val whole = nodes(TV_CARD_TAG).count { it.boundsInRoot.bottom <= root.bottom && it.boundsInRoot.height > 0f }
        assertTrue("$whole cards whole on opening, wanted $count", whole >= count)
    }

    @Test
    fun `entry is on the first card, nine are whole, and Up goes to the storage line, then the tabs`() {
        keep(9)
        val ux = show()
        assertEquals(card(9), focusedTag())
        assertWhole(9)
        assertTrue("the hold hint shows", rule.onAllNodes(hasText(L.browseHoldHint)).fetchSemanticsNodes().isNotEmpty())
        shot("9-items")
        ux.key(KeyEvent.KEYCODE_DPAD_UP, 300)
        assertEquals("after Up: ${focusedName(ux)}", STORAGE_CARD_TAG, focusedTag())
        ux.key(KeyEvent.KEYCODE_DPAD_CENTER, 300)
        assertEquals(1, opened)
        ux.key(KeyEvent.KEYCODE_DPAD_UP, 300)
        assertTrue("on a tab: '${focusedName(ux)}'", focusedName(ux).startsWith(L.downloadsOnThisDevice))
        ux.key(KeyEvent.KEYCODE_DPAD_DOWN, 300)
        assertEquals(STORAGE_CARD_TAG, focusedTag())
        ux.key(KeyEvent.KEYCODE_DPAD_DOWN, 300)
        assertEquals(card(9), focusedTag())
    }

    @Test
    fun `at a large font nine are still whole`() {
        keep(9)
        show(fontScale = 1.3f)
        assertWhole(9)
        shot("9-items-large-font")
    }

    @Test
    fun `OK plays, holding OK opens the menu, and after a delete the remote is on the next card`() {
        keep(4)
        val ux = show()
        ux.key(KeyEvent.KEYCODE_DPAD_CENTER, 300)
        assertEquals(listOf(4L), played)
        hold(ux)
        assertTrue("the menu has Delete", rule.onAllNodes(hasText(L.commonDelete)).fetchSemanticsNodes().isNotEmpty())
        assertTrue("the hold did not play", played.size == 1)
        press(ux, L.commonDelete)
        press(ux, L.commonDelete)
        settle(ux)
        // Robolectric hands a closed window's focus back to nobody.
        ux.windowForRemote()
        settle(ux, 3)
        assertEquals(0, rule.onAllNodes(hasTestTag(card(4))).fetchSemanticsNodes().size)
        assertEquals(card(3), focusedTag())
    }

    /** OK held on the focused card: the repeat marks it a long press, the release opens nothing else. */
    private fun hold(ux: TvUxChecklist) {
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val at = android.os.SystemClock.uptimeMillis()
            view.dispatchKeyEvent(KeyEvent(at, at, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            view.dispatchKeyEvent(KeyEvent(at, at + 600, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1, 0, -1, 0, KeyEvent.FLAG_LONG_PRESS))
            view.dispatchKeyEvent(KeyEvent(at, at + 700, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        }
        settle(ux, 3)
    }

    /** Presses the button of the open window named [label]. */
    private fun press(ux: TvUxChecklist, label: String) {
        val node = rule.onAllNodes(
            hasText(label) and SemanticsMatcher("clickable") { it.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) },
        ).fetchSemanticsNodes().last()
        rule.runOnUiThread { node.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke() }
        settle(ux, 3)
    }

    @Test
    fun `with nothing downloaded the remote stays on the tab and the line is there`() {
        val ux = show()
        assertTrue("on a tab: '${focusedName(ux)}'", focusedName(ux).startsWith(L.downloadsOnThisDevice))
        assertEquals(1, rule.onAllNodes(hasTestTag(STORAGE_CARD_TAG)).fetchSemanticsNodes().size)
        shot("0-items")
    }

    @Test
    fun `a running download opens its tab on its card, and OK offers Pause and Cancel`() {
        queue(50, OfflineDownloads.Stage.Running)
        queue(51, OfflineDownloads.Stage.Paused)
        val ux = show()
        assertEquals("${TV_CARD_TAG}active_50", focusedTag())
        shot("running")
        ux.key(KeyEvent.KEYCODE_DPAD_CENTER, 500)
        settle(ux, 3)
        assertTrue(rule.onAllNodes(hasText(L.commonPause)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodes(hasText(L.commonCancel)).fetchSemanticsNodes().isNotEmpty())
        shot("running-menu")
    }

    @Test
    fun `one and forty`() {
        keep(1)
        val ux = show()
        shot("1-item")
        keep(40)
        settle(ux)
        assertWhole(9)
        shot("40-items")
    }

    @Test
    fun `forty at a large font`() {
        keep(40)
        show(fontScale = 1.3f)
        assertWhole(9)
        shot("40-items-large-font")
    }

    @Test
    fun `the storage line says what is used and its share, and the Home hint is one short row whole on screen`() {
        FormFactor.override(true)
        val gb = 1024L * 1024 * 1024
        val figures = com.tmplayer.data.StorageChart.Figures(
            downloads = gb, unfinished = 0, recent = gb / 4, unmatched = 0, pictures = gb / 16, deviceTotal = 8 * gb, deviceFree = 3 * gb,
        )
        var density = 1f
        rule.setContent {
            density = LocalDensity.current.density
            TMPlayerTheme {
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().background(Tone.background).padding(top = TV_BAR_HEIGHT),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(androidx.compose.ui.unit.Dp(16f)),
                ) {
                    TvStorageLine(figures = figures, measured = true, onOpen = {})
                    com.tmplayer.ui.browse.FavouritesHintCard(
                        L.homeFavouritesHint("tv"),
                        start = androidx.compose.ui.unit.Dp(48f), end = androidx.compose.ui.unit.Dp(48f),
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        shot("storage-line-and-home-hint")
        val used = com.tmplayer.i18n.Translator.messages.formatter.bytes(figures.app)
        assertEquals(1, rule.onAllNodes(hasText(used, substring = true)).fetchSemanticsNodes().size)
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val words = rule.onAllNodes(hasText(L.homeFavouritesHint("tv"))).fetchSemanticsNodes().single().boundsInRoot
        val pill = rule.onAllNodes(hasText(L.homeFavouritesNotNow)).fetchSemanticsNodes().single().boundsInRoot
        assertTrue("pill whole on screen: $pill in $root", pill.right <= root.right - 48 * density + 1 && pill.bottom <= root.bottom)
        assertTrue("pill is compact: ${pill.height / density} dp", pill.height <= 41 * density)
        assertTrue("the pill is beside the words, not under them", pill.left >= words.right && pill.top < words.bottom)
    }
}
