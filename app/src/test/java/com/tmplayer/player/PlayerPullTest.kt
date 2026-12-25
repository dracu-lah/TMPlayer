package com.tmplayer.player

import android.app.AppOpsManager
import android.content.Context
import android.os.Looper
import android.os.Process
import android.view.View
import com.tmplayer.data.Effects
import com.tmplayer.data.pictureInPictureAllowed
import com.tmplayer.data.pictureInPictureRefusal
import com.tmplayer.ui.theme.Motion
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

class PlayerPullTest {
    private val height = 1_000

    @Test
    fun `the picture follows the finger to its point, then gives way`() {
        assertEquals(0f, PullMath.offset(-50f, height), 0f)
        assertEquals(100f, PullMath.offset(100f, height), 0f)
        assertEquals(250f, PullMath.offset(250f, height), 0f)
        assertEquals(350f, PullMath.offset(550f, height), 0f)
        assertEquals(1f, PullMath.scale(0f, height), 0f)
        assertEquals(PullMath.SCALE_AT_REACH, PullMath.scale(900f, height), 0.001f)
    }

    @Test
    fun `where the throw is heading decides`() {
        assertTrue(PullMath.commits(260f, 0f, height))
        assertFalse(PullMath.commits(200f, 0f, height))
        assertTrue("thrown down", PullMath.commits(200f, 800f, height))
        assertFalse("thrown back up", PullMath.commits(300f, -900f, height))
    }

    @Test
    fun `a view not laid out never moves or commits`() {
        assertEquals(0f, PullMath.offset(300f, 0), 0f)
        assertEquals(1f, PullMath.scale(300f, 0), 0f)
        assertFalse(PullMath.commits(300f, 5_000f, 0))
    }
}

/** The pull on a real view: what follows the finger, and where it ends up. */
@RunWith(RobolectricTestRunner::class)
class PlayerPullViewTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val view = View(context).apply { layout(0, 0, 500, 1_000) }
    private var ticks = 0
    private var entered = 0
    private var accepts = true
    private val pull = PlayerPull(view = { view }, onReached = { ticks++ }, enter = { entered++; accepts })

    @After
    fun reset() {
        Motion.level = Effects.Full
    }

    private fun settle() = repeat(60) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }

    private fun assertAtRest() {
        assertEquals(0f, view.translationY, 0.5f)
        assertEquals(1f, view.scaleX, 0.001f)
        assertEquals(1f, view.scaleY, 0.001f)
    }

    @Test
    fun `the picture goes with the finger and ticks once each time it meets the point`() {
        pull.drag(100f)
        assertEquals(100f, view.translationY, 0f)
        assertEquals(PullMath.scale(100f, 1_000), view.scaleX, 0.001f)
        assertEquals(0, ticks)
        pull.drag(260f)
        pull.drag(300f)
        assertEquals(1, ticks)
        pull.drag(200f)
        pull.drag(280f)
        assertEquals(2, ticks)
    }

    @Test
    fun `let go past the point it enters the small window and reset puts it back`() {
        pull.drag(300f)
        pull.release(300f, 0f, cancelled = false)
        assertEquals(1, entered)
        assertTrue(view.translationY > 0f)
        pull.reset()
        assertAtRest()
    }

    @Test
    fun `refused by the system it comes back`() {
        accepts = false
        pull.drag(300f)
        pull.release(300f, 0f, cancelled = false)
        assertEquals(1, entered)
        settle()
        assertAtRest()
    }

    @Test
    fun `a touch taken away, or let go early, comes back without asking`() {
        pull.drag(300f)
        pull.release(300f, 0f, cancelled = true)
        settle()
        assertAtRest()
        pull.drag(100f)
        pull.release(100f, 0f, cancelled = false)
        settle()
        assertAtRest()
        assertEquals(0, entered)
    }

    @Test
    fun `switched off for the app in the system settings it is not allowed and says so`() {
        assertTrue(context.pictureInPictureAllowed())
        assertNull(context.pictureInPictureRefusal())
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            AppOpsManager.OPSTR_PICTURE_IN_PICTURE, Process.myUid(), context.packageName, AppOpsManager.MODE_IGNORED,
        )
        assertFalse(context.pictureInPictureAllowed())
        assertEquals(com.tmplayer.i18n.L.playerPipOffForApp, context.pictureInPictureRefusal())
    }
}
