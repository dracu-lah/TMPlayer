package com.tmplayer.desktop.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DevMatrixTest {

    private val plays = MatrixRow("a.mkv", 320, 180, "h264", "aac", "play")
    private val refused = MatrixRow("b.zip", 0, 0, "-", "-", "refuse: compressed archive")
    private val ended = PlaybackStatus(opened = true, ended = true, videoWidth = 320, videoHeight = 180)

    private fun track(type: TrackType, codec: String, selected: Boolean = true) =
        MediaTrack(1, type, null, null, codec, null, selected, isDefault = true, external = false)

    private val tracks = listOf(track(TrackType.Video, "h264"), track(TrackType.Audio, "aac"))

    @Test
    fun `the checked in table reads`() {
        val table = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "testmedia/expected.tsv") }.first { it.isFile }
        val rows = matrixRows(table.readText())
        assertTrue(rows.size >= 18)
        assertEquals(rows.size, rows.map { it.name }.toSet().size)
    }

    @Test
    fun `a broken row throws rather than passing for nothing`() {
        for (line in listOf("a.mkv", "a.mkv\tx\t180\th264\taac\tplay", "a.mkv\t320\t180\th264\taac\tmaybe", "\u0000\t\t\t\t\t")) {
            assertThrows(IllegalArgumentException::class.java) { matrixRows("$line\n#x") }
        }
        assertEquals(emptyList<MatrixRow>(), matrixRows("# only a comment\n\nname\twidth\n"))
    }

    @Test
    fun `a clip must reach its end with its picture and sound`() {
        assertNull(matrixFault(plays, ended, tracks, null))
        assertNotNull(matrixFault(plays, ended.copy(ended = false), tracks, null))
        assertNotNull(matrixFault(plays, ended.copy(error = "no"), tracks, null))
        assertNotNull(matrixFault(plays, ended.copy(noPicture = true), tracks, null))
        assertNotNull(matrixFault(plays, ended.copy(videoWidth = 0), tracks, null))
        assertNotNull(matrixFault(plays, ended, tracks.take(1), null))
        assertNotNull(matrixFault(plays, ended, tracks, null, soundError = true))
        assertNotNull(matrixFault(plays, ended, listOf(tracks[0], track(TrackType.Audio, "aac", selected = false)), null))
    }

    @Test
    fun `a known gap passes only while the player says it`() {
        val gap = plays.copy(gap = "no decoder")
        assertTrue(matrixGap(gap, PlaybackStatus(noPicture = true), null))
        assertFalse(matrixGap(gap, PlaybackStatus(), null))
        assertFalse(matrixGap(plays, PlaybackStatus(noPicture = true), null))
    }

    @Test
    fun `a clip that cannot play must say so`() {
        assertNull(matrixFault(refused, PlaybackStatus(error = "no"), emptyList(), null))
        assertNull(matrixFault(refused, PlaybackStatus(), emptyList(), "compressed"))
        assertNotNull(matrixFault(refused, PlaybackStatus(), emptyList(), null))
    }
}
