package com.tmplayer.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A stalled video's nudge and Try again drop the playing file's download, as the phone's do
 * (2026-11-07). The desktop called `Td.nudgeForStream()` with no file, so `dropStalledDownload`
 * returned at once and a download TDLib called active but that sent nothing held the video on
 * "Buffering" through every Try again (a Windows report, 2026-12-03).
 */
class StallNudgeTest {

    private val root = if (File("src/main/kotlin").exists()) File(".") else File("desktop")

    private val sources: List<File> =
        File(root, "src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `no desktop nudge goes without the playing file`() {
        assertTrue("sources not found from ${File(".").absolutePath}", sources.isNotEmpty())
        val bare = sources.flatMap { f ->
            f.readLines().withIndex().filter { "nudgeForStream()" in it.value }.map { "${f.name}:${it.index + 1}" }
        }
        assertEquals("a nudge with no file id drops nothing", emptyList<String>(), bare)
    }

    @Test
    fun `the player's nudge and Try again name the playing file`() {
        val screen = File(root, "src/main/kotlin/com/tmplayer/desktop/player/PlayerScreen.kt").readText()
        assertTrue(screen.contains("nudgeForStream(current.playingFileId)"))
        // Dropped before the stream opens again, for the opening and for a stall mid-play.
        val reopen = screen.substringAfter("private fun reopenThen(").substringBefore("fun retryOpening()")
        assertTrue(reopen.contains("dropStalledDownload(fileId)"))
        assertTrue(reopen.indexOf("dropStalledDownload") < reopen.indexOf("then()"))
        assertTrue(screen.substringAfter("fun retryOpening()").substringBefore("fun downloadFirst()").contains("reopenThen"))
        assertTrue(screen.substringAfter("fun retryStall()").substringBefore("fun retry()").contains("reopenThen"))
        // Both waits hand their nudge the player's.
        assertEquals(2, Regex("""onNudge = \{ p\.nudgeStream\(\) \}""").findAll(screen).count())
    }

    @Test
    fun `a Telegram stream reports the file it reads, anything else none`() {
        val media = File(root, "src/main/kotlin/com/tmplayer/desktop/player/PlayerMedia.kt").readText()
        assertTrue(media.contains("override val playingFileId: Int get() = playingId"))
        assertTrue(media.contains("val playingFileId: Int get() = 0"))
    }
}
