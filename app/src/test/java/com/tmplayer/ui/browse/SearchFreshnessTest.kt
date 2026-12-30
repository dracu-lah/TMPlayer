package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which absences end a search: being away, not watching a video. The clock is turned by hand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchFreshnessTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var now = 1_000_000L
    private val visit = ChatPageVisit().also { it.clock = { now } }
    private var process by mutableStateOf("first")
    private var account by mutableStateOf("a")
    private var cleared = 0

    private val restoration = StateRestorationTester(rule)

    private fun open() {
        restoration.setContent { SearchFreshness(visit, process, account) { cleared++ } }
        rule.waitForIdle()
    }

    /** The activity behind another one and back, as under the player. */
    private fun coveredFor(ms: Long) {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        now += ms
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private fun minutes(n: Int) = n * 60_000L

    @Test
    fun `watching in TMPlayer's player for 40 minutes keeps the search`() {
        open()
        coveredFor(minutes(40))
        assertEquals(0, cleared)
    }

    @Test
    fun `watching in an outside player for 40 minutes keeps the search`() {
        open()
        rule.runOnUiThread {
            visit.handedOver()
            visit.appLeft()
            now += minutes(40)
            visit.appBack()
        }
        rule.waitForIdle()
        assertEquals(0, cleared)
    }

    @Test
    fun `three minutes away after the Home button clears it, once`() {
        open()
        rule.runOnUiThread {
            visit.appLeft()
            now += minutes(3)
            visit.appBack()
        }
        rule.waitForIdle()
        assertEquals(1, cleared)
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun `a rotation keeps it`() {
        open()
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals(0, cleared)
    }

    @Test
    fun `restored into a new process it is cleared`() {
        open()
        process = "second"
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun `another account clears it`() {
        open()
        account = "b"
        rule.waitForIdle()
        assertEquals(1, cleared)
    }
}
