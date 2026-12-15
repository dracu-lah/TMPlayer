package com.tmplayer.player

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.MainActivity
import com.tmplayer.data.MediaItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * The player's way in and out (T3.36): the title's art is the window's background before the first
 * frame, and a sideways player turns the screen back before it closes, so Home is never laid out sideways.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h393dp-land")
class PlayerOpenCloseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val launched = mutableListOf<ActivityController<PlayerActivity>>()

    @After
    fun close() {
        launched.forEach { runCatching { it.pause().stop().destroy() } }
    }

    private fun mini(): ByteArray {
        val bitmap = Bitmap.createBitmap(40, 22, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 120, 40)) }
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
            out.toByteArray()
        }
    }

    private fun item(miniThumbnail: ByteArray?) = MediaItem(
        chatId = 1L,
        messageId = 2L,
        fileId = 3,
        title = "Clip",
        sizeBytes = 1_000_000L,
        durationSec = 60,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = miniThumbnail,
        date = 0,
    )

    private fun build(miniThumbnail: ByteArray?): ActivityController<PlayerActivity> =
        Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.intent(context, item(miniThumbnail)))
            .also { launched += it }

    @Test
    fun `the title's art is the window background before the first frame`() {
        // Created only: nothing is resumed, so nothing has been drawn yet.
        val activity = build(mini()).create().get()
        val background = activity.window.decorView.background
        assertTrue("a layer list, not $background", background is LayerDrawable)
        background as LayerDrawable
        assertEquals(2, background.numberOfLayers)
        assertEquals(Color.BLACK, (background.getDrawable(0) as ColorDrawable).color)
        val art = background.getDrawable(1)
        assertTrue("the art, not $art", art is BitmapDrawable)
        assertTrue("the art is dimmed like the status sheet's", art.alpha in 1..254)
    }

    @Test
    fun `a video without a picture opens on black`() {
        val background = build(null).create().get().window.decorView.background
        assertTrue("plain black, not $background", background is ColorDrawable)
        assertEquals(Color.BLACK, (background as ColorDrawable).color)
    }

    private fun rotationLocked(rotation: Int) {
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
        Settings.System.putInt(context.contentResolver, Settings.System.USER_ROTATION, rotation)
    }

    @Test
    fun `a sideways player on a phone locked upright turns back, then closes on the turn`() {
        rotationLocked(0)
        val controller = build(mini()).create().start()
        val activity = controller.get()
        activity.finish()
        assertFalse("still open while the screen turns", activity.isFinishing)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
        val upright = Configuration(activity.resources.configuration).apply { orientation = Configuration.ORIENTATION_PORTRAIT }
        controller.configurationChange(upright)
        assertTrue("closed once upright", activity.isFinishing)
    }

    @Test
    fun `a turn that never comes still closes the player`() {
        rotationLocked(0)
        val activity = build(mini()).create().start().get()
        activity.finish()
        assertFalse(activity.isFinishing)
        shadowOf(Looper.getMainLooper()).idleFor(ScreenOrientation.TURN_BACK_WAIT_MS, TimeUnit.MILLISECONDS)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `with auto rotate on the player closes at once`() {
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        val activity = build(mini()).create().start().get()
        val asked = activity.requestedOrientation
        activity.finish()
        assertTrue(activity.isFinishing)
        assertEquals(asked, activity.requestedOrientation)
    }

    @Test
    fun `Home never asks for landscape on a phone`() {
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, info.screenOrientation)
        val home = Robolectric.buildActivity(MainActivity::class.java).create().get()
        try {
            assertFalse(
                home.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE ||
                    home.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            )
        } finally {
            home.finish()
        }
    }
}
