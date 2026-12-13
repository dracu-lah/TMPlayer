package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Phone chat rows keep fade in and out without placement travel (T2.5, I10): fast flings and a
 * paging append mid-fling never translate rows from stale offsets or draw two rows overlapping.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class ChatRowsPlacementTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        FormFactor.override(false)
    }

    private fun fakeChats(from: Int, count: Int): List<ChatSummary> =
        (from until from + count).map { id ->
            ChatSummary(
                id = id.toLong(),
                title = "Chat $id",
                miniThumbnail = null,
                photoFileId = 0,
                kind = ChatKind.Channel,
            )
        }

    private fun assertNoTranslationOrOverlap(listState: LazyListState, step: String) {
        val listTop = rule.onNodeWithTag("chat-list").fetchSemanticsNode().positionInRoot.y
        val visibleRows = listState.layoutInfo.visibleItemsInfo.filter { it.key is Long }
        assertTrue("$step: visible chat rows present", visibleRows.isNotEmpty())
        val spans = visibleRows.map { info ->
            val id = info.key as Long
            val node = rule.onNodeWithTag("chat-row-$id").fetchSemanticsNode()
            val drawnTop = node.positionInRoot.y
            val drawnBottom = drawnTop + node.size.height
            val layoutTop = listTop + info.offset
            assertTrue(
                "$step: row $id drawn top ($drawnTop) equals layout top ($layoutTop)",
                abs(drawnTop - layoutTop) <= 1f,
            )
            Triple(id, drawnTop, drawnBottom)
        }
        for (i in spans.indices) {
            for (j in i + 1 until spans.size) {
                val (idA, topA, bottomA) = spans[i]
                val (idB, topB, bottomB) = spans[j]
                val overlapY = minOf(bottomA, bottomB) - maxOf(topA, topB)
                assertTrue(
                    "$step: row $idA ($topA..$bottomA) and row $idB ($topB..$bottomB) overlap vertically by $overlapY",
                    overlapY <= 0.5f,
                )
            }
        }
    }

    @Test
    fun `200 chats flung to the end and back with a mid-fling page append never translate or overlap`() {
        FormFactor.override(false)
        Motion.reduced = false
        val listState = LazyListState()
        var chats by mutableStateOf(fakeChats(1, 200))
        var starMode by mutableStateOf(false)
        var appended = 0
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    ChatSection(
                        chats = chats,
                        favorites = emptySet(),
                        recentChats = chats.take(8),
                        insets = TouchInsets,
                        autoFocus = false,
                        onOpenChat = {},
                        onHold = {},
                        launchChatId = 0,
                        paging = ChatPaging(more = appended < 2),
                        onMoreChats = {
                            if (appended < 2) {
                                appended++
                                chats = chats + fakeChats(200 + appended * 40 + 1, 40)
                            }
                        },
                        starMode = starMode,
                        listState = listState,
                    )
                }
            }
        }
        rule.waitForIdle()
        assertNoTranslationOrOverlap(listState, "initial")

        rule.mainClock.autoAdvance = false
        try {
            // Fast flings down towards the end while pages append mid-fling.
            repeat(5) { fling ->
                rule.onNodeWithTag("chat-list").performTouchInput {
                    swipeUp(startY = bottom - 20f, endY = top + 20f, durationMillis = 60)
                }
                rule.mainClock.advanceTimeByFrame()
                assertNoTranslationOrOverlap(listState, "fling-down-$fling-frame1")
                if (fling == 2) {
                    chats = chats + fakeChats(500, 30)
                    starMode = true
                    rule.mainClock.advanceTimeByFrame()
                    assertNoTranslationOrOverlap(listState, "mid-fling-append-frame1")
                }
                rule.mainClock.advanceTimeBy(80)
                assertNoTranslationOrOverlap(listState, "fling-down-$fling-80ms")
            }

            // Fast flings back to the top while another page appends and the header changes height.
            repeat(5) { fling ->
                rule.onNodeWithTag("chat-list").performTouchInput {
                    swipeDown(startY = top + 20f, endY = bottom - 20f, durationMillis = 60)
                }
                if (fling == 1) {
                    chats = chats + fakeChats(600, 20)
                    starMode = false
                }
                rule.mainClock.advanceTimeByFrame()
                assertNoTranslationOrOverlap(listState, "fling-up-$fling-frame1")
                rule.mainClock.advanceTimeBy(64)
                assertNoTranslationOrOverlap(listState, "fling-up-$fling-64ms")
            }

            // Reordering (sort by name) also places rows at their layout offsets without overlapping travel.
            chats = chats.reversed()
            rule.mainClock.advanceTimeByFrame()
            assertNoTranslationOrOverlap(listState, "reorder-frame1")
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }
}
