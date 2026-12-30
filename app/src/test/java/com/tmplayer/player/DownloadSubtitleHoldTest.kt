package com.tmplayer.player

import com.tmplayer.online.FileSubtitlePicks
import com.tmplayer.online.SubtitlePicks
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File

/** A subtitle picked for a downloaded video is still held by the download, so newer picks never push it out. */
@RunWith(RobolectricTestRunner::class)
class DownloadSubtitleHoldTest {

    @Test
    fun aPickAfterADownloadStaysHeldByIt() {
        val activity = Robolectric.buildActivity(PlayerActivity::class.java).get()
        // What the intent would have set.
        PlayerActivity::class.java.declaredFields
            .filter { it.type == String::class.java && it.name.startsWith("media") }
            .forEach { it.isAccessible = true; if (it.get(activity) == null) it.set(activity, "") }
        PlayerActivity::class.java.getDeclaredField("messageId").apply { isAccessible = true }.setLong(activity, 10L)
        val item = PlayerActivity::class.java.getDeclaredMethod("currentItem").apply { isAccessible = true }
            .invoke(activity) as com.tmplayer.data.MediaItem
        val keys = SubtitlePicks.keysOf(item)
        assertTrue(keys.isNotEmpty())
        val state = File(activity.filesDir, "online/file-picks.json")
        val picks = FileSubtitlePicks(state)
        val chat = FileSubtitlePicks.ChatFile(5L, 77L)
        assertTrue(picks.rememberDownload("1:10", keys.take(1), "a.srt", chat, "srt", "1\n", picks.mark()))

        val files = PlayerActivity::class.java.getDeclaredField("subtitleFiles").apply { isAccessible = true }
            .get(activity) as SubtitleFiles
        files.onViewerChose!!.invoke()
        assertTrue(picks.rememberChat(keys.take(1), "b.srt", chat, null))

        assertTrue(state.readText(), "1:10" in state.readText().substringAfter("\"holders\"", ""))
    }
}
