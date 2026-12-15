package com.tmplayer.player

import com.tmplayer.data.AccountSensitive
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.SensitiveGate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

/** The media session never carries an 18+ video's picture or name while it is hidden (LG7). */
class SessionPrivacyTest {
    @Before
    fun before() = SensitiveGate.reset()

    @After
    fun after() = SensitiveGate.reset()

    private fun video(sensitive: Boolean) = MediaItem(
        chatId = 1, messageId = 2, fileId = 3, title = "Harbour Lights", sizeBytes = 1, durationSec = 1, mimeType = "video/mp4",
        thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "Harbour Lights.mp4", sensitive = sensitive,
    )

    @Test
    fun hiddenVideoGetsTheNeutralSession() {
        assertTrue(sessionNeutral(false, video(sensitive = true)))
    }

    @Test
    fun plainVideoKeepsItsArtworkUnlessTheLockAsks() {
        assertFalse(sessionNeutral(false, video(sensitive = false)))
        assertTrue(sessionNeutral(true, video(sensitive = false)))
    }

    @Test
    fun revealedOrAllowedVideoKeepsItsArtwork() {
        val item = video(sensitive = true)
        SensitiveGate.reveal(item)
        assertFalse(sessionNeutral(false, item))
        SensitiveGate.reset()
        SensitiveGate.set(show = true, account = AccountSensitive(ignores = true, canIgnore = true))
        assertFalse(sessionNeutral(false, item))
    }

    @Test
    fun noMarkFromTheOpenerKeepsTheSessionNeutralUntilTheMessageIsRead() {
        val mark = SensitiveMark()
        mark.opened(null)
        assertTrue(sessionNeutral(false, video(sensitive = mark.sensitive)))
        assertTrue("the message clearing the mark is a change", mark.postRead(false))
        assertFalse(sessionNeutral(false, video(sensitive = mark.sensitive)))
    }

    @Test
    fun theMessagesMarkWinsOverTheOpeners() {
        val mark = SensitiveMark()
        mark.opened(false)
        assertFalse(sessionNeutral(false, video(sensitive = mark.sensitive)))
        assertTrue(mark.postRead(true))
        assertTrue(sessionNeutral(false, video(sensitive = mark.sensitive)))
        assertFalse("the same mark read again changes nothing", mark.postRead(true))
    }

    @Test
    fun aPictureThatLandsAfterTheVideoWasHiddenIsDropped() = runBlocking {
        var playing = video(sensitive = false)
        val picture = CompletableDeferred<String>()
        var used: String? = null
        val fetch = launch { fetchWhileShown({ playing }, { picture.await() }) { used = it } }
        yield()
        // The message read again says 18+ while the picture is still on its way.
        playing = video(sensitive = true)
        picture.complete("frame")
        fetch.join()
        assertNull(used)
    }

    @Test
    fun aPictureForAShownVideoIsUsed() = runBlocking {
        var used: String? = null
        fetchWhileShown({ video(sensitive = false) }, { "frame" }) { used = it }
        assertEquals("frame", used)
    }

    @Test
    fun aRowsFirstPressRevealsAndTheSecondOpens() {
        val item = video(sensitive = true)
        var opened = 0
        SensitiveGate.openOrReveal(item) { opened++ }
        assertEquals(0, opened)
        SensitiveGate.openOrReveal(item) { opened++ }
        assertEquals(1, opened)
    }
}
