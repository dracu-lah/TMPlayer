package com.tmplayer.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A side-loaded file reaches libVLC with its right to left lines embedded (EG-A2). */
@RunWith(RobolectricTestRunner::class)
@androidx.annotation.OptIn(UnstableApi::class)
class BackendSubtitleDirectionTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val added = mutableListOf<String>()
    private val engine = BackendEngine(object : EngineBackend by FakeVlcBackend() {
        override fun addSubtitle(uri: String): Boolean = added.add(uri)
    })

    private fun subtitle(line: String) = folder.newFile().let { folder.root.resolve("a.srt") }.apply {
        writeText("1\n00:00:01,000 --> 00:00:02,000\n$line\n")
    }

    @Test
    fun `VLC gets a marked copy, which goes when the engine does`() {
        val source = subtitle("Tom قال لا أعرف.")
        val before = source.readText()
        engine.addSubtitleFile(Uri.fromFile(source).toString())
        val given = java.io.File(Uri.parse(added.single()).path!!)
        assertTrue(given != source)
        assertTrue(CueDirection.EMBED in given.readText())
        assertEquals(before, source.readText())
        engine.release()
        assertFalse(given.exists())
        assertTrue(source.exists())
    }

    @Test
    fun `VLC gets a file with no right to left text as it is`() {
        val uri = Uri.fromFile(subtitle("Hello.")).toString()
        engine.addSubtitleFile(uri)
        engine.addSubtitleFile("content://made.up/1")
        assertEquals(listOf(uri, "content://made.up/1"), added)
        engine.release()
    }
}
