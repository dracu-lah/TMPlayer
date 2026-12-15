package com.tmplayer.data

import android.content.Context
import android.media.tv.TvContract
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The home screen's "Play next" row never carries an 18+ video (LG7): the launcher cannot blur it,
 * and its title and picture are the video's own.
 */
@RunWith(RobolectricTestRunner::class)
class WatchNextSensitiveTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var tv: WatchNextArtTest.FakeTvProvider

    private val video = WatchNext.Video(
        chatId = -100L, messageId = 4L, fileId = 40, title = "Coast S01E04", chatTitle = "Nature",
        sizeBytes = 1_000_000, durationSec = 2_640,
    )
    private val entry = WatchNext.Entry(WatchNext.Kind.Continue, video, 1_000_000, 2_640_000, 1_700_000_000_000L)

    @Before
    fun setUp() {
        tv = Robolectric.setupContentProvider(WatchNextArtTest.FakeTvProvider::class.java, TvContract.AUTHORITY)
        TvArt.thumbnailPath = { null }
        TvArt.onlinePictures = false
    }

    @After
    fun tearDown() {
        WatchNextPublisher.mediaLookup = { chat, message -> com.tmplayer.ui.browse.TdHomeSource.mediaItem(chat, message) }
        TvArt.thumbnailPath = { fileId -> Thumbnails.path(fileId) }
        TvArt.onlinePictures = true
    }

    private fun apply(vararg changes: WatchNext.Change) = runBlocking { WatchNextPublisher.apply(context, changes.toList()) }

    @Test
    fun `a sensitive video is not written to the row`() {
        WatchNextPublisher.mediaLookup = { _, _ -> video.toMediaItem().copy(sensitive = true) }
        apply(WatchNext.Change.Upsert(entry))
        assertTrue(tv.rows.isEmpty())
    }

    @Test
    fun `a video that is not sensitive is written, as before`() {
        WatchNextPublisher.mediaLookup = { _, _ -> video.toMediaItem() }
        apply(WatchNext.Change.Upsert(entry))
        assertEquals(1, tv.rows.size)
    }

    @Test
    fun `an entry already on the row comes out once its video turns out to be 18+`() {
        WatchNextPublisher.mediaLookup = { _, _ -> video.toMediaItem() }
        apply(WatchNext.Change.Upsert(entry))
        assertEquals(1, tv.rows.size)
        WatchNextPublisher.mediaLookup = { _, _ -> video.toMediaItem().copy(sensitive = true) }
        apply(WatchNext.Change.Upsert(entry))
        assertTrue(tv.rows.isEmpty())
    }
}
