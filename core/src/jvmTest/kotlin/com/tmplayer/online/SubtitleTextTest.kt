package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.tmplayer.data.ChatSubtitleText
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Test

/** Subtitle files in the encodings people actually save them in, read back as the same text. */
class SubtitleTextTest {

    private val cue = "1\n00:00:01,000 --> 00:00:02,500\n"

    private fun bytes(text: String, charset: String, bom: ByteArray = ByteArray(0)): ByteArray =
        bom + text.toByteArray(Charset.forName(charset))

    @Test
    fun `utf-8 with and without a byte order mark`() {
        val text = cue + "Ça va? Привет, مرحبا\n"
        assertEquals(text, SubtitleText.decode(bytes(text, "UTF-8")))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals(text, SubtitleText.decode(bytes(text, "UTF-8", bom)))
    }

    @Test
    fun `utf-16 both ways round, with a mark and without`() {
        val text = cue + "مرحبا بالعالم\nHello\n"
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        assertEquals(text, SubtitleText.decode(bytes(text, "UTF-16LE", le)))
        assertEquals(text, SubtitleText.decode(bytes(text, "UTF-16BE", be)))
        assertEquals(text, SubtitleText.decode(bytes(text, "UTF-16LE")))
        assertEquals(text, SubtitleText.decode(bytes(text, "UTF-16BE")))
    }

    @Test
    fun `utf-32 with a mark`() {
        val text = cue + "Hello\n"
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0, 0)
        assertEquals(text, SubtitleText.decode(bytes(text, "UTF-32LE", le)))
    }

    @Test
    fun `a code page is read as the subtitle's language wrote it`() {
        val arabic = cue + "مرحبا بالعالم\n"
        assertEquals(arabic, SubtitleText.decode(bytes(arabic, "windows-1256"), "ar"))
        assertEquals(arabic, SubtitleText.decode(bytes(arabic, "windows-1256"), "fa-IR"))
        val russian = cue + "Привет, мир\n"
        assertEquals(russian, SubtitleText.decode(bytes(russian, "windows-1251"), "ru"))
        val greek = cue + "Καλημέρα\n"
        assertEquals(greek, SubtitleText.decode(bytes(greek, "windows-1253"), "ell"))
        val polish = cue + "Zażółć gęślą jaźń\n"
        assertEquals(polish, SubtitleText.decode(bytes(polish, "windows-1250"), "pl"))
    }

    @Test
    fun `the western page when the language is unknown or written in it`() {
        val french = cue + "Ça va très bien, merci\n"
        assertEquals(french, SubtitleText.decode(bytes(french, "windows-1252")))
        assertEquals(french, SubtitleText.decode(bytes(french, "windows-1252"), "fr"))
        assertEquals(french, SubtitleText.decode(bytes(french, "windows-1252"), "nonsense"))
    }

    @Test
    fun `chinese tags pick the simplified or the traditional page`() {
        assertEquals("GBK", SubtitleText.codePageFor("zh").name())
        assertEquals("GBK", SubtitleText.codePageFor("zh-CN").name())
        assertEquals("Big5", SubtitleText.codePageFor("zh-TW").name())
        assertEquals("Big5", SubtitleText.codePageFor("zh_Hant_HK").name())
        assertEquals("windows-1252", SubtitleText.codePageFor(null).name())
    }

    @Test
    fun `an online download is read in the hit's language, zipped or not`() {
        val arabic = cue + "مرحبا\n"
        val plain = SubtitleText.from(bytes(arabic, "windows-1256"), "film.srt", language = "ar")
        assertEquals(arabic, plain?.text)
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("film.ar.srt"))
                z.write(bytes(arabic, "windows-1256"))
                z.closeEntry()
            }
        }.toByteArray()
        val zipped = SubtitleText.from(zip, "film.zip", language = "ar")
        assertNotNull(zipped)
        assertEquals(arabic, zipped?.text)
    }

    /** A zip of [entries] (name to bytes), written by ZipOutputStream. */
    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            for ((name, body) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(body)
                z.closeEntry()
            }
        }
    }.toByteArray()

    /**
     * [zip] with its central directory cut down to the first entry's record: the local headers
     * still hold every entry, so ZipInputStream walks them all while a directory reader sees one.
     */
    private fun lyingDirectory(zip: ByteArray): ByteArray {
        val all = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN)
        val cdOffset = all.getInt(zip.size - 22 + 16)
        val recordSize = 46 + (all.getShort(cdOffset + 28).toInt() and 0xFFFF) +
            (all.getShort(cdOffset + 30).toInt() and 0xFFFF) + (all.getShort(cdOffset + 32).toInt() and 0xFFFF)
        val eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x06054b50).putShort(0).putShort(0).putShort(1).putShort(1)
            .putInt(recordSize).putInt(cdOffset).putShort(0).array()
        return zip.copyOfRange(0, cdOffset + recordSize) + eocd
    }

    @Test
    fun `a zip whose local headers hold more entries than its directory says is refused`() {
        val wanted = 650
        val entries = (1..700).map { n -> "Show.S01E%03d.srt".format(n) to (cue + "line $n\n").toByteArray() }
        val honest = zipOf(entries)
        // Without the entry cap, the walk found episode 650 past the 600th entry.
        assertNull(SubtitleText.fromArchive(honest, 1, wanted))
        val crafted = lyingDirectory(honest)
        assertNull(SubtitleText.fromArchive(crafted, 1, wanted, strict = true))
        assertEquals(ChatSubtitleText.Result.Unreadable, runBlocking { ChatSubtitleText.read(crafted, "pack.zip", 1, wanted) })
        // Under the cap the same kind of pack still gives the episode.
        val small = lyingDirectory(zipOf(entries.take(20)))
        assertEquals(cue + "line 12\n", SubtitleText.fromArchive(small, 1, 12, strict = true)?.text)
    }

    @Test
    fun `a zip bomb of subtitle entries stops at the byte cap`() {
        // Twelve entries just under MAX_BYTES each inflate to 48 MB from a zip of a few hundred KB.
        val blank = ByteArray(SubtitleText.MAX_BYTES - 1) { ' '.code.toByte() }
        val bomb = lyingDirectory(zipOf((1..12).map { n -> "Show.S01E%02d.srt".format(n) to blank }))
        assertTrue("the bomb is small: ${bomb.size}", bomb.size < 1024 * 1024)
        assertNull(SubtitleText.fromArchive(bomb, 1, 12))
        assertEquals(ChatSubtitleText.Result.Unreadable, runBlocking { ChatSubtitleText.read(bomb, "pack.zip", 1, 12) })
        // Entries that are not subtitles count too: closing one inflates it anyway.
        val hidden = lyingDirectory(zipOf((1..12).map { n -> "junk$n.bin" to blank } + ("Show.S01E01.srt" to cue.toByteArray())))
        assertNull(SubtitleText.fromArchive(hidden, 1, 1))
    }

    @Test
    fun `one deflated entry that unpacks to hundreds of megabytes is refused without unpacking it whole`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("Show.S01E01.srt"))
            val blank = ByteArray(1024 * 1024) { ' '.code.toByte() }
            repeat(300) { z.write(blank) }
            z.closeEntry()
        }
        val bomb = lyingDirectory(out.toByteArray())
        assertTrue("the bomb is small: ${bomb.size}", bomb.size < 512 * 1024)
        val threads = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = threads.getThreadAllocatedBytes(Thread.currentThread().id)
        assertNull(SubtitleText.fromArchive(bomb, 1, 1))
        val allocated = threads.getThreadAllocatedBytes(Thread.currentThread().id) - before
        assertTrue("allocated $allocated bytes", allocated < 64L * 1024 * 1024)
    }
}
