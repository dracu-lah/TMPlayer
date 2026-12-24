package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * TDLib forgets on a cancel what it had not checked of a download begun at byte 0, so no whole file
 * is ever asked for from there ([DownloadRequest.FETCH_FROM]), by a queue or by "download whole,
 * then play"; and a queue cancels a download already running before it asks.
 */
class WholeFileFetchTest {
    private val root: File = File("").absoluteFile.let { if (File(it, "settings.gradle.kts").isFile) it else it.parentFile }

    private val fetchers = listOf(
        "app/src/main/java/com/tmplayer/data/DownloadService.kt",
        "app/src/main/java/com/tmplayer/player/PlayerActivity.kt",
        "desktop/src/main/kotlin/com/tmplayer/desktop/DesktopDownloads.kt",
        "desktop/src/main/kotlin/com/tmplayer/desktop/player/PlayerMedia.kt",
    )

    @Test
    fun `every whole file fetch begins past byte 0`() {
        for (path in fetchers) {
            val whole = Regex("""downloadFile\(([^()]*)\)""").findAll(File(root, path).readText())
                .map { it.groupValues[1] }.filter { "synchronous = true" in it && "limit = 0" in it }.toList()
            assertEquals(path, 1, whole.size)
            assertTrue(path, "offset = DownloadRequest.FETCH_FROM" in whole.single())
        }
    }

    @Test
    fun `both download queues cancel a running download before they ask`() {
        for (path in fetchers.filter { "Download" in it }) {
            assertTrue(path, "cancelDownloadFile(request.fileId" in File(root, path).readText())
        }
    }
}
