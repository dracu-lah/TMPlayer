package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.SLIDE_UP_PAGE_TAG
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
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
import org.robolectric.shadows.ShadowDialog

/**
 * Verifies the Android detail host's [SlideUpPage] integration (T3.26, T3.29): motion starts on
 * the first frame after opening on a phone with the sheet coming up from below, a closing page leaving the keys
 * to the app, Hold menu "Details" hands over in the same frame,
 * stacked "More like this" Back turns down without closing the window, dragging down at top >= 30%
 * closes while 10% springs back, and television stays at zero vertical slide offset.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-notnight-xhdpi")
class DetailSlideUpTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        FormFactor.override(false)
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    private fun sampleItem(id: Long = 101L, title: String = "Harbour Lights"): MediaItem =
        MediaItem(
            chatId = -1_001L,
            messageId = id,
            fileId = id.toInt(),
            title = title,
            sizeBytes = 600L * 1024 * 1024,
            durationSec = 3_600,
            mimeType = "video/mp4",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1_700_000_000,
            fileName = "$title.mp4",
        )

    @Test
    fun tapOpensDetailSheetRisingFromBelowOnTheFirstFrame() {
        val video = sampleItem()
        var opened by mutableStateOf(false)
        var imeHideCalls = 0
        val fakeKeyboard = object : SoftwareKeyboardController {
            override fun show() = Unit
            override fun hide() {
                imeHideCalls++
            }
        }

        rule.setContent {
            TMPlayerTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides fakeKeyboard) {
                    Box(Modifier.fillMaxSize()) {
                        PressButton(onClick = { opened = true }) {
                            Text("Open video")
                        }
                        if (opened) {
                            MediaDetailOpened(
                                item = video,
                                chatTitle = "Archive",
                                watched = null,
                                finished = false,
                                onPlay = {},
                                onSetWatched = {},
                                onDownload = {},
                                onDismiss = { opened = false },
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Open video").performClick()
        rule.mainClock.advanceTimeByFrame()

        assertEquals("IME hidden in the opening frame", 1, imeHideCalls)
        val sheetNode = rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode()
        val windowHeight = sheetNode.size.height.toFloat()
        val firstFrameTop = sheetNode.boundsInRoot.top
        assertTrue("sheet height > 0, got $windowHeight", windowHeight > 0f)
        assertTrue("first frame offset ($firstFrameTop) > 0", firstFrameTop > 0f)
        assertTrue("first frame offset ($firstFrameTop) < 100% height ($windowHeight)", firstFrameTop < windowHeight)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        val settledTop = rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertEquals(0f, settledTop, 1f)
    }

    @Test
    fun aPressOnTheCarouselRisesTheSameSheetAndBackSendsItDown() {
        // A named release of a film's size: the carousel passes anything less over.
        val name = "Night.Train.2019.1080p.WEB-DL.mkv"
        val video = sampleItem(title = name).copy(fileName = name, sizeBytes = 1_200_000_000)
        val picks = HomeFeatured.pick(SeriesShelf.arrange(listOf(video)))
        assertTrue("the carousel has a page to press", picks.isNotEmpty())
        var opened by mutableStateOf(false)

        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    FeaturedCarousel(
                        picks = picks,
                        height = 480.dp,
                        under = 0.dp,
                        start = 16.dp,
                        end = 16.dp,
                        watch = SeriesWatch(point = { null }, finished = { false }),
                        chatTitle = { "Archive" },
                        active = false,
                        onPlay = { _, _ -> },
                        onDetails = { opened = true },
                    )
                    if (opened) {
                        MediaDetailOpened(
                            item = video,
                            chatTitle = "Archive",
                            watched = null,
                            finished = false,
                            onPlay = {},
                            onSetWatched = {},
                            onDownload = {},
                            onDismiss = { opened = false },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        val body = SemanticsMatcher("the carousel's page") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == L.detailOpenDetails
        }
        rule.onAllNodes(body).onFirst().performClick()
        rule.mainClock.advanceTimeByFrame()
        if (rule.onAllNodesWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNodes().isEmpty()) {
            rule.mainClock.advanceTimeByFrame()
        }
        fun sheet() = rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode()
        val height = sheet().size.height.toFloat()
        val first = sheet().boundsInRoot.top
        assertTrue("comes up from below ($first of $height)", first > 0f && first < height)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(0f, sheet().boundsInRoot.top, 1f)

        rule.mainClock.autoAdvance = false
        val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
        rule.runOnUiThread { dialog.onBackPressedDispatcher.onBackPressed() }
        repeat(6) { rule.mainClock.advanceTimeByFrame() }
        val leaving = sheet().boundsInRoot.top
        assertTrue("goes down ($leaving of $height)", leaving > 0f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue(!opened)
    }

    @Test
    fun dragDownAtTopSpringsBackAtTenPercentAndClosesPastThirtyPercent() {
        val video = sampleItem()
        var dismissed = 0
        var open by mutableStateOf(true)

        rule.setContent {
            TMPlayerTheme {
                if (open) {
                    MediaDetailOpened(
                        item = video,
                        chatTitle = "Archive",
                        watched = null,
                        finished = false,
                        onPlay = {},
                        onSetWatched = {},
                        onDownload = {},
                        onDismiss = {
                            dismissed++
                            open = false
                        },
                    )
                }
            }
        }
        rule.waitForIdle()

        val sheetNode = rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode()
        val width = sheetNode.size.width.toFloat()
        val height = sheetNode.size.height.toFloat()
        val centerX = width * 0.5f
        val startY = height * 0.20f

        // 1. Drag down ~10% of height slowly and hold before release: springs back to 0 without dismissing.
        rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput {
            down(Offset(centerX, startY))
            moveTo(Offset(centerX, startY + height * 0.05f), delayMillis = 120L)
            moveTo(Offset(centerX, startY + height * 0.12f), delayMillis = 280L)
            advanceEventTime(140L)
            up()
        }
        rule.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(
            0f,
            rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top,
            1f,
        )

        // 2. Drag down >= 30% of height slowly and release: closes and invokes onDismiss.
        rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput {
            down(Offset(centerX, startY))
            moveTo(Offset(centerX, startY + height * 0.10f), delayMillis = 120L)
            moveTo(Offset(centerX, startY + height * 0.36f), delayMillis = 360L)
            advanceEventTime(140L)
            up()
        }
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h520dp-port-notnight-xhdpi")
    fun midListDownwardDragScrollsDetailContentAndKeepsSheetOpen() {
        val video = sampleItem(title = "Long Harbour Chronicle").copy(
            caption = List(25) { "Chapter note $it describing the harbour chronicle in full." }.joinToString("\n"),
        )
        var dismissed = 0

        rule.setContent {
            TMPlayerTheme {
                MediaDetailOpened(
                    item = video,
                    chatTitle = "Archive",
                    watched = null,
                    finished = false,
                    onPlay = {},
                    onSetWatched = {},
                    onDownload = {},
                    onDismiss = { dismissed++ },
                )
            }
        }
        rule.waitForIdle()

        fun currentScrollPx(): Float =
            rule.onNode(hasScrollAction())
                .fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange]
                .value()

        rule.onNodeWithText("Chapter note 0", substring = true).performClick()
        rule.waitForIdle()

        val sheetNode = rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode()
        val centerX = sheetNode.size.width * 0.5f
        val height = sheetNode.size.height.toFloat()

        // Scroll down into the detail body so the inner scroll is away from the top.
        rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput {
            down(Offset(centerX, height * 0.80f))
            moveTo(Offset(centerX, height * 0.20f), delayMillis = 240L)
            advanceEventTime(120L)
            up()
        }
        rule.waitForIdle()
        val midScroll = currentScrollPx()
        assertTrue("expected detail content scrolled > 100 px, got $midScroll", midScroll > 100f)

        // Drag downward while mid-list: scrolls content back toward top without pulling or closing the sheet.
        rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).performTouchInput {
            down(Offset(centerX, height * 0.25f))
            moveTo(Offset(centerX, height * 0.45f), delayMillis = 240L)
            advanceEventTime(120L)
            up()
        }
        rule.waitForIdle()
        val afterDownDrag = currentScrollPx()
        assertTrue(
            "expected downward drag to scroll content ($afterDownDrag < $midScroll)",
            afterDownDrag < midScroll,
        )
        assertEquals(0, dismissed)
        assertEquals(
            0f,
            rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top,
            1f,
        )
    }

    @Test
    fun holdMenuDetailsHandsOverInSameFrameAndStackedBackPopsBeforeClosing() {
        val first = sampleItem(101L, "First Harbour")
        val second = sampleItem(202L, "Second Harbour")
        var menuOpen by mutableStateOf(true)
        val stack = androidx.compose.runtime.mutableStateListOf<MediaItem>()
        var rootDismissals = 0

        rule.setContent {
            TMPlayerTheme {
                if (menuOpen) {
                    MediaDetailOpened(
                        item = first,
                        chatTitle = "Archive",
                        watched = null,
                        finished = false,
                        onPlay = {},
                        onSetWatched = {},
                        onDownload = {},
                        onDismiss = { menuOpen = false },
                        asMenu = true,
                        onOpenDetails = { stack.add(first) },
                    )
                }
                val current = stack.lastOrNull()
                if (current != null) {
                    MediaDetailOpened(
                        item = current,
                        chatTitle = "Archive",
                        watched = null,
                        finished = false,
                        onPlay = {},
                        onSetWatched = {},
                        onDownload = {},
                        onDismiss = {
                            rootDismissals++
                            stack.clear()
                        },
                        onBack = if (stack.size > 1) ({ stack.removeAt(stack.lastIndex) }) else null,
                    )
                }
            }
        }
        rule.waitForIdle()

        // Tap "Details" in HoldMenu: menu closes and detail Dialog shows in the same frame, with
        // motion already underway on the dialog's first laid-out frame.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText(L.detailOpenDetails).performClick()
        rule.mainClock.advanceTimeByFrame()

        assertEquals(false, menuOpen)
        assertEquals(listOf(first), stack.toList())
        assertTrue("detail dialog already showing on handover frame", ShadowDialog.getLatestDialog().isShowing)
        if (rule.onAllNodesWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNodes().isEmpty()) {
            rule.mainClock.advanceTimeByFrame()
        }
        val handoverNode = rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode()
        val firstFrameTop = handoverNode.boundsInRoot.top
        assertTrue(
            "dialog's first frame already has sheet in motion ($firstFrameTop in 1..<${handoverNode.size.height})",
            firstFrameTop > 0f && firstFrameTop < handoverNode.size.height.toFloat(),
        )

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        // Push a stacked "More like this" page: Back pops to `first` without closing the Dialog.
        rule.runOnIdle { stack.add(second) }
        rule.waitForIdle()
        assertEquals(2, stack.size)

        rule.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        rule.waitForIdle()
        assertEquals(listOf(first), stack.toList())
        assertEquals(0, rootDismissals)
        rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).assertIsDisplayed()

        // Back again at the root page closes it, and from the first frame of that the keys are the app's.
        val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
        fun leavesKeys() = dialog.window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0
        assertEquals(false, leavesKeys())
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { dialog.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        assertEquals(true, leavesKeys())
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1, rootDismissals)
        assertTrue(stack.isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun televisionDoesNotSlideVertically() {
        FormFactor.override(true)
        val video = sampleItem()
        var opened by mutableStateOf(false)

        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    PressButton(onClick = { opened = true }) {
                        Text("Open video")
                    }
                    if (opened) {
                        MediaDetailOpened(
                            item = video,
                            chatTitle = "Archive",
                            watched = null,
                            finished = false,
                            onPlay = {},
                            onSetWatched = {},
                            onDownload = {},
                            onDismiss = { opened = false },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Open video").performClick()
        rule.mainClock.advanceTimeByFrame()
        if (rule.onAllNodesWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNodes().isEmpty()) {
            rule.mainClock.advanceTimeByFrame()
        }

        assertEquals(0f, rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top, 0.5f)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val tvSettledTop = rule.onNodeWithTag(SLIDE_UP_PAGE_TAG).fetchSemanticsNode().boundsInRoot.top
        assertEquals(0f, tvSettledTop, 0.5f)
    }
}
