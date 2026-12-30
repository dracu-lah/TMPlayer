package com.tmplayer.ui.browse

import android.app.Activity
import com.tmplayer.player.ExternalPlayer
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app's own activity callbacks count the time away for [ChatPageVisit], and a hand over to an outside player does not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatPageVisitWiringTest {

    private val visit = ChatPageVisit.app
    private val chosen = ChatPageChoice(ChatFilter.Unread, folder = 7)
    private var now = 1_000_000L
    private val screen = Robolectric.buildActivity(Activity::class.java)

    @Before
    fun setUp() {
        visit.clock = { now }
        screen.setup()
        visit.choice = chosen
    }

    @After
    fun tearDown() {
        screen.pause().stop().destroy()
        visit.clock = System::currentTimeMillis
        visit.reset()
    }

    private fun leaveFor(ms: Long) {
        screen.pause().stop()
        now += ms
        screen.restart().resume()
    }

    @Test
    fun `stopped and started again under two minutes later keeps the choice, over two drops it`() {
        leaveFor(119_000)
        assertEquals(chosen, visit.choice)
        leaveFor(121_000)
        assertEquals(ChatPageChoice(), visit.choice)
    }

    @Test
    fun `time in an outside player TMPlayer opened is not away, and the next leave counts again`() {
        val video = File(screen.get().filesDir, "downloads/video.mp4").apply { parentFile?.mkdirs(); writeText("x") }
        assertEquals(ExternalPlayer.Handoff.Started(caution = null), ExternalPlayer.handOverFile(screen.get(), video.path, "Video"))
        leaveFor(3_600_000)
        assertEquals(chosen, visit.choice)
        leaveFor(121_000)
        assertEquals(ChatPageChoice(), visit.choice)
    }

    @Test
    fun `a chooser shut without leaving does not excuse the next absence`() {
        visit.handedOver()
        screen.pause().resume()
        leaveFor(121_000)
        assertEquals(ChatPageChoice(), visit.choice)
    }
}
