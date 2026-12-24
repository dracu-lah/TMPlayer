package com.tmplayer.ui.downloads

import android.graphics.Bitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.Effects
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
import kotlinx.coroutines.flow.first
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
 * The television's compact Downloads page (T-7): one storage line, one video per row,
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

    /** Telegram's watch cache: what [keepCached] left in it. */
    private val cache = object : com.tmplayer.data.TdFiles {
        val held = mutableMapOf<Int, Long>()
        override suspend fun currentFileId(chatId: Long, messageId: Long, storedFileId: Int) = storedFileId
        override suspend fun deleteFile(fileId: Int) { held.remove(fileId) }
        override suspend fun localDownloadedBytes(fileId: Int) = held[fileId] ?: 0L
        override suspend fun localPathAnyway(fileId: Int): String? = null
    }
    private val played = mutableListOf<Long>()

    @Before
    fun clean() {
        settings = SettingsStore(rule.activity.applicationContext)
        runBlocking {
            settings.downloadsNow().forEach { settings.forgetDownload(it.chatId, it.messageId) }
            settings.cachedVideos.first().forEach { settings.forgetCachedVideo(it.chatId, it.messageId) }
            val _ = runCatching { settings.reviveCard(com.tmplayer.data.CardIds.NOTE_AUTO_SAVED) }
        }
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

    private fun show(fontScale: Float = 1f, clear: Boolean = false): TvUxChecklist {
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
                            tdFiles = cache,
                            clearGroups = if (clear) setOf(com.tmplayer.data.FreeUpReview.Group.Downloads) else emptySet(),
                            onCleared = {},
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

    /** P6: the page slides in from the end as Home and Chats do, rather than cutting in. */
    @Test
    fun thePageArrivesFromTheEnd() {
        val (early, rest) = arrival(Effects.Full)
        assertTrue("slides in: $early, rests $rest", early - rest > 1f)
    }

    /** SB-1: at Subtle the page only fades, at Off it is simply there: neither travels. */
    @Test
    fun atSubtleThePageDoesNotTravel() {
        val (early, rest) = arrival(Effects.Subtle)
        assertEquals(rest, early, 0.5f)
    }

    @Test
    fun atOffThePageDoesNotTravel() {
        val (early, rest) = arrival(Effects.Off)
        assertEquals(rest, early, 0.5f)
    }

    /** Where the page's start edge stands on its third frame, and where it rests. */
    private fun arrival(level: Effects): Pair<Float, Float> {
        FormFactor.override(true)
        Motion.level = level
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme { DownloadsScreen(onPlay = {}, onBack = {}, tdFiles = cache) }
        }
        fun left() = rule.onNodeWithTag(TV_DOWNLOADS_PAGE_TAG).getUnclippedBoundsInRoot().left.value
        rule.mainClock.advanceTimeBy(48)
        val early = left()
        rule.mainClock.advanceTimeBy(1_000)
        return early to left()
    }

    private fun assertWhole(count: Int) {
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val whole = nodes(TV_CARD_TAG).count { it.boundsInRoot.bottom <= root.bottom && it.boundsInRoot.height > 0f }
        assertTrue("$whole rows whole on opening, wanted $count", whole >= count)
    }

    @Test
    fun `entry is on the first card, six rows are whole, and Up goes to the storage line, then the tabs`() {
        keep(9)
        val ux = show()
        assertEquals(card(9), focusedTag())
        assertWhole(6)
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
    fun `at a large font six are still whole`() {
        keep(9)
        show(fontScale = 1.3f)
        assertWhole(6)
        shot("9-items-large-font")
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w960dp-h540dp-land-television-night-xhdpi")
    fun `right to left draws the rows mirrored`() {
        keep(9)
        queue(50, OfflineDownloads.Stage.Running)
        show()
        shot("9-items-rtl")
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
        assertWhole(6)
        shot("40-items")
    }

    @Test
    fun `forty at a large font`() {
        keep(40)
        show(fontScale = 1.3f)
        assertWhole(6)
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

    @Test
    fun `a failed download's whole reason is in Details`() {
        val why = "Telegram refused the file part way: the message it came from was deleted, so it cannot be fetched again from this chat."
        OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = DownloadRequest.from(item(60, "Harbour Lights"), "Travel clips"),
                downloadedBytes = 1, totalBytes = 812L * 1024 * 1024, stage = OfflineDownloads.Stage.Failed, failure = why,
            ),
        )
        val ux = show()
        hold(ux)
        press(ux, L.detailHeading)
        val said = rule.onAllNodes(hasText(why, substring = true) and hasText("Travel clips", substring = true)).fetchSemanticsNodes()
        assertEquals(1, said.size)
        shot("failed-details")
    }

    @Test
    fun `Free up space says on the storage line what it did, for a notice's time`() {
        keep(2)
        val ux = show(clear = true)
        // The demo disk of a test is empty, so nothing is ticked: the line says that just as it would a size.
        fun said() = rule.onAllNodes(hasText(L.downloadsReviewFreedNone, substring = true)).fetchSemanticsNodes().size
        assertEquals(1, said())
        shot("freed")
        ux.settle(30_000)
        assertEquals("gone after the notice's time", 0, said())
    }

    @Test
    fun `while Free up space runs the storage line says so`() {
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                TvStorageLine(
                    figures = com.tmplayer.data.StorageChart.Figures(0, 0, 0, 0, 0, 0, 0),
                    measured = true, onOpen = {}, busy = true,
                )
            }
        }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodes(hasText(L.downloadsReviewFreeing)).fetchSemanticsNodes().size)
    }

    @Test
    fun `Remove on a missing file puts the remote on the next card`() {
        keep(3)
        File(rule.activity.filesDir, "downloads/v3.mp4").delete()
        val ux = show()
        assertEquals(card(3), focusedTag())
        hold(ux)
        press(ux, L.commonRemove)
        settle(ux)
        ux.windowForRemote()
        settle(ux, 3)
        assertEquals(0, rule.onAllNodes(hasTestTag(card(3))).fetchSemanticsNodes().size)
        assertEquals(card(2), focusedTag())
    }

    @Test
    fun `a running download that finishes under the remote hands it to the next, then to a tab`() {
        queue(50, OfflineDownloads.Stage.Running)
        queue(51, OfflineDownloads.Stage.Running)
        val ux = show()
        assertEquals("${TV_CARD_TAG}active_50", focusedTag())
        rule.runOnUiThread { OfflineDownloads.forget(50) }
        settle(ux)
        assertEquals("${TV_CARD_TAG}active_51", focusedTag())
        rule.runOnUiThread { OfflineDownloads.forget(51) }
        settle(ux)
        assertTrue("on a tab: '${focusedName(ux)}'", focusedName(ux).startsWith(L.downloadsTabDownloading))
    }

    @Test
    fun `the storage line opens Settings only where no PIN would be asked for`() {
        assertTrue(storageLineOpensSettings(pinSet = false, unlocked = false))
        assertTrue(storageLineOpensSettings(pinSet = true, unlocked = true))
        assertTrue(!storageLineOpensSettings(pinSet = true, unlocked = false))
        assertTrue(!storageLineOpensSettings(pinSet = null, unlocked = false))
    }

    @Test
    fun `rows are one a line with the storage line's edges, and Left and Right stay on the row`() {
        keep(9)
        val ux = show()
        val line = rule.onNode(hasTestTag(STORAGE_CARD_TAG)).fetchSemanticsNode().boundsInRoot
        val rows = nodes(TV_CARD_TAG).map { it.boundsInRoot }
        rows.forEach {
            assertEquals(line.left, it.left, 1f)
            assertEquals(line.right, it.right, 1f)
        }
        assertEquals("one row a line", rows.size, rows.map { it.top }.distinct().size)
        ux.key(KeyEvent.KEYCODE_DPAD_LEFT, 300)
        assertEquals(card(9), focusedTag())
        ux.key(KeyEvent.KEYCODE_DPAD_RIGHT, 300)
        assertEquals(card(9), focusedTag())
        ux.key(KeyEvent.KEYCODE_DPAD_DOWN, 300)
        assertEquals(card(8), focusedTag())
    }

    @Test
    fun `Select in the menu ticks its row, OK ticks another, and Back leaves selecting on the page`() {
        keep(4)
        val ux = show()
        hold(ux)
        press(ux, L.downloadsSelect)
        ux.windowForRemote()
        settle(ux, 3)
        assertEquals(1, rule.onAllNodes(hasText(L.downloadsSelected(count = 1), substring = true)).fetchSemanticsNodes().size)
        assertEquals(card(4), focusedTag())
        ux.key(KeyEvent.KEYCODE_DPAD_DOWN, 300)
        ux.key(KeyEvent.KEYCODE_DPAD_CENTER, 300)
        assertEquals(1, rule.onAllNodes(hasText(L.downloadsSelected(count = 2), substring = true)).fetchSemanticsNodes().size)
        shot("selecting")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle(ux, 3)
        assertEquals(0, rule.onAllNodes(hasText(L.downloadsSelected(count = 2), substring = true)).fetchSemanticsNodes().size)
        assertEquals(card(3), focusedTag())
        assertTrue("nothing played", played.isEmpty())
    }

    @Test
    fun `the Auto-saved note is one row with the list's edges, and dismissing it hands the remote to the row above`() {
        keep(1)
        keepCached(90)
        val ux = show()
        val line = rule.onNode(hasTestTag(STORAGE_CARD_TAG)).fetchSemanticsNode().boundsInRoot
        val words = rule.onAllNodes(hasText(L.downloadsCachedNote)).fetchSemanticsNodes().single().boundsInRoot
        shot("auto-note")
        val dismiss = rule.onAllNodes(hasText(L.commonDismiss)).fetchSemanticsNodes().single().boundsInRoot
        assertTrue("within the list: $words $dismiss $line", words.left > line.left && dismiss.right <= line.right && dismiss.right > line.right - 24f * 2)
        repeat(3) { ux.key(KeyEvent.KEYCODE_DPAD_DOWN, 300) }
        assertTrue("on Dismiss: '${focusedName(ux)}'", focusedName(ux).startsWith(L.commonDismiss))
        ux.key(KeyEvent.KEYCODE_DPAD_CENTER, 500)
        settle(ux, 3)
        assertEquals(0, rule.onAllNodes(hasText(L.downloadsCachedNote)).fetchSemanticsNodes().size)
        assertTrue("on a row: '${focusedTag()}'", focusedTag().startsWith(TV_CARD_TAG))
    }

    @Test
    fun `coming from the top bar the remote lands on the first row`() {
        keep(3)
        val ux = showUnderBar()
        val first = focusedTag()
        assertTrue("on the first or second row, not '$first' '${focusedName(ux)}'", first == card(3) || first == card(2))
    }

    /**
     * The page as the app has it, under the top bar. The bar's own Up handling moves the remote
     * itself, so a list that redirects its exit must not read as "nothing above" to it.
     */
    @Test
    fun `under the top bar, Up from the first row goes to the storage line, then the tabs, then the bar`() {
        keep(9)
        val ux = showUnderBar()
        // Down from the bar lands on the first or second row.
        if (focusedTag() != card(9)) ux.key(KeyEvent.KEYCODE_DPAD_UP, 300)
        assertEquals(card(9), focusedTag())
        ux.key(KeyEvent.KEYCODE_DPAD_UP, 300)
        assertEquals("after Up: ${focusedName(ux)}", STORAGE_CARD_TAG, focusedTag())
        ux.key(KeyEvent.KEYCODE_DPAD_UP, 300)
        assertTrue("on a tab: '${focusedName(ux)}'", focusedName(ux).startsWith(L.downloadsOnThisDevice))
        ux.key(KeyEvent.KEYCODE_DPAD_UP, 300)
        assertTrue("on the bar: '${focusedName(ux)}'", focusedName(ux).startsWith("bar item"))
    }

    @Test
    fun `under the top bar, Up from the queue's heading goes to the storage line`() {
        queue(50, OfflineDownloads.Stage.Running)
        queue(51, OfflineDownloads.Stage.Paused)
        val ux = showUnderBar()
        // From wherever entry landed up to the heading's pill, then one more.
        repeat(3) { if (!focusedName(ux).startsWith(L.commonPauseAll)) ux.key(KeyEvent.KEYCODE_DPAD_UP, 300) }
        assertTrue("on the heading: '${focusedName(ux)}'", focusedName(ux).startsWith(L.commonPauseAll))
        ux.key(KeyEvent.KEYCODE_DPAD_UP, 300)
        assertEquals("after Up: ${focusedName(ux)}", STORAGE_CARD_TAG, focusedTag())
    }

    /** Down from a bar item opens the page under it, then goes into it. */
    private fun showUnderBar(): TvUxChecklist {
        FormFactor.override(true)
        Motion.reduced = true
        val ux = TvUxChecklist(rule, "downloads")
        rule.mainClock.autoAdvance = false
        val bar = androidx.compose.ui.focus.FocusRequester()
        val content = androidx.compose.ui.focus.FocusRequester()
        val opened = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            TMPlayerTheme {
                com.tmplayer.ui.browse.TvBarFrame(
                    shown = true, barFocus = bar, contentFocus = content,
                    bar = {
                        androidx.tv.material3.Text(
                            "bar item",
                            Modifier
                                .focusRequester(bar)
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionDown -> { val _ = content.requestFocus(); true }
                                        Key.DirectionCenter -> { opened.value = true; true }
                                        else -> false
                                    }
                                }
                                .focusable(),
                        )
                    },
                ) {
                    if (opened.value) DownloadsScreen(onPlay = {}, onBack = {}, onBrowse = {}, onDownloadSeason = {}, tdFiles = cache)
                }
            }
        }
        rule.waitForIdle()
        ux.windowForRemote()
        rule.runOnUiThread { val _ = bar.requestFocus() }
        ux.settle(300)
        ux.key(KeyEvent.KEYCODE_DPAD_CENTER, 300)
        settle(ux)
        ux.key(KeyEvent.KEYCODE_DPAD_DOWN, 300)
        settle(ux, 2)
        return ux
    }

    /** A video playing left behind: in the watch cache, with no file of its own. */
    private fun keepCached(id: Long) = runBlocking {
        cache.held[id.toInt()] = 211L * 1024 * 1024
        settings.rememberCachedVideo(item(id, "Night market walk $id"), "Weekend series")
    }

    @Test
    fun aRowWithNothingToSayGivesTheNameTheStateColumn() {
        keep(1)
        show()
        val row = nodes(card(1)).single().boundsInRoot
        val name = rule.onNodeWithText(names[1] + " 1", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the name stops at ${name.width} of ${row.width}", name.width > row.width * 0.7f)
    }

    @Test
    fun theQueueHeadingStandsAboveItsRowsOnTheirMargins() {
        queue(50, OfflineDownloads.Stage.Running)
        queue(51, OfflineDownloads.Stage.Paused)
        val ux = show()
        rule.onNodeWithText(L.commonPauseAll, useUnmergedTree = true).assertExists()
        val rows = nodes(TV_CARD_TAG + "active_").map { it.boundsInRoot }
        val pill = rule.onNode(hasText(L.commonPauseAll) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("heading under the rows", pill.bottom <= rows.minOf { it.top })
        assertEquals(rows.first().right, pill.right, 2f)
        shot("queue-heading")
        ux.settle(100)
    }
}
