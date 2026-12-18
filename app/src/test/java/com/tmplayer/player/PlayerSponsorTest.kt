package com.tmplayer.player

import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SponsorDecline
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.SupportReminder
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.about.SponsorWay
import com.tmplayer.ui.sponsor.SponsorAsk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The player's sponsor card (S3b) over a real settings store: let in only through the shared rule
 * (real use, one ask per run, the kids lock, a PIN, the badge, the ladder's end, Don't ask again),
 * never taking the remote by itself on a television, Back and Maybe later counted as Remind me.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class PlayerSponsorTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var store: SettingsStore
    private lateinit var watch: Button
    private lateinit var sponsor: PlayerSponsor
    private val declines = mutableListOf<SponsorDecline>()
    private val day = 24L * 60 * 60 * 1000
    private val end = PlayerSponsorRule.Moment(finished = true)

    @Before
    fun setUp() {
        SupportReminder.resetSession()
        SupportReminder.forcedRung = 0
        SupportReminder.asking = true
        SupportReminder.links = true
        SupportReminder.notify = true
        store = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
    }

    @After
    fun tearDown() {
        SupportReminder.resetSession()
    }

    /** The end screen as the player has it: Watch again focused, the overlays above it. */
    private fun build(tv: Boolean) {
        rule.runOnUiThread {
            val activity = rule.activity
            val root = FrameLayout(activity)
            watch = Button(activity).apply {
                text = "Watch again"
                isFocusableInTouchMode = true
            }
            root.addView(watch, FrameLayout.LayoutParams(400, 120))
            val below = FrameLayout(activity)
            root.addView(below, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            activity.setContentView(root)
            sponsor = PlayerSponsor(
                activity = activity,
                root = root,
                below = below,
                tv = tv,
                onFocusBack = { watch.requestFocus() },
                onDeclined = { synchronized(declines) { declines += it } },
                settings = store,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
                wire = false,
            )
            sponsor.host.way = SponsorWay.Coffee()
            sponsor.host.kidsLock = false
            sponsor.host.pinProfile = false
            sponsor.host.gatesRead = true
            watch.requestFocus()
        }
        rule.waitForIdle()
    }

    /** Ten days of use and a video watched to the end. */
    private fun realUse() = runBlocking {
        store.noteSupportFirstSeen(System.currentTimeMillis() - 10 * day)
        store.noteSupportCompleted("1_1", System.currentTimeMillis() - day)
    }

    private fun offer(moment: PlayerSponsorRule.Moment = end, still: Boolean = true): Boolean {
        var shown = false
        rule.runOnUiThread { shown = runBlocking { sponsor.offer(moment) { still } } }
        rule.waitForIdle()
        return shown
    }

    private fun counters() = runBlocking { store.supportCountersNow() }

    private fun cardText() = rule.onAllNodes(hasText(L.supportPlacePlayerEnd, substring = true)).fetchSemanticsNodes()

    private fun sponsorButton() = rule.onNode(hasText(L.supportSponsorButton) and hasClickAction())

    @Test
    fun onATelevisionTheCardNeverTakesTheRemoteAndBackCountsAsRemindMe() {
        build(tv = true)
        realUse()
        assertTrue(offer())
        rule.waitUntil(5_000) { cardText().isNotEmpty() }
        assertTrue(sponsor.isShown)
        // It came up beside Watch again, which kept the remote.
        assertTrue(watch.isFocused)
        rule.onNode(isFocused()).assertDoesNotExist()
        rule.onAllNodes(hasText(L.supportMaybeLater)).fetchSemanticsNodes().let { assertTrue("no second button on a TV", it.isEmpty()) }
        // Right or Down walks onto it: the Sponsor button has the remote.
        rule.runOnUiThread { sponsor.engage() }
        rule.waitForIdle()
        sponsorButton().assertIsFocused()
        assertFalse(watch.isFocused)
        // Left or Up walks back.
        rule.runOnUiThread { sponsor.release() }
        rule.waitForIdle()
        assertTrue(watch.isFocused)
        // Back from the card: it goes, the remote is on Watch again, and it counted as Remind me.
        rule.runOnUiThread {
            sponsor.engage()
            sponsor.dismiss()
        }
        rule.waitForIdle()
        assertFalse(sponsor.isShown)
        assertTrue(watch.isFocused)
        rule.waitUntil(5_000) { counters().snoozeStep == 1 }
        rule.waitUntil(5_000) { synchronized(declines) { declines.size } == 1 }
        assertEquals(7, synchronized(declines) { declines.single().days })
        assertTrue(SponsorPlace.PlayerEnd !in sponsor.host.cards)
    }

    @Test
    fun onAPhoneMaybeLaterIsRemindMeAndSponsorOpensTheSheet() {
        build(tv = false)
        realUse()
        assertTrue(offer())
        rule.waitUntil(5_000) { cardText().isNotEmpty() }
        rule.onNode(hasText(L.supportMaybeLater) and hasClickAction()).performClick()
        rule.waitForIdle()
        assertFalse(sponsor.isShown)
        rule.waitUntil(5_000) { counters().snoozeStep == 1 }
    }

    @Test
    fun sponsorOnTheCardOpensTheSameSheetWithBothExits() {
        build(tv = false)
        realUse()
        assertTrue(offer())
        rule.waitUntil(5_000) { cardText().isNotEmpty() }
        sponsorButton().performClick()
        rule.waitUntil(5_000) { sponsor.host.ask != null }
        assertEquals(SponsorAsk(SponsorPlace.PlayerEnd, asking = true), sponsor.host.ask?.copy(note = false))
        assertFalse(sponsor.isShown)
        rule.waitUntil(5_000) { counters().places[SponsorPlace.PlayerEnd]?.tapped == 1 }
    }

    @Test
    fun noCardInTheFirstSessionsAndOneAskPerRun() {
        build(tv = true)
        // A first run: no real use yet, however many videos ended.
        runBlocking { repeat(6) { store.noteSupportCompleted("2_$it", System.currentTimeMillis() - it * 2 * 3_600_000L) } }
        assertFalse(offer())
        realUse()
        assertTrue(offer())
        assertEquals(1, counters().places[SponsorPlace.PlayerEnd]?.shown)
        rule.runOnUiThread { sponsor.hide() }
        // The same run, or the next video: the clock is spent.
        assertFalse(offer())
        SupportReminder.resetSession()
        assertFalse("the 7 day gap holds across runs", offer())
    }

    @Test
    fun theKidsLockAPinTheBadgeAndTheLaddersEndShowNoCard() {
        build(tv = true)
        realUse()
        sponsor.host.kidsLock = true
        assertFalse(offer())
        sponsor.host.kidsLock = false
        sponsor.host.pinProfile = true
        assertFalse(offer())
        sponsor.host.pinProfile = false
        // Play before its prices: nothing to offer.
        sponsor.host.way = null
        assertFalse(offer())
        sponsor.host.way = SponsorWay.Coffee()
        SupportReminder.asking = false
        assertFalse(offer())
        SupportReminder.asking = true
        // None of those spent the clock.
        assertEquals(0L, counters().snoozedUntil)
        runBlocking { store.markSupporter() }
        assertFalse("a supporter sees only the thank-you", offer())
    }

    @Test
    fun afterThirtyDaysOrDontAskAgainNothingComesBack() {
        build(tv = true)
        realUse()
        runBlocking { repeat(3) { store.sponsorRemindLater(System.currentTimeMillis() - 60 * day) } }
        assertEquals(3, counters().snoozeStep)
        assertFalse(offer())
        build(tv = true)
        runBlocking { store.sponsorDontAskAgain() }
        assertFalse(offer())
    }

    @Test
    fun aMomentThePlayerRulesOutOrAWatchAgainMeanwhileLeavesNoCardAndNoAsk() {
        build(tv = true)
        realUse()
        assertFalse(offer(end.copy(hasNext = true, playAll = true)))
        assertEquals(0L, counters().snoozedUntil)
        // Watch again pressed while the claim was being written: counted, but nothing stays up.
        assertFalse(offer(still = false))
        assertFalse(sponsor.isShown)
        assertTrue(SponsorPlace.PlayerEnd !in sponsor.host.cards)
    }
}
