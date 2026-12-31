package com.tmplayer.player

import com.tmplayer.i18n.L
import com.tmplayer.ui.components.GroupPlace
import com.tmplayer.ui.components.cardPlaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T5: the phone's More panel reads as five headed groups instead of about 25 flat rows, carries no
 * twin of a button the row or the top bar already has, and gives each line its own place.
 */
class PhoneMenuGroupsTest {

    private fun everything(speedOnRow: Boolean = false, shapeOnBar: Boolean = false) = PlayerMenu.phoneEntries(
        pictureInPicture = true, openInAnotherApp = true, saveToDownloads = true, markWatched = true,
        paused = true, bookmarks = true, chapters = true, chapterList = true, saveFrame = true,
        pictureShape = true, stereo = true, zoomed = true, reportStutter = true, copyLinkAtTime = true,
        repeatVideo = true, markIntro = true, removeIntroMark = true, rotatePicture = true,
        playerVolume = true, brightness = true, addToList = true, airPlay = true,
        passthroughOff = true, speedOnRow = speedOnRow, shapeOnBar = shapeOnBar,
    )

    @Test
    fun `every line has a group and the groups come in order, each once`() {
        val groups = everything().map(PlayerMenu::phoneGroupOf)
        val order = PlayerMenuGroup.entries
        // Never back to an earlier group, so each header is drawn once.
        assertEquals(groups.sortedBy { order.indexOf(it) }, groups)
        assertEquals(PlayerMenuGroup.Top, groups.first())
        assertEquals(PlayerMenuGroup.Help, groups.last())
        // The lock and the daily lines lead under no header, as on the television.
        val daily = listOf(
            PhoneMenuEntry.LockScreen, PhoneMenuEntry.Speed, PhoneMenuEntry.SleepTimer,
            PhoneMenuEntry.MarkWatched, PhoneMenuEntry.AddToList,
        )
        assertEquals(daily, everything().filter { PlayerMenu.phoneGroupOf(it) == PlayerMenuGroup.Top })
    }

    @Test
    fun `a group a device leaves empty is never drawn`() {
        val bare = PlayerMenu.phoneEntries(pictureInPicture = false, openInAnotherApp = false, saveToDownloads = false, markWatched = false)
        val groups = bare.map(PlayerMenu::phoneGroupOf).toSet()
        assertFalse("no Picture line on a bare phone", PlayerMenuGroup.Picture in groups)
        assertFalse("no Library line either", PlayerMenuGroup.Library in groups)
    }

    @Test
    fun `speed and picture shape leave More while a button carries them`() {
        assertTrue(PhoneMenuEntry.Speed in everything())
        assertTrue(PhoneMenuEntry.PictureShape in everything())
        val withButtons = everything(speedOnRow = true, shapeOnBar = true)
        assertFalse(PhoneMenuEntry.Speed in withButtons)
        assertFalse(PhoneMenuEntry.PictureShape in withButtons)
        // What the buttons do not do stays: the zoom reset, rotate and the rest of the picture lines.
        assertTrue(PhoneMenuEntry.ResetZoom in withButtons)
        assertTrue(PhoneMenuEntry.RotatePicture in withButtons)
        assertTrue(PhoneMenuEntry.Brightness in withButtons)
    }

    @Test
    fun `lock stays first and the lines the television shares keep their group`() {
        assertEquals(PhoneMenuEntry.LockScreen, everything().first())
        for (name in PhoneMenuEntry.entries.map { it.name }) {
            val tv = PlayerMenuEntry.entries.firstOrNull { it.name == name } ?: continue
            val phone = PlayerMenu.phoneGroupOf(PhoneMenuEntry.valueOf(name))
            // The television puts Speed, Sleep timer, Mark as watched and Add to a list at the top without a header; the phone heads them.
            if (PlayerMenu.groupOf(tv) == PlayerMenuGroup.Top) continue
            assertEquals("$name is in one group on both", PlayerMenu.groupOf(tv), phone)
        }
    }

    @Test
    fun `each headed group is a card and Lock is a card of its own`() {
        // Lock (-1), two daily lines, then two headed groups of two and one.
        val cards = listOf(-1, 0, 0, 1, 1, 2)
        val places = cardPlaces(cards) { cards[it] > 0 }
        assertEquals(GroupPlace.Alone, places[0])
        // No heading over the daily card, so it takes the gap between groups.
        assertEquals(GroupPlace(first = true, last = false, afterGroup = true), places[1])
        assertEquals(GroupPlace(first = false, last = true, afterGroup = true), places[2])
        // A headed card leaves the space to its heading.
        assertEquals(GroupPlace(first = true, last = false), places[3])
        assertEquals(GroupPlace(first = false, last = true), places[4])
        assertEquals(GroupPlace(first = true, last = true), places[5])
    }

    @Test
    fun `every header has words`() {
        for (group in PlayerMenuGroup.entries) {
            val text = when (group) {
                PlayerMenuGroup.Top -> continue
                PlayerMenuGroup.Picture -> L.playerMenuGroupPicture
                PlayerMenuGroup.Sound -> L.playerMenuGroupSound
                PlayerMenuGroup.Playback -> L.playerMenuGroupPlayback
                PlayerMenuGroup.Library -> L.playerMenuGroupLibrary
                PlayerMenuGroup.Help -> L.playerMenuGroupHelp
            }
            assertTrue("$group", text.isNotBlank())
        }
        assertNotEquals(L.playerMenuGroupPicture, L.playerMenuGroupSound)
    }
}
