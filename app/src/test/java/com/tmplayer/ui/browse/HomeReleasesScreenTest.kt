package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRow
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.ShelfEntry
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar

/** Home's New releases row on a phone, a tablet and a television. Pictures into `design/newest-released-2026-12-31/`. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HomeReleasesScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val models = mutableListOf<HomeViewModel>()
    private val year = Calendar.getInstance().get(Calendar.YEAR)

    @Before
    fun setUp() {
        ReleasesNote.thisStart = null
        LibraryIndex.resetForTest(Accounts.stamp)
        ChatGate.set(null)
        AddedChats.set(AddedChoice())
    }

    @After
    fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        LibraryIndex.resetForTest(Accounts.stamp)
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val names = listOf("Harbour Lights", "Paper Moons", "Night Ferry", "Copper Field", "Quiet Orchard", "Salt Road", "Glass Kite", "Winter Signal", "Low Tide", "Amber Stairs")

    private fun video(n: Int): MediaItem {
        val file = "${names[n % names.size].replace(' ', '.')}.$year.1080p.mkv"
        return MediaItem(
            chatId = 7, messageId = n + 1L, fileId = n + 1, title = file, sizeBytes = 900_000_000L + n, durationSec = 5_400,
            mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
            date = (System.currentTimeMillis() / 1000).toInt() - n * 60, fileName = file,
        )
    }

    private fun shelf(range: IntRange) = range.map { ShelfEntry.File(video(it)) }

    private val record = ResumeRecord(
        chatId = 7, messageId = 900, fileId = 900, title = "Harbour Notes", chatTitle = "Weekend",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = 10L,
    )

    private fun rows(releases: Int) = listOfNotNull(
        HomeRow.Continue(listOf(record)),
        HomeRow.Releases(shelf(0 until releases), listOf(7L)).takeIf { releases > 0 },
        HomeRow.Recent(shelf(releases until releases + 6), loaded = true, starredOnly = false, chatIds = listOf(7L)),
    )

    private fun pane(rows: List<HomeRow>, direction: LayoutDirection = LayoutDirection.Ltr) {
        val television = RuntimeEnvironment.getQualifiers().contains("television")
        FormFactor.override(television)
        Motion.reduced = true
        if (television) {
            val root = rule.activity.window.decorView.parent
            listOf("ensureTouchMode" to false, "windowFocusChanged" to true).forEach { (name, value) ->
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                    root, name, org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
                )
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        HomePane(
                            rows = rows, watch = SeriesWatch(point = { null }, finished = { false }), art = emptyMap(),
                            chatTitle = { "Weekend" }, start = if (television) 48.dp else 16.dp, end = if (television) 48.dp else 16.dp,
                            bottom = 0.dp, onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                            onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {}, carouselOn = false,
                            layout = HomeLayout(carousel = false), noNetwork = MutableStateFlow(false),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val file = File("../design/newest-released-2026-12-31/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitForNote() = rule.waitUntil(5_000) { rule.onAllNodesWithTag("releases-note").fetchSemanticsNodes().isNotEmpty() }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun focused(): String = rule.onAllNodes(isFocused() and hasClickAction())[0].fetchSemanticsNode().config
        .getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }

    @Test
    @Config(qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `phone - the row with its line, and See all opens Recently added with the chip on`() {
        pane(rows(6))
        waitForNote()
        shot("phone-360-row")
        rule.onAllNodes(hasText(L.homeSeeAll) and hasClickAction())[0].performClick()
        rule.waitForIdle()
        // The page's chip, on: its Clear stands on the line under the title.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("see-all-clear").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasAnyAncestor(hasTestTag("see-all-fresh")) and hasText(L.homeNewReleases)).assertExists()
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port-night-xhdpi")
    fun `phone - four cards`() {
        pane(rows(4))
        waitForNote()
        shot("phone-393-four")
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port-night-xhdpi")
    fun `phone - no row, no line`() {
        pane(rows(0))
        assertTrue(rule.onAllNodesWithTag("releases-note").fetchSemanticsNodes().isEmpty())
        shot("phone-393-none")
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `phone - large text`() {
        RuntimeEnvironment.setFontScale(2f)
        pane(rows(6))
        waitForNote()
        shot("phone-360-font2")
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `phone - right to left`() {
        RuntimeEnvironment.setFontScale(1.3f)
        pane(rows(6), LayoutDirection.Rtl)
        waitForNote()
        shot("phone-360-rtl-font13")
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-night-mdpi")
    fun tablet() {
        pane(rows(8))
        waitForNote()
        shot("tablet-800")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv - the remote walks Continue, New releases and Recently added both ways`() {
        pane(rows(6))
        waitForNote()
        shot("tv-1080-row")
        val walk = mutableListOf(focused())
        repeat(5) {
            press(Key.DirectionDown)
            walk += focused()
        }
        val down = walk.distinct()
        val recordAt = down.indexOfFirst { "Harbour Notes" in it }
        val releaseAt = down.indexOfFirst { "Harbour Lights" in it }
        val recentAt = down.indexOfFirst { "Glass Kite" in it }
        assertTrue("down: $down", recordAt >= 0 && releaseAt > recordAt && recentAt > releaseAt)
        val up = mutableListOf(focused())
        repeat(5) {
            press(Key.DirectionUp)
            up += focused()
        }
        assertTrue("up: $up", up.indexOfFirst { "Harbour Lights" in it } > 0 && up.any { "Harbour Notes" in it })
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun `tv at 540 with large text`() {
        RuntimeEnvironment.setFontScale(1.3f)
        pane(rows(6))
        waitForNote()
        shot("tv-540-font13")
    }

    private fun alone(videos: Int): HomeViewModel {
        val items = (0 until videos).map { video(it) }
        LibraryIndex.note(items)
        val source = object : HomeSource {
            override suspend fun chatMedia(chatId: Long) = items
            override suspend fun recentMedia() = items
            override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
        }
        return HomeViewModel(source, connected = MutableStateFlow(true)).also(models::add)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun `every other row off and too few releases says so only once the library is read`() {
        val model = alone(3)
        val layout = HomeLayout(carousel = false, continueWatching = false, recentlyAdded = false, starredRows = false, releases = true)
        val chat = ChatSummary(id = 7, title = "Weekend", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)
        var off = false
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val rows = rememberHomeRows(model, listOf(chat), emptySet(), emptyList(), layout = layout)
            val read by model.releasesRead.collectAsState()
            off = layout.allOff(releasesRead = model.loadState(rows).ready && read)
        }
        repeat(20) {
            rule.mainClock.advanceTimeBy(100)
            assertFalse("the card flashed before the library was read", off)
        }
        rule.mainClock.autoAdvance = true
        rule.waitUntil(10_000) { off }
    }
}
