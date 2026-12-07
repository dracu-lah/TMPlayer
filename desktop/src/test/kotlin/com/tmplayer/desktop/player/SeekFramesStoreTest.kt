package com.tmplayer.desktop.player

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.tmplayer.data.PreviewStore
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The desktop's own storyboard (TP1): frames made while the video plays go to the disk only for a
 * video Telegram says may be saved, come back as the moment's own or the nearest, and a garbage
 * length makes nothing.
 */
class SeekFramesStoreTest {

    private lateinit var dir: File

    @Before
    fun open() {
        dir = Files.createTempDirectory("tm-seek-store").toFile()
        PreviewStore.dir = dir
        PreviewStore.resetForTest()
    }

    @After
    fun close() {
        PreviewStore.dir = null
        PreviewStore.resetForTest()
        dir.deleteRecursively()
    }

    private fun frame(): ImageBitmap =
        Bitmap().apply { allocPixels(ImageInfo.makeN32(32, 18, ColorAlphaType.PREMUL)) }.asComposeImageBitmap()

    private val key = PreviewStore.videoKey(1, 4, 734_003_200)!!

    @Test
    fun `a protected video, or one not checked yet, keeps its frames in memory only`() = runBlocking {
        for (savable in listOf(null, false)) {
            val source = FrameSource(
                durationMs = { 600_000L },
                videoKey = { PreviewStore.keyIfSavable(savable, joined = false, 1, 4, 734_003_200) },
            ) { frame() }
            source.build(125_000, bufferedMs = 200_000)
            assertNotNull("kept in memory", source.ownAt(125_000))
            assertTrue("nothing on the disk for savable=$savable", PreviewStore.slots(key).isEmpty())
        }
    }

    @Test
    fun `a savable video's frames go to the disk and stand in for the moments near them`() = runBlocking {
        val source = FrameSource(durationMs = { 600_000L }, videoKey = { PreviewStore.keyIfSavable(true, false, 1, 4, 734_003_200) }) { frame() }
        source.build(125_000, bufferedMs = 200_000)
        assertEquals(setOf(120_000L), PreviewStore.slots(key))
        // A new session: only the disk has it.
        val later = FrameSource(durationMs = { 600_000L }, videoKey = { key }) { null }
        assertTrue(later.ownAt(128_000)!!.exact)
        val near = later.nearest(400_000)!!
        assertFalse(near.exact)
        assertEquals(120_000L, near.atMs)
    }

    @Test
    fun `a garbage length makes no frame`() = runBlocking {
        for (bad in listOf(0L, -1L, Long.MAX_VALUE, 10L * 24 * 60 * 60 * 1000)) {
            var asked = 0
            val source = FrameSource(durationMs = { bad }, videoKey = { key }) { asked++; frame() }
            source.build(125_000, bufferedMs = Long.MAX_VALUE)
            assertEquals("length $bad", 0, asked)
        }
        assertNull(FrameSource(videoKey = { key }) { null }.nearest(0))
    }
}
