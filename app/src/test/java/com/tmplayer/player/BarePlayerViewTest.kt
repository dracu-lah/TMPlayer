package com.tmplayer.player

import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every PlayerView here draws this app's own controls, so it must not build Media3's bar at all.
 * Building it on a cold first open once held a weak phone's main thread for 12 s (TMP-DUF3).
 */
@RunWith(RobolectricTestRunner::class)
class BarePlayerViewTest {
    private val view = PlayerView(ApplicationProvider.getApplicationContext())

    private fun View.tree(): Sequence<View> = sequence {
        yield(this@tree)
        if (this@tree is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).tree())
        }
    }

    @Test
    fun `no control bar is built`() {
        val built = view.tree().filter {
            it is PlayerControlView || it.javaClass.name.endsWith(".RecyclerView")
        }
        assertEquals(emptyList<View>(), built.toList())
    }

    @Test
    fun `the picture, subtitles and overlay stay`() {
        assertNotNull(view.findViewById<View>(R.id.exo_content_frame))
        assertNotNull(view.findViewById<View>(R.id.exo_shutter))
        assertNotNull(view.findViewById<View>(R.id.exo_overlay))
        assertNotNull(view.subtitleView)
        assertNotNull(view.overlayFrameLayout)
        assertTrue(view.videoSurfaceView is SurfaceView)
    }

    @Test
    fun `it takes no click of its own`() {
        view.useController = false
        assertTrue(!view.isClickable && !view.isControllerFullyVisible)
    }
}
