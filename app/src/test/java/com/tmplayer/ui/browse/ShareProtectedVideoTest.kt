package com.tmplayer.ui.browse

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Td
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** LG5: a video Telegram does not let out is never shared or opened in another app, and an unanswered question counts as no. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareProtectedVideoTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun item(canBeSaved: Boolean) = MediaItem(
        chatId = 1L, messageId = 2L, fileId = 3, title = "Video", sizeBytes = 10,
        durationSec = 0, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        canBeSaved = canBeSaved,
    )

    @Test
    fun `a protected video is not shared`() = runBlocking {
        shareVideo(app, item(canBeSaved = false), send = true)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `with Telegram unreachable nothing is shared either`() = runBlocking {
        shareVideo(app, item(canBeSaved = true), send = false)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `offline maySave fails closed while a download may still be kept`() = runBlocking {
        assertFalse(Td.maySave(1L, 2L))
        assertFalse(Td.restrictsSaving(1L, 2L))
        assertTrue(Td.mayKeepDownload(1L, 2L))
        assertTrue(Td.maySave(0L, 0L))
    }
}
