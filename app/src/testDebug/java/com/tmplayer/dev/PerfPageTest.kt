package com.tmplayer.dev

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.PerfLeaving
import com.tmplayer.PerfPage
import com.tmplayer.PerfReady
import com.tmplayer.data.PerfTag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PerfPageTest {
    @get:Rule
    val compose = createComposeRule()

    private var on = ""
    private val ready = ArrayList<Pair<String, String>>()

    @After fun off() {
        PerfTag.sink = null
        PerfTag.readySink = null
    }

    @Test fun aPageSlidingOutGivesUpItsTagBeforeTheNextOneIsReady() {
        PerfTag.sink = { on = it }
        PerfTag.readySink = { ready.add(it to on) }
        PerfTag.screen("browse.Home")
        var settings by mutableStateOf(true)
        compose.setContent {
            AnimatedContent(settings, transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(500)) }) { shown ->
                PerfLeaving({ transition.targetState == EnterExitState.PostExit }) {
                    if (shown) PerfPage("settings") else PerfReady("browse.Home")
                }
            }
        }
        compose.runOnIdle { assertEquals("settings", on) }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { settings = false }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        compose.runOnUiThread {
            assertEquals("browse.Home", on)
            assertEquals(listOf("browse.Home" to "browse.Home"), ready)
        }
    }
}
