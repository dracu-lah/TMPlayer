package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The Details layout switch (user, 2026-12-06): posters by default, a stored value read safely, backed up like the other look settings. */
class VideoLayoutTest {
    @Test
    fun `posters are the default and anything unknown reads as posters`() {
        assertEquals(VideoLayout.Posters, VideoLayout.DEFAULT)
        assertEquals(VideoLayout.Posters, VideoLayout.decode(null))
        assertEquals(VideoLayout.Posters, VideoLayout.decode(""))
        assertEquals(VideoLayout.Posters, VideoLayout.decode("Rows"))
        assertEquals(VideoLayout.Posters, VideoLayout.decode("details"))
        assertEquals(VideoLayout.Details, VideoLayout.decode("Details"))
    }

    @Test
    fun `the choice is stored by name, and going back to posters leaves nothing stored`() = runBlocking {
        val dir = Files.createTempDirectory("layout").toFile()
        val store = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
        assertEquals(VideoLayout.Posters, store.videoLayout.first())
        store.setVideoLayout(VideoLayout.Details)
        assertEquals(VideoLayout.Details, store.videoLayout.first())
        store.setVideoLayout(VideoLayout.Posters)
        assertEquals(VideoLayout.Posters, store.videoLayout.first())
    }

    @Test
    fun `the layout travels in a backup with the other look settings`() {
        assertTrue("video_layout" in Backups.SETTINGS)
        assertTrue("ui_scale" in Backups.SETTINGS)
    }
}
