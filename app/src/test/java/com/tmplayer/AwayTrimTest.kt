package com.tmplayer

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.tmplayer.data.Thumbnails
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AwayTrimTest {

    private val scope = TestScope(StandardTestDispatcher())
    private var trims = 0
    private val away = AwayTrim(scope) { trims++ }
    private val home = activity()

    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).get()

    /** No shadow sets this one: it is the framework's own field, read by isChangingConfigurations. */
    private fun changingConfigurations(activity: Activity, value: Boolean) =
        ReflectionHelpers.setField(Activity::class.java, activity, "mChangingConfigurations", value)

    private fun pass(ms: Long) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
    }

    @Test
    fun `29 seconds away drops nothing and 31 drops all once`() {
        away.onActivityStarted(home)
        away.onActivityStopped(home)
        pass(29_000)
        away.onActivityStarted(home)
        pass(60_000)
        assertEquals(0, trims)

        away.onActivityStopped(home)
        pass(31_000)
        assertEquals(1, trims)
        pass(600_000)
        assertEquals(1, trims)
    }

    @Test
    fun `a rotation and the player over Home are not leaving`() {
        away.onActivityStarted(home)
        changingConfigurations(home, true)
        away.onActivityStopped(home)
        pass(60_000)
        assertEquals(0, trims)

        changingConfigurations(home, false)
        away.onActivityStarted(home)
        val player = activity()
        away.onActivityStarted(player)
        away.onActivityStopped(home)
        pass(60_000)
        assertEquals(0, trims)
    }

    @Test
    fun `two quick leaves make one job`() {
        repeat(2) {
            away.onActivityStarted(home)
            away.onActivityStopped(home)
            pass(1_000)
        }
        pass(60_000)
        assertEquals(1, trims)
    }

    @Test
    fun `giving back empties the cache and leaves a held picture whole`() {
        val held = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap()
        Thumbnails.keepBlurred("away-trim-test", held)
        AwayTrim.giveBack()
        assertNull(Thumbnails.peekBlurred("away-trim-test"))
        assertEquals(8, held.width)
    }
}
