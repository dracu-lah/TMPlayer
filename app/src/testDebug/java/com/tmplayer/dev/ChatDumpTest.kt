package com.tmplayer.dev

import dev.g000sha256.tdl.dto.Document
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.MessageUnsupported
import dev.g000sha256.tdl.dto.Photo
import dev.g000sha256.tdl.dto.PhotoSize
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.TextEntity
import dev.g000sha256.tdl.dto.TextEntityTypeTextUrl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChatDumpTest {

    private fun file(id: Int, size: Long = 1_000, expected: Long = 0) =
        File(id, size, expected, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("", "", false, true, size))

    private fun text(value: String, vararg urls: String) =
        FormattedText(value, urls.map { TextEntity(-5, Int.MAX_VALUE, TextEntityTypeTextUrl(it)) }.toTypedArray())

    private fun document(name: String, mime: String, id: Int = 9, size: Long = 2_000) =
        MessageDocument(Document(name, mime, null, null, file(id, size)), text(""))

    private fun row(content: ChatDump.Content, sender: String = "Ann @ann", date: Int = 1_765_400_000) = ChatDump.Row(
        id = 42, date = date, editDate = 0, outgoing = false, sender = sender, senderId = 7, replyTo = 0, replyChat = 0,
        replyQuote = "", forwarded = false, content = content,
    )

    @Test
    fun aTextMessageRoundTripsThroughJson() {
        val body = "Cast \"stops\" after 10 min\n\tline two \u0000\u001f ‮right to left‬ 😀"
        val content = ChatDump.content(MessageText(text(body, "https://example.org/a", "https://example.org/a"), null, null))
        val json = JSONObject(ChatDump.json(row(content).copy(replyTo = 41, replyQuote = "quoted", forwarded = true, albumId = 99)).toString())
        assertEquals("text", json.getString("kind"))
        assertEquals(body, json.getString("text"))
        assertEquals("Ann @ann", json.getString("sender"))
        assertEquals(41L, json.getLong("replyTo"))
        assertEquals("quoted", json.getString("replyQuote"))
        assertTrue(json.getBoolean("forwarded"))
        assertEquals(99L, json.getLong("album"))
        assertEquals(1, json.getJSONArray("links").length())
        assertEquals("2025-12-10 20:53 UTC", json.getString("time"))
        assertFalse(json.has("saved"))
        assertFalse(json.has("replyChat"))
    }

    @Test
    fun hugeTextIsCutAndEmptyFieldsAreLeftOut() {
        val content = ChatDump.content(MessageText(text("x".repeat(500_000)), null, null))
        val json = ChatDump.json(row(content, sender = "y".repeat(10_000), date = -1))
        assertEquals(ChatDump.MAX_TEXT, json.getString("text").length)
        assertEquals(200, json.getString("sender").length)
        assertEquals("", json.getString("time"))
        val empty = ChatDump.json(row(ChatDump.content(MessageText(text(""), null, null))))
        assertFalse(empty.has("text"))
        assertFalse(empty.has("fileName"))
        assertFalse(empty.has("links"))
    }

    @Test
    fun aPhotoSavesItsLargestRealSizeAndAPhotoWithoutSizesSavesNothing() {
        val sizes = arrayOf(
            PhotoSize("s", file(1, 10), 90, 160, IntArray(0)),
            PhotoSize("y", file(0, 99), 4000, 4000, IntArray(0)),
            PhotoSize("x", file(3, -50, 700), 1080, 2400, IntArray(0)),
            PhotoSize("m", file(2, 300), 320, 711, IntArray(0)),
        )
        val content = ChatDump.content(MessagePhoto(Photo(false, null, sizes), null, text("see"), false, false, false))
        assertEquals("photo", content.kind)
        assertEquals("see", content.text)
        assertEquals(ChatDump.Download(3, 700, "jpg", video = false), content.download)

        val bare = ChatDump.content(MessagePhoto(Photo(false, null, emptyArray()), null, text(""), false, false, false))
        assertNull(bare.download)
        assertEquals(0L, bare.sizeBytes)
    }

    @Test
    fun imageTextAndVideoDocumentsAreSavedWithASafeExtension() {
        assertEquals("png", ChatDump.content(document("Screenshot_2026.PNG", "")).download?.extension)
        assertEquals("jpg", ChatDump.content(document("no extension", "image/jpeg")).download?.extension)
        assertEquals("bin", ChatDump.content(document("weird.p\u0000g", "image/x-unknown")).download?.extension)
        assertEquals(ChatDump.Download(9, 2_000, "txt", video = false), ChatDump.content(document("tmplayer-logs.txt", "text/plain")).download)
        assertEquals(ChatDump.Download(9, 2_000, "mkv", video = true), ChatDump.content(document("clip.mkv", "")).download)
        assertNull(ChatDump.content(document("movie.zip.001", "application/zip")).download)
        assertNull(ChatDump.content(document("../../shot.png/../../etc/passwd", "")).download)
        assertNull(ChatDump.content(document("shot.png", "image/png", id = 0)).download)
        val doc = ChatDump.content(document("", " ", size = -9))
        assertEquals("document", doc.kind)
        assertNull(doc.fileName)
        assertNull(doc.mimeType)
        assertEquals(0L, doc.sizeBytes)
    }

    @Test
    fun unknownAndMissingContentStillMapsToAKind() {
        assertEquals("unsupported", ChatDump.content(MessageUnsupported()).kind)
        assertEquals("none", ChatDump.content(null).kind)
    }

    @Test
    fun savedNamesStayInsideTheFolder() {
        assertEquals("i-t-h-i-h-a-s", ChatDump.slug("I T H I H A S", 1))
        assertEquals("ritu-jain", ChatDump.slug("  ritu jain  ", 1))
        assertEquals("chat123", ChatDump.slug("😀 अमित", -123))
        assertEquals("chat9223372036854775808", ChatDump.slug("../..", Long.MIN_VALUE))
        assertEquals(40, ChatDump.slug("a".repeat(500), 1).length)
        assertEquals("s-5.bin", ChatDump.savedName("s", 5, "../x"))
        assertEquals("s-5.bin", ChatDump.savedName("s", 5, ""))
        assertEquals("s-5.png", ChatDump.savedName("s", 5, "PNG"))
        assertEquals("bin", ChatDump.extension(null, null))
        assertEquals("bin", ChatDump.extension("a.toolongext", null))
        assertEquals("mp4", ChatDump.extension("clip", "video/mp4; codecs=avc1"))
    }

    @Test
    fun randomTextNeverBreaksTheMapping() {
        val random = Random(11)
        repeat(300) {
            val raw = String(CharArray(random.nextInt(0, 400)) { random.nextInt(0, 0xFFFF).toChar() })
            val content = ChatDump.content(document(raw, raw, id = random.nextInt(), size = random.nextLong()))
            val json = ChatDump.json(row(content, sender = raw, date = random.nextInt()))
            assertEquals("document", JSONObject(json.toString()).getString("kind"))
            content.download?.let { assertTrue(ChatDump.savedName(ChatDump.slug(raw, -1), 1, it.extension).matches(Regex("[a-z0-9-]+-1\\.[a-z0-9]{1,5}"))) }
        }
    }

    @Test
    fun titlesFoldStyledLettersAndSpacing() {
        assertEquals("i t h i h a s", ChatDump.title("  \uD835\uDC08 T  H\tI H A S "))
        assertEquals("ithihas", ChatDump.letters("I.T.H.I.H.A.S \uD83C\uDDEE\uD83C\uDDF3"))
        assertEquals("", ChatDump.letters("\uD83D\uDE00 -- !!"))
    }

    @Test
    fun theProviderHandsOutOnlyPlainFilesOfItsFolder() {
        val root = kotlin.io.path.createTempDirectory("chatdump").toFile()
        try {
            val dir = java.io.File(root, "chats").apply { mkdirs() }
            java.io.File(dir, "a.json").writeText("{}")
            java.io.File(root, "secret.txt").writeText("no")
            java.io.File(dir, "sub").mkdirs()
            assertEquals("a.json", ChatDumpProvider.fileOf(dir, "a.json")?.name)
            for (bad in listOf(null, "", ".", "..", "../secret.txt", "..\\secret.txt", "sub", "missing.json", "a.json\u0000")) {
                assertNull(bad, ChatDumpProvider.fileOf(dir, bad))
            }
            assertNull(ChatDumpProvider.fileOf(null, "a.json"))
        } finally {
            root.deleteRecursively()
        }
    }
}
