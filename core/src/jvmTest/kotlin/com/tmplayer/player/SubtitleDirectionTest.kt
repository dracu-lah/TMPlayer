package com.tmplayer.player

import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class SubtitleDirectionTest {

    private val o = CueDirection.EMBED
    private val c = CueDirection.POP
    private val dir = Files.createTempDirectory("rtl-test").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun copies() = File(dir, "copies")

    private fun file(name: String, bytes: ByteArray) = File(dir, name).apply { writeBytes(bytes) }

    @Test
    fun `an SRT cue's right to left lines are embedded and nothing else changes`() {
        val srt = "1\r\n00:00:01,000 --> 00:00:02,000 X1:1\r\n<i>Tom قال لا أعرف.</i>\r\n{\\an8}<font color=\"#fff\">مرحبا.</font>\r\n\r\n" +
            "2\r\n00:00:03,000 --> 00:00:04,000\r\nHello there.\r\n"
        val expected = "1\r\n00:00:01,000 --> 00:00:02,000 X1:1\r\n$o<i>Tom قال لا أعرف.</i>$c\r\n$o{\\an8}<font color=\"#fff\">مرحبا.</font>$c\r\n\r\n" +
            "2\r\n00:00:03,000 --> 00:00:04,000\r\nHello there.\r\n"
        assertEquals(expected, SubtitleDirection.embed(srt))
        assertEquals(expected, SubtitleDirection.embed(expected))
    }

    @Test
    fun `cues with no blank line between them keep their numbers and times`() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n2\n00:00:03,000 --> 00:00:04,000\nשלום"
        assertEquals("1\n00:00:01,000 --> 00:00:02,000\n$o" + "مرحبا$c\n2\n00:00:03,000 --> 00:00:04,000\n$o" + "שלום$c", SubtitleDirection.embed(srt))
    }

    @Test
    fun `VTT keeps its header, notes, cue names, settings and tags`() {
        val vtt = "WEBVTT\n\nNOTE مرحبا\n\nمرحبا\n00:01.000 --> 00:02.000 line:0 align:start\n<v Tom>Tom قال لا أعرف</v>\n\n" +
            "00:03.000 --> 00:04.000\n&lrm;Tom قال\n"
        val expected = vtt.replace("<v Tom>Tom قال لا أعرف</v>", "$o<v Tom>Tom قال لا أعرف</v>$c")
        assertEquals(expected, SubtitleDirection.embed(vtt))
    }

    @Test
    fun `text with no right to left letters is the same text`() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\n<font face=\"a\">Hello, world.</font>\n"
        assertSame(srt, SubtitleDirection.embed(srt))
    }

    @Test
    fun `a file gets a copy of the same name and the original stays as it was`() {
        val bytes = "1\n00:00:01,000 --> 00:00:02,000\nTom قال لا أعرف.\n".toByteArray()
        val source = file("a.srt", bytes)
        val copy = SubtitleDirection.forPlayer(source) { copies() }
        assertNotEquals(source, copy)
        assertEquals("a.srt", copy.name)
        assertEquals("1\n00:00:01,000 --> 00:00:02,000\n${o}Tom قال لا أعرف.$c\n", copy.readText())
        assertContentEquals(bytes, source.readBytes())
        // The same file grown is written over the same copy, so a player can reload it.
        source.appendText("\n2\n00:00:03,000 --> 00:00:04,000\nمرحبا\n")
        assertEquals(copy, SubtitleDirection.forPlayer(source) { copies() })
        assertEquals(true, copy.readText().endsWith("${o}مرحبا$c\n"))
    }

    @Test
    fun `other encodings and byte order marks come out as UTF-8`() {
        val text = "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n"
        val expected = "1\n00:00:01,000 --> 00:00:02,000\n${o}مرحبا$c\n"
        val cases = listOf(
            "bom.srt" to "﻿$text".toByteArray(),
            "wide.srt" to "﻿$text".toByteArray(Charsets.UTF_16LE),
            "old.ar.srt" to text.toByteArray(Charset.forName("windows-1256")),
        )
        for ((name, bytes) in cases) assertEquals(expected, SubtitleDirection.forPlayer(file(name, bytes)) { copies() }.readText(), name)
    }

    @Test
    fun `files that need nothing go on untouched`() {
        val rtl = "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n".toByteArray()
        val untouched = listOf(
            file("plain.srt", "1\n00:00:01,000 --> 00:00:02,000\nHello.\n".toByteArray()),
            // ASS is left alone: libass lays it out left to right and files are written around that.
            file("styled.ass", "[Events]\nDialogue: 0,0:00:01.00,0:00:02.00,D,,0,0,0,,مرحبا\n".toByteArray()),
            file("huge.srt", rtl + ByteArray(SubtitleDirection.MAX_BYTES)),
            file("noise.srt", ByteArray(4096) { (it * 31).toByte() }),
            file("empty.vtt", ByteArray(0)),
            File(dir, "missing.srt"),
        )
        var asked = false
        for (source in untouched) assertSame(source, SubtitleDirection.forPlayer(source) { asked = true; copies() }, source.name)
        assertEquals(false, asked)
        assertNull(copies().listFiles())
    }

    @Test
    fun `a folder that cannot be made gives the original`() {
        val source = file("a.srt", "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n".toByteArray())
        val blocked = file("blocked", ByteArray(1))
        assertSame(source, SubtitleDirection.forPlayer(source) { blocked })
    }
}
